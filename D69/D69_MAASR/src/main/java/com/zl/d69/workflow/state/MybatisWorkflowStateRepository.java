package com.zl.d69.workflow.state;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zl.d69.workflow.state.WorkflowRunState;
import com.zl.d69.workflow.state.WorkflowStateRecorder;
import com.zl.d69.workflow.state.WorkflowStateRepository;
import com.zl.d69.workflow.state.mapper.TwoWorkflowStateMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * {@link WorkflowStateRepository} 的 MyBatis-Plus 实现（DEC-01 甲 ＋ DEC-05 甲）。
 *
 * <p><b>并发控制唯一机制＝库面乐观锁</b>：CAS 条件写成
 * {@code WHERE run_id = ? AND version = ?}，命中后把 {@code version} 推到
 * {@code expected + 1}；影响行数 {@code != 1} 即判负。这条形制<b>复用</b>同仓既有先例
 * {@code MybatisKnowledgeDocumentRepository#claimForProcessing}（L70-89：
 * {@code LambdaUpdateWrapper} 状态守卫 ＋ {@code updated != 1} 即抛
 * {@code DOCUMENT_STATE_CONFLICT}），不引入 {@code FOR UPDATE}（DEC-05 乙 需多连接事务）、
 * 不引入 Redis 分布式锁（DEC-05 丙 会给本代增加一个新依赖面）。
 * 全仓 {@code OptimisticLockerInnerInterceptor} 在册 0（扫描件 §7），故 {@code version}
 * 语义由本类显式表达，不存在框架二次递增。</p>
 *
 * <p><b>可观测性</b>：{@link #advanceCas} 返回布尔而非抛异常——「判负」是本代的正常业务结果
 * （并发到达时后到者必须知道是自己输了），与 {@code claimForProcessing} 的「抢不到即失败」
 * 场景不同。需要异常语义的调用方（如 SM-B 的并发臂）自行判定返回值。</p>
 *
 * <p><b>零越界写面</b>：本类不调用 {@code delete*}，也不拼原生 SQL；
 * {@code insert} 前二次核验「建行只能是 {@code CREATED} ＋ {@code version=0}」，
 * 防调用方绕过 {@link WorkflowStateRecorder#initial} 手拼 PO 落库。SM-6 反射断言本类
 * 零 {@code JdbcTemplate}/{@code Statement} 引用。</p>
 *
 * @author  项目迭代（工作流状态机与合法转换）
 */
@Repository
public class MybatisWorkflowStateRepository implements WorkflowStateRepository {

    private static final Logger LOG = LoggerFactory.getLogger(MybatisWorkflowStateRepository.class);

    private final TwoWorkflowStateMapper mapper;

    public MybatisWorkflowStateRepository(TwoWorkflowStateMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper 不可为 null");
    }

    @Override
    public int insert(WorkflowStatePO row) {
        if (row == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: 建行入参不可为 null");
        }
        if (!WorkflowRunState.CREATED.code().equals(row.getState())) {
            throw new IllegalArgumentException("WF_STATE_REJECT_ILLEGAL_TRANSITION: 建行状态必须为"
                    + " CREATED（实=" + row.getState() + "），跳过 CREATED 等于伪造执行历史");
        }
        if (!Objects.equals(row.getVersion(), WorkflowStateRecorder.INITIAL_VERSION)) {
            throw new IllegalArgumentException("WF_STATE_REJECT_VERSION_BLANK: 建行版本必须为 "
                    + WorkflowStateRecorder.INITIAL_VERSION + "（实=" + row.getVersion() + "）");
        }
        WorkflowStateEventPolicy.requireValidRunId(row.getRunId());
        WorkflowStateEventPolicy.requireValidKey(row.getLastEventKey());
        int rows = mapper.insert(row);
        if (rows != 1) {
            throw new IllegalStateException("WF_STATE_APPEND_UNEXPECTED: run=" + row.getRunId()
                    + " 期望影响 1 行，实=" + rows);
        }
        LOG.debug("two_workflow_state 建行 runId={} node={} traceId={}",
                row.getRunId(), row.getCurrentNode(), row.getTraceId());
        return rows;
    }

    @Override
    public boolean advanceCas(WorkflowStatePO next, int expectedVersion) {
        if (next == null) {
            throw new IllegalArgumentException("WF_STATE_REJECT_NULL: 推进目标行不可为 null");
        }
        if (expectedVersion < 0) {
            throw new IllegalArgumentException("WF_STATE_REJECT_VERSION_BLANK: 期望版本不可为负（实="
                    + expectedVersion + "）");
        }
        WorkflowRunState target = WorkflowRunState.of(next.getState());
        if (next.getStepSeq() == null || next.getStepSeq() < WorkflowStateRecorder.INITIAL_STEP) {
            throw new IllegalArgumentException("WF_STATE_REJECT_STEP_BACKWARD: 目标步序非法（实="
                    + next.getStepSeq() + "）");
        }
        if (!Objects.equals(next.getVersion(), expectedVersion + 1)) {
            throw new IllegalArgumentException("WF_STATE_REJECT_VERSION_BLANK: 目标版本必须是期望值 +1"
                    + "（期望=" + expectedVersion + "，目标=" + next.getVersion() + "）");
        }
        LambdaUpdateWrapper<WorkflowStatePO> u = Wrappers.<WorkflowStatePO>lambdaUpdate()
                .eq(WorkflowStatePO::getRunId, next.getRunId())
                .eq(WorkflowStatePO::getVersion, expectedVersion)
                .set(WorkflowStatePO::getState, target.code())
                .set(WorkflowStatePO::getCurrentNode, next.getCurrentNode())
                .set(WorkflowStatePO::getStepSeq, next.getStepSeq())
                .set(WorkflowStatePO::getVersion, next.getVersion())
                .set(WorkflowStatePO::getLastEventKey, next.getLastEventKey())
                .set(WorkflowStatePO::getErrorCode, nullToEmpty(next.getErrorCode()))
                .set(WorkflowStatePO::getErrorSummary, nullToEmpty(next.getErrorSummary()))
                .set(WorkflowStatePO::getSessionId, nullToEmpty(next.getSessionId()))
                .set(WorkflowStatePO::getDraftId, nullToEmpty(next.getDraftId()))
                .set(WorkflowStatePO::getUpdatedAt,
                        next.getUpdatedAt() == null ? LocalDateTime.now() : next.getUpdatedAt());
        int updated = mapper.update(null, u);
        if (updated != 1) {
            LOG.debug("two_workflow_state CAS 判负 runId={} 期望版本={} 目标={}",
                    next.getRunId(), expectedVersion, target);
            return false;
        }
        return true;
    }

    @Override
    public List<WorkflowStatePO> findByRunId(String runId) {
        requireNonBlank(runId, "WF_STATE_REJECT_NULL: runId 不可为空");
        LambdaQueryWrapper<WorkflowStatePO> q = Wrappers.<WorkflowStatePO>lambdaQuery()
                .eq(WorkflowStatePO::getRunId, runId);
        List<WorkflowStatePO> list = mapper.selectList(q);
        if (list.size() > 1) {
            throw new IllegalStateException("WF_STATE_UNIQUE_BROKEN: run="
                    + WorkflowStateEventPolicy.redact(runId) + " 命中 " + list.size()
                    + " 行（uk_two_workflow_state_run 失效，属库面事故）");
        }
        return list;
    }

    @Override
    public long countByTenant(String tenantId) {
        requireNonBlank(tenantId, "WF_STATE_REJECT_IDENTITY_BLANK: tenantId 不可为空");
        Long n = mapper.selectCount(Wrappers.<WorkflowStatePO>lambdaQuery()
                .eq(WorkflowStatePO::getTenantId, tenantId));
        return n == null ? 0L : n;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static void requireNonBlank(String v, String message) {
        if (v == null || v.trim().isEmpty()) {
            throw new IllegalArgumentException(message);
        }
    }
}
