package com.zl.d69.workflow.approval;

import com.zl.d69.access.AccessGuard;
import com.zl.d69.access.AccessPolicyService;
import com.zl.d69.access.AuthContext;
import com.zl.d69.access.AuthContextHolder;
import com.zl.d69.common.ResultCode;
import com.zl.d69.knowledge.retrieval.RetrievalException;
import com.zl.d69.tool.approval.TicketApprovalResult;
import com.zl.d69.tool.approval.TicketApprovalService;
import com.zl.d69.tool.draft.TicketDraftStatus;
import com.zl.d69.workflow.model.WorkflowNode;
import com.zl.d69.workflow.state.WorkflowRunState;
import com.zl.d69.workflow.state.WorkflowStatePO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AB 族｜权限轴与「执行体调用计数不涨」（DEC-11 甲）。
 *
 * <p>本族的两条硬要求：①<b>角色权威只有一个</b>——在册 {@code AccessGuard#requireAdmin}
 * （身份取自 {@code AuthContext}，无 body 通路），本代不再判第二遍角色；
 * ②<b>被拒的臂必须零执行</b>——恢复动作（续链口）在越权／重复／过期／缺行四臂的调用次数
 * 恒为 0，只断言返回值是不够的，因为「返回值正确但照样续跑」正是这类缺陷的形态。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复）
 */
@DisplayName("AB 族｜审批权限单源与四臂零副作用计数")
class ApprovalFlowPermissionTest {

    private static final Path APPROVAL_DIR = Path.of("src", "main", "java", "com", "zl", "d69",
            "workflow", "approval");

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
        AuthContextHolder.clear();
    }

    @AfterEach
    void clearThreadLocal() {
        AuthContextHolder.clear();
    }

    private ApprovalSuspensionService service(TicketApprovalResult approve, TicketApprovalResult view) {
        TicketApprovalService approval = ApprovalFlowFixtures.approval(approve, view, approveCalls,
                viewCalls);
        return new ApprovalSuspensionService(approval, repository, ApprovalFlowFixtures.clock(),
                ApprovalFlowFixtures.continuation(continuationCalls, "WFS-" + "77".repeat(16)));
    }

    private void seedPausedRow() {
        repository.seed(ApprovalFlowFixtures.stateRow(ApprovalFlowFixtures.PAUSED_RUN,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT, "", 5, 4,
                "WS-" + "ee".repeat(16)));
    }

    private static TicketApprovalResult pendingView() {
        return ApprovalFlowFixtures.result(ResultCode.SUCCESS, null,
                TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL, false);
    }

    private ApprovalSuspensionService.ResumeSpec spec(boolean roleAdmin) {
        return new ApprovalSuspensionService.ResumeSpec(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.APPROVER, roleAdmin, ApprovalFlowFixtures.DRAFT,
                ApprovalFlowFixtures.PAUSED_RUN, ApprovalFlowFixtures.SESSION, "APPROVED",
                "证据充分，同意派单", "TRC-D69-0001", "REQ-D69-0001");
    }

    /** AB-01 在册角色闸本身（本代权限轴的唯一权威）。 */
    @Test
    @DisplayName("AB-01 AccessGuard#requireAdmin：非 ADMIN 抛 AUTH_FORBIDDEN，ADMIN 放行，缺上下文抛 AUTH_CONTEXT_MISSING")
    void existingAdminGateRemainsTheAuthority() {
        AccessGuard guard = new AccessGuard(org.mockito.Mockito.mock(AccessPolicyService.class));
        AuthContextHolder.restore(new AuthContext(ApprovalFlowFixtures.REQUESTER,
                ApprovalFlowFixtures.TENANT, "dept-1", Set.of(), AuthContext.ROLE_USER));
        RetrievalException denied = assertThrows(RetrievalException.class, guard::requireAdmin);
        assertTrue(denied.toString().contains("AUTH_FORBIDDEN")
                        || denied.getMessage().contains("管理员"),
                "实=" + denied.getMessage());

        AuthContextHolder.restore(new AuthContext(ApprovalFlowFixtures.APPROVER,
                ApprovalFlowFixtures.TENANT, "dept-1", Set.of(), AuthContext.ROLE_ADMIN));
        assertEquals(AuthContext.ROLE_ADMIN, guard.requireAdmin().role(), "ADMIN 必须放行");

        AuthContextHolder.clear();
        RetrievalException missing = assertThrows(RetrievalException.class, guard::requireAdmin);
        assertTrue(missing.getMessage().contains("可信身份"), "实=" + missing.getMessage());
    }

    /** AB-02 权限单源扫描。 */
    @Test
    @DisplayName("AB-02 本代 main 源码零自建角色判定：不 import AuthContext／AccessGuard，角色只作轴值传入")
    void permissionAuthorityIsSingleSourced() throws Exception {
        List<String> offenders = new ArrayList<>();
        for (Path p : Files.list(APPROVAL_DIR).sorted().toList()) {
            if (!p.toString().endsWith(".java")) {
                continue;
            }
            String body = ApprovalFlowFixtures.codeOnly(Files.readString(p, StandardCharsets.UTF_8));
            if (body.contains("AccessGuard") || body.contains("AuthContextHolder")
                    || body.contains("AuthContext")) {
                offenders.add(p.getFileName().toString());
            }
        }
        assertEquals(List.of(), offenders,
                "统计口径：本包内出现角色判定入口的源码件（权限权威只应在 tool.approval 与 access 域）");
    }

    /** AB-03 越权臂（R2 口径收紧：拒在写前，故审批入口调用数为 0）。 */
    @Test
    @DisplayName("AB-03 越权批准：判 DENIED，续链 0、状态仓储写 0、审批入口 0（R2 改前为 1，属收紧非放宽）")
    void forbiddenArmExecutesNothing() {
        seedPausedRow();
        ApprovalResumeOutcome out = service(ApprovalFlowFixtures.result(
                ResultCode.APPROVAL_FORBIDDEN, null, TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.PENDING_APPROVAL, false), pendingView())
                .applyApproval(spec(false));
        assertEquals(ApprovalFlowEvent.DENIED_FORBIDDEN, out.event());
        assertEquals(ApprovalFlowPolicy.REASON_ROLE_DENIED, out.decision().reasonCode());
        assertEquals(0, continuationCalls.get(), "越权臂一旦续跑就是真实副作用");
        assertEquals(0, repository.insertCount);
        assertEquals(0, repository.casApplied);
        // R1：角色只作轴值传入，判定发生在审批之后，故入口调用＝1；
        // R2：写前权限闸先拒，入口调用＝0（P1-01 验收第 5 条「无权限⇒审批写调用数 0」）。
        assertEquals(0, approveCalls.get(), "统计口径：越权臂的审批入口调用数（R2 必须为 0）");
        assertFalse(out.resumed());
    }

    /** AB-04 重复臂。 */
    @Test
    @DisplayName("AB-04 重复批准：判 DUPLICATE，续链与状态轴计数均不涨（DEC-12 甲）")
    void duplicateArmExecutesNothing() {
        seedPausedRow();
        ApprovalResumeOutcome out = service(ApprovalFlowFixtures.result(
                ResultCode.APPROVAL_IDEMPOTENT_REPLAY, "AP-" + "98".repeat(12),
                TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true), pendingView())
                .applyApproval(spec(true));
        assertEquals(ApprovalFlowEvent.DUPLICATE_REPLAYED, out.event());
        assertEquals(0, out.stateAxisWrites());
        assertEquals(0, continuationCalls.get());
        assertEquals(0, repository.insertCount);
        assertEquals(WorkflowRunState.WAITING_APPROVAL.code(),
                repository.findByRunId(ApprovalFlowFixtures.PAUSED_RUN).get(0).getState(),
                "统计口径：重复臂后挂起行状态（必须与判前同值）");
    }

    /** AB-05 过期臂。 */
    @Test
    @DisplayName("AB-05 审批过期：判 WINDOW_LAPSED，续链 0、写 0，且库内草稿态不被本代改写")
    void expiredArmExecutesNothing() {
        seedPausedRow();
        ApprovalResumeOutcome out = service(ApprovalFlowFixtures.result(
                ResultCode.APPROVAL_TICKET_EXPIRED, null, TicketDraftStatus.PENDING_APPROVAL,
                TicketDraftStatus.EXPIRED, false), pendingView()).applyApproval(spec(true));
        assertEquals(ApprovalFlowEvent.WINDOW_LAPSED, out.event());
        assertEquals(0, continuationCalls.get());
        assertEquals(0, repository.insertCount);
        assertEquals(0, repository.casApplied);
    }

    /** AB-06 缺行臂（R2：改前是「审批写完才发现状态不是 WAITING_APPROVAL」，改前判 STATE_NOT_PAUSED）。 */
    @Test
    @DisplayName("AB-06 挂起行缺失：判 RESUME_FAILED＋NO_PAUSED_ROW，审批入口 0（禁「审批生效就照样恢复」）")
    void missingRowArmExecutesNothing() {
        ApprovalResumeOutcome out = service(ApprovalFlowFixtures.result(ResultCode.SUCCESS,
                "AP-" + "9a".repeat(12), TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true),
                pendingView()).applyApproval(spec(true));
        assertEquals(ApprovalFlowEvent.RESUME_FAILED, out.event());
        // R1 读到缺行会回退成 CREATED，于是判定说「状态不匹配」；
        // R2 写前闸把「查不到挂起记录」与「查到但非挂起态」分成两码（T01 与 T03 不得共用一码）。
        assertEquals(ApprovalFlowPolicy.REASON_NO_PAUSED_ROW, out.decision().reasonCode());
        assertEquals(0, continuationCalls.get());
        assertEquals(0, repository.insertCount);
        assertEquals(0, approveCalls.get(), "统计口径：缺行臂的审批入口调用数（R2 必须为 0）");
    }

    /** AB-07 对比臂：同一前态下批准恰一次、驳回零次。 */
    @Test
    @DisplayName("AB-07 同前态对比：批准臂续链恰 1 次，驳回臂恒 0 次（「结束」不等于「继续」）")
    void approveAndRejectArmContrast() {
        seedPausedRow();
        ApprovalResumeOutcome approved = service(ApprovalFlowFixtures.result(ResultCode.SUCCESS,
                "AP-" + "b1".repeat(12), TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true),
                pendingView()).applyApproval(spec(true));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, approved.event());
        assertEquals(1, continuationCalls.get(), "统计口径：批准臂的续链调用次数");

        AtomicInteger rejectCalls = new AtomicInteger();
        TicketApprovalService approval = ApprovalFlowFixtures.approval(ApprovalFlowFixtures.result(
                ResultCode.SUCCESS, "AP-" + "b2".repeat(12), TicketDraftStatus.REJECTED,
                TicketDraftStatus.REJECTED, true), pendingView(), new AtomicInteger(), viewCalls);
        ApprovalResumeOutcome rejected = new ApprovalSuspensionService(approval, repository,
                ApprovalFlowFixtures.clock(),
                ApprovalFlowFixtures.continuation(rejectCalls, "WFS-" + "77".repeat(16)))
                .applyApproval(new ApprovalSuspensionService.ResumeSpec(ApprovalFlowFixtures.TENANT,
                        ApprovalFlowFixtures.APPROVER, true, ApprovalFlowFixtures.DRAFT,
                        ApprovalFlowFixtures.PAUSED_RUN, ApprovalFlowFixtures.SESSION, "REJECTED",
                        "证据不足", "TRC-D69-0001", "REQ-D69-0002"));
        assertEquals(ApprovalFlowEvent.REJECT_CLOSED, rejected.event());
        assertEquals(0, rejectCalls.get(), "统计口径：驳回臂的续链调用次数（应为 0）");
        assertEquals(1, continuationCalls.get() + rejectCalls.get(),
                "统计口径：两臂合计续链次数（批准 1 ＋ 驳回 0）");
        assertTrue(approved.stateAxisWrites() > 0 && rejected.stateAxisWrites() > 0,
                "两臂都留下可核对的关联行，区别只在终态与是否续跑");
    }

    /** AB-08 跨租户挂起行（T15 单元面）：审批入口 0、续链 0、轴写 0。 */
    @Test
    @DisplayName("AB-08 挂起行租户与请求租户不符：判 TENANT_MISMATCH，审批入口调用 0（在册 findByRunId 无租户谓词）")
    void foreignTenantRowIsRejectedBeforeWrite() {
        WorkflowStatePO foreign = ApprovalFlowFixtures.stateRow(ApprovalFlowFixtures.PAUSED_RUN,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT, "", 5, 4,
                "WS-" + "ee".repeat(16));
        foreign.setTenantId("two-fixture-d69-other-tenant");
        repository.seed(foreign);
        ApprovalResumeOutcome out = service(ApprovalFlowFixtures.result(ResultCode.SUCCESS,
                "AP-" + "c1".repeat(12), TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true),
                pendingView()).applyApproval(spec(true));
        assertEquals(ApprovalFlowEvent.DENIED_FORBIDDEN, out.event());
        assertEquals(ApprovalFlowPolicy.REASON_TENANT_MISMATCH, out.decision().reasonCode());
        assertEquals(0, approveCalls.get(), "统计口径：跨租户臂的审批入口调用数（R2 必须为 0）");
        assertEquals(0, continuationCalls.get());
        assertEquals(0, repository.insertCount);
    }

    /** AB-09 草稿轴不符（T04 单元面）：挂起行带另一张草稿时不得据其恢复。 */
    @Test
    @DisplayName("AB-09 挂起行 draft_id 与本次草稿不符：判 DRAFT_MISMATCH，审批入口 0")
    void mismatchedDraftAxisIsRejectedBeforeWrite() {
        repository.seed(ApprovalFlowFixtures.stateRow(ApprovalFlowFixtures.PAUSED_RUN,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT,
                "DR-" + "fe".repeat(16), 5, 4, "WS-" + "ee".repeat(16)));
        ApprovalResumeOutcome out = service(ApprovalFlowFixtures.result(ResultCode.SUCCESS,
                "AP-" + "c2".repeat(12), TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true),
                pendingView()).applyApproval(spec(true));
        assertEquals(ApprovalFlowEvent.RESUME_FAILED, out.event());
        assertEquals(ApprovalFlowPolicy.REASON_DRAFT_MISMATCH, out.decision().reasonCode());
        assertEquals(0, approveCalls.get());
        assertEquals(0, repository.insertCount);
    }

    /** AB-10 已终态挂起行（T02 单元面）：SUCCEEDED／CANCELLED 两形各一次，入口恒 0。 */
    @Test
    @DisplayName("AB-10 挂起行已 SUCCEEDED／已 CANCELLED：一律 STATE_NOT_PAUSED，审批入口 0（禁把终态改回 RUNNING）")
    void terminalPausedRowsAreRejectedBeforeWrite() {
        for (WorkflowRunState terminal : List.of(WorkflowRunState.SUCCEEDED,
                WorkflowRunState.CANCELLED)) {
            ApprovalFlowFixtures.FakeStateRepository repo =
                    new ApprovalFlowFixtures.FakeStateRepository();
            repo.seed(ApprovalFlowFixtures.stateRow(ApprovalFlowFixtures.PAUSED_RUN, terminal,
                    WorkflowNode.AUDIT, "", 7, 6, "WS-" + "ee".repeat(16)));
            AtomicInteger approvals = new AtomicInteger();
            AtomicInteger continuations = new AtomicInteger();
            TicketApprovalService approval = ApprovalFlowFixtures.approval(
                    ApprovalFlowFixtures.result(ResultCode.SUCCESS, "AP-" + "c3".repeat(12),
                            TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true),
                    pendingView(), approvals, viewCalls);
            ApprovalResumeOutcome out = new ApprovalSuspensionService(approval, repo,
                    ApprovalFlowFixtures.clock(),
                    ApprovalFlowFixtures.continuation(continuations, "WFS-" + "77".repeat(16)))
                    .applyApproval(spec(true));
            assertEquals(ApprovalFlowEvent.RESUME_FAILED, out.event(), "终态=" + terminal.name());
            assertEquals(ApprovalFlowPolicy.REASON_STATE_NOT_PAUSED, out.decision().reasonCode(),
                    "终态=" + terminal.name());
            assertEquals(0, approvals.get(), "统计口径：终态臂（" + terminal.name()
                    + "）的审批入口调用数（R2 必须为 0）");
            assertEquals(0, continuations.get(), "统计口径：终态臂（" + terminal.name() + "）的续链调用数");
            assertEquals(0, repo.insertCount, "统计口径：终态臂（" + terminal.name() + "）的关联行建行数");
        }
    }
}
