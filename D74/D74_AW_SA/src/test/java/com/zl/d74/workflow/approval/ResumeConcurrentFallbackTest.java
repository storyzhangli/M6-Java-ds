package com.zl.d74.workflow.approval;

import com.zl.d74.access.AuthContext;
import com.zl.d74.access.AuthContextHolder;
import com.zl.d74.common.ResultCode;
import com.zl.d74.tool.approval.TicketApprovalService;
import com.zl.d74.tool.approval.TicketApprovalResult;
import com.zl.d74.tool.draft.TicketDraftStatus;
import com.zl.d74.workflow.model.WorkflowNode;
import com.zl.d74.workflow.resume.ApprovalPreflightReader;
import com.zl.d74.workflow.resume.ApprovalResumeOutbox;
import com.zl.d74.workflow.resume.AssociationAxisExecutor;
import com.zl.d74.workflow.resume.ResumeDispatcher;
import com.zl.d74.workflow.resume.ResumeTaskPolicy;
import com.zl.d74.workflow.resume.ResumeTaskRecord;
import com.zl.d74.workflow.resume.ResumeTaskRepository;
import com.zl.d74.workflow.resume.ResumeTaskStatus;
import com.zl.d74.workflow.state.WorkflowRunState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionOperations;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RF 族｜同键并发撞 uk 的<b>异常收口</b>（整改任务书 R1-P1-2：不得裸抛、不得静默吞）。
 *
 * <p>注入面：真实 {@link ApprovalResumeOutbox} ＋ 自定义 {@link TransactionOperations}——
 * 事务体照常执行（fake 写内存可观察），提交点抛真 {@link UnexpectedRollbackException}，
 * 与库面「rollback-only 事务在 commit 抛穿」同形。读口二段翻转（段 1 预判必 miss、
 * 撞后重读命中）保证断言打的是 <b>fallback 路径</b>而非段 1 闸 8——两形语义面相同
 * 而路径不同，本族锁路径。</p>
 */
@DisplayName("RF 族｜同键并发 UnexpectedRollbackException 收口（重放／在册位移／防御下限）")
class ResumeConcurrentFallbackTest {

    private static final String WINNER_APPROVAL = "AP-" + "a3".repeat(12);

    private ApprovalFlowFixtures.FakeStateRepository states;

    private R3Tasks tasks;

    private R3Reader reader;

    private ApprovalResumeReliabilityTest.FakeClock clock;

    private AtomicInteger approveCalls;

    @BeforeEach
    void reset() {
        states = new ApprovalFlowFixtures.FakeStateRepository();
        states.seed(ApprovalFlowFixtures.stateRow(ApprovalFlowFixtures.PAUSED_RUN,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT, "", 5, 4,
                "WS-" + "ee".repeat(16)));
        tasks = new R3Tasks();
        reader = new R3Reader();
        clock = new ApprovalResumeReliabilityTest.FakeClock();
        approveCalls = new AtomicInteger();
        AuthContextHolder.restore(new AuthContext(ApprovalFlowFixtures.APPROVER,
                ApprovalFlowFixtures.TENANT, "dept-r3", java.util.Set.of(),
                AuthContext.ROLE_ADMIN));
    }

    @AfterEach
    void clear() {
        AuthContextHolder.clear();
    }

    /** 段 1 预判 miss、撞后重读命中生效批准 ⇒ fallback 重放形态携胜者审批号，零派发零认领。 */
    @Test
    @DisplayName("RF-01 重放命中：fallback 返回 DUPLICATE_REPLAYED（approved 胜者），败方零认领零派发")
    void fallbackReturnsReplayWhenWinnerCommitted() {
        reader.flipAfterFirstRead = new ApprovalPreflightReader.ApprovalAxis(WINNER_APPROVAL,
                "APPROVED", true, false);
        ApprovalResumeOutcome out = racing(true).applyApproval(spec("APPROVED", "同意派单"));
        assertEquals(ApprovalFlowEvent.DUPLICATE_REPLAYED, out.event(), "实=" + out.machineCode());
        assertEquals(WINNER_APPROVAL, out.approvalId(), "重放形态必须回带胜者审批号（既有结果）");
        assertFalse(out.decision().released(), "统计口径：败方判定放行位（必须 false）");
        assertFalse(out.resumed(), "统计口径：败方续链位（必须 false）");
        assertEquals(ApprovalResumeOutcome.NO_TASK, out.taskKey(), "统计口径：败方任务轴（重放不携任务）");
        assertEquals(0, tasks.findByKeyCalls, "统计口径：败方派发触达数（收口后不得进段 3）");
        assertEquals(0, tasks.claimCalls, "统计口径：败方认领触达数（必须 0）");
        // 路径自证：段 1 首读必须 miss（否则本臂测的是闸 8 而非 fallback）。
        assertEquals(2, reader.approvalReads, "统计口径：重读次数（段 1 一次 miss＋fallback 一次）");
    }

