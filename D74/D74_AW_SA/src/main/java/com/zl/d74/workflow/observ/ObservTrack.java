package com.zl.d74.workflow.observ;

import com.zl.d74.workflow.observ.ObservTraceAxis;
import com.zl.d74.tool.audit.ToolCallLedgerEntry;
import com.zl.d74.tool.audit.ToolExecutionRecord;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 流程实例可观测的轨册（D74 本代主件的封闭集）。
 *
 * <p><b>是什么</b>：一个流程实例在执行面会同时留下九类可观测记录——运行台账（run）、
 * 主链步骤（step）、状态机（state）、工具调用台账（tool）、路由决策（route）、
 * 审批单（approval）、续跑任务（resume）、工单草稿（draft）、恢复尝试（recovery）。
 * 本枚举把「每轨的库面落点、关联轴形态、桥接键、是否带耗时轴、是否带序号轴、
 * 步骤名取自哪些列、状态取自哪枚封闭枚举」一次性钉死为唯一权威。</p>
 *
 * <p><b>为什么在本代集中声明</b>：这些事实此前散落在各 Recorder／Repository／DDL 注释里，
 * 无任何一处能回答「给定一个 TraceId，哪些轨必须同轴、哪些轨只能二跳、哪些轨没有耗时」。
 * 集中声明的代价是新增一枚举，收益是跨轨关联判定有了可比对的在册基线
 * （DDL 列面现扫依据：{@code docs/temp_docs/D74/D74-scan-01-骨架基线与既有面.md} §5.4）。</p>
 *
 * <p><b>不变式</b>：直轴 7 枚＋二跳轴 2 枚＝9 枚，零无轴轨；
 * 枚数与形态由 {@code OS 结构闸族} 断言，改动库面必须同步改本册（改册即红，禁静默漂移）。</p>
 */
public enum ObservTrack {

    /** 运行台账轨：一次流程实例一行，终态与审计标记的权威源。 */
    RUN("运行台账", "two_workflow_run", ObservTraceAxis.DIRECT, "",
            true, false, "entry_node + \">\" + terminal_node（路径串 node_path）", "WorkflowVerdict / WorkflowStage"),

    /** 主链步骤轨：只追加，step_seq 与耗时轴的权威源。 */
    STEP("主链步骤", "two_mainline_step", ObservTraceAxis.DIRECT, "",
            true, true, "node_code + \"/\" + phase_code", "WorkflowStage / WorkflowVerdict / WorkflowFailureCode"),

    /** 状态机轨：允许改写（CAS），step_seq 与 error_summary 脱敏面的权威源。 */
    STATE("状态机", "two_workflow_state", ObservTraceAxis.DIRECT, "",
            true, true, "current_node", "WorkflowRunState / WorkflowFailureCode"),

    /**
     * 工具调用台账轨：库面无表，落 JSONL 台账。
     *
     * <p><b>R1 纠偏（DEC-R1-06）</b>：权威源为 {@code app.tool.ledger-path} 指向的
     * {@code tool-ledger.jsonl}（{@link ToolCallLedgerEntry} 21 列，
     * 含 {@code traceId}/{@code requestId}/{@code tenantId}/{@code actorUserId}/{@code elapsedMillis}）；
     * 基线本册误记为 {@code boot/tool-exec-record.jsonl}，该文件实为
     * {@link ToolExecutionRecord}（15 分量、<b>无 tenantId/userId</b>），
     * 只能作补充源，不能充当身份与租户轴。</p>
     */
    TOOL("工具台账", "docs/temp_docs/D74/tool-ledger.jsonl（ToolCallLedgerEntry 21 列，权威源）"
            + "＋tool-exec-record.jsonl（ToolExecutionRecord 15 分量，仅补 attempt_count）",
            ObservTraceAxis.DIRECT, "",
            true, true, "tool_name", "status / reasonCode（权威源）＋finalStatus / faultKind（补充源）"),

    /** 路由决策轨：带 {@code uk_two_route_decision_trace} 唯一键，同 trace 复投的权威源。 */
    ROUTE("路由决策", "two_route_decision", ObservTraceAxis.DIRECT, "",
            false, false, "branch_code ＋ verdict_code", "verdict_code / confidence_code（在册 route 面）"),

    /** 审批单轨：库面同时具备 {@code trace_id} 与 {@code request_id} 两枚关联分量。 */
    APPROVAL("审批单", "two_ticket_approval", ObservTraceAxis.DIRECT, "",
            false, false, "approval_id ＋ idempotency_key", "decision / status_before / status_after（在册 approval 面）"),

    /** 续跑任务轨：库面为 {@code paused_run_id}／{@code resume_run_id} 双 run 轴（无单一 {@code run_id} 列）。 */
    RESUME("续跑任务", "two_approval_resume_task", ObservTraceAxis.DIRECT, "",
            true, true, "task_key ＋ attempt_no", "status（ResumeTaskStatus，在册 resume 面）"),

    /** 工单草稿轨：库面零 {@code trace_id} 且零 {@code run_id}，须经 {@code draft_id} 反查状态轨再取 trace。 */
    DRAFT("工单草稿", "two_ticket_draft", ObservTraceAxis.BRIDGE, "draft_id",
            false, false, "draft_id（业务键）", "status（在册 draft 面）"),

