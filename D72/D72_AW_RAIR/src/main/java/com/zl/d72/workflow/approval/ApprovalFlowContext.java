package com.zl.d72.workflow.approval;

import com.zl.d72.common.ResultCode;
import com.zl.d72.tool.draft.TicketApprovalIdempotencyPolicy;
import com.zl.d72.tool.draft.TicketDraftStatus;
import com.zl.d72.workflow.model.WorkflowNode;
import com.zl.d72.workflow.state.WorkflowRunState;
import com.zl.d72.workflow.state.WorkflowStateEventPolicy;
import com.zl.d72.workflow.state.WorkflowStateRecorder;

/**
 * 审批判定的输入上下文（DEC-02 甲 配套件；<b>只带轴值零文本</b>）。
 *
 * <p><b>为什么没有 comment／reason 字段</b>：驳回理由的权威载体是
 * {@code two_ticket_approval.comment}（18 列在册），JSONL 台账侧只存其 sha256
 * （{@code TicketApprovalLedgerEntry#commentSha256}）。若本件再带一份理由串，
 * 就会出现「两个理由权威」，并且把原文推进到工作流域的返回值与日志面——
 * 与本线历代的零原文纪律（D65 状态轴不存 Prompt、D67 路由表不存请求文本、
 * D68 恢复台账不存错误摘要）同族。本件因此只携带<b>理由的存在性位</b>
 * （由 {@link #reasonRecorded()} 从审批码与生效位派生）。</p>
 *
 * <p><b>十条不变量在构造期钉死</b>（任一不符即抛，禁事后纠偏）：标识形态、
 * 生效位与审批码的对应、视图态与库内态的派生关系、挂起行的节点闸。
 * 目的是让「轴值错配」在入口就炸，而不是让判定件去猜调用方想表达什么。</p>
 *
 * @param tenantId        服务端可信租户（来自 {@code AuthContext}，禁自报）
 * @param approverUserId  服务端可信审批人（同上）
 * @param roleAdmin       是否管理员（在册唯一权威＝{@code AuthContext#isAdmin()}）
 * @param draftId         工单草稿标识（{@code DR-}＋32hex，恒非空——无草稿谈不上审批）
 * @param pausedRunId     被挂起的执行标识（{@code WFS-}＋32hex，状态轴在册形态）
 * @param sessionId       会话关联（可空串＝无会话，与 {@code two_workflow_state.session_id} 同口径）
 * @param approvalCode    审批结果业务码（{@code ResultCode} 审批号段或 {@code SUCCESS}）
 * @param effective       本次裁决是否生效（直接取 {@code TicketApprovalResult#effective()}）
 * @param storedStatus    库内草稿态（{@code two_ticket_draft.status} 实际值）
 * @param viewStatus      视图草稿态（过期派生，库内仍可为待审）
 * @param stateFrom       挂起行当前执行态（{@code WorkflowRunState}）
 * @param stateNode       挂起行当前节点（用于在册节点闸复验）
 */
