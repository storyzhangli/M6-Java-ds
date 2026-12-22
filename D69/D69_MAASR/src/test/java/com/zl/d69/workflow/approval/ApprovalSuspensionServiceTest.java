package com.zl.d69.workflow.approval;

import com.zl.d69.common.ResultCode;
import com.zl.d69.tool.approval.TicketApprovalResult;
import com.zl.d69.tool.approval.TicketApprovalService;
import com.zl.d69.tool.draft.TicketDraftStatus;
import com.zl.d69.workflow.model.WorkflowNode;
import com.zl.d69.workflow.state.WorkflowRunState;
import com.zl.d69.workflow.state.WorkflowStatePO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AS 族｜挂起核验与恢复编排（DEC-03 甲／DEC-04 甲／DEC-06 甲）。
 *
 * <p>本族把「谁被调用了几次、哪条臂一次都不该调用」作为主断言面——审批类缺陷最常见的形态
 * 不是判错分支，而是<b>判对了却照样执行了恢复</b>。因此每例都同时核对三件事：
 * 判定值、{@code ApprovalSuspensionService} 对审批入口的调用次数、状态仓储的写次数。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复）
 */
@DisplayName("AS 族｜挂起核验（零写）与批准／驳回恢复（关联轴与续链计数）")
class ApprovalSuspensionServiceTest {

    private static final String APPROVAL_ID = "AP-" + "12".repeat(12);

    private ApprovalFlowFixtures.FakeStateRepository repository;

    private AtomicInteger approveCalls;

    private AtomicInteger viewCalls;

    private AtomicInteger continuationCalls;

    @BeforeEach
    void reset() {
        repository = new ApprovalFlowFixtures.FakeStateRepository();
        approveCalls = new AtomicInteger();
        viewCalls = new AtomicInteger();
        continuationCalls = new AtomicInteger();
    }

    private ApprovalSuspensionService service(TicketApprovalResult approve, TicketApprovalResult view,
                                              String continuationReturns) {
        TicketApprovalService approval = ApprovalFlowFixtures.approval(approve, view, approveCalls,
                viewCalls);
        return new ApprovalSuspensionService(approval, repository, ApprovalFlowFixtures.clock(),
                ApprovalFlowFixtures.continuation(continuationCalls, continuationReturns));
    }

    /** 标准挂起前态：WAITING_APPROVAL 落 EMIT，状态行的 draft_id 仍为空串（在册主链的真实落法）。 */
    private void seedPausedRow() {
        repository.seed(ApprovalFlowFixtures.stateRow(ApprovalFlowFixtures.PAUSED_RUN,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT, "", 5, 4,
                "WS-" + "ee".repeat(16)));
    }

    private static TicketApprovalResult pendingView() {
        return ApprovalFlowFixtures.result(ResultCode.SUCCESS, null,
                TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL, false);
    }

    // ==================== 挂起核验（AS-1 组，全臂零写） ====================

    @Test
    @DisplayName("AS-01 挂起核验通过：判 SUSPENSION_REGISTERED，状态仓储零建零改、审批入口零调用")
    void suspensionVerifiedWithoutWrites() {
        seedPausedRow();
        ApprovalFlowDecision d = service(null, pendingView(), "").suspend(
                ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.APPROVER, true,
                ApprovalFlowFixtures.DRAFT, ApprovalFlowFixtures.PAUSED_RUN, "TRC-D69-0001",
                "REQ-D69-0001");
        assertEquals(ApprovalFlowEvent.SUSPENSION_REGISTERED, d.event());
        assertEquals(WorkflowRunState.WAITING_APPROVAL, d.fromState());
        assertFalse(d.released());
        assertEquals(0, repository.insertCount, "挂起核验不得建关联行");
        assertEquals(0, repository.casApplied, "挂起核验不得推进状态轴");
        assertEquals(0, approveCalls.get(), "核验是读侧动作，绝不能触发裁决");
        assertEquals(1, viewCalls.get());
    }

