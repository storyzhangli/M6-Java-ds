package com.zl.d73.workflow.mainline;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zl.d73.workflow.mainline.MainlinePhase;
import com.zl.d73.workflow.mainline.MainlineStepPO;
import com.zl.d73.workflow.mainline.MainlineStepRepository;
import com.zl.d73.workflow.mainline.mapper.MainlineStepMapper;
import com.zl.d73.workflow.model.WorkflowFailureCode;
import com.zl.d73.workflow.model.WorkflowNode;
import com.zl.d73.workflow.model.WorkflowStage;
import com.zl.d73.workflow.model.WorkflowVerdict;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * {@link MainlineStepRepository} 的 MyBatis-Plus 实现（DEC-06 乙 ＋ DEC-09 甲：
 * 读面只走 {@code selectList}/{@code selectCount}，写面只走 {@code insert}，零手写 SQL）。
 *
 * <p><b>本类是本代表述的"落盘前的最后一道结构闸"</b>：五个码列全部现算校验是否属于
 * 在册封闭枚举，越界即抛（而不是写进去指望库面 CHECK——实测 MySQL 侧本代两态表与
 * 新表都是 VARCHAR 无 CHECK，扫描件 §6 与 {@code two_workflow_state.error_code} 同形制）。
 * 这条纪律的价值在于：一旦有人为了"先跑通"往库里塞自造码，问题在<b>写入点</b>就炸，
 * 而不是等到交付物②③现算对账才发现账实不符。</p>
 *
 * <p><b>零越界写面</b>：不调用 {@code delete*}／{@code update*}，不拼原生 SQL，
 * 不引用 {@code JdbcTemplate}（ML-7 反射断言）。夹具清理走测试侧显式 SQL＋留痕，
 * 与本类无关——本代 DEC-07 甲 下主链在容器臂零库面写入，本类的真实写入只出现在
 * 夹具台账臂（{@code two-fixture-} 前缀、当代清理归零）。</p>
 *
 * @author  项目迭代（确定性主流程实现）
 */
@Repository
public class MybatisMainlineStepRepository implements MainlineStepRepository {

    private static final Logger LOG = LoggerFactory.getLogger(MybatisMainlineStepRepository.class);

    /** 无失败占位（沿用 {@code WorkflowRunRecorder.NO_FAILURE} 口径：空串，禁「无」/NA）。 */
    public static final String NO_FAILURE = "";

    private static final Set<String> NODE_CODES = namesOf(WorkflowNode.values());
    private static final Set<String> PHASE_CODES = namesOf(MainlinePhase.values());
    private static final Set<String> STAGE_CODES = namesOf(WorkflowStage.values());
    private static final Set<String> VERDICT_CODES = namesOf(WorkflowVerdict.values());
    private static final Set<String> FAILURE_CODES = withEmpty(namesOf(WorkflowFailureCode.values()));

    private static final int MIN_STEP_SEQ = 1;

    private final MainlineStepMapper mapper;

    public MybatisMainlineStepRepository(MainlineStepMapper mapper) {
        this.mapper = Objects.requireNonNull(mapper, "mapper 不可为 null");
    }

    @Override
    public int append(MainlineStepPO row) {
        if (row == null) {
            throw new IllegalArgumentException("ML_LEDGER_REJECT_NULL: 步行入参不可为 null");
        }
        requireText(row.getRunId(), "ML_LEDGER_REJECT_BLANK: runId");
        requireText(row.getTenantId(), "ML_LEDGER_REJECT_BLANK: tenantId");
        requireText(row.getTraceId(), "ML_LEDGER_REJECT_BLANK: traceId");
        if (row.getStepSeq() == null || row.getStepSeq() < MIN_STEP_SEQ) {
            throw new IllegalArgumentException("ML_LEDGER_REJECT_SEQ: stepSeq 必须 >= "
                    + MIN_STEP_SEQ + "（实=" + row.getStepSeq() + "）");
        }
        requireCode(row.getNodeCode(), NODE_CODES, "node_code", "WorkflowNode");
        requireCode(row.getPhaseCode(), PHASE_CODES, "phase_code", "MainlinePhase");
        requireCode(row.getStageCode(), STAGE_CODES, "stage_code", "WorkflowStage");
        requireCode(row.getVerdictCode(), VERDICT_CODES, "verdict_code", "WorkflowVerdict");
        requireCode(row.getFailureCode(), FAILURE_CODES, "failure_code", "WorkflowFailureCode");
        if (row.getStartedAt() == null || row.getFinishedAt() == null) {
            throw new IllegalArgumentException("ML_LEDGER_REJECT_TIME: 步行两时刻列必须齐备");
        }
        if (row.getFinishedAt().isBefore(row.getStartedAt())) {
            throw new IllegalArgumentException("ML_LEDGER_REJECT_TIME_BACKWARD: 结束早于开始");
        }
        if (row.getSessionId() == null) {
            row.setSessionId("");
        }
        if (row.getInputChars() == null || row.getInputChars() < 0) {
            row.setInputChars(Integer.valueOf(0));
        }
        int rows = mapper.insert(row);
        if (rows != 1) {
            throw new IllegalStateException("ML_LEDGER_APPEND_UNEXPECTED: run=" + row.getRunId()
                    + " seq=" + row.getStepSeq() + " 期望影响 1 行，实=" + rows);
        }
        LOG.debug("two_mainline_step 追加 runId={} seq={} node={} phase={}",
                row.getRunId(), row.getStepSeq(), row.getNodeCode(), row.getPhaseCode());
        return rows;
    }

    @Override
    public List<MainlineStepPO> findByRunId(String runId) {
        requireText(runId, "ML_LEDGER_REJECT_BLANK: runId");
        LambdaQueryWrapper<MainlineStepPO> q = Wrappers.<MainlineStepPO>lambdaQuery()
                .eq(MainlineStepPO::getRunId, runId)
                .orderByAsc(MainlineStepPO::getStepSeq)
                .orderByAsc(MainlineStepPO::getId);
        List<MainlineStepPO> list = mapper.selectList(q);
        return List.copyOf(list);
    }

    @Override
    public long countByRunId(String runId) {
        requireText(runId, "ML_LEDGER_REJECT_BLANK: runId");
        Long n = mapper.selectCount(Wrappers.<MainlineStepPO>lambdaQuery()
                .eq(MainlineStepPO::getRunId, runId));
        return n == null ? 0L : n;
    }

    @Override
    public long countByTenant(String tenantId) {
        requireText(tenantId, "ML_LEDGER_REJECT_BLANK: tenantId");
        Long n = mapper.selectCount(Wrappers.<MainlineStepPO>lambdaQuery()
                .eq(MainlineStepPO::getTenantId, tenantId));
        return n == null ? 0L : n;
    }

    private static void requireText(String value, String message) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(message);
        }
    }

    private static void requireCode(String code, Set<String> allowed, String column, String axis) {
        if (code == null || !allowed.contains(code)) {
            throw new IllegalArgumentException("ML_LEDGER_REJECT_CODE_OFF_AXIS: " + column
                    + " 不在 " + axis + " 在册集内（实=" + code + "）");
        }
    }

    private static Set<String> namesOf(Enum<?>[] values) {
        Set<String> s = new LinkedHashSet<>();
        for (Enum<?> e : values) {
            s.add(e.name());
        }
        return Set.copyOf(s);
    }

    private static Set<String> withEmpty(Set<String> codes) {
        Set<String> s = new LinkedHashSet<>(codes);
        s.add(NO_FAILURE);
        return Set.copyOf(s);
    }
}
