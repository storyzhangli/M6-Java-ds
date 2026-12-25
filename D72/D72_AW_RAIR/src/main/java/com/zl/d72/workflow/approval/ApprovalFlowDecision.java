package com.zl.d72.workflow.approval;

import com.zl.d72.tool.draft.TicketDraftStatus;
import com.zl.d72.workflow.approval.ApprovalFlowContext;
import com.zl.d72.workflow.approval.ApprovalFlowEvent;
import com.zl.d72.workflow.model.WorkflowNode;
import com.zl.d72.workflow.state.WorkflowRunState;
import com.zl.d72.workflow.state.WorkflowStateRecorder;
import com.zl.d72.workflow.state.WorkflowStateTransitions;

/**
 * 一次审批判定的终局输出（DEC-02 甲 配套件；三轴硬关系在构造期互检）。
 *
 * <p>三轴＝<b>事件轴</b>（{@link ApprovalFlowEvent}，本代新增）、
 * <b>状态轴</b>（{@code WorkflowRunState}，D65 冻结）、
 * <b>草稿轴</b>（{@code TicketDraftStatus}，工具域冻结）。本件不产生任何库面写，
 * 只把「判定说了什么」压成一个可断言的不可变值；真正的写由
 * {@code ApprovalSuspensionService} 依 {@link #released()} 决定。</p>
 *
 * <p><b>为什么把互检放进构造期</b>：D65 已确立「非法迁移宁可在建表/装配期炸，
 * 不要让它在生产上静默跳过」（{@code WorkflowStateTransitions#assertClosed}）。
 * 本代同族——判定一旦自相矛盾（例如「重复批准」却带了非空目标态），
 * 必须立刻抛，而不是让它变成第二笔状态迁移写。这条正是 DEC-12 甲
 * 「重复批准不得在状态轴计第二笔」的实现级落点。</p>
 *
 * @param event           事件轴取值
 * @param fromState       判定时的执行态（挂起行实际值）
 * @param stateTo         授权推进的目标执行态；不推进时为 {@code null}
 * @param targetNode      {@code stateTo} 对应节点；不推进时为 {@code null}
 * @param released        是否放行（仅批准／驳回为真）
 * @param draftStatus     判定后的草稿视图态（库内态由 {@link ApprovalFlowContext#storedStatus()} 另持）
 * @param reasonCode      机读判定码（封闭字符串，禁自由文案）
 * @param reasonRecorded  驳回／批准理由是否已由权威载体记录（派生位）
 */
public record ApprovalFlowDecision(ApprovalFlowEvent event,
                                   WorkflowRunState fromState,
                                   WorkflowRunState stateTo,
                                   WorkflowNode targetNode,
                                   boolean released,
                                   TicketDraftStatus draftStatus,
                                   String reasonCode,
                                   boolean reasonRecorded) {

    /** 判定输出的轴位数（供结构测试现算对账）。 */
    public static final int AXIS_WIDTH = 8;

    public ApprovalFlowDecision {
        if (event == null || fromState == null || draftStatus == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 事件、起始态与草稿态不可为 null");
        }
        if (reasonCode == null || reasonCode.isBlank()) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_REASON_BLANK: 判定必须携带机读码");
        }
        if (!reasonCode.matches("^[A-Z][A-Z0-9_]{2,63}$")) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_REASON_FORM: 机读码须为大写下划线形"
                    + "（实测长度=" + reasonCode.length() + "）");
        }
        if (!event.stateAdvancing() && stateTo != null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_AXIS_MISMATCH: 事件 "
                    + event.code() + " 未授权推进状态轴，却给出目标态 " + stateTo.name());
        }
        if (event.stateAdvancing() && stateTo == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_AXIS_MISMATCH: 事件 "
                    + event.code() + " 已放行，必须给出目标态");
        }
        if (event.stateAdvancing() != released) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_AXIS_MISMATCH: released 必须与事件的"
                    + "推进授权一致（事件=" + event.code() + "，released=" + released + "）");
        }
        if (stateTo != null) {
            // 迁移合法性一律委托 D65 在册矩阵，本代禁自建邻接表（§3.1 F3 纪律）。
            WorkflowStateTransitions.assertLegal(fromState, stateTo);
            if (targetNode == null) {
                throw new IllegalArgumentException("AP_FLOW_REJECT_AXIS_MISMATCH: 有目标态必须有节点，"
                        + "否则状态行的 current_node 与事件键无法对齐");
            }
            if (stateTo == WorkflowRunState.WAITING_APPROVAL
                    && !WorkflowStateRecorder.APPROVAL_WAIT_NODES.contains(targetNode)) {
                throw new IllegalArgumentException("AP_FLOW_REJECT_NODE_GATE: WAITING_APPROVAL 只允许落在 "
                        + WorkflowStateRecorder.APPROVAL_WAIT_NODES + "，实=" + targetNode.code());
            }
            // 在册闸 1 的镜像：放行到成功态必须落在 AUDIT，否则等于绕过「SUCCEEDED 必落审计节点」。
            if (stateTo == WorkflowRunState.SUCCEEDED && targetNode != WorkflowNode.AUDIT) {
                throw new IllegalArgumentException("AP_FLOW_REJECT_NODE_GATE: SUCCEEDED 必须落 AUDIT，实="
                        + targetNode.code());
            }
        } else if (targetNode != null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_AXIS_MISMATCH: 无目标态却给出节点 "
                    + targetNode.code());
        }
    }

    /** 不推进状态轴的判定（重复批准／无权限／窗口失效／挂起核验／续跑失败）。 */
    public static ApprovalFlowDecision held(ApprovalFlowEvent event, WorkflowRunState fromState,
                                            TicketDraftStatus draftStatus, String reasonCode,
                                            boolean reasonRecorded) {
        return new ApprovalFlowDecision(event, fromState, null, null, false, draftStatus,
                reasonCode, reasonRecorded);
    }

    /** 授权状态轴前进的判定（批准放行／驳回结束）。 */
    public static ApprovalFlowDecision advance(ApprovalFlowEvent event, WorkflowRunState fromState,
                                               WorkflowRunState stateTo, WorkflowNode targetNode,
                                               TicketDraftStatus draftStatus, String reasonCode,
                                               boolean reasonRecorded) {
        return new ApprovalFlowDecision(event, fromState, stateTo, targetNode, true, draftStatus,
                reasonCode, reasonRecorded);
    }

    /**
     * 机读单行（入证据与审计矩阵，禁含任何原文、身份凭据或 Prompt）。
     *
     * <p>形如 {@code AP-DEC|event=APPROVE_RELEASED|from=WAITING_APPROVAL|to=RUNNING|
     * node=APPROVAL|released=true|draft=PENDING_APPROVAL|reason=AP_FLOW_APPROVED|reasonKept=true}。
     * 采用竖线分节而非 JSON：本串只做对账，不做解析入口，避免再造一套与在册状态机
     * 竞争的序列化格式。</p>
     */
    public String machineCode() {
        return "AP-DEC|event=" + event.code()
                + "|from=" + fromState.name()
                + "|to=" + (stateTo == null ? "-" : stateTo.name())
                + "|node=" + (targetNode == null ? "-" : targetNode.code())
                + "|released=" + released
                + "|draft=" + draftStatus.name()
                + "|reason=" + reasonCode
                + "|reasonKept=" + reasonRecorded;
    }
}
