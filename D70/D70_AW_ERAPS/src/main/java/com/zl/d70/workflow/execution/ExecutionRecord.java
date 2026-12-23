package com.zl.d70.workflow.execution;

import com.zl.d70.workflow.mainline.MainlineStepPO;
import com.zl.d70.workflow.run.TwoWorkflowRunPO;
import com.zl.d70.workflow.state.WorkflowRunState;
import com.zl.d70.workflow.state.WorkflowStateEventPolicy;
import com.zl.d70.workflow.state.WorkflowStatePO;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 执行记录聚合（ 代新增：一次 run 的「实例＋步骤态＋关联业务 ID＋错误摘要」四轴合一）。
 *
 * <p><b>本件是什么</b>：把三张既有表的行合成一个<b>只读、封闭、不可变</b>的判定对象——
 * 主行取 {@code two_workflow_state}（实例轴＋状态轴＋摘要轴），步序取
 * {@code two_mainline_step}（执行痕迹轴），运行台账取 {@code two_workflow_run}（终态轴）。
 * 它是当日交付物①「工作流记录结构」的载体：结构=本类字段集，不是新表。</p>
 *
 * <p><b>为什么不新建表</b>（DEC-01 甲）：需求四轴在 {@code two_workflow_state} 的 16 列上
 * 已逐项在册（{@code run_id}／{@code state,current_node,step_seq,version}／
 * {@code session_id,draft_id,trace_id}／{@code error_code,error_summary}），
 * 且 {@code idx_two_workflow_state_tenant[tenant_id+state]} 已被 EXPLAIN 实测支撑未完成扫描
 * （见 docs/temp_docs/D70/D70-scan-03-db-raw.txt）。再造一张执行记录表只会产生
 * 「哪张是真的」的第二权威——与 D69 R2 实测的 {@code two_workflow_recovery}（台账非待办）
 * 教训同轴。</p>
 *
 * <p><b>封闭性三闸</b>（本类构造期即校验，破闸抛 {@link IllegalArgumentException}）：
 * ① <b>标识轴闸</b>：{@code run_id}／{@code session_id}／{@code draft_id} 一律过
 * {@code WorkflowStateEventPolicy} 的 {@code requireValid*}（形态规则单源，禁在本包另写正则）；
 * ② <b>状态轴闸</b>：{@code state} 必须能被 {@code WorkflowRunState.of} 解析，
 * 解析失败即拒绝装配（宁可漏一条记录，不可把一个未知态当未完成去恢复）；
 * ③ <b>版本／步序闸</b>：{@code version} 与 {@code stepSeq} 非空且非负，
 * {@code version} 是恢复动作的唯一 CAS 凭据，缺失即不可动作。</p>
 *
 * <p><b>陈旧判据（DEC-06 甲：不新增配置键）</b>：{@code staleMillis <= 0} 时本件
 * <b>永不</b>判陈旧（{@link #stale()} 恒 false），即"未配置阈值＝不做陈旧收口"，
 * 与 {@code RecoveryConfiguration} 的 {@code matchIfMissing=false} 灰度形制同口径；
 * 阈值由装配方从在册常量传入（{@code ResumeTaskPolicy.CLAIM_LEASE_MILLIS} 或
 * {@code MainlineConfig.stepDeadlineMillis}），本包不持有任何时间字面量。</p>
 *
 * <p><b>标识轴不外泄</b>：本包所有异常文案与日志只带机读码（判定值、计数、版本），
 * 不带 {@code run_id}/{@code draft_id} 原文——脱敏权威 {@code redact} 是 state 包内可见，
 * 跨包复制一份即破"零第二套逻辑"纪律（{@code ExecutionRecordTest} EX 臂据此断言）。</p>
 *
 * @author  项目迭代（执行记录与持久化状态）
 */
public final class ExecutionRecord {

    /** 步序轴末行的哨兵值：步序轴零行时 {@link #lastStepSeq()} 取此值（0，非 null，禁空指针分支）。 */
    public static final int NO_STEP = 0;

    private final String runId;
    private final String tenantId;
    private final String userId;
    private final String sessionId;
    private final String draftId;
    private final String traceId;
    private final WorkflowRunState state;
    private final String currentNode;
    private final int stepSeq;
    private final int version;
    private final String lastEventKey;
    private final String errorCode;
    private final String errorSummary;
    private final LocalDateTime startedAt;
    private final LocalDateTime updatedAt;
    private final int stepCount;
    private final String lastStepNode;
    private final int lastStepSeq;
    private final String lastStepFailureCode;
    private final boolean runLedgerPresent;
    private final String runTerminalNode;
    private final int runNodeCount;
    private final long ageMillis;
    private final boolean stale;
    private final ExecutionVerdict verdict;

    private ExecutionRecord(WorkflowStatePO row, List<MainlineStepPO> steps, TwoWorkflowRunPO run,
                            LocalDateTime observedAt, long staleMillis) {
        Objects.requireNonNull(row, "WF_EXEC_REJECT_NULL: 状态主行不可为 null");
        WorkflowStateEventPolicy.requireValidRunId(row.getRunId());
        WorkflowStateEventPolicy.requireValidSessionId(row.getSessionId());
        WorkflowStateEventPolicy.requireValidDraftId(row.getDraftId());
        if (isBlank(row.getTenantId())) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_IDENTITY_BLANK: 租户轴不可为空");
        }
        if (isBlank(row.getUserId())) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_IDENTITY_BLANK: 用户轴不可为空（"
                    + "该列在册为 NOT NULL 语义，空值即账实不符）");
        }
        WorkflowRunState parsed = parseState(row.getState());
        if (row.getVersion() == null || row.getVersion() < 0) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_VERSION_BLANK: CAS 凭据 version 非法（实="
                    + row.getVersion() + "）");
        }
        if (row.getStepSeq() == null || row.getStepSeq() < 0) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_STEP_BACKWARD: step_seq 非法（实="
                    + row.getStepSeq() + "）");
        }
        if (observedAt == null) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_NULL: 观测时刻不可为 null（禁隐式时钟）");
        }
        if (staleMillis < 0L) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_STALE_NEGATIVE: 陈旧阈值不可为负（实="
                    + staleMillis + "）");
        }

        List<MainlineStepPO> safeSteps = steps == null ? Collections.emptyList()
                : List.copyOf(steps);
        MainlineStepPO last = pickLast(safeSteps);

        this.runId = row.getRunId();
        this.tenantId = row.getTenantId();
        this.userId = row.getUserId();
        this.sessionId = nullToEmpty(row.getSessionId());
        this.draftId = nullToEmpty(row.getDraftId());
        this.traceId = nullToEmpty(row.getTraceId());
        this.state = parsed;
        this.currentNode = nullToEmpty(row.getCurrentNode());
        this.stepSeq = row.getStepSeq();
        this.version = row.getVersion();
        this.lastEventKey = nullToEmpty(row.getLastEventKey());
        this.errorCode = nullToEmpty(row.getErrorCode());
        this.errorSummary = nullToEmpty(row.getErrorSummary());
        this.startedAt = row.getStartedAt();
        this.updatedAt = row.getUpdatedAt() == null ? observedAt : row.getUpdatedAt();

        this.stepCount = safeSteps.size();
        this.lastStepNode = last == null ? "" : nullToEmpty(last.getNodeCode());
        this.lastStepSeq = last == null || last.getStepSeq() == null ? NO_STEP : last.getStepSeq();
        this.lastStepFailureCode = last == null ? "" : nullToEmpty(last.getFailureCode());
        this.runLedgerPresent = run != null;
        this.runTerminalNode = run == null ? "" : nullToEmpty(run.getTerminalNode());
        this.runNodeCount = run == null || run.getNodeCount() == null ? NO_STEP : run.getNodeCount();

        this.ageMillis = Math.max(0L,
                Duration.between(this.updatedAt, observedAt).toMillis());
        this.stale = staleMillis > 0L && this.ageMillis > staleMillis;
        this.verdict = decide();
    }

    /**
     * 装配入口（唯一公开构造路径）。
     *
     * @param row         {@code two_workflow_state} 主行（不可为 null）
     * @param steps       同 run 的步序轴（可为 null／空表，按零行处理）
     * @param run         同 run 的运行台账行（可为 null，按缺账处理）
     * @param observedAt  观测时刻（时钟注入，禁本包自取系统钟）
     * @param staleMillis 陈旧阈值毫秒；{@code 0} 表示关闭陈旧判定
     */
    public static ExecutionRecord of(WorkflowStatePO row, List<MainlineStepPO> steps,
                                     TwoWorkflowRunPO run, LocalDateTime observedAt,
                                     long staleMillis) {
        return new ExecutionRecord(row, steps, run, observedAt, staleMillis);
    }

    /** 判定序（先匹配先返回，与本件类注释 §判定序 逐字对应）。 */
    private ExecutionVerdict decide() {
        if (state.terminal()) {
            return stepCount > 0 ? ExecutionVerdict.TERMINAL_CONSISTENT
                    : ExecutionVerdict.TERMINAL_WITHOUT_STEPS;
        }
        if (nodeAxisDrift()) {
            return ExecutionVerdict.NODE_AXIS_DRIFT;
        }
        if (stale) {
            return ExecutionVerdict.STALE_UNFINISHED;
        }
        if (sessionId.isEmpty() && draftId.isEmpty()) {
            return ExecutionVerdict.ASSOCIATION_INCOMPLETE;
        }
        return ExecutionVerdict.IN_FLIGHT;
    }

    /** 节点轴是否漂移：步序轴非空且末行节点与状态轴当前节点不同。 */
    private boolean nodeAxisDrift() {
        return stepCount > 0 && !lastStepNode.isEmpty() && !lastStepNode.equals(currentNode);
    }

    private static WorkflowRunState parseState(String raw) {
        if (isBlank(raw)) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_STATE_UNKNOWN: 状态轴为空，"
                    + "无法判定是否未完成");
        }
        WorkflowRunState parsed;
        try {
            parsed = WorkflowRunState.of(raw);
        } catch (RuntimeException ex) {
            // 未知态宁可拒绝装配，也不进入恢复候选集（防把一个未登记的态当成可收口态）。
            throw new IllegalArgumentException("WF_EXEC_REJECT_STATE_UNKNOWN: 状态轴不可解析（长度="
                    + raw.length() + "），本包拒绝装配未知态", ex);
        }
        if (parsed == null) {
            throw new IllegalArgumentException("WF_EXEC_REJECT_STATE_UNKNOWN: 状态轴解析为 null");
        }
        return parsed;
    }

    /** 末行＝步序轴中 {@code step_seq} 最大者（仓储已按序取回，此处仍现算，不依赖入参顺序）。 */
    private static MainlineStepPO pickLast(List<MainlineStepPO> steps) {
        MainlineStepPO best = null;
        for (MainlineStepPO s : steps) {
            if (s == null) {
                continue;
            }
            int seq = s.getStepSeq() == null ? NO_STEP : s.getStepSeq();
            int bestSeq = best == null || best.getStepSeq() == null ? -1 : best.getStepSeq();
            if (seq > bestSeq) {
                best = s;
            }
        }
        return best;
    }

    /** 实例轴：run 标识（形态由 state 包权威闸校验，本包不复制正则）。 */
    public String getRunId() {
        return runId;
    }

    /** 租户轴：未完成扫描的谓词列，也是 {@code idx_two_workflow_state_tenant} 的前导列。 */
    public String getTenantId() {
        return tenantId;
    }

    /** 用户轴。 */
    public String getUserId() {
        return userId;
    }

    /** 关联业务 ID①：会话（空值恒为空串，遵在册"禁 NA 占位"纪律）。 */
    public String getSessionId() {
        return sessionId;
    }

    /** 关联业务 ID②：工单草稿（主链挂起时实测为空串，故关联完备性必须显式判）。 */
    public String getDraftId() {
        return draftId;
    }

    /** 关联业务 ID③：链路追踪号。 */
    public String getTraceId() {
        return traceId;
    }

    /** 状态轴：8 值封闭枚举（未完成集合唯一来源＝{@code WorkflowRunState.openStates()}）。 */
    public WorkflowRunState getState() {
        return state;
    }

    /** 状态轴机读码。 */
    public String getStateCode() {
        return state.code();
    }

    /** 步骤状态①：当前节点（{@code WorkflowNode} 的 code，即枚举名）。 */
    public String getCurrentNode() {
        return currentNode;
    }

    /** 步骤状态②：状态轴步序。 */
    public int getStepSeq() {
        return stepSeq;
    }

    /** CAS 凭据：恢复动作必须以它为期望版本，判负即让位。 */
    public int getVersion() {
        return version;
    }

    /** 幂等锚：重复触发的判据即本列相等（DEC-07 甲）。 */
    public String getLastEventKey() {
        return lastEventKey;
    }

    /** 事件键形态是否在册（{@code WS-} 前缀＋ 32 位主体）。 */
    public boolean eventKeyWellFormed() {
        return WorkflowStateEventPolicy.isValidKey(lastEventKey);
    }

    /** 错误摘要①：失败码（空串＝无失败）。 */
    public String getErrorCode() {
        return errorCode;
    }

    /** 错误摘要②：摘要原文（已由写侧脱敏闸处理，本包不再改写）。 */
    public String getErrorSummary() {
        return errorSummary;
    }

    /** 摘要是否触及列宽上限（供证据件披露截断面，不在本包再截一次）。 */
    public boolean summaryAtColumnLimit() {
        return errorSummary.length() >= WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH;
    }

    /** 建线时刻。 */
    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    /** 末次推进时刻（陈旧判据的唯一时间输入）。 */
    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    /** 末次推进距今毫秒（观测时钟注入，同输入必同输出）。 */
    public long getAgeMillis() {
        return ageMillis;
    }

    /** 是否陈旧（阈值 {@code <=0} 时恒 false）。 */
    public boolean stale() {
        return stale;
    }

    /** 是否未完成（＝非终态；恢复候选集的第一道谓词）。 */
    public boolean open() {
        return !state.terminal();
    }

    /** 是否已收口（终态永不被本代恢复器改写）。 */
    public boolean terminal() {
        return state.terminal();
    }

    /** 关联轴是否齐备（会话或工单至少一枚非空）。 */
    public boolean associationComplete() {
        return !sessionId.isEmpty() || !draftId.isEmpty();
    }

    /** 步序轴行数（执行痕迹强度）。 */
    public int getStepCount() {
        return stepCount;
    }

    /** 步序轴末行节点。 */
    public String getLastStepNode() {
        return lastStepNode;
    }

    /** 步序轴末行步序（零行时为 {@link #NO_STEP}）。 */
    public int getLastStepSeq() {
        return lastStepSeq;
    }

    /** 步序轴末行失败码（与状态轴 {@code error_code} 对照，差异只报不修）。 */
    public String getLastStepFailureCode() {
        return lastStepFailureCode;
    }

    /** 运行台账轴是否存在。 */
    public boolean runLedgerPresent() {
        return runLedgerPresent;
    }

    /** 运行台账轴终节点。 */
    public String getRunTerminalNode() {
        return runTerminalNode;
    }

    /** 运行台账轴节点数（与状态轴步序对照，本代只报差异）。 */
    public int getRunNodeCount() {
        return runNodeCount;
    }

    /** 判定结论（装配期一次算定，重复读恒同值——确定性判据）。 */
    public ExecutionVerdict verdict() {
        return verdict;
    }

    /**
     * 三轨差异清单（DEC-08 甲：只报不修）。空表＝三轨一致；元素为可读差异描述，
     * <b>不含任何标识轴原文</b>（差异项以轴名＋数值表达）。
     */
    public List<String> driftNotes() {
        List<String> notes = new java.util.ArrayList<>();
        if (stepCount > 0 && !lastStepNode.isEmpty() && !lastStepNode.equals(currentNode)) {
            notes.add("state.current_node 与 step 末行 node_code 不符");
        }
        if (stepCount > 0 && lastStepSeq != stepSeq) {
            notes.add("state.step_seq 与 step 末行 step_seq 不符（" + stepSeq + " vs " + lastStepSeq + "）");
        }
        if (!errorCode.isEmpty() && stepCount > 0 && !lastStepFailureCode.equals(errorCode)) {
            notes.add("state.error_code 与 step 末行 failure_code 不符");
        }
        if (runLedgerPresent && state.terminal() && runTerminalNode.isEmpty()) {
            notes.add("状态轴已终态但 run.terminal_node 为空");
        }
        if (runLedgerPresent && runNodeCount > 0 && runNodeCount < stepCount) {
            notes.add("run.node_count 小于 step 轴行数（台账截断风险，node_path 列宽 256）");
        }
        return Collections.unmodifiableList(notes);
    }

    /** 记录轴枚数（<b>反射现算</b>，非硬编：交付物①的结构表与本常量必须同值）。 */
    public static int axisCount() {
        return AXIS_COUNT;
    }

    /** 轴字段枚数（实例字段计数，排除静态与编译器合成位）。 */
    private static final int AXIS_COUNT = countAxes();

    private static int countAxes() {
        int n = 0;
        for (java.lang.reflect.Field f : ExecutionRecord.class.getDeclaredFields()) {
            if (!java.lang.reflect.Modifier.isStatic(f.getModifiers()) && !f.isSynthetic()) {
                n++;
            }
        }
        return n;
    }

    @Override
    public String toString() {
        return "ExecutionRecord{verdict=" + verdict.code() + ", state=" + state.code()
                + ", stepSeq=" + stepSeq + ", version=" + version + ", steps=" + stepCount
                + ", ageMillis=" + ageMillis + ", stale=" + stale + ", association="
                + associationComplete() + ", eventKeyFormed=" + eventKeyWellFormed() + '}';
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }

    private static boolean isBlank(String v) {
        return v == null || v.trim().isEmpty();
    }
}
