package com.zl.d69.workflow.approval;

import com.zl.d69.common.ResultCode;
import com.zl.d69.tool.draft.TicketDraftStatus;
import com.zl.d69.workflow.model.WorkflowNode;
import com.zl.d69.workflow.state.WorkflowRunState;

/**
 * 审批判定纯函数（DEC-02 甲 主件；<b>零 Spring、零库访问、零时钟自取</b>）。
 *
 * <p><b>判定序固定四闸</b>（顺序即优先级，禁调换——调换会改变同一输入的输出）：</p>
 * <ol>
 *   <li><b>权限闸</b>：非管理员或审批入口已回 {@code APPROVAL_FORBIDDEN}/{@code _DRAFT_NOT_FOUND}
 *       → {@link ApprovalFlowEvent#DENIED_FORBIDDEN}（DEC-11 甲：零副作用，状态轴不动）；</li>
 *   <li><b>幂等闸</b>：{@code APPROVAL_IDEMPOTENT_REPLAY}／{@code APPROVAL_ALREADY_DECIDED}／
 *       {@code APPROVAL_IDEMPOTENCY_CONFLICT} → {@link ApprovalFlowEvent#DUPLICATE_REPLAYED}
 *       （DEC-12 甲：重复批准<b>不在状态轴计第二笔</b>）；</li>
 *   <li><b>时效闸</b>：视图态 {@code EXPIRED} 或 {@code APPROVAL_TICKET_EXPIRED}
 *       → {@link ApprovalFlowEvent#WINDOW_LAPSED}（时效权威委托
 *       {@code TicketDraftExpiryPolicy}，本件只读其派生结果，禁自算 deadline）；</li>
 *   <li><b>迁移闸</b>：仅当上述三闸放行，才按生效裁决给出目标执行态；迁移合法性一律由
 *       {@code WorkflowStateTransitions#assertLegal} 在 {@link ApprovalFlowDecision}
 *       构造期复核，<b>本代禁自建邻接表</b>。</li>
 * </ol>
 *
 * <p><b>为什么先权限后幂等</b>：越权者不应能通过「重放一个别人的键」探测该键是否存在——
 * 若幂等闸在前，非管理员会拿到 {@code DUPLICATE_REPLAYED} 而非 {@code FORBIDDEN}，
 * 等于把草稿存在性泄露给无权限方。在册 {@code TicketApprovalService} 亦按同一顺序判定，
 * 本件的目的是让「即使服务侧漏判，工作流侧也不会放行」。</p>
 *
 * <p><b>与 {@code WorkflowFailureCode} 的关系</b>（DEC-08 甲）：本件的 {@code reasonCode}
 * 是<b>判定轴的机读码</b>（{@code AP_FLOW_*}），不复用 18 枚 {@code WorkflowFailureCode}——
 * 那些码属于「节点失败」轴，而本代多数判定并不失败（重复批准是正常回显、驳回是业务终局）。
 * 需要落库的失败码仍由 {@code ApprovalSuspensionService} 映射到在册码（越权→
 * {@code TOOL_DENIED_ROLE}），零扩枚。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复）
 */
public final class ApprovalFlowPolicy {

    /** 判定闸数（交付物「审批状态流」表的口径基线）。 */
    public static final int JUDGE_STAGES = 4;

    /** 判定码前缀（封闭命名空间，供结构测试扫描本代新增码是否越界）。 */
    public static final String REASON_PREFIX = "AP_FLOW_";

    /** 无权限批准（服务端角色闸或身份不可见）。 */
    public static final String REASON_ROLE_DENIED = REASON_PREFIX + "ROLE_DENIED";

    /** 草稿对当前身份不可见（在册 4042 文案即「不存在或不可见」，归权限轴）。 */
    public static final String REASON_DRAFT_INVISIBLE = REASON_PREFIX + "DRAFT_INVISIBLE";

    /** 审批参数非法（在册 4003），未产生任何裁决。 */
    public static final String REASON_ARGS_INVALID = REASON_PREFIX + "ARGS_INVALID";

    /** 审批审计写入不可用（在册 5003）：裁决已回滚，故不得放行续跑。 */
    public static final String REASON_AUDIT_UNAVAILABLE = REASON_PREFIX + "AUDIT_UNAVAILABLE";

    /** 重复批准／已裁决／键冲突：回显历史，不改轴。 */
    public static final String REASON_IDEMPOTENT_REPLAY = REASON_PREFIX + "IDEMPOTENT_REPLAY";

    /** 审批窗口失效（视图态），库内草稿态仍为待审。 */
    public static final String REASON_WINDOW_LAPSED = REASON_PREFIX + "WINDOW_LAPSED";

    /** 裁决未生效且不属上述任一族（防御位，正常路径不可达）。 */
    public static final String REASON_NOT_EFFECTIVE = REASON_PREFIX + "NOT_EFFECTIVE";

    /** 挂起行不在可推进位置（非 {@code WAITING_APPROVAL}，含已终态）。 */
    public static final String REASON_STATE_NOT_PAUSED = REASON_PREFIX + "STATE_NOT_PAUSED";

    /** 批准放行。 */
    public static final String REASON_APPROVED = REASON_PREFIX + "APPROVED";

