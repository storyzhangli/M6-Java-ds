package com.zl.d73.workflow.observ;

/**
 * 跨轨关联与审计判定的一条发现（D73）。
 *
 * <p>判定分三级，语义不得互换（线级 §6：不得把硬约束弱化为普通警告，也不得把建议升级为阻断）：</p>
 * <ul>
 *   <li>{@link Severity#BLOCK}：违反在册库面约束或安全边界，跨轨账即判不一致；</li>
 *   <li>{@link Severity#WARN}：合法但需解释的形制（如同一 TraceId 复用到多 run），不阻断；</li>
 *   <li>{@link Severity#INFO}：在册事实登记（如某些轨库面无 {@code user_id} 列），非缺陷。</li>
 * </ul>
 *
 * @param code     机读码（封闭枚举，测试逐枚断言）
 * @param severity 严重级
 * @param traceId  所属 TraceId（可为空串，表示二跳未解析出 trace）
 * @param track    涉事轨
 * @param detail   人读详情（禁含原文敏感值，本类字段一律为计数／键名／枚举名）
 */
public record ObservFinding(ObservFinding.Code code,
                            Severity severity,
                            String traceId,
                            ObservTrack track,
                            String detail) {

    /** 严重级封闭集。 */
    public enum Severity {
        /** 阻断：跨轨关联或安全边界被破坏。 */
        BLOCK("阻断"),
        /** 告警：合法但需解释。 */
        WARN("告警"),
        /** 事实：在册形制登记。 */
        INFO("事实");

        private final String cnLabel;

        Severity(String cnLabel) {
            this.cnLabel = cnLabel;
        }

        public String cnLabel() {
            return cnLabel;
        }
    }

    /**
     * 机读码封闭集（前缀统一 {@code WF_OBS_}，与在册 {@code WF_RUN_REJECT_*}／
     * {@code WF_LOOP_GUARD_*} 同一命名法，便于台账与测试按前缀断言）。
     */
    public enum Code {
        /** 同一 TraceId 出现两个以上租户——跨租户串号，安全边界破坏。 */
        TENANT_SPLIT("WF_OBS_TENANT_SPLIT", Severity.BLOCK),
        /** 同一 TraceId 在带 {@code user_id} 轴的轨上落多个用户。 */
        USER_SPLIT("WF_OBS_USER_SPLIT", Severity.BLOCK),
        /** 同一 TraceId 关联到 2 枚以上 run（跨请求关联复用，属合法形制）。 */
        TRACE_MULTI_RUN("WF_OBS_TRACE_MULTI_RUN", Severity.WARN),
        /** 直轴轨记录引用的 runId 在 RUN 轨查无此行。 */
        RUN_UNBOUND("WF_OBS_RUN_UNBOUND", Severity.BLOCK),
        /** 该 TraceId 完全没有 RUN 轨记录。 */
        RUN_TRACK_MISSING("WF_OBS_RUN_TRACK_MISSING", Severity.WARN),
        /** 二跳轴记录既无 TraceId，桥接键又在直轴轨上查不到宿主。 */
        BRIDGE_UNRESOLVED("WF_OBS_BRIDGE_UNRESOLVED", Severity.BLOCK),
        /** 步骤序号轴缺号或重复（库面 {@code uk_two_mainline_step_run_seq} 的前置形态）。 */
        STEP_SEQ_GAP("WF_OBS_STEP_SEQ_GAP", Severity.BLOCK),
        /** 状态轨 {@code step_seq} 超前步骤轨最大序号（CAS 单写失守形态，判红）。 */
        STEP_SEQ_LAG("WF_OBS_STEP_SEQ_LAG", Severity.BLOCK),
        /** 状态轨 {@code step_seq} 落后步骤轨最大序号（末步尚未回写，属可解释形制）。 */
        STEP_SEQ_BEHIND("WF_OBS_STEP_SEQ_BEHIND", Severity.WARN),
        /** 工具台账尝试数越过在册重驱上界（{@code LoopGuard} 轴）。 */
        ROUND_OVER_CAP("WF_OBS_ROUND_OVER_CAP", Severity.BLOCK),
        /** 带耗时轴的轨落 0 ms（多为时钟未注入）。 */
        ZERO_DURATION("WF_OBS_ZERO_DURATION", Severity.INFO),
        /** 身份来自客户端自报而非服务端凭据表（{@code AuthContext} 口径）。 */
        IDENTITY_UNTRUSTED("WF_OBS_IDENTITY_UNTRUSTED", Severity.BLOCK),
        /** 有失败码但摘要未经脱敏口。 */
        SUMMARY_UNMASKED("WF_OBS_SUMMARY_UNMASKED", Severity.BLOCK),
        /** 该 TraceId 的轨覆盖不足 RUN＋STEP＋STATE 三轨。 */
        COVERAGE_PARTIAL("WF_OBS_COVERAGE_PARTIAL", Severity.WARN),
        /** 该轨库面无 {@code user_id} 列，用户轴按事实缺席登记。 */
        USER_AXIS_ABSENT("WF_OBS_USER_AXIS_ABSENT", Severity.INFO),
        /** 该轨库面无 {@code user_id} 列却落了非空用户值——不可持久化，判红。 */
        USER_COLUMN_FOREIGN("WF_OBS_USER_COLUMN_FOREIGN", Severity.BLOCK),
        /**
         * 同一 TraceId 的同一轨同时出现真实来源（{@code RUNTIME}／{@code MOCK}）与夹具来源
         * （{@code FIXTURE}）——这是"夹具补齐真实缺失数据"的唯一可观测形态，判红（R1／任务书 P1-2）。
         */
        SOURCE_MIXED("WF_OBS_SOURCE_MIXED", Severity.BLOCK),
        /** 声明为真实臂的账本里某轨只有夹具来源：真实面缺席，须按缺失原因登记而非默认通过。 */
        SOURCE_FIXTURE_ONLY("WF_OBS_SOURCE_FIXTURE_ONLY", Severity.WARN);

        private final String machineCode;
        private final Severity severity;

        Code(String machineCode, Severity severity) {
            this.machineCode = machineCode;
            this.severity = severity;
        }

        public String machineCode() {
            return machineCode;
        }

        public Severity severity() {
            return severity;
        }
    }

    public ObservFinding {
        if (traceId == null) {
            traceId = "";
        }
    }

    /** {@code toRow()} 的列序与 {@code event-state-trace.md} 判定表头逐字同序。 */
    public String toRow() {
        return "| " + code.machineCode() + " | " + severity.cnLabel()
                + " | " + (traceId.isEmpty() ? "—" : "`" + traceId + "`")
                + " | " + track.cnLabel() + " | " + detail + " |";
    }
}