    /** 胜者为驳回裁决 ⇒ 重放决策位透传 REJECTED（禁洗成 APPROVED）。 */
    @Test
    @DisplayName("RF-02 重放命中（驳回胜者）：decision.draftStatus 透传 REJECTED")
    void fallbackCarriesWinnerRejectedDecision() {
        reader.flipAfterFirstRead = new ApprovalPreflightReader.ApprovalAxis(WINNER_APPROVAL,
                "REJECTED", true, false);
        ApprovalResumeOutcome out = racing(true).applyApproval(spec("APPROVED", "同意派单"));
        assertEquals(ApprovalFlowEvent.DUPLICATE_REPLAYED, out.event(), "实=" + out.machineCode());
        assertEquals(TicketDraftStatus.REJECTED, out.decision().draftStatus(),
                "统计口径：重放形态决策位（必须透传胜者 REJECTED）");
        assertEquals(ApprovalFlowPolicy.REASON_IDEMPOTENT_REPLAY, out.decision().reasonCode());
    }

    /** 本键无裁决但草稿已定稿（他人他键批准）⇒ 交在册 decideAfter 收口为 REPLAY 位移形，不抛。 */
    @Test
    @DisplayName("RF-03 他键定稿位移：view=APPROVED 且本键无裁决——在册判定收口，不裸抛")
    void fallbackMapsShiftedDraftToReplayShape() {
        reader.flipAfterFirstRead = null; // 本键恒无裁决
        ApprovalResumeOutcome out = racing(true).applyApproval(spec("APPROVED", "同意派单"));
        assertNotNull(out.decision(), "位移臂必须返回判定（禁 null 静默）");
        assertFalse(out.decision().released(),
                "统计口径：位移臂放行位（实=" + out.machineCode() + "）");
        assertFalse(out.resumed());
        assertEquals(ApprovalResumeOutcome.NO_TASK, out.taskKey());
        assertFalse(out.decision().reasonCode().isEmpty(), "位移臂必须留机读原因码");
        assertEquals(WINNER_APPROVAL, out.approvalId(), "位移臂应回带视图中的定稿审批号");
    }

    /** 双回滚窄窗（重读仍待审）⇒ 在册 NOT_EFFECTIVE/位移形态收口；全程无 Spring 异常透穿。 */
    @Test
    @DisplayName("RF-04 双回滚窄窗：收口为未生效在册形态（无 UnexpectedRollback 透穿、无静默放行）")
    void fallbackKeepsPendingWindowInRegisteredShape() {
        reader.flipAfterFirstRead = null;
        ApprovalResumeOutcome out = assertDoesNotThrow(
                () -> racing(false).applyApproval(spec("APPROVED", "同意派单")));
        assertFalse(out.decision().released(), "统计口径：窄窗臂放行位（必须 false——未定稿不得放行）");
        assertFalse(out.resumed());
        assertEquals(ApprovalResumeOutcome.NO_TASK, out.taskKey());
    }

    /** 直通装配（无事务口）不触收口路径——驳回臂在册语义零变化（D67 契约不洗）。 */
    @Test
    @DisplayName("RF-05 直通装配零变化：无事务口 outbox 不进入 catch（驳回臂走 REJECT_CLOSED）")
    void passthroughOutboxKeepsLegacyBehaviour() {
        TicketApprovalService approval = ApprovalFlowFixtures.approval(
                ApprovalFlowFixtures.result(ResultCode.SUCCESS, WINNER_APPROVAL,
                        TicketDraftStatus.REJECTED, TicketDraftStatus.REJECTED, true),
                ApprovalFlowFixtures.result(ResultCode.SUCCESS, null,
                        TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL, false),
                approveCalls, new AtomicInteger());
        ApprovalResumeOutbox direct = new ApprovalResumeOutbox(approval, tasks, clock,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS);
        ApprovalResumeOutcome out = assemble(approval, direct).applyApproval(
                spec("REJECTED", "证据不足，驳回"));
        assertEquals(ApprovalFlowEvent.REJECT_CLOSED, out.event(), "直通臂在册驳回语义不变");
        assertEquals(1, approveCalls.get(), "统计口径：直通臂 approve 调用数（恰 1）");
        assertFalse(out.resumed(), "统计口径：驳回臂续链位（必须 false）");
    }

    // ==================== 装配 ====================

