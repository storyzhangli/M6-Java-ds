package com.zl.d69.workflow.approval;

import com.zl.d69.common.ResultCode;
import com.zl.d69.tool.approval.TicketApprovalResult;
import com.zl.d69.tool.approval.TicketApprovalService;
import com.zl.d69.tool.draft.TicketDraftStatus;
import com.zl.d69.workflow.mainline.MainlineClock;
import com.zl.d69.workflow.model.WorkflowNode;
import com.zl.d69.workflow.resume.ApprovalPreflightReader;
import com.zl.d69.workflow.resume.ApprovalResumeOutbox;
import com.zl.d69.workflow.resume.AssociationAxisExecutor;
import com.zl.d69.workflow.resume.ResumeDispatcher;
import com.zl.d69.workflow.resume.ResumeJob;
import com.zl.d69.workflow.resume.ResumeTaskPolicy;
import com.zl.d69.workflow.resume.ResumeTaskRecord;
import com.zl.d69.workflow.resume.ResumeTaskRepository;
import com.zl.d69.workflow.resume.ResumeTaskStatus;
import com.zl.d69.workflow.state.WorkflowRunState;
import com.zl.d69.workflow.state.WorkflowStateEventPolicy;
import com.zl.d69.workflow.state.WorkflowStatePO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AR 族｜R2 恢复链路可靠性（canonical 装配：前置校验 → 同事务落任务 → 认领 → 执行 → 收口）。
 *
 * <p><b>与 AS／AB 族的分工</b>：AS／AB 用 R1 的四参降级装配，回答「判定与调用计数对不对」；
 * 本族把三件套（前置读口／同事务提交口／派发器）全部接上，回答任务书 P1-02／P1-03 的验收：
 * <b>恢复任务是否真的可查、可重试、可幂等、可终止</b>。</p>
 *
 * <p><b>验证边界（不写清就是假绿）</b>：</p>
 * <ol>
 *   <li>{@code ApprovalResumeOutbox#submit} 的 {@code @Transactional} 在无容器的单元臂里
 *       <b>不生效</b>，故本族只证「审批写与任务写的调用顺序与次数」，
 *       <b>不证</b>原子性——原子性、唯一键与真实 CAS 行为由 boot 真库臂取证；</li>
 *   <li>{@link FakeTasks} 是 {@code MybatisResumeTaskRepository} 四条谓词的<b>逐条镜像</b>
 *       （镜像清单见该类注释），镜像与真库的任何差异登记风险清单，不以替身结论冒充库面结论；</li>
 *   <li>续链口仍是桩，<b>真跑 D66 主链</b>只出现在 boot 臂（用户裁决 Q3＝甲）。</li>
 * </ol>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
@DisplayName("AR 族｜恢复任务同事务落盘、认领、重试与终止")
class ApprovalResumeReliabilityTest {

    private static final String APPROVAL_ID = "AP-" + "b1".repeat(12);

    private static final String OTHER_APPROVAL_ID = "AP-" + "c9".repeat(12);

    private static final String ASSOCIATION_RUN =
            ApprovalSuspensionService.associationRunIdOf(ApprovalFlowFixtures.TENANT,
                    ApprovalFlowFixtures.DRAFT, APPROVAL_ID);

    private static final String CONTINUED_RUN = "WFS-" + "77".repeat(16);

    private ApprovalFlowFixtures.FakeStateRepository states;

    private FakeTasks tasks;

    private FakeReader reader;

    private FakeClock clock;

    private AtomicInteger approveCalls;

    private AtomicInteger viewCalls;

    private AtomicInteger continuationCalls;

    private ResumeDispatcher dispatcher;

    @BeforeEach
    void reset() {
        states = new ApprovalFlowFixtures.FakeStateRepository();
        states.seed(ApprovalFlowFixtures.stateRow(ApprovalFlowFixtures.PAUSED_RUN,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT, "", 5, 4,
                "WS-" + "ee".repeat(16)));
        tasks = new FakeTasks();
        reader = new FakeReader();
        clock = new FakeClock();
        approveCalls = new AtomicInteger();
        viewCalls = new AtomicInteger();
        continuationCalls = new AtomicInteger();
    }

    private TicketApprovalResult approved() {
        return ApprovalFlowFixtures.result(ResultCode.SUCCESS, APPROVAL_ID,
                TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true);
    }

    private TicketApprovalResult rejected() {
        return ApprovalFlowFixtures.result(ResultCode.SUCCESS, APPROVAL_ID,
                TicketDraftStatus.REJECTED, TicketDraftStatus.REJECTED, true);
    }

    private TicketApprovalResult pendingView() {
        return ApprovalFlowFixtures.result(ResultCode.SUCCESS, null,
                TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL, false);
    }

    /**
     * 装配一台 canonical 服务（同一次构造只建一个派发器，赋给字段供重试臂复用）。
     *
     * @param returns 续链返回值（空串＝空产出臂）
     * @param throwsFailure 续链抛出的异常（{@code null}＝不抛）
     * @param maxAttempts 恢复任务尝试上限快照
     * @param approveResult 在册审批替身的返回（默认批准生效）
     */
    private ApprovalSuspensionService canonical(String returns, RuntimeException throwsFailure,
                                                int maxAttempts, TicketApprovalResult approveResult) {
        TicketApprovalService approval = ApprovalFlowFixtures.approval(
                approveResult == null ? approved() : approveResult, pendingView(), approveCalls,
                viewCalls);
        ApprovalSuspensionService.ApprovalContinuation continuation =
                (tenantId, userId, draftId, sessionId, associationRunId, traceId) -> {
                    continuationCalls.incrementAndGet();
                    if (throwsFailure != null) {
                        throw throwsFailure;
                    }
                    return returns;
                };
        dispatcher = new ResumeDispatcher(tasks,
                new AssociationAxisExecutor(states, clock, continuation), clock);
        return new ApprovalSuspensionService(approval, states, clock, continuation, reader,
                new ApprovalResumeOutbox(approval, tasks, clock, maxAttempts), dispatcher);
    }

    private static ApprovalSuspensionService.ResumeSpec spec(String decisionRaw, String comment) {
        return new ApprovalSuspensionService.ResumeSpec(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.APPROVER, true, ApprovalFlowFixtures.DRAFT,
                ApprovalFlowFixtures.PAUSED_RUN, ApprovalFlowFixtures.SESSION, decisionRaw, comment,
                "TRC-D69-0001", "REQ-D69-0001");
    }

    /** AR-01 批准臂：审批与恢复任务同批落盘、任务可查、派发后收口 SUCCEEDED（T07）。 */
    @Test
    @DisplayName("AR-01 批准放行：恢复任务与审批同批落盘且可查询，派发后 SUCCEEDED（T07）")
    void approvePersistsQueryableResumeTask() {
        ApprovalResumeOutcome out = canonical(CONTINUED_RUN, null,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, null).applyApproval(spec("APPROVED", "同意派单"));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, out.event());
        String taskKey = ResumeTaskPolicy.taskKeyOf(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.DRAFT, APPROVAL_ID);
        assertEquals(taskKey, out.taskKey(), "统计口径：结果轴任务键与确定性派生值是否同值");
        assertEquals(ResumeTaskStatus.SUCCEEDED, out.taskStatus());
        assertEquals(1, out.resumeAttemptNo());
        assertEquals("", out.dispatchReason(), "统计口径：成功派发不应留原因码");
        assertEquals(2, out.stateAxisWrites(), "统计口径：关联轴推进次数（CREATED→RUNNING→SUCCEEDED）");
        assertEquals(1, tasks.insertHits, "统计口径：恢复任务建行数（与审批同批）");
        ResumeTaskRecord stored = tasks.findByKey(taskKey);
        assertNotNull(stored, "审批成功后必须存在可查询的恢复任务（P1-02 验收原句）");
        assertEquals(APPROVAL_ID, stored.approvalId());
        assertEquals(ApprovalFlowFixtures.DRAFT, stored.draftId());
        assertEquals(ApprovalFlowFixtures.PAUSED_RUN, stored.pausedRunId());
        assertEquals(ASSOCIATION_RUN, stored.resumeRunId());
        assertEquals(ApprovalFlowFixtures.TENANT, stored.tenantId());
        assertEquals(ApprovalFlowFixtures.SESSION, stored.sessionId());
        assertEquals(1, stored.attemptNo(), "统计口径：认领后的已试次数");
        assertEquals(2, stored.version(), "统计口径：claim＋transition 各推一次版本");
        assertNull(stored.nextAttemptAt(), "成功行不得再排重试");
        assertNotNull(stored.finishedAt());
        assertEquals(1, approveCalls.get(), "统计口径：合法臂的审批入口调用数");
        assertEquals(1, continuationCalls.get());
        assertTrue(out.resumed());
        assertFalse(out.taskNotPersisted(), "canonical 装配不得显形「任务未落库」");
        assertEquals(1, reader.approvalLookups, "统计口径：写前重复探测的读库次数（恰 1 次）");
        assertEquals(1, reader.draftLookups, "统计口径：草稿可见性探询次数（恰 1 次）");
    }

    /** AR-02 重复消费：已 SUCCEEDED 的任务再派发判 RS_ALREADY_SUCCEEDED，审批与轴写均不涨（T08／T12）。 */
    @Test
    @DisplayName("AR-02 重复消费：再派发判 RS_ALREADY_SUCCEEDED，审批入口、轴写与续链计数全不涨（T08＋T12）")
    void repeatedConsumptionDoesNotReApprove() {
        ApprovalSuspensionService service = canonical(CONTINUED_RUN, null,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, null);
        service.applyApproval(spec("APPROVED", "同意派单"));
        ResumeTaskRecord task = tasks.findByKey(ResumeTaskPolicy.taskKeyOf(
                ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.DRAFT, APPROVAL_ID));
        int approvalsBefore = approveCalls.get();
        int continuationsBefore = continuationCalls.get();
        int casBefore = states.casApplied;
        ResumeDispatcher.ResumeDispatchResult again =
                dispatcher.dispatch(ResumeDispatcher.jobOf(task, ApprovalFlowFixtures.APPROVER));
        assertEquals(ResumeTaskStatus.SUCCEEDED, again.status());
        assertEquals(ResumeDispatcher.REASON_ALREADY_SUCCEEDED, again.reasonCode());
        assertEquals(0, again.stateAxisWrites(), "统计口径：重复消费的轴写次数（应为 0）");
        assertEquals("", again.continuationRunId(), "重复消费不得再产出续链标识");
        assertEquals(approvalsBefore, approveCalls.get(),
                "统计口径：重复消费后的审批入口调用数（派发器结构上不依赖审批服务，故恒不涨）");
        assertEquals(continuationsBefore, continuationCalls.get());
        assertEquals(casBefore, states.casApplied);
        assertEquals(2, tasks.findByKey(task.taskKey()).version(), "统计口径：重复消费后任务行版本（不改写）");
    }

    /** AR-03 写前重复探测：同键已有裁决 ⇒ 审批入口 0、任务不落（T06 单元面）。 */
    @Test
    @DisplayName("AR-03 同幂等键已有裁决：判 DUPLICATE，审批入口 0、任务建行 0、关联行建行 0（T06）")
    void priorDecisionBlocksBeforeWrite() {
        reader.priorApprovalId = "AP-" + "98".repeat(12);
        ApprovalResumeOutcome out = canonical(CONTINUED_RUN, null,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, null).applyApproval(spec("APPROVED", "同意派单"));
        assertEquals(ApprovalFlowEvent.DUPLICATE_REPLAYED, out.event());
        assertEquals(ApprovalFlowPolicy.REASON_IDEMPOTENT_REPLAY, out.decision().reasonCode());
        assertEquals(0, approveCalls.get(), "统计口径：重复臂的审批入口调用数（R2 必须为 0）");
        assertEquals(0, tasks.insertHits, "统计口径：重复臂的恢复任务建行数");
        assertEquals(0, states.insertCount, "统计口径：重复臂的关联行建行数");
        assertEquals(0, continuationCalls.get());
        assertEquals(ApprovalResumeOutcome.NO_TASK, out.taskKey());
        assertEquals(1, reader.approvalLookups, "统计口径：写前重复探测的读库次数（恰 1 次）");
    }

    /** AR-04 空产出：形成可持久化失败事实而非沉默，且不回滚已成功的审批（T10）。 */
    @Test
    @DisplayName("AR-04 续链返回空值：任务落 FAILED＋AP_FLOW_RESUME_NOT_CONTINUED，审批事实不回滚（T10）")
    void blankContinuationBecomesPersistedFailure() {
        ApprovalResumeOutcome out = canonical(ApprovalSuspensionService.NO_CONTINUATION, null,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, null).applyApproval(spec("APPROVED", "同意派单"));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, out.event(), "放行判定不因续链失败而改");
        assertEquals(ApprovalFlowEvent.RESUME_FAILED, out.terminalEvent(),
                "统计口径：收口事件（批准放行却未续链必须显形为失败，禁「审批成功且恢复成功」）");
        assertFalse(out.resumed());
        ResumeTaskRecord task = tasks.findByKey(out.taskKey());
        assertEquals(ResumeTaskStatus.FAILED, task.status());
        assertEquals("AP_FLOW_RESUME_NOT_CONTINUED", task.lastErrorCode());
        assertFalse(task.lastErrorSummary().isEmpty(), "失败必须留安全摘要（P1-03 第 4 条）");
        assertNotNull(task.nextAttemptAt(), "FAILED 是可重试态，必须排下次尝试");
        assertNull(task.finishedAt(), "FAILED 落收口时刻会让扫描器永久取不到它");
        assertEquals(1, task.attemptNo());
        assertEquals(1, approveCalls.get(), "统计口径：恢复失败后的审批入口调用数（仍为 1，不回滚）");
        assertEquals(1, tasks.transitionCalls);
        assertTrue(out.machineCode().contains("taskStatus=FAILED"), "实=" + out.machineCode());
    }

    /** AR-05 抛异常：按可重试族失败并取退避阶梯第一档，摘要不外泄堆栈（T11）。 */
    @Test
    @DisplayName("AR-05 续链抛异常：任务 FAILED 且 next_attempt_at 按退避阶梯排定，摘要无堆栈原文（T11）")
    void runtimeFailureIsRetriedWithBackoff() {
        ApprovalResumeOutcome out = canonical(null, new RuntimeException("下游设备服务暂时不可用"),
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, null).applyApproval(spec("APPROVED", "同意派单"));
        assertFalse(out.resumed());
        ResumeTaskRecord task = tasks.findByKey(out.taskKey());
        assertEquals(ResumeTaskStatus.FAILED, task.status());
        long backoff = java.time.Duration.between(clock.now(), task.nextAttemptAt()).toMillis();
        assertEquals(ResumeTaskPolicy.backoffMillis(1), backoff,
                "统计口径：首次失败后的退避时长（取阶梯第一档）");
        assertFalse(task.lastErrorCode().isEmpty());
        assertTrue(task.lastErrorSummary().length() <= WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH,
                "摘要必须截断到列宽内");
        assertFalse(task.lastErrorSummary().contains("com.zl"),
                "统计口径：摘要是否混入堆栈文本（应为 false，P1-03 第 4 条）");
    }

    /** AR-06 重试上限：达上限转 TERMINAL，终止行不可自动复活（T13）。 */
    @Test
    @DisplayName("AR-06 达重试上限：任务转 TERMINAL 并留原因码，再派发判 RS_ALREADY_TERMINAL（T13）")
    void exhaustedAttemptsTerminateTask() {
        ApprovalSuspensionService service = canonical(null,
                new RuntimeException("下游持续不可用"), 2, null);
        service.applyApproval(spec("APPROVED", "同意派单"));
        String taskKey = ResumeTaskPolicy.taskKeyOf(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.DRAFT, APPROVAL_ID);
        ResumeTaskRecord afterFirst = tasks.findByKey(taskKey);
        assertEquals(ResumeTaskStatus.FAILED, afterFirst.status());
        clock.advanceMinutes(10);
        ResumeDispatcher.ResumeDispatchResult second =
                dispatcher.dispatch(ResumeDispatcher.jobOf(afterFirst, ApprovalFlowFixtures.APPROVER));
        assertEquals(2, second.attemptNo(), "统计口径：第二次派发后的已试次数（maxAttempts=2）");
        assertEquals(ResumeTaskStatus.TERMINAL, second.status(), "达上限必须转人工，禁无限循环");
        assertEquals("", second.continuationRunId());
        ResumeTaskRecord terminated = tasks.findByKey(taskKey);
        assertNotNull(terminated.finishedAt(), "终止行必须落收口时刻");
        assertNull(terminated.nextAttemptAt(), "终止行不得再排重试");
        assertFalse(terminated.lastErrorCode().isEmpty(), "人工介入必须有机读原因码");
        clock.advanceMinutes(10);
        ResumeDispatcher.ResumeDispatchResult third =
                dispatcher.dispatch(ResumeDispatcher.jobOf(terminated, ApprovalFlowFixtures.APPROVER));
        assertEquals(ResumeDispatcher.REASON_ALREADY_TERMINAL, third.reasonCode());
        assertEquals(1, approveCalls.get(), "统计口径：三次派发合计的审批入口调用数（恒为 1）");
        assertEquals(0, tasks.countByTenantAndStatus(ApprovalFlowFixtures.TENANT,
                ResumeTaskStatus.PENDING), "统计口径：本租户待办任务残留数");
        // 续链桩在「调用即计数、随后抛出」，故两次派发各计 1 次；第三次派发被 TERMINAL 闸挡住，
        // 计数停在 2 才是「禁无限循环」的正证（若为 3 及以上说明终止行被复活重跑）。
        assertEquals(2, continuationCalls.get(),
                "统计口径：三臂合计续链调用数（两次尝试各 1 次，终止后不再调用）");
    }

    /** AR-07 状态机不可绕过：非法迁移在落库前即拒（T14）。 */
    @Test
    @DisplayName("AR-07 非法任务迁移一律拒：终态回在制、回置 PENDING、成功行排重试（T14）")
    void illegalTaskTransitionsAreRefused() {
        canonical(CONTINUED_RUN, null, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, null)
                .applyApproval(spec("APPROVED", "同意派单"));
        String taskKey = ResumeTaskPolicy.taskKeyOf(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.DRAFT, APPROVAL_ID);
        ResumeTaskRecord succeeded = tasks.findByKey(taskKey);
        assertEquals(ResumeTaskStatus.SUCCEEDED, succeeded.status());
        assertThrows(IllegalStateException.class, () -> tasks.transition(taskKey,
                ResumeTaskStatus.SUCCEEDED, ResumeTaskStatus.PROCESSING, succeeded.version(),
                clock.now(), null, "", ""), "终态不得被改回在制（与「禁把终态强行改回 RUNNING」同族）");
        assertThrows(IllegalStateException.class, () -> tasks.transition(taskKey,
                ResumeTaskStatus.SUCCEEDED, ResumeTaskStatus.PENDING, succeeded.version(),
                clock.now(), null, "", ""), "禁回置 PENDING（同一任务不得有两个起点）");
        assertThrows(IllegalArgumentException.class, () -> new ResumeTaskRecord(
                taskKey, ApprovalFlowFixtures.TENANT, APPROVAL_ID, ApprovalFlowFixtures.DRAFT,
                ApprovalFlowFixtures.PAUSED_RUN, ASSOCIATION_RUN, ApprovalFlowFixtures.SESSION,
                ResumeTaskStatus.SUCCEEDED, 1, 3, 1, clock.now(), clock.now(), clock.now(),
                "", "", "TRC-D69-0001", clock.now(), clock.now()), "成功行不得再排重试");
        assertThrows(IllegalArgumentException.class, () -> new ResumeTaskRecord(
                taskKey, ApprovalFlowFixtures.TENANT, APPROVAL_ID, ApprovalFlowFixtures.DRAFT,
                ApprovalFlowFixtures.PAUSED_RUN, ASSOCIATION_RUN, ApprovalFlowFixtures.SESSION,
                ResumeTaskStatus.FAILED, 1, 3, 1, clock.now(), clock.now(), clock.now(),
                "", "", "TRC-D69-0001", clock.now(), clock.now()), "FAILED 必须带机读码");
        assertEquals(succeeded.version(), tasks.findByKey(taskKey).version(),
                "统计口径：四次非法尝试后的行版本（必须未变）");
    }

    /** AR-08 并发消费：认领 CAS 判负即让位，零续链零轴写、不消耗尝试次数。 */
    @Test
    @DisplayName("AR-08 认领被抢先（并发第二消费者）：判 RS_CLAIM_LOST，续链 0、轴写 0、attempt 不涨")
    void claimLossYieldsToConcurrentConsumer() {
        canonical(CONTINUED_RUN, null, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, null)
                .applyApproval(spec("APPROVED", "同意派单"));
        ResumeTaskRecord pending = new ResumeTaskRecord(
                ResumeTaskPolicy.taskKeyOf(ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.DRAFT,
                        OTHER_APPROVAL_ID),
                ApprovalFlowFixtures.TENANT, OTHER_APPROVAL_ID, ApprovalFlowFixtures.DRAFT,
                ApprovalFlowFixtures.PAUSED_RUN, ASSOCIATION_RUN, ApprovalFlowFixtures.SESSION,
                ResumeTaskStatus.PENDING, 0, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, 0, clock.now(),
                null, null, "", "", "TRC-D69-0001", clock.now(), clock.now());
        assertTrue(tasks.insertIfAbsent(pending));
        tasks.claimAlwaysLoses = true;
        int continuationsBefore = continuationCalls.get();
        ResumeDispatcher.ResumeDispatchResult lost = dispatcher.dispatch(
                ResumeDispatcher.jobOf(pending, ApprovalFlowFixtures.APPROVER));
        assertEquals(ResumeDispatcher.REASON_CLAIM_LOST, lost.reasonCode());
        assertEquals(0, lost.stateAxisWrites());
        assertEquals("", lost.continuationRunId());
        assertFalse(lost.claimed());
        assertEquals(continuationsBefore, continuationCalls.get(), "统计口径：认领判负后的续链调用数");
        assertEquals(0, tasks.findByKey(pending.taskKey()).attemptNo(), "让位臂不得消耗尝试次数");
        assertEquals(ResumeTaskStatus.PENDING, tasks.findByKey(pending.taskKey()).status());
    }

    /** AR-09 进程中断：租约回收把遗留 PROCESSING 回置 FAILED，到点后重新派发并补收半开轴（重点场景 3）。 */
    @Test
    @DisplayName("AR-09 执行期间进程退出：reclaimStale 回置 FAILED，到点后 dispatchDue 取件并完成恢复")
    void interruptedProcessingRowIsReclaimedAndRetried() {
        String taskKey = ResumeTaskPolicy.taskKeyOf(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.DRAFT, APPROVAL_ID);
        tasks.insertIfAbsent(new ResumeTaskRecord(taskKey, ApprovalFlowFixtures.TENANT, APPROVAL_ID,
                ApprovalFlowFixtures.DRAFT, ApprovalFlowFixtures.PAUSED_RUN, ASSOCIATION_RUN,
                ApprovalFlowFixtures.SESSION, ResumeTaskStatus.PROCESSING, 1,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, 1, null, clock.now().minusHours(3), null,
                "", "", "TRC-D69-0001", clock.now().minusHours(3), clock.now().minusHours(3)));
        states.seed(ApprovalFlowFixtures.stateRow(ASSOCIATION_RUN, WorkflowRunState.RUNNING,
                WorkflowNode.APPROVAL, ApprovalFlowFixtures.DRAFT, 2, 1, "WS-" + "44".repeat(16)));
        int reclaimed = tasks.reclaimStale(
                clock.now().minusNanos(ResumeTaskPolicy.CLAIM_LEASE_MILLIS * 1_000_000L),
                clock.now(), "RS_LEASE_EXPIRED", "认领后未在租约内收口（进程中断）",
                ResumeDispatcher.RECLAIM_LIMIT);
        assertEquals(1, reclaimed, "统计口径：租约回收实际回置行数（候选即成功，除非版本前移）");
        ResumeTaskRecord failed = tasks.findByKey(taskKey);
        assertEquals(ResumeTaskStatus.FAILED, failed.status());
        assertNotNull(failed.nextAttemptAt());
        assertNull(failed.finishedAt(), "FAILED 是可重试态，不得落收口时刻");
        canonical(CONTINUED_RUN, null, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, null);
        clock.advanceMinutes(ResumeTaskPolicy.BACKOFF_LADDER_MILLIS[0] / 60_000L + 1);
        int done = dispatcher.dispatchDue(ResumeDispatcher.RECLAIM_LIMIT,
                ApprovalFlowFixtures.APPROVER);
        assertEquals(1, done, "统计口径：到点取件后恢复成功的任务数");
        ResumeTaskRecord settled = tasks.findByKey(taskKey);
        assertEquals(ResumeTaskStatus.SUCCEEDED, settled.status());
        assertEquals(2, settled.attemptNo(), "统计口径：中断一次＋重试一次后的已试次数");
        assertEquals(WorkflowRunState.SUCCEEDED.code(),
                states.findByRunId(ASSOCIATION_RUN).get(0).getState(),
                "统计口径：续写后的关联行状态（半开行必须被补收口，禁停在 RUNNING）");
        assertEquals(1, states.insertCount, "统计口径：重试臂的建行动作次数（撞 uk 一次，不再新建行）");
    }

    /** AR-10 到点集：PENDING 立即可取、未到点 FAILED 不取、已收口不取。 */
    @Test
    @DisplayName("AR-10 findDue：PENDING 立即可取、未到点 FAILED 不取、SUCCEEDED 永不取")
    void dueScanIgnoresNotYetDueAndSettledRows() {
        LocalDateTime now = clock.now();
        tasks.insertIfAbsent(seededTask("a1", ResumeTaskStatus.PENDING, 0, now, now.minusMinutes(1)));
        tasks.insertIfAbsent(seededTask("b2", ResumeTaskStatus.FAILED, 1, now.plusHours(1), now));
        tasks.insertIfAbsent(seededTask("c3", ResumeTaskStatus.SUCCEEDED, 1, null, now));
        List<ResumeTaskRecord> due = tasks.findDue(now, 10);
        assertEquals(1, due.size(),
                "统计口径：到点可试任务数（现算＝PENDING 1；未到点 FAILED 1；已收口 1）");
        assertEquals(ResumeTaskStatus.PENDING, due.get(0).status());
        assertEquals(1, tasks.countByTenantAndStatus(ApprovalFlowFixtures.TENANT,
                ResumeTaskStatus.FAILED));
        assertEquals(3, tasks.findByDraft(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.DRAFT).size(), "统计口径：本草稿的恢复任务总数");
    }

    /** AR-11 任务面的租户边界（T15）：键碰撞导致「任务行租户≠作业租户」时拒派发。 */
    @Test
    @DisplayName("AR-11 任务行租户与作业不符（键碰撞形）：判 RS_REJECT_TENANT_MISMATCH，零推进零续链（T15）")
    void foreignTenantTaskRowIsRefused() {
        String foreignTenant = "two-fixture-d69-other-tenant";
        // 任务键由（租户,草稿,审批）派生，故「键同而租户轴不同」只能是碰撞或越界写入的行——
        // 本臂正是构造这一非法行形，验证派发器不只信键、还回读行内租户对账。
        String collidedKey = ResumeTaskPolicy.taskKeyOf(foreignTenant, ApprovalFlowFixtures.DRAFT,
                APPROVAL_ID);
        tasks.insertIfAbsent(new ResumeTaskRecord(collidedKey, ApprovalFlowFixtures.TENANT,
                APPROVAL_ID, ApprovalFlowFixtures.DRAFT, ApprovalFlowFixtures.PAUSED_RUN,
                ASSOCIATION_RUN, ApprovalFlowFixtures.SESSION, ResumeTaskStatus.PENDING, 0,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, 0, clock.now(), null, null, "", "",
                "TRC-D69-0001", clock.now(), clock.now()));
        canonical(CONTINUED_RUN, null, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, null);
        ResumeDispatcher.ResumeDispatchResult r = dispatcher.dispatch(new ResumeJob(foreignTenant,
                ApprovalFlowFixtures.APPROVER, ApprovalFlowFixtures.DRAFT,
                ApprovalFlowFixtures.PAUSED_RUN, ASSOCIATION_RUN, ApprovalFlowFixtures.SESSION,
                APPROVAL_ID, "TRC-D69-0001"));
        assertEquals("RS_REJECT_TENANT_MISMATCH", r.reasonCode());
        assertEquals(0, r.stateAxisWrites());
        assertEquals(0, continuationCalls.get());
        assertEquals(ResumeTaskStatus.PENDING, tasks.findByKey(collidedKey).status(),
                "统计口径：越界作业后任务行状态（必须原样 PENDING）");
    }

    /** AR-11b 任务缺失：派发一个从未落库的键，显形 RS_TASK_MISSING 而非静默成功。 */
    @Test
    @DisplayName("AR-11b 任务行缺失：判 RS_TASK_MISSING，禁凭空推进（零轴写、零续链）")
    void missingTaskRowIsVisible() {
        canonical(CONTINUED_RUN, null, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, null);
        ResumeDispatcher.ResumeDispatchResult r = dispatcher.dispatch(new ResumeJob(
                ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.APPROVER,
                ApprovalFlowFixtures.DRAFT, ApprovalFlowFixtures.PAUSED_RUN,
                "WFS-" + "88".repeat(16), ApprovalFlowFixtures.SESSION,
                "AP-" + "dd".repeat(12), "TRC-D69-0001"));
        assertEquals(ResumeDispatcher.REASON_TASK_MISSING, r.reasonCode());
        assertNull(r.status());
        assertEquals(0, r.stateAxisWrites());
        assertEquals(0, continuationCalls.get());
        assertEquals(0, states.insertCount);
    }

    /** AR-12 驳回臂：零恢复任务、零续链、审批入口恰 1、关联轴收口 CANCELLED。 */
    @Test
    @DisplayName("AR-12 驳回结束：关联轴收口 CANCELLED、恢复任务建行 0、续链 0、显形 NOT_REQUIRED")
    void rejectClosesAxisWithoutResumeTask() {
        ApprovalSuspensionService service = canonical(CONTINUED_RUN, null,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, rejected());
        ApprovalResumeOutcome out = service.applyApproval(spec("REJECTED", "缺二次确认，先补报警码"));
        assertEquals(ApprovalFlowEvent.REJECT_CLOSED, out.event());
        assertEquals(1, approveCalls.get());
        assertEquals(0, tasks.insertHits, "统计口径：驳回臂的恢复任务建行数（应为 0）");
        assertEquals(0, continuationCalls.get(), "统计口径：驳回臂的续链调用数（应为 0）");
        assertEquals(ApprovalResumeOutcome.NO_TASK, out.taskKey());
        assertEquals(ApprovalSuspensionService.REASON_RESUME_NOT_REQUIRED, out.dispatchReason());
        assertEquals(2, out.stateAxisWrites());
        List<WorkflowStatePO> rows = states.findByRunId(ASSOCIATION_RUN);
        assertEquals(1, rows.size(), "统计口径：关联行数（驳回同样只落一行）");
        assertEquals(WorkflowRunState.CANCELLED.code(), rows.get(0).getState());
        assertEquals(ApprovalFlowFixtures.DRAFT, rows.get(0).getDraftId(),
                "统计口径：关联行在册 draft_id 列的实际取值（G1 空串位的第一个真实消费者）");
    }

    /** AR-13 装配闸：三件套不成对或缺前置读口一律构造期抛；四参降级可识别。 */
    @Test
    @DisplayName("AR-13 装配闸：只给提交口或缺前置读口一律构造期抛；四参装配 resumeTaskCapable=false")
    void wiringGateRefusesHalfWiring() {
        TicketApprovalService approval = ApprovalFlowFixtures.approval(approved(), pendingView(),
                approveCalls, viewCalls);
        ApprovalSuspensionService.ApprovalContinuation continuation =
                ApprovalFlowFixtures.continuation(continuationCalls, CONTINUED_RUN);
        ApprovalResumeOutbox outbox = new ApprovalResumeOutbox(approval, tasks, clock, 3);
        ResumeDispatcher half = new ResumeDispatcher(tasks,
                new AssociationAxisExecutor(states, clock, continuation), clock);
        assertThrows(IllegalArgumentException.class, () -> new ApprovalSuspensionService(approval,
                states, clock, continuation, reader, outbox, null),
                "只给提交口不给派发器＝批准后静默不落恢复任务，必须拒");
        assertThrows(IllegalArgumentException.class, () -> new ApprovalSuspensionService(approval,
                states, clock, continuation, null, outbox, half),
                "缺前置读口时写前重复探测无从谈起，必须拒");
        assertFalse(new ApprovalSuspensionService(approval, states, clock, continuation)
                .resumeTaskCapable(), "四参降级装配必须可被识别为非生产装配");
        assertTrue(canonical(CONTINUED_RUN, null, 3, null).resumeTaskCapable());
    }

    /** AR-14 幂等建行与确定性键：同键二次插入判命中且不覆盖原行。 */
    @Test
    @DisplayName("AR-14 任务键确定性＋insertIfAbsent：同键二次落盘判幂等命中，原行锚点不被覆盖")
    void taskKeyIsDeterministicAndInsertIdempotent() {
        String first = ResumeTaskPolicy.taskKeyOf(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.DRAFT, APPROVAL_ID);
        assertEquals(first, ResumeTaskPolicy.taskKeyOf(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.DRAFT, APPROVAL_ID), "统计口径：同轴两次派生键（必须同值）");
        assertTrue(ResumeTaskPolicy.isTaskKey(first));
        assertThrows(IllegalArgumentException.class,
                () -> ResumeTaskPolicy.taskKeyOf(" ", ApprovalFlowFixtures.DRAFT, APPROVAL_ID));
        ResumeTaskRecord a = seededTask("d4", ResumeTaskStatus.PENDING, 0, clock.now(), clock.now());
        assertTrue(tasks.insertIfAbsent(a));
        assertFalse(tasks.insertIfAbsent(new ResumeTaskRecord(a.taskKey(), a.tenantId(),
                OTHER_APPROVAL_ID, a.draftId(), a.pausedRunId(), a.resumeRunId(), a.sessionId(),
                ResumeTaskStatus.PENDING, 0, a.maxAttempts(), 0, clock.now(), null, null, "", "",
                a.traceId(), clock.now(), clock.now())),
                "同键二次插入必须返回 false（幂等命中），不得抛穿也不得覆盖");
        assertEquals(APPROVAL_ID + "-d4", tasks.findByKey(a.taskKey()).approvalId(),
                "统计口径：幂等命中后原行的审批锚点");
        assertEquals(1, tasks.insertHits);
        assertEquals(1, tasks.duplicateHits);
    }

    /** AR-15 策略面：退避阶梯单调递增、上限越界即拒、封闭集自洽。 */
    @Test
    @DisplayName("AR-15 重试策略：三档退避单调、attempt 越界拒、上限超 1..9 拒、分类处置封闭集自洽")
    void retryPolicyLadderIsMonotonicAndClosed() {
        long previous = 0L;
        for (int i = 1; i <= ResumeTaskPolicy.BACKOFF_LADDER_MILLIS.length; i++) {
            long millis = ResumeTaskPolicy.backoffMillis(i);
            assertTrue(millis > previous, "第 " + i + " 档退避必须严格大于前一档");
            previous = millis;
        }
        assertEquals(ResumeTaskPolicy.backoffMillis(ResumeTaskPolicy.BACKOFF_LADDER_MILLIS.length),
                ResumeTaskPolicy.backoffMillis(99), "超出阶梯档数后取最后一档（禁无界增长）");
        assertThrows(IllegalArgumentException.class, () -> ResumeTaskPolicy.requireMaxAttempts(0));
        assertThrows(IllegalArgumentException.class,
                () -> ResumeTaskPolicy.requireMaxAttempts(ResumeTaskStatus.MAX_ATTEMPTS_LIMIT + 1));
        assertTrue(ResumeTaskPolicy.exhausted(3, 3));
        assertFalse(ResumeTaskPolicy.exhausted(2, 3));
        assertEquals(2, ResumeTaskPolicy.RETRYABLE_KIND_WIDTH, "统计口径：可重试失败族枚数");
        assertEquals(2, ResumeTaskPolicy.TERMINAL_KIND_WIDTH, "统计口径：终止族枚数");
        ResumeTaskPolicy.assertClosedSet();
        ResumeTaskStatus.assertClosedSet();
    }

    /** 造一条形态合法的任务（键由 tag 补足 32 位十六进制，避免用非形制键蒙过闸）。 */
    private static ResumeTaskRecord seededTask(String hexTag, ResumeTaskStatus status, int attemptNo,
                                              LocalDateTime nextAttemptAt, LocalDateTime now) {
        String key = ResumeTaskPolicy.TASK_PREFIX + (hexTag + "0".repeat(32)).substring(0, 32);
        boolean hasCode = status == ResumeTaskStatus.FAILED || status == ResumeTaskStatus.TERMINAL;
        return new ResumeTaskRecord(key, ApprovalFlowFixtures.TENANT, APPROVAL_ID + "-" + hexTag,
                ApprovalFlowFixtures.DRAFT, ApprovalFlowFixtures.PAUSED_RUN, ASSOCIATION_RUN,
                ApprovalFlowFixtures.SESSION, status, attemptNo,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, status == ResumeTaskStatus.PENDING ? 0 : 1,
                nextAttemptAt, status == ResumeTaskStatus.PENDING ? null : now,
                status.terminal() ? now : null, hasCode ? "RS_SEED_" + hexTag.toUpperCase() : "",
                "", "TRC-D69-0001", now, now);
    }

    /** 可推进的固定时钟（DEC-10 甲：一切时刻由注入的时钟给出，禁件内自取系统时间）。 */
    static final class FakeClock implements MainlineClock {

        private LocalDateTime at = ApprovalFlowFixtures.NOW;

        @Override
        public LocalDateTime now() {
            return at;
        }

        @Override
        public long nanoTime() {
            return 1_000_000L;
        }

        void advanceMinutes(long minutes) {
            at = at.plusMinutes(minutes);
        }
    }

    /**
     * 恢复任务仓储替身（<b>逐条镜像</b> {@code MybatisResumeTaskRepository} 的谓词，非通用 Map）。
     *
     * <p>镜像清单：{@code claim}＝{@code version}＋{@code attempt_no}＋{@code status IN
     * (PENDING,FAILED)}＋{@code attempt_no < max_attempts} 四谓词，命中后 attempt＋1、version＋1、
     * 落 {@code claimed_at}、清 {@code next_attempt_at}；{@code transition}＝{@code version}＋
     * {@code status} 双谓词，先过 {@code ResumeTaskStatus.assertLegal}，禁回置 PENDING，
     * 终态落 {@code finished_at}、非终态清空，SUCCEEDED 不得带码、FAILED／TERMINAL 必须带码；
     * {@code findDue}＝PENDING 或（FAILED 且 {@code next_attempt_at} 非空且 ≤ now）；
     * {@code reclaimStale}＝PROCESSING 且 {@code claimed_at} 早于租约界，逐行 CAS 转 FAILED。</p>
     *
     * <p><b>不镜像的部分（如实登记）</b>：真实唯一键 {@code uk_two_approval_resume_task_key}
     * 的冲突抛错与回滚、{@code setSql} 的原子自增、{@code LIMIT} 的库端截断——
     * 三者全部由 boot 真库臂取证，本替身结论不得冒充库面结论。</p>
     */
    static final class FakeTasks implements ResumeTaskRepository {

        final Map<String, ResumeTaskRecord> rows = new LinkedHashMap<>();

        int insertHits;

        int duplicateHits;

        int claimCalls;

        int transitionCalls;

        boolean claimAlwaysLoses;

        @Override
        public boolean insertIfAbsent(ResumeTaskRecord task) {
            if (rows.containsKey(task.taskKey())) {
                duplicateHits++;
                return false;
            }
            rows.put(task.taskKey(), task);
            insertHits++;
            return true;
        }

        @Override
        public ResumeTaskRecord findByKey(String taskKey) {
            return rows.get(taskKey);
        }

        @Override
        public List<ResumeTaskRecord> findByDraft(String tenantId, String draftId) {
            List<ResumeTaskRecord> out = new ArrayList<>();
            for (ResumeTaskRecord r : rows.values()) {
                if (r.tenantId().equals(tenantId) && r.draftId().equals(draftId)) {
                    out.add(r);
                }
            }
            return out;
        }

        @Override
        public boolean claim(String taskKey, int expectedVersion, int expectedAttemptNo,
                             LocalDateTime claimedAt) {
            claimCalls++;
            ResumeTaskRecord r = rows.get(taskKey);
            if (r == null || claimAlwaysLoses || r.version() != expectedVersion
                    || r.attemptNo() != expectedAttemptNo || r.attemptNo() >= r.maxAttempts()
                    || (r.status() != ResumeTaskStatus.PENDING
                    && r.status() != ResumeTaskStatus.FAILED)) {
                return false;
            }
            rows.put(taskKey, rewrite(r, ResumeTaskStatus.PROCESSING, r.attemptNo() + 1, null,
                    claimedAt, null, "", "", claimedAt));
            return true;
        }

        @Override
        public boolean transition(String taskKey, ResumeTaskStatus from, ResumeTaskStatus to,
                                  int expectedVersion, LocalDateTime at, LocalDateTime nextAttemptAt,
                                  String errorCode, String errorSummary) {
            transitionCalls++;
            ResumeTaskStatus.assertLegal(from, to);
            if (to == ResumeTaskStatus.PENDING) {
                throw new IllegalArgumentException("RS_REJECT_BACK_TO_PENDING: 禁回置 PENDING");
            }
            if (to.terminal() && nextAttemptAt != null) {
                throw new IllegalArgumentException("RS_REJECT_TERMINAL_QUEUED: 终态不得再排重试");
            }
            String code = errorCode == null ? "" : errorCode;
            String summary = errorSummary == null ? "" : errorSummary;
            if (to == ResumeTaskStatus.SUCCEEDED && (!code.isEmpty() || !summary.isEmpty())) {
                throw new IllegalArgumentException("RS_REJECT_SUCCEEDED_ERROR: 成功推进不得携带失败码");
            }
            if ((to == ResumeTaskStatus.FAILED || to == ResumeTaskStatus.TERMINAL) && code.isEmpty()) {
                throw new IllegalArgumentException("RS_REJECT_FAILED_NOCODE: 失败与终止必须有机读码");
            }
            ResumeTaskRecord r = rows.get(taskKey);
            if (r == null || r.version() != expectedVersion || r.status() != from) {
                return false;
            }
            rows.put(taskKey, rewrite(r, to, r.attemptNo(), nextAttemptAt, r.claimedAt(),
                    to.terminal() ? at : null, code, summary, at));
            return true;
        }

        @Override
        public int reclaimStale(LocalDateTime leaseDeadline, LocalDateTime at, String errorCode,
                                String errorSummary, int limit) {
            List<ResumeTaskRecord> candidates = new ArrayList<>();
            for (ResumeTaskRecord r : rows.values()) {
                if (r.status() == ResumeTaskStatus.PROCESSING
                        && r.claimedAt() != null && r.claimedAt().isBefore(leaseDeadline)
                        && candidates.size() < limit) {
                    candidates.add(r);
                }
            }
            int moved = 0;
            for (ResumeTaskRecord r : candidates) {
                if (transition(r.taskKey(), ResumeTaskStatus.PROCESSING, ResumeTaskStatus.FAILED,
                        r.version(), at, ResumeTaskPolicy.reclaimNextAttemptAt(at), errorCode,
                        errorSummary)) {
                    moved++;
                }
            }
            return moved;
        }

        @Override
        public List<ResumeTaskRecord> findDue(LocalDateTime now, int limit) {
            List<ResumeTaskRecord> out = new ArrayList<>();
            for (ResumeTaskRecord r : rows.values()) {
                boolean due = r.status() == ResumeTaskStatus.PENDING
                        || (r.status() == ResumeTaskStatus.FAILED && r.nextAttemptAt() != null
                        && !r.nextAttemptAt().isAfter(now));
                if (due && out.size() < limit) {
                    out.add(r);
                }
            }
            return out;
        }

        @Override
        public long countByTenantAndStatus(String tenantId, ResumeTaskStatus status) {
            long n = 0;
            for (ResumeTaskRecord r : rows.values()) {
                if (r.tenantId().equals(tenantId) && r.status() == status) {
                    n++;
                }
            }
            return n;
        }

        /** 唯一的改写入口（19 轴逐位重建，禁在别处散写构造，避免漏轴）。 */
        private static ResumeTaskRecord rewrite(ResumeTaskRecord r, ResumeTaskStatus status,
                                                int attemptNo, LocalDateTime nextAttemptAt,
                                                LocalDateTime claimedAt, LocalDateTime finishedAt,
                                                String code, String summary, LocalDateTime at) {
            return new ResumeTaskRecord(r.taskKey(), r.tenantId(), r.approvalId(), r.draftId(),
                    r.pausedRunId(), r.resumeRunId(), r.sessionId(), status, attemptNo,
                    r.maxAttempts(), r.version() + 1, nextAttemptAt, claimedAt, finishedAt, code,
                    summary, r.traceId(), r.createdAt(), at);
        }
    }

    /** 前置只读口替身（草稿可见位与同键历史裁决位各自可控）。 */
    static final class FakeReader implements ApprovalPreflightReader {

        String priorApprovalId;

        boolean priorEffective = true;

        boolean draftVisible = true;

        int approvalLookups;

        int draftLookups;

        @Override
        public DraftAxis findVisibleDraft(String tenantId, String draftId) {
            draftLookups++;
            return draftVisible ? new DraftAxis(tenantId, ApprovalFlowFixtures.REQUESTER,
                    TicketDraftStatus.PENDING_APPROVAL.name(), ApprovalFlowFixtures.NOW) : null;
        }

        @Override
        public ApprovalAxis findApprovalByKey(String tenantId, String idempotencyKey) {
            approvalLookups++;
            return priorApprovalId == null ? null : new ApprovalAxis(priorApprovalId, "APPROVED",
                    priorEffective, false);
        }
    }
}