    @Test
    @DisplayName("AS-02 读不到挂起行：判 NO_PAUSED_ROW，禁把「没查到」当「已挂起」")
    void missingPausedRowIsNotSuspended() {
        ApprovalFlowDecision d = service(null, pendingView(), "").suspend(
                ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.APPROVER, true,
                ApprovalFlowFixtures.DRAFT, "WFS-" + "99".repeat(16), "TRC-D69-0001", "REQ-D69-0001");
        assertEquals(ApprovalFlowEvent.RESUME_FAILED, d.event());
        assertEquals(ApprovalFlowPolicy.REASON_NO_PAUSED_ROW, d.reasonCode());
        assertEquals(0, repository.insertCount);
    }

    @Test
    @DisplayName("AS-03 挂起行已是终态：判 STATE_NOT_PAUSED（本仓主链同 run 收口的真实后果）")
    void terminalPausedRowCannotBeResumed() {
        repository.seed(ApprovalFlowFixtures.stateRow(ApprovalFlowFixtures.PAUSED_RUN,
                WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT, "", 7, 6, "WS-" + "ff".repeat(16)));
        ApprovalFlowDecision d = service(null, pendingView(), "").suspend(
                ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.APPROVER, true,
                ApprovalFlowFixtures.DRAFT, ApprovalFlowFixtures.PAUSED_RUN, "TRC-D69-0001",
                "REQ-D69-0001");
        assertEquals(ApprovalFlowEvent.RESUME_FAILED, d.event());
        assertEquals(ApprovalFlowPolicy.REASON_STATE_NOT_PAUSED, d.reasonCode());
        assertEquals(WorkflowRunState.SUCCEEDED, d.fromState());
        assertEquals(0, repository.casApplied, "终态行拒一切事件，本代不得试图绕闸补写");
    }

    @Test
    @DisplayName("AS-04 草稿已裁决：核验判重复族；非管理员核验判越权")
    void alreadyDecidedAndNonAdminSuspension() {
        seedPausedRow();
        ApprovalFlowDecision decided = service(null, ApprovalFlowFixtures.result(ResultCode.SUCCESS,
                APPROVAL_ID, TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true), "")
                .suspend(ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.APPROVER, true,
                        ApprovalFlowFixtures.DRAFT, ApprovalFlowFixtures.PAUSED_RUN,
                        "TRC-D69-0001", "REQ-D69-0001");
        assertEquals(ApprovalFlowEvent.DUPLICATE_REPLAYED, decided.event());

        ApprovalFlowDecision denied = service(null, ApprovalFlowFixtures.result(
                ResultCode.APPROVAL_FORBIDDEN, null, TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.PENDING_APPROVAL, false), "")
                .suspend(ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.REQUESTER, false,
                        ApprovalFlowFixtures.DRAFT, ApprovalFlowFixtures.PAUSED_RUN,
                        "TRC-D69-0001", "REQ-D69-0001");
        assertEquals(ApprovalFlowEvent.DENIED_FORBIDDEN, denied.event());
        assertEquals(0, repository.insertCount);
    }

    @Test
    @DisplayName("AS-05 视图过期：核验判 WINDOW_LAPSED，库内草稿态不因核验被改写")
    void expiredSuspensionIsViewOnly() {
        seedPausedRow();
        ApprovalFlowDecision d = service(null, ApprovalFlowFixtures.result(
                ResultCode.APPROVAL_TICKET_EXPIRED, null, TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.EXPIRED, false), "").suspend(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.APPROVER, true, ApprovalFlowFixtures.DRAFT,
                ApprovalFlowFixtures.PAUSED_RUN, "TRC-D69-0001", "REQ-D69-0001");
        assertEquals(ApprovalFlowEvent.WINDOW_LAPSED, d.event());
        assertEquals(TicketDraftStatus.EXPIRED, d.draftStatus(), "回显视图态，供读者看到「库里其实还待审」");
        assertEquals(WorkflowRunState.WAITING_APPROVAL, d.fromState());
        assertEquals(0, repository.casApplied);
    }

    // ==================== 恢复编排（AS-2 组） ====================

