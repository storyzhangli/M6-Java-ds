package com.zl.d72.workflow.execution;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zl.d72.workflow.execution.ExecutionRecord;
import com.zl.d72.workflow.execution.ExecutionRecordRepository;
import com.zl.d72.workflow.execution.ExecutionRecoveryService;
import com.zl.d72.workflow.mainline.MainlineClock;
import com.zl.d72.workflow.mainline.MainlineStepPO;
import com.zl.d72.workflow.mainline.mapper.MainlineStepMapper;
import com.zl.d72.workflow.run.TwoWorkflowRunPO;
import com.zl.d72.workflow.run.mapper.TwoWorkflowRunMapper;
import com.zl.d72.workflow.state.WorkflowRunState;
import com.zl.d72.workflow.state.WorkflowStatePO;
import com.zl.d72.workflow.state.mapper.TwoWorkflowStateMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * {@link ExecutionRecordRepository} 的 MyBatis-Plus 实现（<b>只读</b>，DEC-01 甲零新表）。
 *
 * <p><b>三轨装配的取数形制</b>：一条 {@code two_workflow_state} 谓词扫未完成行
 * （{@code tenant_id + state IN openStates} ＋ {@code ORDER BY updated_at} ＋ {@code LIMIT}），
 * 再用两条 {@code IN(run_id)} 批量补齐步序轴与运行台账轴——共 <b>3 次查询</b>，
 * 不做「每行两查」的 N＋1（未完成集上限 1000，N＋1 会到千次级往返）。
 * {@code LIMIT} 走在册 {@code .last("LIMIT " + limit)} 形制
 * （同 {@code MybatisResumeTaskRepository#findDue} L197），批量上下界同样取 1..1000。</p>
 *
 * <p><b>零写面</b>：本类只调 {@code selectList/selectCount}，零 {@code insert/update/delete}、
 * 零 {@code JdbcTemplate}、零手写 SQL 字符串（除在册 LIMIT 尾串）。恢复动作的写路径在
 * {@link ExecutionRecoveryService}，且只经 {@code WorkflowStateRepository#advanceCas}。</p>
 *
 * <p><b>Mapper 依赖而非 Repository 依赖</b>：本类要按 {@code run_id} 集合批量取行，
 * 既有 {@code MainlineStepRepository}/{@code WorkflowRunRepository} 只有点读法（{@code findByRunId}），
 * 扩它们＝改 D66／D64 端口（DEC-03 同理被否），故直接依赖其 Mapper（{@code BaseMapper} 只读法）。
 * 三枚 Mapper 均带 {@code @Mapper} 在册，装配生效面无需本代新增。</p>
 *
 * <p><b>时钟与阈值</b>：观测时刻来自注入的 {@link MainlineClock}（本包零 {@code LocalDateTime.now()}），
 * 陈旧阈值由装配方从在册常量传入（{@code ResumeTaskPolicy.CLAIM_LEASE_MILLIS} 形制），
 * {@code staleMillis <= 0} 表示关闭陈旧判定；阈值真值只存本类一份，服务侧经
 * {@link #staleMillis()} 回读。</p>
 *
 * <p><b>本类不带 {@code @Repository}</b>：bean 由 {@code ExecutionRecoveryConfiguration} 在
 * 灰度位开态显式装配（沿用 {@code RecoveryConfiguration} 的 {@code ObjectProvider} 形制），
 * 若同时挂注解会出现两份 bean。</p>
 *
 * @author  项目迭代（执行记录与持久化状态）
 */
public class MybatisExecutionRecordRepository implements ExecutionRecordRepository {

    private static final Logger LOG = LoggerFactory.getLogger(MybatisExecutionRecordRepository.class);

    /** 批量上限（沿用 {@code findDue} 在册 1..1000 口径，不另立阈值）。 */
    public static final int SCAN_LIMIT_MAX = 1_000;

    private final TwoWorkflowStateMapper stateMapper;
    private final MainlineStepMapper stepMapper;
    private final TwoWorkflowRunMapper runMapper;
    private final MainlineClock clock;
    private final long staleMillis;

    public MybatisExecutionRecordRepository(TwoWorkflowStateMapper stateMapper,
                                           MainlineStepMapper stepMapper,
                                           TwoWorkflowRunMapper runMapper,
                                           MainlineClock clock,
                                           long staleMillis) {
        this.stateMapper = Objects.requireNonNull(stateMapper, "stateMapper 不可为 null");
        this.stepMapper = Objects.requireNonNull(stepMapper, "stepMapper 不可为 null");
        this.runMapper = Objects.requireNonNull(runMapper, "runMapper 不可为 null");
        this.clock = Objects.requireNonNull(clock, "clock 不可为 null（本包禁隐式时钟）");
        if (staleMillis < 0L) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_STALE_NEGATIVE: 陈旧阈值不可为负（实="
                    + staleMillis + "）");
        }
        this.staleMillis = staleMillis;
    }

    @Override
    public List<ExecutionRecord> scanOpen(String tenantId, int limit) {
        requireTenant(tenantId);
        requireLimit(limit);
        List<WorkflowStatePO> rows = stateMapper.selectList(Wrappers.<WorkflowStatePO>lambdaQuery()
                .eq(WorkflowStatePO::getTenantId, tenantId)
                .in(WorkflowStatePO::getState, openCodes())
                .orderByAsc(WorkflowStatePO::getUpdatedAt)
                .last("LIMIT " + limit));
        if (rows.isEmpty()) {
            LOG.debug("执行记录扫描：未完成集为空（租户键控谓词，批量上限={}）", limit);
            return Collections.emptyList();
        }
        return assemble(rows);
    }

    @Override
    public List<ExecutionRecord> findByRunId(String tenantId, String runId) {
        requireTenant(tenantId);
        if (isBlank(runId)) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_IDENTITY_BLANK: runId 不可为空");
        }
        List<WorkflowStatePO> rows = stateMapper.selectList(Wrappers.<WorkflowStatePO>lambdaQuery()
                .eq(WorkflowStatePO::getTenantId, tenantId)
                .eq(WorkflowStatePO::getRunId, runId));
        return rows.isEmpty() ? Collections.emptyList() : assemble(rows);
    }

    @Override
    public long countOpen(String tenantId) {
        requireTenant(tenantId);
        Long n = stateMapper.selectCount(Wrappers.<WorkflowStatePO>lambdaQuery()
                .eq(WorkflowStatePO::getTenantId, tenantId)
                .in(WorkflowStatePO::getState, openCodes()));
        return n == null ? 0L : n;
    }

    @Override
    public WorkflowStatePO readStateRow(String tenantId, String runId) {
        requireTenant(tenantId);
        if (isBlank(runId)) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_IDENTITY_BLANK: runId 不可为空");
        }
        List<WorkflowStatePO> rows = stateMapper.selectList(Wrappers.<WorkflowStatePO>lambdaQuery()
                .eq(WorkflowStatePO::getTenantId, tenantId)
                .eq(WorkflowStatePO::getRunId, runId)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    @Override
    public long staleMillis() {
        return staleMillis;
    }

    /** 未完成状态码集（唯一权威＝{@code WorkflowRunState.openStates()}，本包零字面量）。 */
    private static List<String> openCodes() {
        List<String> codes = new ArrayList<>(WorkflowRunState.openStates().size());
        for (WorkflowRunState s : WorkflowRunState.openStates()) {
            codes.add(s.code());
        }
        return Collections.unmodifiableList(codes);
    }

    /** 三轨装配：批量补步序轴与运行台账轴后逐行构聚合。 */
    private List<ExecutionRecord> assemble(List<WorkflowStatePO> rows) {
        List<String> runIds = new ArrayList<>(rows.size());
        for (WorkflowStatePO row : rows) {
            runIds.add(row.getRunId());
        }
        Map<String, List<MainlineStepPO>> stepsByRun = new HashMap<>();
        for (MainlineStepPO step : stepMapper.selectList(Wrappers.<MainlineStepPO>lambdaQuery()
                .in(MainlineStepPO::getRunId, runIds))) {
            stepsByRun.computeIfAbsent(step.getRunId(), k -> new ArrayList<>()).add(step);
        }
        Map<String, TwoWorkflowRunPO> runByRunId = new HashMap<>();
        for (TwoWorkflowRunPO run : runMapper.selectList(Wrappers.<TwoWorkflowRunPO>lambdaQuery()
                .in(TwoWorkflowRunPO::getRunId, runIds))) {
            runByRunId.putIfAbsent(run.getRunId(), run);
        }
        var observedAt = clock.now();
        List<ExecutionRecord> out = new ArrayList<>(rows.size());
        for (WorkflowStatePO row : rows) {
            out.add(ExecutionRecord.of(row,
                    stepsByRun.getOrDefault(row.getRunId(), Collections.emptyList()),
                    runByRunId.get(row.getRunId()), observedAt, staleMillis));
        }
        return Collections.unmodifiableList(out);
    }

    private static void requireTenant(String tenantId) {
        if (isBlank(tenantId)) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_IDENTITY_BLANK: 租户谓词不可为空"
                    + "（无租户谓词的扫描等于跨租户读表）");
        }
    }

    private static void requireLimit(int limit) {
        if (limit < 1 || limit > SCAN_LIMIT_MAX) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_LIMIT_RANGE: 扫描批量应属 1.."
                    + SCAN_LIMIT_MAX + "（实测=" + limit + "）");
        }
    }

    private static boolean isBlank(String v) {
        return v == null || v.trim().isEmpty();
    }
}
