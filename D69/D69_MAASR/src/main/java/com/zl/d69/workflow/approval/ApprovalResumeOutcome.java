package com.zl.d69.workflow.approval;

/**
 * 一次人工审批动作的终局结果（判定轴＋关联轴＋续链轴三者的对账载体）。
 *
 * <p>与 {@link ApprovalFlowDecision} 的分工：{@code decision} 只回答「该不该放行、放行到哪个态」
 * （<b>纯判定</b>，无副作用知识）；本件额外记录「放行之后实际写了什么」——
 * 关联状态行的写次数与续链是否真被调用。二者分开是因为本主题的假绿风险恰在中间那一步：
 * 判定正确但恢复没执行（{@code stateAxisWrites=0} 而 {@code released=true}），
 * 或恢复执行了两次（{@code stateAxisWrites>2}）。故本件必须独立可断言。</p>
 *
 * <p><b>口径提示（读者最容易误读处）</b>：{@code stateAxisWrites} 统计的是
 * <b>本代关联状态行</b>上生效的推进次数（不含建行，重放记 0），取值恒 ∈ {0,1,2}；
 * 它<b>不是</b>挂起 run 那条终态行的写次数——那条行在审批发生时已不可再写
 * （{@code WorkflowStateMachine} 的终态闸），这一事实记录于 §16 B 组。</p>
 *
 * @param decision            判定输出（三轴互检已在构造期完成）
 * @param approvalId          在册审批记录标识（未落行路径可为空串）
 * @param continuationRunId   续链执行标识（未续链恒为空串）
 * @param resumed 续链口是否被调用（越权／重复／过期三臂必须为 {@code false}）
 * @param idempotentReplay    本次是否按幂等重放收口（关联行已存在，零二次写）
 * @param stateAxisWrites     关联状态轴生效推进次数（0/1/2）
 */
public record ApprovalResumeOutcome(ApprovalFlowDecision decision,
                                    String approvalId,
                                    String continuationRunId,
                                    boolean resumed,
                                    boolean idempotentReplay,
                                    int stateAxisWrites) {

    /** 结果轴位数（供结构测试现算对账）。 */
    public static final int AXIS_WIDTH = 6;

    /** 关联轴推进次数上限（批准臂两笔：目标态＋收口态；驳回臂同理，禁第三笔）。 */
    public static final int MAX_AXIS_WRITES = 2;

    public ApprovalResumeOutcome {
        if (decision == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 结果必须携带判定");
        }
        if (approvalId == null || continuationRunId == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 标识轴不可为 null（无值写空串）");
        }
        if (stateAxisWrites < 0 || stateAxisWrites > MAX_AXIS_WRITES) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_WRITES_RANGE: 关联状态轴推进次数="
                    + stateAxisWrites + "，应属 0.." + MAX_AXIS_WRITES);
        }
        if (!decision.released() && stateAxisWrites > 0) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_AXIS_MISMATCH: 判定未放行却产生状态轴写"
                    + "（writes=" + stateAxisWrites + "）");
        }
        if (idempotentReplay && stateAxisWrites > 0) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_AXIS_MISMATCH: 幂等重放不得伴随状态轴写");
        }
        if (resumed && decision.event() != ApprovalFlowEvent.APPROVE_RELEASED) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_AXIS_MISMATCH: 仅批准放行可触发续链，实="
                    + decision.event().code());
        }
        // 注：「批准已写关联轴但续链未产出标识」不在构造期抛——降级装配（ApprovalSuspensionService.noContinuation）
        // 是合法形态，由服务侧以 WARN 显形，测试面据 resumed=false 断言；静默才算缺陷。
        if (resumed && continuationRunId.isEmpty()) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_AXIS_MISMATCH: resumed=true"
                    + " 必须携带非空续链标识");
        }
    }

    /** 便捷构造（观测轴与写次数由服务侧现算后一次性填入）。 */
    public static ApprovalResumeOutcome of(ApprovalFlowDecision decision, String approvalId,
                                           String continuationRunId, boolean resumed,
                                           boolean idempotentReplay, int stateAxisWrites) {
        return new ApprovalResumeOutcome(decision, approvalId == null ? "" : approvalId,
                continuationRunId == null ? "" : continuationRunId, resumed,
                idempotentReplay, stateAxisWrites);
    }

    /** 判定事件（透传，测试主断言入口）。 */
    public ApprovalFlowEvent event() {
        return decision.event();
    }

    /**
     * 收口事件（事件轴第 7／8 值的<b>唯一发射点</b>，由结果轴派生而非由库内态判定）。
     *
     * <p>为什么要单独一枚：{@link ApprovalFlowEvent#APPROVE_RELEASED} 只说明「放行判定成立」，
     * 而运维真正要区分的是「续链到底跑起来了没有」。本件的构造期互检已钉死
     * {@code resumed=true ⇒ event=APPROVE_RELEASED 且 continuationRunId 非空}，
     * 于是收口口径可完全由轴值推出：</p>
     *
     * <ol>
     *   <li>{@code resumed=true} → {@link ApprovalFlowEvent#RESUME_SUCCEEDED}（放行且续链已产出执行标识）；</li>
     *   <li>{@code event=APPROVE_RELEASED} 但 {@code resumed=false} →
     *       {@link ApprovalFlowEvent#RESUME_FAILED}（服务侧同时打
     *       {@code AP_FLOW_RESUME_NOT_CONTINUED} WARN，禁静默）；</li>
     *   <li>其余四枚不放行事件原样透传（不产生第二笔收口语义）。</li>
     * </ol>
     */
    public ApprovalFlowEvent terminalEvent() {
        if (resumed) {
            return ApprovalFlowEvent.RESUME_SUCCEEDED;
        }
        if (decision.event() == ApprovalFlowEvent.APPROVE_RELEASED) {
            return ApprovalFlowEvent.RESUME_FAILED;
        }
        return decision.event();
    }

    /**
     * 机读单行（入证据；零原文零凭据——审批人身份、理由文本一律不进本串）。
     *
     * <p>形如 {@code AP-OUT|event=APPROVE_RELEASED|released=true|to=SUCCEEDED|writes=2|
     * resume=true|replay=false|approval=AP-…}。</p>
     */
    public String machineCode() {
        return "AP-OUT|event=" + decision.event().code()
                + "|released=" + decision.released()
                + "|to=" + (decision.stateTo() == null ? "-" : decision.stateTo().name())
                + "|writes=" + stateAxisWrites
                + "|resume=" + resumed
                + "|replay=" + idempotentReplay
                + "|terminal=" + terminalEvent().code()
                + "|reason=" + decision.reasonCode();
    }
}
