package com.zl.d74.workflow.approval;

import com.zl.d74.common.ResultCode;
import com.zl.d74.tool.approval.TicketApprovalService;
import com.zl.d74.tool.approval.TicketApprovalResult;
import com.zl.d74.tool.audit.ToolCallLedger;
import com.zl.d74.tool.draft.TicketDraftStatus;
import com.zl.d74.workflow.mainline.MainlineClock;
import com.zl.d74.workflow.model.WorkflowNode;
import com.zl.d74.workflow.resume.ApprovalPreflightReader;
import com.zl.d74.workflow.resume.ApprovalResumeOutbox;
import com.zl.d74.workflow.resume.AssociationAxisExecutor;
import com.zl.d74.workflow.resume.ResumeDispatcher;
import com.zl.d74.workflow.resume.ResumeExecution;
import com.zl.d74.workflow.resume.ResumeJob;
import com.zl.d74.workflow.resume.ResumeTaskPolicy;
import com.zl.d74.workflow.resume.ResumeTaskRecord;
import com.zl.d74.workflow.resume.ResumeTaskStatus;
import com.zl.d74.workflow.state.WorkflowRunState;
import com.zl.d74.workflow.state.WorkflowStateEventPolicy;
import com.zl.d74.workflow.state.WorkflowStatePO;
import com.zl.d74.workflow.state.WorkflowStateRepository;
import com.zl.d74.tool.draft.TicketApprovalIdempotencyPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 挂起核验与审批后恢复的编排件（DEC-01 甲／DEC-03 甲／DEC-04 甲／DEC-06 甲；
 * <b>R2 起改为「前置校验 → 同事务提交 → 派发恢复」三段序</b>）。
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
 * <p><b>R2 的执行顺序（§七 第 3 段「核心调用顺序改前／改后」的代码落点）</b>：</p>
 * <ol>
 *   <li><b>改前（R1）</b>：{@code approve()} → 读挂起行 → 判定 → 写关联轴 → 续链。
 *       非法状态、越权、重复、关联不匹配<b>全都已经先写了一行审批</b>
 *       （在册对注定不生效的败方路径也落 {@code effective=false} 行，D-03）；
 *       且审批与「欠一次恢复」的承诺分处两次提交，中间退出即静默丢恢复。</li>
 *   <li><b>改后（R2）</b>：读挂起行 → {@code view()} 只读探询 ＋ 历史裁决探询 →
 *       {@link ApprovalFlowPolicy#decidePreflight}（八道写前闸）<b>拒绝即返回，
 *       一次审批写都不发生</b> → 通过后 {@link ApprovalResumeOutbox#submit}
 *       （审批 INSERT ＋ 恢复任务 INSERT 同事务）→ 未放行零后续写 →
 *       批准臂交 {@link ResumeDispatcher#dispatch}（认领 CAS → 关联轴 → 续链 → 收口态），
 *       驳回臂就地 {@link AssociationAxisExecutor#runClosing} 且<b>不建</b>恢复任务。</li>
 * </ol>
 *
 * <p><b>为什么关联轴写与续链刻意留在事务外</b>：P1-03 第 5 条要求「恢复失败不得回滚已成功的
 * 审批事实」。若把轴写并入审批事务，续链一抛就把审批一起带走，库面回到「没批准」，
 * 与人工已裁决的事实矛盾。二者边界以「审批＋任务原子、轴写＋续链可重试」为准，
 * 详述见 {@link ApprovalResumeOutbox}。</p>
 *
 * <p><b>本件绝不自动批准</b>（DEC-06 甲）：没有任何方法能在无人工裁决入参
 * （{@code decisionRaw}）的情况下推进审批轴，也不提供 {@code autoApprove} 形参位。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复；R2：审批前置校验、恢复可靠性与异常收口）
 */
public class ApprovalSuspensionService {

    private static final Logger LOG = LoggerFactory.getLogger(ApprovalSuspensionService.class);

    /** 关联状态行的建行节点（审批后续跑从 APPROVAL 起步，其后继 AUDIT 满足在册收口闸）。 */
    public static final WorkflowNode ASSOCIATION_NODE = WorkflowNode.APPROVAL;

    /** 关联标识前缀（与状态表 {@code run_id} 同形制，故不新立前缀）。 */
    public static final String ASSOCIATION_PREFIX = "WFS-";

    /** 无续链装配时的占位标识（空串＝未执行，禁写 {@code NA}／{@code null} 字面）。 */
    public static final String NO_CONTINUATION = "";

    /** 驳回臂的派发显形码（驳回没有要恢复的东西，故<b>不</b>用「任务未落库」码混淆）。 */
    public static final String REASON_RESUME_NOT_REQUIRED = "AP_FLOW_RESUME_NOT_REQUIRED";

    private final TicketApprovalService approvalService;
    private final WorkflowStateRepository stateRepository;
    private final MainlineClock clock;
    private final ApprovalContinuation continuation;
    private final ApprovalPreflightReader preflightReader;
    private final ApprovalResumeOutbox outbox;
    private final ResumeDispatcher dispatcher;
    private final AssociationAxisExecutor axisExecutor;

    /**
     * 生产装配（canonical，七参）。
     *
     * <p><b>缺件快速失败</b>：{@code outbox} 与 {@code dispatcher} 必须<b>成对</b>提供，
     * 且此时 {@code preflightReader} 不可为 null——三者缺一就无法同时满足
     * 「同事务落任务」与「写前重复探测」，静默降级会把 R2 的两条主验收变成假绿。
     * 真正的降级装配走四参构造，其结果必带
     * {@link ApprovalResumeOutcome#REASON_TASK_NOT_PERSISTED} 显形码。</p>
     */
    public ApprovalSuspensionService(TicketApprovalService approvalService,
                                     WorkflowStateRepository stateRepository,
                                     MainlineClock clock,
                                     ApprovalContinuation continuation,
                                     ApprovalPreflightReader preflightReader,
                                     ApprovalResumeOutbox outbox,
                                     ResumeDispatcher dispatcher) {
        if (approvalService == null || stateRepository == null || clock == null
                || continuation == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 审批服务、状态仓储、时钟与续链口"
                    + "四者不可为 null（时钟与续链口须显式注入，禁在方法内自取系统时间）");
        }
        if ((outbox == null) != (dispatcher == null)
                || (outbox != null && preflightReader == null)) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_WIRING: 恢复任务三件套（前置读口／同事务"
                    + "提交口／派发器）必须成对装配；只给其中一件等于批准后静默不落恢复任务");
        }
        this.approvalService = approvalService;
        this.stateRepository = stateRepository;
        this.clock = clock;
        this.continuation = continuation;
        this.preflightReader = preflightReader;
        this.outbox = outbox;
        this.dispatcher = dispatcher;
        this.axisExecutor = new AssociationAxisExecutor(stateRepository, clock, continuation);
    }

    /**
     * 降级装配（四参，R1 形制）。<b>不落恢复任务、不做写前重复探测</b>，
     * 批准臂的结果轴强制携带 {@link ApprovalResumeOutcome#REASON_TASK_NOT_PERSISTED}，
     * 使「恢复承诺没进库」在审计面显形而非静默。
     */
    public ApprovalSuspensionService(TicketApprovalService approvalService,
                                     WorkflowStateRepository stateRepository,
                                     MainlineClock clock,
                                     ApprovalContinuation continuation) {
        this(approvalService, stateRepository, clock, continuation, null, null, null);
    }

    /** 是否处于「三件套齐备」的生产装配（供装配自检与审计矩阵判读，禁业务分支滥用）。 */
    public boolean resumeTaskCapable() {
        return outbox != null && dispatcher != null && preflightReader != null;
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

        /** 在册幂等键现算（与 {@code TicketApprovalService} 同一策略件，禁第二套键形制）。 */
        public String idempotencyKey() {
            TicketDraftStatus decision = TicketApprovalIdempotencyPolicy.decisionOf(decisionRaw);
            TicketApprovalIdempotencyPolicy.validateComment(comment, decision);
            return TicketApprovalIdempotencyPolicy.keyOf(tenantId, approverUserId, draftId, decision);
        }
    }

    /**
     * 审批通过后的续链执行口（DEC-04 甲 的可测接缝）。
     *
     * <p>生产装配指向在册 {@code WorkflowMainline#run}；单元臂以桩计数，用于证明
     * 「越权／重复／过期三臂的续链调用次数不涨」——本主题最容易被写成假绿的点，
     * 恰恰是「声称恢复了但什么都没执行」。R2 起该桩还承担「空产出必须形成可持久化失败」
     * 的验收（T10），故返回值语义被 {@link AssociationAxisExecutor} 严格判读。</p>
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
     * 处理一次人工审批动作，并按判定结果恢复或收口（R2 三段序，见类注释）。
     *
     * <p><b>验收锚点</b>：非法状态／越权／关联不匹配／重复四类，
     * 本方法返回时 {@code approvalService.approve} 的调用次数<b>恒为 0</b>
     * （前置校验在写之前拒绝，禁「先写再靠后续失败补偿」）。</p>
     */
    public ApprovalResumeOutcome applyApproval(ResumeSpec spec) {
        if (spec == null) {
            throw new IllegalArgumentException("AP_FLOW_REJECT_NULL: 审批动作入参不可为 null");
        }
        // 段 1：写前置校验（零审批写）
        RowAxis axis = readPausedRow(spec.pausedRunId());
        String idempotencyKey = keyOrInvalid(spec);
        boolean argsValid = idempotencyKey != null;
        // 入参在册闸不过时不去读视图：省一次无谓 SELECT，也不给非法请求留下时序探测面。
        TicketApprovalResult view = argsValid
                ? approvalService.view(spec.tenantId(), spec.draftId(), spec.traceId(),
                        spec.requestId())
                : null;
        // 两条只读探询（零写入）：草稿是否在该租户下可见、该幂等键上是否已有裁决行。
        boolean draftVisible = true;
        boolean priorDecided = false;
        if (preflightReader != null && argsValid) {
            draftVisible = preflightReader.findVisibleDraft(spec.tenantId(), spec.draftId()) != null;
            ApprovalPreflightReader.ApprovalAxis prior =
                    preflightReader.findApprovalByKey(spec.tenantId(), idempotencyKey);
            priorDecided = prior != null && prior.decided();
        }
        ApprovalFlowDecision rejected = ApprovalFlowPolicy.decidePreflight(
                new ApprovalFlowPolicy.Preflight(spec.tenantId(), spec.draftId(), !axis.missing(),
                        axis.tenantId(), axis.state(), axis.draftId(), spec.roleAdmin(),
                        view == null ? ResultCode.APPROVAL_ARGS_INVALID : view.code(),
                        view == null || view.viewStatus() == null ? null : statusOf(view.viewStatus()),
                        draftVisible, priorDecided, argsValid));
        if (rejected != null) {
            LOG.info("审批前置校验拦截，零审批写：code={}，paused={}, viewCode={}",
                    rejected.reasonCode(), spec.pausedRunId(),
                    view == null ? "未发起（入参闸先）" : view.code().name());
            return noWriteOutcome(rejected, view);
        }
        // 段 2：同事务提交（审批行 ＋ 恢复任务行）
        ApprovalResumeOutbox.Outboxed out = submit(spec, axis);
        TicketApprovalResult result = out.result();
        ApprovalFlowDecision decision = out.decision();
        if (!decision.released()) {
            return ApprovalResumeOutcome.ofTask(decision, result.approvalId(), NO_CONTINUATION, false,
                    false, 0, ApprovalResumeOutcome.NO_TASK, null, 0, "");
        }
        String associationRunId = associationRunIdOf(spec.tenantId(), spec.draftId(),
                result.approvalId());
        // 段 3：恢复执行（批准＝派发可重试任务；驳回＝就地收口且不建任务）
        ResumeJob job = new ResumeJob(spec.tenantId(), spec.approverUserId(), spec.draftId(),
                spec.pausedRunId(), associationRunId, spec.sessionId(), result.approvalId(),
                spec.traceId());
        return decision.event() == ApprovalFlowEvent.APPROVE_RELEASED
                ? resumeApproved(decision, job, out) : rejectClosed(decision, job, result);
    }

    /** 批准放行臂：生产装配交派发器；降级装配就地执行轴写＋续链并强制显形「未落恢复任务」。 */
    private ApprovalResumeOutcome resumeApproved(ApprovalFlowDecision decision, ResumeJob job,
                                                 ApprovalResumeOutbox.Outboxed out) {
        if (dispatcher != null) {
            ResumeDispatcher.ResumeDispatchResult r = dispatcher.dispatch(job);
            // 重放口径据轴值推出，不自立标记：成功收口且零轴写＝关联行在上一次尝试里已推进完（uk 兜底）。
            boolean replayed = r.status() == ResumeTaskStatus.SUCCEEDED && r.stateAxisWrites() == 0;
            return ApprovalResumeOutcome.ofTask(decision, job.approvalId(), r.continuationRunId(),
                    r.resumed(), replayed, r.stateAxisWrites(), r.taskKey(), r.status(), r.attemptNo(),
                    r.reasonCode());
        }
        // 降级装配：无任务表可用，只能就地把一次「审批＋轴写＋续链」跑完；失败如实上抛或显形。
        try {
            ResumeExecution.ResumeRunResult run = axisExecutor.run(job);
            return ApprovalResumeOutcome.ofTask(decision, job.approvalId(), run.continuationRunId(),
                    run.resumed(), run.idempotentReplay(), run.stateAxisWrites(),
                    ApprovalResumeOutcome.NO_TASK, null, 0,
                    ApprovalResumeOutcome.REASON_TASK_NOT_PERSISTED);
        } catch (ResumeExecution.ResumeExecutionException failure) {
            LOG.warn("降级装配下续链未成：code={}，kind={}，writes={}（本臂无恢复任务可重试，"
                    + "必须改生产装配才能自愈）", failure.safeCode(), failure.kind().name(),
                    failure.axisWrites());
            return ApprovalResumeOutcome.ofTask(decision, job.approvalId(), NO_CONTINUATION, false,
                    false, failure.axisWrites(), ApprovalResumeOutcome.NO_TASK, null, 0,
                    ApprovalResumeOutcome.REASON_TASK_NOT_PERSISTED);
        }
    }

    /** 驳回臂：关联轴收口到 {@code CANCELLED@APPROVAL}，零续链、零恢复任务（驳回没有要恢复的东西）。 */
    private ApprovalResumeOutcome rejectClosed(ApprovalFlowDecision decision, ResumeJob job,
                                              TicketApprovalResult result) {
        AssociationAxisExecutor.AxisWriteResult axis = axisExecutor.runClosing(job);
        return ApprovalResumeOutcome.ofTask(decision, result.approvalId(), NO_CONTINUATION, false,
                axis.idempotentReplay(), axis.stateAxisWrites(), ApprovalResumeOutcome.NO_TASK,
                null, 0, REASON_RESUME_NOT_REQUIRED);
    }

    /**
     * 段 2 的两种落法：三件套齐备走同事务 outbox；降级装配直调在册 {@code approve}
     * （此时「恢复承诺」未入库，由结果轴的 {@code REASON_TASK_NOT_PERSISTED} 显形）。
     */
    private ApprovalResumeOutbox.Outboxed submit(ResumeSpec spec, RowAxis axis) {
        if (outbox != null) {
            try {
                return outbox.submit(spec, result -> decideAfter(spec, axis, result),
                        (result, decision) -> taskPlan(spec, axis, result, decision));
            } catch (org.springframework.transaction.UnexpectedRollbackException raced) {
                return submitConflictFallback(spec, axis, raced);
            }
        }
        TicketApprovalResult result = approvalService.approve(spec.tenantId(), spec.approverUserId(),
                spec.draftId(), spec.decisionRaw(), spec.comment(), spec.traceId(), spec.requestId());
        return new ApprovalResumeOutbox.Outboxed(result, decideAfter(spec, axis, result), null, false);
    }

    /**
     * R1-P1-2｜同键并发撞 uk 的<b>显式收口</b>（败方不得裸抛 {@code UnexpectedRollbackException}，
     * 也不得被静默吞成成功）。
     *
     * <p><b>机制</b>：两线程同幂等键同时过段 1 预判，后提交者在 {@code Writer.persist} 撞审批 uk，
     * 事务被标 rollback-only，提交点抛本异常——此刻库面<b>零残留</b>（本请求整笔回滚），等价于
     * 「从未提交」。收口次序（全部为事务外只读重查，复用在册判定，禁第二套码）：</p>
     * <ol>
     *   <li>该键重读命中生效裁决 ⇒ 按 {@code DUPLICATE_REPLAYED／REASON_IDEMPOTENT_REPLAY}
     *       携胜者决策位返回（与段 1 闸 8 同一语义面）；</li>
     *   <li>否则把重读视图交<b>在册</b> {@code decideAfter} 判定——草稿被任一途径定稿即走
     *       {@code REASON_IDEMPOTENT_REPLAY}，不可见／未生效各走在册既有码，本请求零写收口；</li>
     *   <li>仅当重读仍显示「已批准且待审位」的自相矛盾形（在册判定给放行）才抛
     *       {@code AP_FLOW_RETRYABLE_CONFLICT}——这是防御性下限：库面出现判定依据不了的形时，
     *       宁可显式声明「可安全重发」，绝不静默放行或裸抛 Spring 异常。</li>
     * </ol>
     */
    private ApprovalResumeOutbox.Outboxed submitConflictFallback(ResumeSpec spec, RowAxis axis,
            org.springframework.transaction.UnexpectedRollbackException raced) {
        TicketApprovalResult view = approvalService.view(spec.tenantId(), spec.draftId(),
                spec.traceId(), spec.requestId());
        String idempotencyKey = keyOrInvalid(spec);
        ApprovalPreflightReader.ApprovalAxis prior =
                (preflightReader == null || idempotencyKey == null) ? null
                        : preflightReader.findApprovalByKey(spec.tenantId(), idempotencyKey);
        if (prior != null && prior.decided()) {
            LOG.info("同键并发撞 uk 收口为幂等重放（本请求零写）：winnerApproval={}，注入异常={}",
                    prior.approvalId(), raced.getClass().getSimpleName());
            TicketDraftStatus winnerDecision = TicketDraftStatus.APPROVED.name().equals(prior.decision())
                    ? TicketDraftStatus.APPROVED : TicketDraftStatus.REJECTED;
            ApprovalFlowDecision replay = ApprovalFlowDecision.held(ApprovalFlowEvent.DUPLICATE_REPLAYED,
                    axis.state(), winnerDecision, ApprovalFlowPolicy.REASON_IDEMPOTENT_REPLAY, true);
            return new ApprovalResumeOutbox.Outboxed(view, replay, null, false);
        }
        // 本键无裁决，但重读视图显示草稿已被任一途径定稿（他人他键）——按在册 L251 同形收口：
        // 「非待审位＝重放」，决策位透传视图态，禁把视图当本次 approve 结果再走放行判定。
        TicketDraftStatus viewed = view != null && view.viewStatus() != null
                ? statusOf(view.viewStatus()) : null;
        TicketDraftStatus stored = view != null && view.storedStatus() != null
                ? statusOf(view.storedStatus()) : null;
        if (viewed != null && viewed != TicketDraftStatus.PENDING_APPROVAL) {
            LOG.info("同键并发撞 uk 收口为定稿位移（本请求零写）：draft 现位={}（他键已定稿）",
                    viewed.name());
            ApprovalFlowDecision shifted = ApprovalFlowDecision.held(ApprovalFlowEvent.DUPLICATE_REPLAYED,
                    axis.state(), viewed, ApprovalFlowPolicy.REASON_IDEMPOTENT_REPLAY, true);
            return new ApprovalResumeOutbox.Outboxed(view, shifted, null, false);
        }
        if (stored != null && stored != TicketDraftStatus.PENDING_APPROVAL) {
            LOG.info("同键并发撞 uk 收口为库面定稿位移（本请求零写）：stored={}", stored.name());
            ApprovalFlowDecision shifted = ApprovalFlowDecision.held(ApprovalFlowEvent.DUPLICATE_REPLAYED,
                    axis.state(), stored, ApprovalFlowPolicy.REASON_IDEMPOTENT_REPLAY, true);
            return new ApprovalResumeOutbox.Outboxed(view, shifted, null, false);
        }
        // 仍待审——交在册判定对重读视图定形（不可见／未生效各走在册既有码；轴重读为当前位）。
        RowAxis now = readPausedRow(spec.pausedRunId());
        ApprovalFlowDecision settled = decideAfter(spec, now, view);
        if (!settled.released()) {
            LOG.info("同键并发撞 uk 收口为在册位移判定（本请求零写）：code={}", settled.reasonCode());
            return new ApprovalResumeOutbox.Outboxed(view, settled, null, false);
        }
        throw new IllegalStateException("AP_FLOW_RETRYABLE_CONFLICT: 同键并发撞 uk 后重读仍呈"
                + "「放行且无裁决」矛盾形（防御下限，库面理论上不可达），本请求可安全重发；paused="
                + spec.pausedRunId());
    }

    /**
     * 恢复任务计划（P1-02 第 4、7、10 条）。
     *
     * <p><b>只有 {@code APPROVE_RELEASED} 才建任务</b>：驳回是业务终局，未放行族根本没有
     * 待恢复的事实。任务键由 {@code (tenantId, draftId, approvalId)} 确定性派生，
     * 故同一次审批被重复提交时 {@code insertIfAbsent} 必然命中同一行——
     * 「重复消费」与「进程重启后再来一次」共用同一条幂等通路。</p>
     */
    private ResumeTaskRecord taskPlan(ResumeSpec spec, RowAxis axis, TicketApprovalResult result,
                                      ApprovalFlowDecision decision) {
        if (decision.event() != ApprovalFlowEvent.APPROVE_RELEASED) {
            return null;
        }
        LocalDateTime now = clock.now();
        return new ResumeTaskRecord(
                ResumeTaskPolicy.taskKeyOf(spec.tenantId(), spec.draftId(), result.approvalId()),
                spec.tenantId(), result.approvalId(), spec.draftId(), spec.pausedRunId(),
                associationRunIdOf(spec.tenantId(), spec.draftId(), result.approvalId()),
                spec.sessionId(), ResumeTaskStatus.PENDING, 0,
                outbox == null ? ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS : outbox.maxAttempts(),
                0, now, null, null, "", "", spec.traceId(), now, now);
    }

    /** 审批返回后的判定（R1 四闸序原样保留；本代只在它<b>之前</b>多加了写前八闸）。 */
    private ApprovalFlowDecision decideAfter(ResumeSpec spec, RowAxis axis,
                                             TicketApprovalResult result) {
        if (result.storedStatus() == null || result.viewStatus() == null) {
            // 在册有三类返回<b>不回填草稿态</b>（4042 草稿不可见、4003 入参闸、5003 审计 fail-closed，
            // 见 TicketApprovalService 的 result(...) 形参位）。此时不得凭空补一个态去判定：
            // 裁决未生效 ⇒ 草稿在库面上仍是待审，本代按保守视图收口，零状态轴写、零续链调用。
            if (result.code() == ResultCode.APPROVAL_DRAFT_NOT_FOUND) {
                return ApprovalFlowDecision.held(ApprovalFlowEvent.DENIED_FORBIDDEN, axis.state(),
                        TicketDraftStatus.PENDING_APPROVAL, ApprovalFlowPolicy.REASON_DRAFT_INVISIBLE,
                        false);
            }
            return ApprovalFlowDecision.held(ApprovalFlowEvent.RESUME_FAILED, axis.state(),
                    TicketDraftStatus.PENDING_APPROVAL, ApprovalFlowPolicy.REASON_NOT_EFFECTIVE, false);
        }
        ApprovalFlowContext ctx = new ApprovalFlowContext(spec.tenantId(), spec.approverUserId(),
                spec.roleAdmin(), spec.draftId(), spec.pausedRunId(), spec.sessionId(), result.code(),
                result.effective(), statusOf(result.storedStatus()), statusOf(result.viewStatus()),
                axis.state(), axis.node());
        return ApprovalFlowPolicy.decide(ctx);
    }

    /** 未放行结果的公共形态（零审批写、零状态轴写、零恢复承诺；{@code view} 可空＝未发起读视图）。 */
    private static ApprovalResumeOutcome noWriteOutcome(ApprovalFlowDecision decision,
                                                        TicketApprovalResult view) {
        String approvalId = view == null || view.approvalId() == null ? "" : view.approvalId();
        return ApprovalResumeOutcome.ofTask(decision, approvalId, NO_CONTINUATION, false, false, 0,
                ApprovalResumeOutcome.NO_TASK, null, 0, "");
    }

    /** 幂等键现算（在册闸）：任一入参过不了在册闸即 {@code null}，交前置判定收口为「入参非法」。 */
    private static String keyOrInvalid(ResumeSpec spec) {
        try {
            return spec.idempotencyKey();
        } catch (RuntimeException invalidArgs) {
            LOG.info("审批入参未过在册闸，前置拒绝（零审批写）：{}", invalidArgs.getMessage());
            return null;
        }
    }

    /** 关联行标识现算：同一（租户、草稿、审批）必得同一 id，故重复恢复天然收敛为一行。 */
    public static String associationRunIdOf(String tenantId, String draftId, String approvalId) {
        String joined = String.join(WorkflowStateEventPolicy.AXIS_SEPARATOR,
                tenantId == null ? "" : tenantId, draftId == null ? "" : draftId,
                approvalId == null ? "" : approvalId);
        return ASSOCIATION_PREFIX + ToolCallLedger.sha256Hex(joined)
                .substring(0, WorkflowStateEventPolicy.KEY_BODY_LENGTH);
    }

    /** 读挂起行（一 run 一行由 {@code uk_two_workflow_state_run} 保证；缺行时回退为不可推进位）。 */
    private RowAxis readPausedRow(String pausedRunId) {
        List<WorkflowStatePO> rows = stateRepository.findByRunId(pausedRunId);
        if (rows == null || rows.isEmpty()) {
            return new RowAxis(true, WorkflowRunState.CREATED, ASSOCIATION_NODE, "", "", "");
        }
        if (rows.size() > 1) {
            throw new IllegalStateException("AP_FLOW_ROW_AMBIGUOUS: 同一 runId 读到 " + rows.size()
                    + " 行，与 uk_two_workflow_state_run 冲突，禁任选一行判定");
        }
        WorkflowStatePO row = rows.get(0);
        return new RowAxis(false, WorkflowRunState.of(row.getState()),
                WorkflowNode.valueOf(row.getCurrentNode()),
                row.getSessionId() == null ? "" : row.getSessionId(),
                row.getTenantId() == null ? "" : row.getTenantId(),
                row.getDraftId() == null ? "" : row.getDraftId());
    }

    /**
     * 挂起行的最小可读轴（缺失即 {@code missing}，禁把缺行当「已挂起」）。
     *
     * <p><b>R2 扩两轴</b>：{@code tenantId} 与 {@code draftId}。前者是 T15 的唯一落点——
     * 在册 {@code WorkflowStateRepository#findByRunId} 端口<b>没有</b>租户谓词（D65 冻结签名，
     * 本代不改），故跨租户读取只能在服务侧比对回读行的租户；后者支撑「挂起记录与 Workflow
     * 记录一致」校验：主链挂起行的 {@code draft_id} 由 {@code open()} 传入、{@code advance}
     * 只复制，实测本仓主链当前写空串，故判定设计为「非空必全等，空则退到草稿绑定轴」
     * （见 {@link ApprovalFlowPolicy.Preflight#draftAxiallyBound()}）。</p>
     */
    private record RowAxis(boolean missing, WorkflowRunState state, WorkflowNode node,
                           String sessionId, String tenantId, String draftId) {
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