    /** 驳回结束且理由已由权威载体留存。 */
    public static final String REASON_REJECTED_REASON_KEPT = REASON_PREFIX + "REJECTED_REASON_KEPT";

    /** 裁决态不可识别（库内值被代际外写入时显形，禁静默当作批准）。 */
    public static final String REASON_DECISION_UNKNOWN = REASON_PREFIX + "DECISION_UNKNOWN";

    private ApprovalFlowPolicy() {
        throw new AssertionError("纯函数判定件禁实例化");
    }

    /**
     * 按四闸序判定一次审批动作。
     *
     * @param ctx 判定上下文（只带轴值）
     * @return 判定输出（三轴互检在构造期完成）
     */
    public static ApprovalFlowDecision decide(ApprovalFlowContext ctx) {
        if (ctx == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 判定上下文不可为 null");
        }
        // 闸 1 权限
        if (!ctx.roleAdmin() || ctx.approvalCode() == ResultCode.APPROVAL_FORBIDDEN) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.DENIED_FORBIDDEN, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_ROLE_DENIED, false);
        }
        if (ctx.approvalCode() == ResultCode.APPROVAL_DRAFT_NOT_FOUND) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.DENIED_FORBIDDEN, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_DRAFT_INVISIBLE, false);
        }
        // 闸 2 幂等（先于时效：重放者不应因窗口已过而被改判为「过期」，那会让同一键两次调用得到不同结论）
        // 注意：**新鲜度只由业务码判定，不由库内态判定**。一次成功批准的直接后果就是
        // storedStatus 变成 APPROVED／REJECTED，若以「库内已终态」当重复依据，主轨会被自己判成重放。
        if (ctx.replayed()) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.DUPLICATE_REPLAYED, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_IDEMPOTENT_REPLAY, ctx.alreadyDecided());
        }
        // 闸 3 时效
        if (ctx.windowLapsed() || ctx.approvalCode() == ResultCode.APPROVAL_TICKET_EXPIRED) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.WINDOW_LAPSED, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_WINDOW_LAPSED, false);
        }
        if (ctx.approvalCode() == ResultCode.APPROVAL_ARGS_INVALID) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_ARGS_INVALID, false);
        }
        if (ctx.approvalCode() == ResultCode.APPROVAL_AUDIT_UNAVAILABLE) {
            // I2 同族：审计没落账＝这次审批不存在，绝不能据此推进执行轴。
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_AUDIT_UNAVAILABLE, false);
        }
        if (!ctx.effective()) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_NOT_EFFECTIVE, false);
        }
        // 闸 4 迁移
        if (!ctx.pausedAtApproval()) {
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, ctx.stateFrom(),
                    ctx.viewStatus(), REASON_STATE_NOT_PAUSED, ctx.reasonRecorded());
        }
        TicketDraftStatus stored = ctx.storedStatus();
        if (stored == TicketDraftStatus.APPROVED) {
            // 在册边原话（WorkflowStateTransitions 的 WAITING_APPROVAL 组注释）＝「批→SUCCEEDED」：
            // 批准让<b>这次等待</b>以成功收口，而「继续做下去」是 DEC-04 甲 的另一次 run，
            // 不把两者压成一笔迁移，才不会与前代 I2／闸 1 打架。
            return ApprovalFlowDecision.advance(ApprovalFlowEvent.APPROVE_RELEASED,
                    WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.SUCCEEDED,
                    WorkflowNode.AUDIT, ctx.viewStatus(), REASON_APPROVED, true);
        }
        if (stored == TicketDraftStatus.REJECTED) {
            return ApprovalFlowDecision.advance(ApprovalFlowEvent.REJECT_CLOSED,
                    WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.CANCELLED,
                    WorkflowNode.APPROVAL, ctx.viewStatus(), REASON_REJECTED_REASON_KEPT, true);
        }
        return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, ctx.stateFrom(),
                ctx.viewStatus(), REASON_DECISION_UNKNOWN, false);
    }

    /** 挂起核验通过：草稿待审且挂起行确在 {@code WAITING_APPROVAL}（本臂零库面写）。 */
    public static final String REASON_SUSPENDED = REASON_PREFIX + "SUSPENDED";

    /** 挂起行缺失：读不到该 runId 的状态行，禁把「没查到」当「已挂起」。 */
    public static final String REASON_NO_PAUSED_ROW = REASON_PREFIX + "NO_PAUSED_ROW";

    /** 判定码全集（供结构测试现算枚数与 {@code AP_FLOW_} 前缀一致性对账）。 */
    public static String[] reasonCodes() {
        return new String[] {
            REASON_ROLE_DENIED, REASON_DRAFT_INVISIBLE, REASON_ARGS_INVALID,
            REASON_AUDIT_UNAVAILABLE, REASON_IDEMPOTENT_REPLAY, REASON_WINDOW_LAPSED,
            REASON_NOT_EFFECTIVE, REASON_STATE_NOT_PAUSED, REASON_APPROVED,
            REASON_REJECTED_REASON_KEPT, REASON_DECISION_UNKNOWN, REASON_SUSPENDED,
            REASON_NO_PAUSED_ROW,
        };
    }
}
