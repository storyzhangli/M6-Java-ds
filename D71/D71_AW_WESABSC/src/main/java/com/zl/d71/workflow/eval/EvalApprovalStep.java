package com.zl.d71.workflow.eval;

import com.zl.d71.common.ResultCode;
import com.zl.d71.tool.draft.TicketDraftStatus;
import com.zl.d71.workflow.approval.ApprovalFlowContext;
import com.zl.d71.workflow.approval.ApprovalFlowDecision;
import com.zl.d71.workflow.approval.ApprovalFlowEvent;
import com.zl.d71.workflow.approval.ApprovalFlowPolicy;
import com.zl.d71.workflow.model.WorkflowNode;
import com.zl.d71.workflow.state.WorkflowRunState;

import java.util.Objects;

/**
 * 审批轴的样例输入与预期（对齐在册 12 轴输入／8 轴输出，D71 DEC-04 甲）。
 *
 * <p><b>输入侧不复制判定逻辑</b>：本件只把 JSONL 的轴值还原成
 * {@link ApprovalFlowContext}，判定完全交 {@code ApprovalFlowPolicy.decide}。
 * 因此本件在装载期还原上下文时，会<b>原样触发</b> {@code ApprovalFlowContext}
 * 构造期的轴互检闸（如 {@code effective=true} 只可能伴随 {@code SUCCESS}／201 重放）——
 * 一份自相矛盾的样例应在装载期就抛，而不是在回放期给出一个无意义的判定。</p>
 *
 * <p><b>标识轴的取值纪律</b>：{@code tenantId}／{@code draftId}／{@code pausedRunId}／
 * {@code sessionId} 不在数据集里写字面量，而由 {@link EvalIds#synthetic} 从样例标识现算派生
 * （{@code DR-}／{@code WFS-} ＋ 32 hex 在册形态）。理由有二：一是形态闸易被手抄错，
 * 派生即恒合法；二是数据集里出现"看起来像真单据号"的串会污染后续检索与对账。</p>
 *
 * @param seedCaseId    派生标识用的种子上限由装载侧保证（样例标识本身）
 * @param roleAdmin     是否管理员（在册唯一权威＝{@code AuthContext#isAdmin()}）
 * @param approvalCode  业务码（{@link ResultCode} 名，恒非 null）
 * @param effective     本次裁决是否生效
 * @param storedStatus  库内草稿态（{@link TicketDraftStatus} 名）
 * @param viewStatus    视图草稿态（{@link TicketDraftStatus} 名）
 * @param stateFrom     挂起行执行态（{@link WorkflowRunState} 名）
 * @param stateNode     挂起行节点（{@link WorkflowNode} 名）
 * @param expectedEvent 预期事件（{@link ApprovalFlowEvent} 名）
 * @param expectedReason 预期机读判定码（必须以 {@code AP_FLOW_} 前缀开头）
 * @param expectedStateTo 预期目标执行态；不推进时传空串（装载侧转为 {@code null}）
 * @param expectedReleased 预期是否放行
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public record EvalApprovalStep(String seedCaseId,
                               boolean roleAdmin,
                               String approvalCode,
                               boolean effective,
                               String storedStatus,
                               String viewStatus,
                               String stateFrom,
                               String stateNode,
                               String expectedEvent,
                               String expectedReason,
                               String expectedStateTo,
                               boolean expectedReleased) {

    /** 本轴字段位数（结构测试与交付物同源引用）。 */
    public static final int AXIS_WIDTH = 12;

    /** 审批依据码的在册前缀（单源引用 {@code ApprovalFlowPolicy#REASON_PREFIX}，禁在本包另抄一份字面）。 */
    public static final String REASON_PREFIX = ApprovalFlowPolicy.REASON_PREFIX;

    public EvalApprovalStep {
        Objects.requireNonNull(seedCaseId, "seedCaseId");
        approvalCode = requireText(approvalCode, "approvalCode");
        storedStatus = requireText(storedStatus, "storedStatus");
        viewStatus = requireText(viewStatus, "viewStatus");
        stateFrom = requireText(stateFrom, "stateFrom");
        stateNode = requireText(stateNode, "stateNode");
        expectedEvent = requireText(expectedEvent, "expectedEvent");
        expectedReason = requireText(expectedReason, "expectedReason");
        expectedStateTo = expectedStateTo == null ? "" : expectedStateTo.trim();
        if (!expectedReason.startsWith(REASON_PREFIX)) {
            throw new IllegalArgumentException("WF_EVAL_REASON_PREFIX: 预期审批依据必须以 "
                    + REASON_PREFIX + " 开头（实=" + expectedReason + "）");
        }
        // 枚值存在性在装载期即校验（of 系列对未知值抛错），禁把"评一个不存在的枚值"留到回放期。
        ResultCode.valueOf(approvalCode);
        TicketDraftStatus.valueOf(storedStatus);
        TicketDraftStatus.valueOf(viewStatus);
        WorkflowRunState.valueOf(stateFrom);
        WorkflowNode.valueOf(stateNode);
        ApprovalFlowEvent.valueOf(expectedEvent);
        if (!expectedStateTo.isEmpty()) {
            WorkflowRunState.valueOf(expectedStateTo);
        }
    }

    /** 挂起行当前态的枚举视图（终态权威回落时使用）。 */
    public WorkflowRunState stateFromEnum() {
        return WorkflowRunState.valueOf(stateFrom);
    }

    /** 还原为在册判定上下文（唯一出口）。 */
    public ApprovalFlowContext toContext() {
        return ApprovalFlowContext.of(
                EvalIds.tenant(seedCaseId),
                EvalIds.approver(seedCaseId),
                roleAdmin,
                EvalIds.draftId(seedCaseId),
                EvalIds.runId(seedCaseId),
                EvalIds.sessionId(seedCaseId),
                ResultCode.valueOf(approvalCode),
                effective,
                TicketDraftStatus.valueOf(storedStatus),
                TicketDraftStatus.valueOf(viewStatus),
                WorkflowRunState.valueOf(stateFrom),
                WorkflowNode.valueOf(stateNode));
    }

    /** 预期事件（已校验枚值）。 */
    public ApprovalFlowEvent expectedEventEnum() {
        return ApprovalFlowEvent.valueOf(expectedEvent);
    }

    /** 预期目标态；{@code null}＝该事件不授权推进状态轴。 */
    public WorkflowRunState expectedStateToEnum() {
        return expectedStateTo.isEmpty() ? null : WorkflowRunState.valueOf(expectedStateTo);
    }

    /** 观测目标态（判定输出的 {@code stateTo} 可为 null，这里做同口径字符串化以便断言）。 */
    public static String stateToText(ApprovalFlowDecision decision) {
        return decision.stateTo() == null ? "" : decision.stateTo().name();
    }

    private static String requireText(String value, String axis) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("WF_EVAL_APPROVAL_AXIS_BLANK: 审批轴 " + axis + " 不可为空");
        }
        return value.trim();
    }
}