    @Test
    @DisplayName("AS-06 批准恢复：关联行带真实 draftId 且两步收口到 SUCCEEDED@AUDIT，续链恰 1 次")
    void approvedResumeWritesAssociationAndContinues() {
        seedPausedRow();
        ApprovalSuspensionService svc = service(
                ApprovalFlowFixtures.result(ResultCode.SUCCESS, APPROVAL_ID,
                        TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true),
                pendingView(), "WFS-" + "77".repeat(16));
        ApprovalResumeOutcome out = svc.applyApproval(spec(TicketDraftStatus.APPROVED));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, out.event());
        assertEquals(2, out.stateAxisWrites(), "统计口径：关联行生效推进次数（CREATED→RUNNING→SUCCEEDED）");
        assertEquals(1, repository.insertCount);
        assertEquals(2, repository.casApplied);
        assertEquals(1, continuationCalls.get(), "批准后必须真的继续执行一次（DEC-04 甲）");
        assertTrue(out.resumed());
        assertEquals("WFS-" + "77".repeat(16), out.continuationRunId(),
                "续链标识取续链口返回值，不得拿关联行 id 冒充");

        String association = ApprovalSuspensionService.associationRunIdOf(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.DRAFT, APPROVAL_ID);
        List<WorkflowStatePO> rows = repository.findByRunId(association);
        assertEquals(1, rows.size());
        WorkflowStatePO row = rows.get(0);
        assertEquals(ApprovalFlowFixtures.DRAFT, row.getDraftId(),
                "在册 draft_id 列与 DR- 形态闸的第一个真实消费者（G1 闭环）");
        assertEquals(WorkflowRunState.SUCCEEDED.code(), row.getState());
        assertEquals(WorkflowNode.AUDIT.code(), row.getCurrentNode(), "I2：成功必须落审计节点");
        assertEquals(3, row.getStepSeq(), "统计口径：关联行步序（建行 1 ＋ 两笔推进＝3）");
        assertEquals(2, row.getVersion(), "统计口径：CAS 生效后版本（初值 0 ＋ 2）");
        assertEquals(WorkflowRunState.WAITING_APPROVAL.code(),
                repository.findByRunId(ApprovalFlowFixtures.PAUSED_RUN).get(0).getState(),
                "挂起原行保持不动，恢复走独立关联行");
    }

    @Test
    @DisplayName("AS-07 驳回恢复：关联行收口 CANCELLED 且续链零调用（理由只在权威载体，本代不留原文）")
    void rejectedClosesWithoutContinuation() {
        seedPausedRow();
        ApprovalResumeOutcome out = service(
                ApprovalFlowFixtures.result(ResultCode.SUCCESS, APPROVAL_ID,
                        TicketDraftStatus.REJECTED, TicketDraftStatus.REJECTED, true),
                pendingView(), "WFS-" + "77".repeat(16))
                .applyApproval(spec(TicketDraftStatus.REJECTED));
        assertEquals(ApprovalFlowEvent.REJECT_CLOSED, out.event());
        assertEquals(WorkflowRunState.CANCELLED, out.decision().stateTo());
        assertEquals(2, out.stateAxisWrites());
        assertEquals(0, continuationCalls.get(), "驳回是业务终局，绝不能继续执行");
        assertFalse(out.resumed());
        assertTrue(out.decision().reasonRecorded(), "「结束并保留理由」的核对代理位");
        WorkflowStatePO row = repository.findByRunId(ApprovalSuspensionService.associationRunIdOf(
                ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.DRAFT, APPROVAL_ID)).get(0);
        assertEquals(WorkflowRunState.CANCELLED.code(), row.getState());
        assertEquals(ApprovalFlowFixtures.DRAFT, row.getDraftId());
        assertFalse(row.getErrorSummary().contains("请补充停机原因"),
                "驳回理由原文不得进状态轴（D65 敏感面闸同族纪律）");
    }

    @Test
    @DisplayName("AS-08 越权批准：零关联行、零推进、零续链，但审批入口确实被调用（拒绝发生在服务侧）")
    void forbiddenApprovalHasNoSideEffect() {
        seedPausedRow();
        ApprovalResumeOutcome out = service(ApprovalFlowFixtures.result(
                ResultCode.APPROVAL_FORBIDDEN, null, TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.PENDING_APPROVAL, false), pendingView(), "WFS-" + "77".repeat(16))
                .applyApproval(spec(TicketDraftStatus.PENDING_APPROVAL));
        assertEquals(ApprovalFlowEvent.DENIED_FORBIDDEN, out.event());
        assertEquals(0, out.stateAxisWrites());
        assertEquals(0, repository.insertCount);
        assertEquals(0, repository.casApplied);
        assertEquals(0, continuationCalls.get());
        assertFalse(out.resumed());
        assertEquals(1, approveCalls.get(), "本代不自建权限判定，越权由在册服务回码后据此拒");
    }

    @Test
    @DisplayName("AS-09 竞态恢复（同关联键已存在且停在 RUNNING）：撞 uk 后按在册闸续写收口，原行版本 1→2")
    void concurrentResumeConvergesToOneRow() {
        seedPausedRow();
        repository.seed(ApprovalFlowFixtures.stateRow(
                ApprovalSuspensionService.associationRunIdOf(ApprovalFlowFixtures.TENANT,
                        ApprovalFlowFixtures.DRAFT, APPROVAL_ID),
                WorkflowRunState.RUNNING, WorkflowNode.APPROVAL, ApprovalFlowFixtures.DRAFT, 2, 1,
                "WS-" + "44".repeat(16)));
        ApprovalResumeOutcome out = service(
                ApprovalFlowFixtures.result(ResultCode.SUCCESS, APPROVAL_ID,
                        TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true),
                pendingView(), "WFS-" + "77".repeat(16))
                .applyApproval(spec(TicketDraftStatus.APPROVED));
        // R1：撞 uk 一律按重放返回（writes=0、replay=true、零续链），半开的 RUNNING 行就此锁死；
        // R2：唯一键冲突只证明「行存在」，故读回该行续写未完成推进（P1-02 重点场景「执行中退出」）。
        assertFalse(out.idempotentReplay(), "统计口径：半开行不是重放，而是续写");
        assertEquals(1, out.stateAxisWrites(), "统计口径：续写的生效推进次数（只欠收口＝1）");
        assertEquals(1, repository.casApplied, "统计口径：续写产生的 CAS 推进次数");
        assertEquals(1, repository.insertCount, "计数含被唯一键拒掉的那次建行动作本身");
        assertEquals(1, continuationCalls.get(),
                "统计口径：续链调用次数（R1 为 0，因重放即返回；R2 必须补跑一次恢复）");
        assertTrue(out.resumed());
        WorkflowStatePO survivor = repository.findByRunId(
                ApprovalSuspensionService.associationRunIdOf(ApprovalFlowFixtures.TENANT,
                        ApprovalFlowFixtures.DRAFT, APPROVAL_ID)).get(0);
        assertEquals(2, survivor.getVersion(), "统计口径：续写后原行版本（1→2，一行不增）");
        assertEquals(WorkflowRunState.SUCCEEDED.code(), survivor.getState(),
                "统计口径：续写后的状态轴取值（必须收口，不得停在 RUNNING）");
    }

    @Test
    @DisplayName("AS-09b 关联行已在终态：判真重放（零二次写、零 CAS），但续链仍补跑一次")
    void terminalAssociationRowIsTrueReplay() {
        seedPausedRow();
        repository.seed(ApprovalFlowFixtures.stateRow(
                ApprovalSuspensionService.associationRunIdOf(ApprovalFlowFixtures.TENANT,
                        ApprovalFlowFixtures.DRAFT, APPROVAL_ID),
                WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT, ApprovalFlowFixtures.DRAFT, 4, 3,
                "WS-" + "44".repeat(16)));
        ApprovalResumeOutcome out = service(
                ApprovalFlowFixtures.result(ResultCode.SUCCESS, APPROVAL_ID,
                        TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true),
                pendingView(), "WFS-" + "77".repeat(16))
                .applyApproval(spec(TicketDraftStatus.APPROVED));
        assertTrue(out.idempotentReplay(), "统计口径：终态行的二次到达必须显式回现重放语义");
        assertEquals(0, out.stateAxisWrites());
        assertEquals(0, repository.casApplied, "重放臂不得二次推进");
        assertEquals(1, continuationCalls.get(),
                "统计口径：「执行成功但消费端未确认」场景的续链次数（补跑一次，不因轴已收口而判失败）");
        WorkflowStatePO survivor = repository.findByRunId(
                ApprovalSuspensionService.associationRunIdOf(ApprovalFlowFixtures.TENANT,
                        ApprovalFlowFixtures.DRAFT, APPROVAL_ID)).get(0);
        assertEquals(3, survivor.getVersion(), "原行版本必须保持（禁被第二次恢复改写）");
    }

    @Test
    @DisplayName("AS-10 入参与装配闸：spec 缺裁决、仓储为 null、恢复臂未产出标识三态各自显形")
    void wiringAndArgumentGates() {
        assertThrows(IllegalArgumentException.class, () -> new ApprovalSuspensionService(
                ApprovalFlowFixtures.approval(null, null, new AtomicInteger(), new AtomicInteger()),
                repository, ApprovalFlowFixtures.clock(), null));
        assertThrows(IllegalArgumentException.class, () -> new ApprovalSuspensionService(
                null, repository, ApprovalFlowFixtures.clock(),
                ApprovalSuspensionService.noContinuation()));
        // 无人工裁决入参即无从恢复（本代不提供自动批准通路）
        IllegalArgumentException blank = assertThrows(IllegalArgumentException.class,
                () -> new ApprovalSuspensionService.ResumeSpec(ApprovalFlowFixtures.TENANT,
                        ApprovalFlowFixtures.APPROVER, true, ApprovalFlowFixtures.DRAFT,
                        ApprovalFlowFixtures.PAUSED_RUN, ApprovalFlowFixtures.SESSION, "  ", "理由",
                        "TRC-D69-0001", "REQ-D69-0001"));
        assertTrue(blank.getMessage().startsWith("AP_FLOW_REJECT_ARGS_BLANK"), "实=" + blank.getMessage());
        // 降级装配：续链口无产出时 resumed=false，但关联行仍如实落库（不静默、不抛）
        seedPausedRow();
        ApprovalResumeOutcome degraded = service(
                ApprovalFlowFixtures.result(ResultCode.SUCCESS, APPROVAL_ID,
                        TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true),
                pendingView(), "").applyApproval(spec(TicketDraftStatus.APPROVED));
        assertFalse(degraded.resumed());
        assertEquals(2, degraded.stateAxisWrites(), "统计口径：关联行写入不因续链缺失而回滚");

        // 在册三类「不回填草稿态」的返回（4003 入参闸）必须走保守收口，不能抛本代异常：
        // 抛出去就等于让调用方拿到堆栈而不是判定值，E2E 首轮正是这样暴露的。
        ApprovalFlowFixtures.FakeStateRepository bareRepo =
                new ApprovalFlowFixtures.FakeStateRepository();
        bareRepo.seed(ApprovalFlowFixtures.stateRow(ApprovalFlowFixtures.PAUSED_RUN,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT, "", 5, 4,
                "WS-" + "ee".repeat(16)));
        AtomicInteger bareApprove = new AtomicInteger();
        AtomicInteger bareView = new AtomicInteger();
        AtomicInteger bareContinuation = new AtomicInteger();
        TicketApprovalService bareApproval = ApprovalFlowFixtures.approval(
                new TicketApprovalResult(ResultCode.APPROVAL_ARGS_INVALID, null,
                        ApprovalFlowFixtures.DRAFT, null, null,
                        "", false, "TRC-D69-0001", "REQ-D69-0001"),
                pendingView(), bareApprove, bareView);
        ApprovalResumeOutcome bare = new ApprovalSuspensionService(bareApproval, bareRepo,
                ApprovalFlowFixtures.clock(),
                ApprovalFlowFixtures.continuation(bareContinuation, "WFS-ignored"))
                .applyApproval(new ApprovalSuspensionService.ResumeSpec(
                        ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.APPROVER, true,
                        ApprovalFlowFixtures.DRAFT, ApprovalFlowFixtures.PAUSED_RUN,
                        ApprovalFlowFixtures.SESSION, "同意", "理由", "TRC-D69-0001", "REQ-D69-0001"));
        assertEquals(ApprovalFlowEvent.RESUME_FAILED, bare.event(),
                "裁决字面非法时按写前拦截收口，实=" + bare.machineCode());
        // R2 收紧：在册 decisionOf 只收 APPROVED／REJECTED，本臂在写前即被拒（改前为「先落一行
        // effective=false 的审批记录，再判 NOT_EFFECTIVE」）。
        assertEquals(ApprovalFlowPolicy.REASON_PREFLIGHT_ARGS, bare.decision().reasonCode());
        assertEquals(0, bare.stateAxisWrites());
        assertEquals(0, bareRepo.insertCount, "统计口径：入参非法臂的关联行建行数（应为 0）");
        assertEquals(0, bareContinuation.get(),
                "统计口径：本臂自己的续链调用数（应为 0；不复用上面降级臂的计数器，那会串计）");
        assertEquals(0, bareApprove.get(), "统计口径：入参非法臂的审批入口调用数（R2 必须为 0）");
        assertEquals(0, bareView.get(), "统计口径：入参非法臂的只读视图调用数（入参闸先于读库）");

        // 在册三类「不回填草稿态」的返回（4003）必须走保守收口，不能抛本代异常：
        // 抛出去就等于让调用方拿到堆栈而不是判定值，E2E 首轮正是这样暴露的。
        AtomicInteger lateApprove = new AtomicInteger();
        AtomicInteger lateView = new AtomicInteger();
        AtomicInteger lateContinuation = new AtomicInteger();
        ApprovalFlowFixtures.FakeStateRepository lateRepo =
                new ApprovalFlowFixtures.FakeStateRepository();
        lateRepo.seed(ApprovalFlowFixtures.stateRow(ApprovalFlowFixtures.PAUSED_RUN,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT, "", 5, 4,
                "WS-" + "ee".repeat(16)));
        TicketApprovalService lateApproval = ApprovalFlowFixtures.approval(
                new TicketApprovalResult(ResultCode.APPROVAL_ARGS_INVALID, null,
                        ApprovalFlowFixtures.DRAFT, null, null,
                        "", false, "TRC-D69-0001", "REQ-D69-0001"),
                pendingView(), lateApprove, lateView);
        ApprovalResumeOutcome late = new ApprovalSuspensionService(lateApproval, lateRepo,
                ApprovalFlowFixtures.clock(),
                ApprovalFlowFixtures.continuation(lateContinuation, "WFS-ignored"))
                .applyApproval(spec(TicketDraftStatus.APPROVED));
        assertEquals(ApprovalFlowEvent.RESUME_FAILED, late.event(),
                "入参合法而服务侧回 4003 且不回填草稿态时，按未生效保守收口");
        assertEquals(ApprovalFlowPolicy.REASON_NOT_EFFECTIVE, late.decision().reasonCode());
        assertEquals(0, late.stateAxisWrites());
        assertEquals(0, lateRepo.insertCount, "统计口径：未生效臂的关联行建行数（应为 0）");
        assertEquals(0, lateContinuation.get(), "统计口径：未生效臂的续链调用数（应为 0）");
        assertEquals(1, lateApprove.get(), "统计口径：入参合法时确实调过一次审批（本臂写了但未生效）");
    }

    /** 标准审批动作入参（角色恒为管理员，越权臂经 suspend 侧另有构造）。 */
    private static ApprovalSuspensionService.ResumeSpec spec(TicketDraftStatus stored) {
        return new ApprovalSuspensionService.ResumeSpec(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.APPROVER, true, ApprovalFlowFixtures.DRAFT,
                ApprovalFlowFixtures.PAUSED_RUN, ApprovalFlowFixtures.SESSION,
                stored == TicketDraftStatus.REJECTED ? "REJECTED" : "APPROVED",
                stored == TicketDraftStatus.REJECTED ? "请补充停机原因" : "证据充分，同意派单",
                "TRC-D69-0001", "REQ-D69-0001");
    }
}