public record ApprovalFlowContext(String tenantId,
                                 String approverUserId,
                                 boolean roleAdmin,
                                 String draftId,
                                 String pausedRunId,
                                 String sessionId,
                                 ResultCode approvalCode,
                                 boolean effective,
                                 TicketDraftStatus storedStatus,
                                 TicketDraftStatus viewStatus,
                                 WorkflowRunState stateFrom,
                                 WorkflowNode stateNode) {

    /** 上下文轴位数（供结构测试现算对账，禁在测试里硬编）。 */
    public static final int AXIS_WIDTH = 12;

    public ApprovalFlowContext {
        // null 会话归一为空串：在册列的「无会话」权威表示就是空串，禁把 null 带进后续派生。
        sessionId = sessionId == null ? "" : sessionId;
        requireIdentity(tenantId, "tenantId");
        requireIdentity(approverUserId, "approverUserId");
        WorkflowStateEventPolicy.requireValidDraftId(draftId);
        if (draftId == null || draftId.isEmpty()) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_DRAFT_FORM: 审批上下文必须携带真实草稿"
                    + "标识（无草稿谈不上人工审批，禁以空串蒙过形态闸）");
        }
        WorkflowStateEventPolicy.requireValidRunId(pausedRunId);
        WorkflowStateEventPolicy.requireValidSessionId(sessionId);
        if (approvalCode == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: approvalCode 不可为 null"
                    + "（未调用审批入口时应显式传 APPROVAL_DRAFT_NOT_FOUND 而非凭空补造）");
        }
        if (storedStatus == null || viewStatus == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 草稿的库内态与视图态必须同时携带"
                    + "（对齐 TicketApprovalResult 的 storedStatus／viewStatus 双字段纪律）");
        }
        if (stateFrom == null || stateNode == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 挂起行的状态与节点不可为 null");
        }
        if (effective && approvalCode != ResultCode.SUCCESS
                && approvalCode != ResultCode.APPROVAL_IDEMPOTENT_REPLAY) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_AXIS_MISMATCH: effective=true 只可能"
                    + "伴随 SUCCESS 或 201 重放（实测码=" + approvalCode.name() + "）");
        }
        if (viewStatus == TicketDraftStatus.EXPIRED
                && storedStatus != TicketDraftStatus.PENDING_APPROVAL) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_AXIS_MISMATCH: EXPIRED 是派生视图态，"
                    + "库内必为 PENDING_APPROVAL（实测库内=" + storedStatus + "）");
        }
        if (storedStatus != TicketDraftStatus.PENDING_APPROVAL && viewStatus != storedStatus) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_AXIS_MISMATCH: 草稿已入终态后视图态"
                    + "不得改写它（库内=" + storedStatus + "，视图=" + viewStatus + "）");
        }
        if (stateFrom == WorkflowRunState.WAITING_APPROVAL
                && !WorkflowStateRecorder.APPROVAL_WAIT_NODES.contains(stateNode)) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NODE_GATE: 挂起行状态为"
                    + " WAITING_APPROVAL 时节点必须落在 EMIT／APPROVAL（实测=" + stateNode + "）");
        }
    }

    /**
     * 从一次真实审批结果组装上下文（唯一推荐入口，避免调用方手挑字段挑错）。
     *
     * @param roleAdmin 由控制器侧 {@code AuthContext#isAdmin()} 传入，本件不自行判角色
     */
    public static ApprovalFlowContext of(String tenantId, String approverUserId, boolean roleAdmin,
                                         String draftId, String pausedRunId, String sessionId,
                                         ResultCode approvalCode, boolean effective,
                                         TicketDraftStatus storedStatus,
                                         TicketDraftStatus viewStatus,
                                         WorkflowRunState stateFrom, WorkflowNode stateNode) {
        return new ApprovalFlowContext(tenantId, approverUserId, roleAdmin, draftId, pausedRunId,
                sessionId, approvalCode, effective, storedStatus, viewStatus, stateFrom, stateNode);
    }

    /** 审批窗口是否已失效（视图态派生，库内值不受影响）。 */
    public boolean windowLapsed() {
        return viewStatus == TicketDraftStatus.EXPIRED;
    }

    /** 草稿是否已被裁决过（库内态非待审）。 */
    public boolean alreadyDecided() {
        return storedStatus != TicketDraftStatus.PENDING_APPROVAL;
    }

    /** 本次审批是否属幂等回显族（重放／已裁决／键冲突三码，均不得二次推进状态轴）。 */
    public boolean replayed() {
        return approvalCode == ResultCode.APPROVAL_IDEMPOTENT_REPLAY
                || approvalCode == ResultCode.APPROVAL_ALREADY_DECIDED
                || approvalCode == ResultCode.APPROVAL_IDEMPOTENCY_CONFLICT;
    }

    /** 挂起行是否处在「可被人工裁决推进」的在册位置。 */
    public boolean pausedAtApproval() {
        return stateFrom == WorkflowRunState.WAITING_APPROVAL;
    }

    /**
     * 理由是否已被权威载体记录。
     *
     * <p>派生而非携带：只要本次裁决生效（{@code effective}），在册写入路径
     * （{@code TicketApprovalWriter#persist}）必然已落 {@code comment} 列——
     * 该路径与 CAS 同事务，理由缺失等于审批本身不存在。故本位可直接作为
     * 「驳回保留理由」判据的可核对代理，无须把原文搬进工作流域。</p>
     */
    public boolean reasonRecorded() {
        return effective;
    }

    /**
     * 身份轴闸：非空、不超 {@code VARCHAR(64)} 列宽、禁幂等轴分隔符。
     *
     * <p>分隔符纪律来自在册幂等键构造（{@code TicketApprovalIdempotencyPolicy#KEY_MAX_LENGTH}
     * 与 {@code AXIS_SEPARATOR}）：身份轴一旦含该字符，键轴就会出现「两轴拼成一轴」的歧义，
     * 重放判定会把不同租户算成同一把键。</p>
     */
    private static void requireIdentity(String value, String axis) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_IDENTITY_BLANK: " + axis + " 不可为空");
        }
        if (value.length() > TicketApprovalIdempotencyPolicy.KEY_MAX_LENGTH) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_IDENTITY_OVERFLOW: " + axis
                    + " 超幂等键列宽 " + TicketApprovalIdempotencyPolicy.KEY_MAX_LENGTH
                    + "（实测=" + value.length() + "）");
        }
        if (value.contains(TicketApprovalIdempotencyPolicy.AXIS_SEPARATOR)) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_IDENTITY_FORM: " + axis
                    + " 含幂等轴分隔符，会使键轴产生歧义（禁回显原值）");
        }
    }
}