    /** 恢复尝试轨：库面零 {@code trace_id}，须经 {@code run_id} 反查运行台账；仅有 {@code decided_at} 单点戳，无耗时轴。 */
    RECOVERY("恢复尝试", "two_workflow_recovery", ObservTraceAxis.BRIDGE, "run_id",
            false, true, "source_code ＋ failed_node", "disposition_code / closing_state（在册 failure 面）");

    private final String cnLabel;
    private final String table;
    /**
     * 库面自带 {@code user_id} 列的轨（现扫依据同 §5.4：仅
     * {@code two_workflow_run}／{@code two_workflow_state} 两表有 {@code user_id}）。
     * 用静态集而非构造参数声明，避免为新增一轴改动九行常量。
     */
    private static final java.util.Set<ObservTrack> USER_COLUMN_TRACKS =
            java.util.EnumSet.of(RUN, STATE);
    private final ObservTraceAxis axis;
    private final String bridgeKey;
    private final boolean durationBearing;
    private final boolean sequenceBearing;
    private final String stepNameSource;
    private final String statusAxis;

    ObservTrack(String cnLabel, String table, ObservTraceAxis axis, String bridgeKey,
                boolean durationBearing, boolean sequenceBearing, String stepNameSource, String statusAxis) {
        this.cnLabel = cnLabel;
        this.table = table;
        this.axis = axis;
        this.bridgeKey = bridgeKey;
        this.durationBearing = durationBearing;
        this.sequenceBearing = sequenceBearing;
        this.stepNameSource = stepNameSource;
        this.statusAxis = statusAxis;
    }

    public String cnLabel() {
        return cnLabel;
    }

    /** 库表名或台账文件路径（在册落点，禁推断）。 */
    public String table() {
        return table;
    }

    public ObservTraceAxis traceAxis() {
        return axis;
    }

    /** 二跳轴所用桥接列名；直轴为空串。 */
    public String bridgeKey() {
        return bridgeKey;
    }

    /** 该轨是否自带耗时轴（{@code started_at}/{@code finished_at} 或 {@code elapsed_*}）。 */
    public boolean durationBearing() {
        return durationBearing;
    }

    /** 该轨是否自带序号轴（{@code step_seq}／{@code attempt_no}）。 */
    public boolean sequenceBearing() {
        return sequenceBearing;
    }

    /** 步骤名的取值口径（交付物逐轨展示用，禁自造名）。 */
    public String stepNameSource() {
        return stepNameSource;
    }

    /** 状态轴的权威封闭枚举名。 */
    public String statusAxis() {
        return statusAxis;
    }

    /** 该轨库面是否自带 {@code user_id} 列（仅 RUN／STATE 为 true，属现扫事实）。 */
    public boolean carriesUserColumn() {
        return USER_COLUMN_TRACKS.contains(this);
    }

    /**
     * 耗时轴的列名来源（{@code durationBearing()} 为 false 时返回空串）。
     *
     * <p>逐轨来源为 {@code src/main/resources/db/schema-two-*.sql} 现扫结论：
     * RUN＝{@code started_at→finished_at}；STEP＝{@code started_at→finished_at}；
     * STATE＝{@code started_at→updated_at}（跨度非单步耗时，交付物须注明）；
     * TOOL＝台账 {@code elapsedMillis} 分量；RESUME＝{@code claimed_at→finished_at}。
     * ROUTE／APPROVAL 仅有 {@code decided_at} 单点戳，DRAFT 仅有业务时效戳，
     * RECOVERY 仅有 {@code decided_at} 与 {@code budget_remained_ms}（预算余额非耗时），故均为 false。</p>
     */
    public String durationSource() {
        return switch (this) {
            case RUN, STEP -> "started_at→finished_at";
            case STATE -> "started_at→updated_at（跨度）";
            case TOOL -> "elapsedMillis（tool-ledger.jsonl 的 ToolCallLedgerEntry.elapsedMillis，R1 改权威源）";
            case RESUME -> "claimed_at→finished_at";
            case ROUTE, APPROVAL, DRAFT, RECOVERY -> "";
        };
    }

    /** 序号轴的列名来源（{@code sequenceBearing()} 为 false 时返回空串）。 */
    public String sequenceSource() {
        return switch (this) {
            case STEP, STATE -> "step_seq";
            case TOOL -> "attemptCount（补充源 tool-exec-record.jsonl，权威源 21 列无重试计数）";
            case RESUME, RECOVERY -> "attempt_no";
            case RUN, ROUTE, APPROVAL, DRAFT -> "";
        };
    }

    /** 直轴轨清单（声明序）。 */
    public static List<ObservTrack> directTracks() {
        return java.util.Arrays.stream(values()).filter(t -> t.axis == ObservTraceAxis.DIRECT).toList();
    }

    /** 二跳轴轨清单（声明序）。 */
    public static List<ObservTrack> bridgeTracks() {
        return java.util.Arrays.stream(values()).filter(t -> t.axis == ObservTraceAxis.BRIDGE).toList();
    }

    /** 轨名 → 轨的只读索引（LinkedHashMap 保声明序，禁调用方改写）。 */
    public static Map<ObservTrack, String> tableIndex() {
        Map<ObservTrack, String> m = new LinkedHashMap<>();
        for (ObservTrack t : values()) {
            m.put(t, t.table);
        }
        return java.util.Collections.unmodifiableMap(m);
    }
}