    /**
     * @param viewApproved 重读视图形态：true＝胜者批准后视图（APPROVED）；false＝仍待审（双回滚窄窗）
     */
    private ApprovalSuspensionService racing(boolean viewApproved) {
        TicketApprovalResult viewResult = viewApproved
                ? ApprovalFlowFixtures.result(ResultCode.SUCCESS, WINNER_APPROVAL,
                        TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true)
                : ApprovalFlowFixtures.result(ResultCode.SUCCESS, null,
                        TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL, false);
        TicketApprovalService approval = ApprovalFlowFixtures.approval(
                ApprovalFlowFixtures.result(ResultCode.SUCCESS, WINNER_APPROVAL,
                        TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true),
                viewResult, approveCalls, new AtomicInteger());
        // 注入形：事务体照常执行（写发生后再抛＝与库面同序），提交点抛真 UnexpectedRollbackException。
        TransactionOperations racingTx = new TransactionOperations() {
            @Override
            public <T> T execute(org.springframework.transaction.support.TransactionCallback<T> action) {
                action.doInTransaction(null);
                throw new UnexpectedRollbackException("注入：同键并发撞 uk，事务已标 rollback-only");
            }
        };
        ApprovalResumeOutbox outbox = new ApprovalResumeOutbox(approval, tasks, clock,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, racingTx);
        return assemble(approval, outbox);
    }

    private ApprovalSuspensionService assemble(TicketApprovalService approval,
                                               ApprovalResumeOutbox outbox) {
        ApprovalSuspensionService.ApprovalContinuation continuation =
                (tenantId, userId, draftId, sessionId, associationRunId, traceId) -> {
                    throw new AssertionError("RF 族败方不得触续链");
                };
        ResumeDispatcher dispatcher = new ResumeDispatcher(tasks,
                new AssociationAxisExecutor(states, clock, continuation), clock);
        return new ApprovalSuspensionService(approval, states, clock, continuation, reader,
                outbox, dispatcher);
    }

    private static ApprovalSuspensionService.ResumeSpec spec(String decisionRaw, String comment) {
        return new ApprovalSuspensionService.ResumeSpec(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.APPROVER, true, ApprovalFlowFixtures.DRAFT,
                ApprovalFlowFixtures.PAUSED_RUN, ApprovalFlowFixtures.SESSION, decisionRaw, comment,
                "TRC-D74-R3", "REQ-D74-R3");
    }

    /** 二段翻转读口：首读恒 miss（段 1 放行触写），撞后重读返回 flip 值——锁 fallback 路径。 */
    static final class R3Reader implements ApprovalPreflightReader {

        ApprovalPreflightReader.ApprovalAxis flipAfterFirstRead;

        int approvalReads;

        @Override
        public DraftAxis findVisibleDraft(String tenantId, String draftId) {
            return new DraftAxis(tenantId, ApprovalFlowFixtures.REQUESTER,
                    TicketDraftStatus.PENDING_APPROVAL.name(), LocalDateTime.now(ZoneOffset.UTC));
        }

        @Override
        public ApprovalAxis findApprovalByKey(String tenantId, String idempotencyKey) {
            approvalReads++;
            return approvalReads == 1 ? null : flipAfterFirstRead;
        }
    }

    /** 任务仓储替身：触达计数（败方必须全零）。 */
    static final class R3Tasks implements ResumeTaskRepository {

        int claimCalls;

        int findByKeyCalls;

        @Override
        public boolean insertIfAbsent(ResumeTaskRecord task) {
            return true;
        }

        @Override
        public ResumeTaskRecord findByKey(String taskKey) {
            findByKeyCalls++;
            return null;
        }

        @Override
        public List<ResumeTaskRecord> findByDraft(String tenantId, String draftId) {
            return List.of();
        }

        @Override
        public boolean claim(String taskKey, int expectedVersion, int expectedAttemptNo,
                             LocalDateTime claimedAt) {
            claimCalls++;
            return false;
        }

        @Override
        public boolean transition(String taskKey, ResumeTaskStatus from, ResumeTaskStatus to,
                                  int expectedVersion, LocalDateTime at, LocalDateTime nextAttemptAt,
                                  String errorCode, String errorSummary) {
            return false;
        }

        @Override
        public int reclaimStale(LocalDateTime leaseDeadline, LocalDateTime at, String errorCode,
                                String errorSummary, int limit) {
            return 0;
        }

        @Override
        public List<ResumeTaskRecord> findDue(LocalDateTime now, int limit) {
            return List.of();
        }

        @Override
        public long countByTenantAndStatus(String tenantId, ResumeTaskStatus status) {
            return 0;
        }
    }
}
