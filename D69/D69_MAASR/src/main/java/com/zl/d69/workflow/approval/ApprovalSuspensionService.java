package com.zl.d69.workflow.approval;

import com.zl.d69.common.ResultCode;
import com.zl.d69.tool.approval.TicketApprovalService;
import com.zl.d69.tool.approval.TicketApprovalResult;
import com.zl.d69.tool.audit.ToolCallLedger;
import com.zl.d69.tool.draft.TicketDraftStatus;
import com.zl.d69.workflow.mainline.MainlineClock;
import com.zl.d69.workflow.model.WorkflowFailureCode;
import com.zl.d69.workflow.model.WorkflowNode;
import com.zl.d69.workflow.state.WorkflowRunState;
import com.zl.d69.workflow.state.WorkflowStateMachine;
import com.zl.d69.workflow.state.WorkflowStateEventPolicy;
import com.zl.d69.workflow.state.WorkflowStateRecorder;
import com.zl.d69.workflow.state.WorkflowStateRepository;
import com.zl.d69.workflow.state.WorkflowStatePO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 挂起核验与审批后恢复的编排件（DEC-01 甲／DEC-03 甲／DEC-04 甲／DEC-06 甲）。
 *
 * <p><b>本件承担的唯一新增职责</b>：把「人工审批」与「工作流执行态」接通——这是扫描发现的
 * G3 缺口（{@code tool\approval} 六件 import workflow＝0，主链写完 {@code WAITING_APPROVAL}
 * 后同链即落 {@code SUCCEEDED}）。除此之外的审批规则、幂等键、时效判定、审计双载体
 * 全部沿用在册件，本件一律委托，<b>不复制第二套</b>。</p>
 *
 * <p><b>「暂停」的真实位置</b>（§16 B 组，必须写清否则读者会以为链真的停了）：
 * 链上<b>没有</b>暂停点，也不该有——D64 的 I2 要求审计必落账，让链真停在 APPROVAL
 * 会同时撞破 {@code WorkflowStateRecorder} 闸 1 与前代收口口径。故本代把暂停定义为
 * <b>跨 run 的业务挂起事实</b>：草稿行 {@code PENDING_APPROVAL} ＋ 挂起 run 的
 * {@code WAITING_APPROVAL} 位置 ＋ 主链出口 {@code APPROVAL_PENDING}；恢复则是
 * <b>人工动作触发的新执行</b>（DEC-04 甲：新 runId，不消耗 D68 的 attempt 预算）。</p>
 *
 * <p><b>关联轴的物理落点</b>：挂起 run 的状态行在审批发生时<b>可能已是终态</b>
 * （终态行拒一切事件，{@code WorkflowStateMachine#apply} 的终态闸），因此本件不在挂起行上
 * 补写 {@code draft_id}，而是为「审批后续跑」另开一条关联状态行，在 {@code open} 时就把
 * 真实 {@code DR-…} 写进在册 {@code draft_id} 列——这正是该列与
 * {@code WorkflowStateEventPolicy#requireValidDraftId} 形态闸在册却长期传空串（G1）的
 * 第一个真实消费者。关联行 runId 由 {@code (tenantId, draftId, approvalId)} 现算 sha256
 * 派生（确定性→重放天然幂等），不引入新表、不做 ALTER（DEC-03 甲／DEC-07 甲）。</p>
 *
 * <p><b>本件绝不自动批准</b>（DEC-06 甲）：没有任何方法能在无人工裁决入参
 * （{@code decisionRaw}）的情况下推进审批轴，也不提供 {@code autoApprove} 形参位。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复）
 */
public class ApprovalSuspensionService {

    private static final Logger LOG = LoggerFactory.getLogger(ApprovalSuspensionService.class);

    /** 关联状态行的建行节点（审批后续跑从 APPROVAL 起步，其后继 AUDIT 满足在册收口闸）。 */
    public static final WorkflowNode ASSOCIATION_NODE = WorkflowNode.APPROVAL;

    /** 关联标识前缀（与状态表 {@code run_id} 同形制，故不新立前缀）。 */
    public static final String ASSOCIATION_PREFIX = "WFS-";

    /** 无续链装配时的占位标识（空串＝未执行，禁写 {@code NA}／{@code null} 字面）。 */
    public static final String NO_CONTINUATION = "";

    private final TicketApprovalService approvalService;
    private final WorkflowStateRepository stateRepository;
    private final MainlineClock clock;
    private final ApprovalContinuation continuation;

    public ApprovalSuspensionService(TicketApprovalService approvalService,
                                     WorkflowStateRepository stateRepository,
                                     MainlineClock clock,
                                     ApprovalContinuation continuation) {
        if (approvalService == null || stateRepository == null || clock == null
                || continuation == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 审批服务、状态仓储、时钟与续链口"
                    + "四者不可为 null（时钟与续链口须显式注入，禁在方法内自取系统时间）");
        }
        this.approvalService = approvalService;
        this.stateRepository = stateRepository;
        this.clock = clock;
        this.continuation = continuation;
    }

    /**
     * 人工审批动作的入参（全轴值，无 Prompt／无原文正文；{@code comment} 是业务理由，
     * 其权威落点仍在 {@code two_ticket_approval.comment}，本件不二次留存）。
     *
     * @param tenantId       服务端可信租户
     * @param approverUserId 服务端可信审批人
     * @param roleAdmin      是否管理员（由 {@code AuthContext#isAdmin()} 传入，本件不判角色）
     * @param draftId        草稿标识（{@code DR-}＋32hex）
     * @param pausedRunId    挂起 run 标识（{@code WFS-}＋32hex）
     * @param sessionId      会话关联（空串＝无会话）
     * @param decisionRaw    人工裁决原文（APPROVE／REJECT 等，解析权威在
     *                       {@code TicketApprovalIdempotencyPolicy#decisionOf}）
     * @param comment        裁决理由（长度与必填规则由在册策略判，本件不复制该校验）
     * @param traceId        观测轴
     * @param requestId      观测轴
     */
    public record ResumeSpec(String tenantId, String approverUserId, boolean roleAdmin, String draftId,
                             String pausedRunId, String sessionId, String decisionRaw, String comment,
                             String traceId, String requestId) {

        /** 轴位数（供结构测试现算对账）。 */
        public static final int AXIS_WIDTH = 10;

        public ResumeSpec {
            WorkflowStateEventPolicy.requireValidDraftId(draftId);
            WorkflowStateEventPolicy.requireValidRunId(pausedRunId);
            WorkflowStateEventPolicy.requireValidSessionId(sessionId);
            if (tenantId == null || tenantId.isBlank() || approverUserId == null
                    || approverUserId.isBlank()) {
                throw new IllegalArgumentException("AP_FLOW_REJECT_IDENTITY_BLANK: 租户与审批人"
                        + "必须来自服务端身份轴，不可为空");
            }
            if (decisionRaw == null || decisionRaw.isBlank()) {
                throw new IllegalArgumentException("AP_FLOW_REJECT_ARGS_BLANK: 无人工裁决入参即无从恢复"
                        + "（本件不提供任何自动批准通路）");
            }
            sessionId = sessionId == null ? "" : sessionId;
            comment = comment == null ? "" : comment;
        }
    }

    /**
     * 审批通过后的续链执行口（DEC-04 甲 的可测接缝）。
     *
     * <p>生产装配指向在册 {@code WorkflowMainline#run}；单元臂以桩计数，用于证明
     * 「越权／重复／过期三臂的续链调用次数不涨」——本主题最容易被写成假绿的点，
     * 恰恰是「声称恢复了但什么都没执行」。</p>
     */
    @FunctionalInterface
    public interface ApprovalContinuation {

        /**
         * @return 续链自身的执行标识（无法续链时返回空串，禁返回 {@code null}）
         */
        String continueAfterApproval(String tenantId, String userId, String draftId, String sessionId,
                                     String associationRunId, String traceId);
    }

    /** 空续链口（仅供装配缺件时显式降级使用；调用方必须能在结果里看到 {@code continuationInvoked=false}）。 */
    public static ApprovalContinuation noContinuation() {
        return (tenantId, userId, draftId, sessionId, associationRunId, traceId) -> NO_CONTINUATION;
    }

    /**
     * 挂起核验：确认「这张草稿确实把这条执行挂在了人工审批位上」，<b>零库面写</b>。
     *
     * @return 判定（{@link ApprovalFlowEvent#SUSPENSION_REGISTERED} 或拒绝族，均 {@code stateTo=null}）
     */
    public ApprovalFlowDecision suspend(String tenantId, String approverUserId, boolean roleAdmin,
                                        String draftId, String pausedRunId, String traceId,
                                        String requestId) {
        WorkflowStateEventPolicy.requireValidDraftId(draftId);
        WorkflowStateEventPolicy.requireValidRunId(pausedRunId);
        TicketApprovalResult view = approvalService.view(tenantId, draftId, traceId, requestId);
        RowAxis axis = readPausedRow(pausedRunId);
        if (view.code() == ResultCode.APPROVAL_FORBIDDEN || view.code() == ResultCode.SUCCESS && !roleAdmin) {
            return held(ApprovalFlowEvent.DENIED_FORBIDDEN, axis.state(), view,
                    ApprovalFlowPolicy.REASON_ROLE_DENIED);
        }
        if (view.code() == ResultCode.APPROVAL_DRAFT_NOT_FOUND) {
            return held(ApprovalFlowEvent.DENIED_FORBIDDEN, axis.state(), view,
                    ApprovalFlowPolicy.REASON_DRAFT_INVISIBLE);
        }
        if (axis.missing()) {
            return held(ApprovalFlowEvent.RESUME_FAILED, axis.state(), view,
                    ApprovalFlowPolicy.REASON_NO_PAUSED_ROW);
        }
        if (axis.state() != WorkflowRunState.WAITING_APPROVAL) {
            return held(ApprovalFlowEvent.RESUME_FAILED, axis.state(), view,
                    ApprovalFlowPolicy.REASON_STATE_NOT_PAUSED);
        }
        if (statusOf(view.viewStatus()) == TicketDraftStatus.EXPIRED) {
            return held(ApprovalFlowEvent.WINDOW_LAPSED, axis.state(), view,
                    ApprovalFlowPolicy.REASON_WINDOW_LAPSED);
        }
        if (statusOf(view.storedStatus()) != TicketDraftStatus.PENDING_APPROVAL) {
            return held(ApprovalFlowEvent.DUPLICATE_REPLAYED, axis.state(), view,
                    ApprovalFlowPolicy.REASON_IDEMPOTENT_REPLAY);
        }
        return ApprovalFlowDecision.held(ApprovalFlowEvent.SUSPENSION_REGISTERED, axis.state(),
                statusOf(view.viewStatus()), ApprovalFlowPolicy.REASON_SUSPENDED, false);
    }

    /**
     * 处理一次人工审批动作，并按判定结果恢复或收口。
     *
     * <p>步骤：①委托在册审批（权限／幂等／时效判定与审计双载体全在服务侧）→ ②读挂起行 →
     * ③构上下文交 {@link ApprovalFlowPolicy#decide} → ④仅当 {@code released} 才写关联状态行并
     * （批准臂）调用续链口。</p>
     */
    public ApprovalResumeOutcome applyApproval(ResumeSpec spec) {
        if (spec == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 审批动作入参不可为 null");
        }
        TicketApprovalResult result = approvalService.approve(spec.tenantId(), spec.approverUserId(),
                spec.draftId(), spec.decisionRaw(), spec.comment(), spec.traceId(), spec.requestId());
        RowAxis axis = readPausedRow(spec.pausedRunId());
        if (result.storedStatus() == null || result.viewStatus() == null) {
            // 在册有三类返回<b>不回填草稿态</b>（4042 草稿不可见、4003 入参闸、5003 审计 fail-closed，
            // 见 TicketApprovalService 的 result(...) 形参位）。此时不得凭空补一个态去判定：
            // 裁决未生效 ⇒ 草稿在库面上仍是待审，本代按保守视图收口，零状态轴写、零续链调用。
            if (result.code() == ResultCode.APPROVAL_DRAFT_NOT_FOUND) {
                return ApprovalResumeOutcome.of(ApprovalFlowDecision.held(
                        ApprovalFlowEvent.DENIED_FORBIDDEN, axis.state(),
                        TicketDraftStatus.PENDING_APPROVAL, ApprovalFlowPolicy.REASON_DRAFT_INVISIBLE,
                        false), result.approvalId(), NO_CONTINUATION, false, false, 0);
            }
            return ApprovalResumeOutcome.of(ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED,
                    axis.state(), TicketDraftStatus.PENDING_APPROVAL,
                    ApprovalFlowPolicy.REASON_NOT_EFFECTIVE, false), result.approvalId(),
                    NO_CONTINUATION, false, false, 0);
        }
        ApprovalFlowContext ctx = new ApprovalFlowContext(spec.tenantId(), spec.approverUserId(),
                spec.roleAdmin(), spec.draftId(), spec.pausedRunId(), spec.sessionId(), result.code(),
                result.effective(), statusOf(result.storedStatus()), statusOf(result.viewStatus()),
                axis.state(), axis.node());
        ApprovalFlowDecision decision = ApprovalFlowPolicy.decide(ctx);
        if (!decision.released()) {
            return ApprovalResumeOutcome.of(decision, result.approvalId(), NO_CONTINUATION, false, false, 0);
        }
        String associationRunId = associationRunIdOf(spec.tenantId(), spec.draftId(),
                result.approvalId());
        LocalDateTime now = clock.now();
        int writes;
        try {
            writes = writeAssociationAxis(spec, decision, associationRunId, now);
        } catch (DuplicateKeyException duplicate) {
            // 同键重放：关联行已存在（上次恢复已生效），本次零二次写。
            LOG.info("审批关联行已存在，按幂等重放收口：未产生第二笔状态轴推进（uk_two_workflow_state_run 生效）");
            return ApprovalResumeOutcome.of(decision, result.approvalId(), NO_CONTINUATION, false, true, 0);
        }
        String continued = NO_CONTINUATION;
        if (writes > 0 && decision.event() == ApprovalFlowEvent.APPROVE_RELEASED) {
            String runId = continuation.continueAfterApproval(spec.tenantId(), spec.approverUserId(),
                    spec.draftId(), spec.sessionId(), associationRunId, spec.traceId());
            if (runId != null && !runId.isBlank()) {
                continued = runId;
            } else {
                // 降级装配是合法形态，但必须显形——「批准了却什么都没继续」不能只在返回值里沉默。
                LOG.warn("批准已放行但续链未产出执行标识：code=AP_FLOW_RESUME_NOT_CONTINUED，"
                        + "关联行写入={}（本臂 resumed=false）", writes);
            }
        }
        return ApprovalResumeOutcome.of(decision, result.approvalId(), continued,
                !continued.isEmpty(), false, writes);
    }

    /** 关联行标识现算：同一（租户、草稿、审批）必得同一 id，故重复恢复天然收敛为一行。 */
    public static String associationRunIdOf(String tenantId, String draftId, String approvalId) {
        String joined = String.join(WorkflowStateEventPolicy.AXIS_SEPARATOR,
                tenantId == null ? "" : tenantId, draftId == null ? "" : draftId,
                approvalId == null ? "" : approvalId);
        return ASSOCIATION_PREFIX + ToolCallLedger.sha256Hex(joined)
                .substring(0, WorkflowStateEventPolicy.KEY_BODY_LENGTH);
    }

    /**
     * 关联状态轴的三段写：{@code CREATED@APPROVAL}（带真实 draftId）→ {@code RUNNING@APPROVAL}
     * → 收口态（批准＝{@code SUCCEEDED@AUDIT}，驳回＝{@code CANCELLED@APPROVAL}）。
     *
     * <p>物理轴与判定轴<b>刻意不同形</b>：判定说「这次等待从 WAITING_APPROVAL 收口」，
     * 物理关联行是一条新行（唯一键 {@code uk_two_workflow_state_run} 一 run 一行，
     * 挂起原行此时可能已终态不可再写）。两轴都在册合法边集内，逐笔经
     * {@code WorkflowStateRecorder} 的迁移／步序／节点三闸，本件不自建任何写通路。</p>
     *
     * @return 实际生效的推进次数（建行不计，重放不计），供「重复批准不涨」断言
     */
    private int writeAssociationAxis(ResumeSpec spec, ApprovalFlowDecision decision, String runId,
                                     LocalDateTime now) {
        String key0 = WorkflowStateEventPolicy.keyOf(spec.tenantId(), runId,
                WorkflowRunState.CREATED, WorkflowRunState.CREATED, ASSOCIATION_NODE.code(),
                WorkflowStateRecorder.INITIAL_STEP);
        WorkflowStatePO row = WorkflowStateMachine.open(runId, spec.tenantId(), spec.approverUserId(),
                spec.sessionId(), spec.draftId(), ASSOCIATION_NODE, spec.traceId(), key0, now).row();
        stateRepository.insert(row);
        WorkflowStatePO step1 = WorkflowStateMachine.apply(row, WorkflowRunState.RUNNING,
                ASSOCIATION_NODE, WorkflowStateEventPolicy.keyOf(spec.tenantId(), runId,
                        WorkflowRunState.CREATED, WorkflowRunState.RUNNING,
                        ASSOCIATION_NODE.code(), row.getStepSeq() + 1), null, null,
                row.getVersion(), now).row();
        if (!stateRepository.advanceCas(step1, row.getVersion())) {
            throw new IllegalStateException("AP_FLOW_RESUME_CAS_LOST: 关联行首次推进 CAS 判负");
        }
        WorkflowRunState closing = closingState(decision);
        WorkflowNode closingNode = closing == WorkflowRunState.SUCCEEDED
                ? WorkflowNode.AUDIT : ASSOCIATION_NODE;
        WorkflowStatePO step2 = WorkflowStateMachine.apply(step1, closing, closingNode,
                WorkflowStateEventPolicy.keyOf(spec.tenantId(), runId, WorkflowRunState.RUNNING,
                        closing, closingNode.code(), step1.getStepSeq() + 1),
                closing == WorkflowRunState.FAILED
                        ? WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE : null,
                null, step1.getVersion(), now).row();
        if (!stateRepository.advanceCas(step2, step1.getVersion())) {
            throw new IllegalStateException("AP_FLOW_RESUME_CAS_LOST: 关联行收口 CAS 判负");
        }
        return 2;
    }

    /** 收口态由事件决定：批准→SUCCEEDED（必落 AUDIT，满足在册闸 1），驳回→CANCELLED。 */
    private static WorkflowRunState closingState(ApprovalFlowDecision decision) {
        if (decision.event() == ApprovalFlowEvent.APPROVE_RELEASED) {
            return WorkflowRunState.SUCCEEDED;
        }
        if (decision.event() == ApprovalFlowEvent.REJECT_CLOSED) {
            return WorkflowRunState.CANCELLED;
        }
        return null;
    }

    /** 读挂起行（一 run 一行由 {@code uk_two_workflow_state_run} 保证；缺行时回退为不可推进位）。 */
    private RowAxis readPausedRow(String pausedRunId) {
        List<WorkflowStatePO> rows = stateRepository.findByRunId(pausedRunId);
        if (rows == null || rows.isEmpty()) {
            return new RowAxis(true, WorkflowRunState.CREATED, ASSOCIATION_NODE, "");
        }
        if (rows.size() > 1) {
            throw new IllegalStateException("AP_FLOW_ROW_AMBIGUOUS: 同一 runId 读到 " + rows.size()
                    + " 行，与 uk_two_workflow_state_run 冲突，禁任选一行判定");
        }
        WorkflowStatePO row = rows.get(0);
        return new RowAxis(false, WorkflowRunState.of(row.getState()),
                WorkflowNode.valueOf(row.getCurrentNode()), row.getSessionId());
    }

    /** 挂起行的最小可读轴（缺失即 {@code missing}，禁把缺行当「已挂起」）。 */
    private record RowAxis(boolean missing, WorkflowRunState state, WorkflowNode node, String sessionId) {
    }

    private static ApprovalFlowDecision held(ApprovalFlowEvent event, WorkflowRunState from,
                                             TicketApprovalResult view, String reason) {
        return ApprovalFlowDecision.held(event, from, statusOf(view.viewStatus()), reason,
                view.effective());
    }

    /** 草稿态字符串→枚举（逐字解析，禁大小写宽容；非法值显形而非静默当成待审）。 */
    private static TicketDraftStatus statusOf(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_STATUS_FORM: 草稿态不可为空"
                    + "（在册 view/approve 必同时携带 storedStatus 与 viewStatus）");
        }
        try {
            return TicketDraftStatus.valueOf(raw);
        } catch (IllegalArgumentException unknown) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_STATUS_FORM: 草稿态不在封闭集内"
                    + "（实测长度=" + raw.length() + "）");
        }
    }
}
