package com.zl.d72.workflow.approval;

import com.zl.d72.workflow.approval.ApprovalFlowDecision;
import com.zl.d72.workflow.approval.ApprovalFlowEvent;
import com.zl.d72.workflow.resume.ResumeTaskPolicy;
import com.zl.d72.workflow.resume.ResumeTaskStatus;

/**
 * 一次人工审批动作的终局结果（判定轴＋关联轴＋续链轴＋恢复任务轴四者的对账载体）。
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
 * <p><b>R2 新增的恢复任务四轴</b>（P1-02／P1-03 的结果可见性）：R1 的结果只能回答
 * 「这次恢复了没有」，无法回答「恢复没成时欠在哪、还会不会重试」。故本件自 R2 起携带
 * {@code taskKey}／{@code taskStatus}／{@code resumeAttemptNo}／{@code dispatchReason}
 * 四轴；{@link #NO_TASK}（空串）＋ {@code taskStatus=null} 是<b>成对</b>的显式形态，
 * 只出现在两条路径：①未放行的拒绝族（本就不该有恢复承诺）；②降级装配
 * （无任务仓储，此时 {@code dispatchReason=AP_FLOW_TASK_NOT_PERSISTED} 强制显形，
 * 禁把「没落任务」读成「任务已完成」）。</p>
 *
 * @param decision            判定输出（三轴互检已在构造期完成）
 * @param approvalId          在册审批记录标识（未落行路径可为空串）
 * @param continuationRunId   续链执行标识（未续链恒为空串）
 * @param resumed             续链口是否被调用（越权／重复／过期三臂必须为 {@code false}）
 * @param idempotentReplay    本次是否按幂等重放收口（关联行已存在，零二次写）
 * @param stateAxisWrites     关联状态轴生效推进次数（0/1/2）
 * @param taskKey             恢复任务键（{@code ART-}＋32hex；{@link #NO_TASK}＝本臂无恢复承诺）
 * @param taskStatus          收口后的任务态；{@code null} 仅与 {@link #NO_TASK} 成对出现
 * @param resumeAttemptNo     本次派发后的已尝试次数（未派发为 0）
 * @param dispatchReason      派发显形码（空串＝正常；{@code RS_*}／{@code AP_FLOW_*}）
 */
public record ApprovalResumeOutcome(ApprovalFlowDecision decision,
                                    String approvalId,
                                    String continuationRunId,
                                    boolean resumed,
                                    boolean idempotentReplay,
                                    int stateAxisWrites,
                                    String taskKey,
                                    ResumeTaskStatus taskStatus,
                                    int resumeAttemptNo,
                                    String dispatchReason) {

    /** 结果轴位数（供结构测试现算对账；R1＝6，R2 起＝10）。 */
    public static final int AXIS_WIDTH = 10;

    /** 关联轴推进次数上限（批准臂两笔：目标态＋收口态；驳回臂同理，禁第三笔）。 */
    public static final int MAX_AXIS_WRITES = 2;

    /** 无恢复任务时的显式占位（空串，禁 {@code NA}／{@code null} 字面）。 */
    public static final String NO_TASK = ResumeTaskPolicy.NO_TASK;

    /** 降级装配（无任务仓储）的强制显形码。 */
    public static final String REASON_TASK_NOT_PERSISTED = "AP_FLOW_TASK_NOT_PERSISTED";

    public ApprovalResumeOutcome {
        if (decision == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 结果必须携带判定");
        }
        if (approvalId == null || continuationRunId == null || taskKey == null
                || dispatchReason == null) {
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
        if (resumeAttemptNo < 0) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_ATTEMPT_RANGE: 已试次数不可为负（实测="
                    + resumeAttemptNo + "）");
        }
        if (NO_TASK.equals(taskKey) != (taskStatus == null)) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_TASK_FORM: 任务键与任务态必须成对"
                    + "（无承诺则双空，有承诺则双在）");
        }
        if (!NO_TASK.equals(taskKey) && !ResumeTaskPolicy.isTaskKey(taskKey)) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_TASK_FORM: 任务键形制不符（应为 "
                    + ResumeTaskPolicy.TASK_PREFIX + "＋32 位十六进制）");
        }
        if (taskStatus == null && dispatchReason.isEmpty() && decision.event() == ApprovalFlowEvent.APPROVE_RELEASED) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_TASK_SILENT: 批准放行却无任务且无显形码，"
                    + "等于把「没落恢复承诺」读成「已恢复」——必须带 "
                    + REASON_TASK_NOT_PERSISTED + "（降级装配）或派发原因码");
        }
    }

    /**
     * 便捷构造（R1 六轴形制；恢复任务轴取显式空形态）。
     *
     * <p>本工厂只服务<b>未放行族</b>与<b>降级装配</b>：前者由判定保证
     * {@code event != APPROVE_RELEASED}，后者会在 {@link #taskNotPersisted()} 现形。
     * 生产装配的批准臂必须走 {@link #ofTask}。</p>
     */
    public static ApprovalResumeOutcome of(ApprovalFlowDecision decision, String approvalId,
                                           String continuationRunId, boolean resumed,
                                           boolean idempotentReplay, int stateAxisWrites) {
        return new ApprovalResumeOutcome(decision, approvalId == null ? "" : approvalId,
                continuationRunId == null ? "" : continuationRunId, resumed,
                idempotentReplay, stateAxisWrites, NO_TASK, null, 0,
                resumed || stateAxisWrites > 0 ? REASON_TASK_NOT_PERSISTED : "");
    }

    /** 携带恢复任务轴的完整构造（R2 生产路径）。 */
    public static ApprovalResumeOutcome ofTask(ApprovalFlowDecision decision, String approvalId,
                                               String continuationRunId, boolean resumed,
                                               boolean idempotentReplay, int stateAxisWrites,
                                               String taskKey, ResumeTaskStatus taskStatus,
                                               int resumeAttemptNo, String dispatchReason) {
        return new ApprovalResumeOutcome(decision, approvalId == null ? "" : approvalId,
                continuationRunId == null ? "" : continuationRunId, resumed, idempotentReplay,
                stateAxisWrites, taskKey == null ? NO_TASK : taskKey, taskStatus, resumeAttemptNo,
                dispatchReason == null ? "" : dispatchReason);
    }

    /** 是否处于「有放行但恢复承诺没落库」的降级形态（供审计矩阵与告警判读）。 */
    public boolean taskNotPersisted() {
        return NO_TASK.equals(taskKey) && REASON_TASK_NOT_PERSISTED.equals(dispatchReason);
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
                + "|task=" + (NO_TASK.equals(taskKey) ? "-" : taskKey)
                + "|taskStatus=" + (taskStatus == null ? "-" : taskStatus.name())
                + "|try=" + resumeAttemptNo
                + "|reason=" + decision.reasonCode()
                + "|dispatch=" + (dispatchReason.isEmpty() ? "-" : dispatchReason);
    }
}
