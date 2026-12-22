package com.zl.d69.workflow.approval;

import com.zl.d69.common.ResultCode;
import com.zl.d69.tool.draft.TicketDraftStatus;
import com.zl.d69.workflow.model.WorkflowFailureCode;
import com.zl.d69.workflow.model.WorkflowNode;
import com.zl.d69.workflow.state.WorkflowRunState;
import com.zl.d69.workflow.state.WorkflowStateMachine;
import com.zl.d69.workflow.state.WorkflowStateEventPolicy;
import com.zl.d69.workflow.state.WorkflowStatePO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FS 族｜关联状态轴与在册三闸的耦合（DEC-03 甲／DEC-08 甲）。
 *
 * <p>本族不重测 D65 的 SM 族，只回答一件事：<b>本代编排有没有偷偷绕过在册闸</b>。
 * 因此每例都以「真跑在册 {@code WorkflowStateMachine} 后回读行」为断言面，
 * 而不是断言本代自己的分支。</p>
 *
 * @author 项目迭代（人工审批与暂停恢复）
 */
@DisplayName("FS 族｜审批关联状态轴：形态、事件键、三闸继承与零扩枚")
class ApprovalFlowStateAxisTest {

    private static final String APPROVAL_ID = "AP-" + "34".repeat(12);

    private static final Path APPROVAL_DIR = Path.of("src", "main", "java", "com", "zl", "d69",
            "workflow", "approval");

    private ApprovalFlowFixtures.FakeStateRepository repository;

    @BeforeEach
    void reset() {
        repository = new ApprovalFlowFixtures.FakeStateRepository();
    }

    private ApprovalSuspensionService service(com.zl.d69.tool.approval.TicketApprovalResult approve,
                                              String continuationReturns) {
        TicketServiceBundle bundle = new TicketServiceBundle(approve);
        return new ApprovalSuspensionService(bundle.service(), repository,
                ApprovalFlowFixtures.clock(),
                ApprovalFlowFixtures.continuation(bundle.continuationCalls, continuationReturns));
    }

    /** 把「审批替身 + 续链计数」捆在一起，避免各例重复拼装造成口径漂移。 */
    private static final class TicketServiceBundle {

        private final AtomicInteger continuationCalls = new AtomicInteger();

        private final com.zl.d69.tool.approval.TicketApprovalService service;

        TicketServiceBundle(com.zl.d69.tool.approval.TicketApprovalResult approve) {
            this.service = ApprovalFlowFixtures.approval(approve,
                    ApprovalFlowFixtures.result(ResultCode.SUCCESS, null,
                            TicketDraftStatus.PENDING_APPROVAL, TicketDraftStatus.PENDING_APPROVAL,
                            false), new AtomicInteger(), new AtomicInteger());
        }

        com.zl.d69.tool.approval.TicketApprovalService service() {
            return service;
        }
    }

    private void seedPausedRow() {
        repository.seed(ApprovalFlowFixtures.stateRow(ApprovalFlowFixtures.PAUSED_RUN,
                WorkflowRunState.WAITING_APPROVAL, WorkflowNode.EMIT, "", 5, 4,
                "WS-" + "ee".repeat(16)));
    }

    /** FS-01 关联标识现算的确定性与形态。 */
    @Test
    @DisplayName("FS-01 关联 runId 由（租户,草稿,审批）现算：同输入同值、过 RUN_ID_PATTERN、异审批异值")
    void associationRunIdIsDeterministic() {
        String a = ApprovalSuspensionService.associationRunIdOf(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.DRAFT, APPROVAL_ID);
        String b = ApprovalSuspensionService.associationRunIdOf(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.DRAFT, APPROVAL_ID);
        String c = ApprovalSuspensionService.associationRunIdOf(ApprovalFlowFixtures.TENANT,
                ApprovalFlowFixtures.DRAFT, "AP-" + "56".repeat(12));
        assertEquals(a, b, "统计口径：同三元组两次现算必须同值（幂等根基）");
        assertFalse(a.equals(c), "不同审批记录不得塌到同一关联行");
        WorkflowStateEventPolicy.requireValidRunId(a);
        assertTrue(a.startsWith("WFS-") && a.length() == 36, "形态实=" + a);
    }

    /** FS-02 形态闸在入口即生效（禁以非法草稿标识蒙过在册列）。 */
    @Test
    @DisplayName("FS-02 非法 draftId 在 ResumeSpec 构造期即被在册形态闸拒，零库面动作")
    void illegalDraftFormRejectedAtEntry() {
        seedPausedRow();
        IllegalArgumentException gap = assertThrows(IllegalArgumentException.class,
                () -> new ApprovalSuspensionService.ResumeSpec(ApprovalFlowFixtures.TENANT,
                        ApprovalFlowFixtures.APPROVER, true, "DR-short", ApprovalFlowFixtures.PAUSED_RUN,
                        "", "APPROVED", "同意", "TRC-D69-0001", "REQ-D69-0001"));
        assertTrue(gap.getMessage().startsWith("WF_STATE_REJECT_DRAFT_FORM"),
                "必须复用在册形态闸的码，实=" + gap.getMessage());
        assertEquals(0, repository.insertCount);
        assertEquals(0, repository.casApplied);
    }

    /** FS-03 三笔的事件键互不相同且逐笔过在册键闸。 */
    @Test
    @DisplayName("FS-03 关联行三笔事件键互不相同（键轴含 stepSeq）且全部过 isValidKey")
    void eventKeysAreDistinctAndValid() {
        seedPausedRow();
        service(ApprovalFlowFixtures.result(ResultCode.SUCCESS, APPROVAL_ID,
                TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true), "WFS-" + "77".repeat(16))
                .applyApproval(new ApprovalSuspensionService.ResumeSpec(ApprovalFlowFixtures.TENANT,
                        ApprovalFlowFixtures.APPROVER, true, ApprovalFlowFixtures.DRAFT,
                        ApprovalFlowFixtures.PAUSED_RUN, ApprovalFlowFixtures.SESSION, "APPROVED",
                        "同意", "TRC-D69-0001", "REQ-D69-0001"));
        WorkflowStatePO row = repository.findByRunId(ApprovalSuspensionService.associationRunIdOf(
                ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.DRAFT, APPROVAL_ID)).get(0);
        assertNotNull(row.getLastEventKey());
        assertTrue(WorkflowStateEventPolicy.isValidKey(row.getLastEventKey()),
                "末笔键必须过在册键闸，实=" + row.getLastEventKey());
        String runId = row.getRunId();
        List<String> keys = new ArrayList<>();
        keys.add(WorkflowStateEventPolicy.keyOf(ApprovalFlowFixtures.TENANT, runId,
                WorkflowRunState.CREATED, WorkflowRunState.CREATED, WorkflowNode.APPROVAL.code(), 1));
        keys.add(WorkflowStateEventPolicy.keyOf(ApprovalFlowFixtures.TENANT, runId,
                WorkflowRunState.CREATED, WorkflowRunState.RUNNING, WorkflowNode.APPROVAL.code(), 2));
        keys.add(WorkflowStateEventPolicy.keyOf(ApprovalFlowFixtures.TENANT, runId,
                WorkflowRunState.RUNNING, WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT.code(), 3));
        assertEquals(3, new HashSet<>(keys).size(), "统计口径：三笔键去重枚数（含 stepSeq 轴必须互异）");
        assertEquals(row.getLastEventKey(), keys.get(2), "末笔键必须与在册派生口径一致（禁本代另造键）");
    }

    /** FS-04 收口节点闸由在册件守（本代不自建第二套）。 */
    @Test
    @DisplayName("FS-04 SUCCEEDED 落非 AUDIT 时在册闸抛；本代编排的末态恒落 AUDIT")
    void auditNodeGateIsInherited() {
        WorkflowStatePO base = ApprovalFlowFixtures.stateRow("WFS-" + "aa".repeat(16),
                WorkflowRunState.RUNNING, WorkflowNode.APPROVAL, ApprovalFlowFixtures.DRAFT, 2, 1,
                "WS-" + "bb".repeat(16));
        repository.seed(base);
        IllegalArgumentException illegal = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(base, WorkflowRunState.SUCCEEDED,
                        WorkflowNode.APPROVAL, WorkflowStateEventPolicy.keyOf(
                                ApprovalFlowFixtures.TENANT, base.getRunId(), WorkflowRunState.RUNNING,
                                WorkflowRunState.SUCCEEDED, WorkflowNode.APPROVAL.code(), 3),
                        null, null, base.getVersion(), ApprovalFlowFixtures.NOW));
        assertTrue(illegal.getMessage().startsWith("WF_STATE_REJECT_NODE_NOT_ADJACENT"),
                "实=" + illegal.getMessage());

        seedPausedRow();
        service(ApprovalFlowFixtures.result(ResultCode.SUCCESS, APPROVAL_ID,
                TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true), "WFS-" + "77".repeat(16))
                .applyApproval(new ApprovalSuspensionService.ResumeSpec(ApprovalFlowFixtures.TENANT,
                        ApprovalFlowFixtures.APPROVER, true, ApprovalFlowFixtures.DRAFT,
                        ApprovalFlowFixtures.PAUSED_RUN, ApprovalFlowFixtures.SESSION, "APPROVED",
                        "同意", "TRC-D69-0001", "REQ-D69-0001"));
        WorkflowStatePO written = repository.findByRunId(ApprovalSuspensionService.associationRunIdOf(
                ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.DRAFT, APPROVAL_ID)).get(0);
        assertEquals(WorkflowNode.AUDIT.code(), written.getCurrentNode());
        assertEquals(0, repository.casApplied - 2, "统计口径：CAS 生效次数与推进次数差（应为 0）");
    }

    /** FS-05 CAS 判负显形且不改挂起行。 */
    @Test
    @DisplayName("FS-05 CAS 判负：服务抛 AP_FLOW_RESUME_CAS_LOST，挂起行与关联行版本均不动")
    void casLossFailsClosed() {
        seedPausedRow();
        repository.casAlwaysLoses = true;
        IllegalStateException lost = assertThrows(IllegalStateException.class,
                () -> service(ApprovalFlowFixtures.result(ResultCode.SUCCESS, APPROVAL_ID,
                        TicketDraftStatus.APPROVED, TicketDraftStatus.APPROVED, true),
                        "WFS-" + "77".repeat(16))
                        .applyApproval(new ApprovalSuspensionService.ResumeSpec(
                                ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.APPROVER, true,
                                ApprovalFlowFixtures.DRAFT, ApprovalFlowFixtures.PAUSED_RUN,
                                ApprovalFlowFixtures.SESSION, "APPROVED", "同意", "TRC-D69-0001",
                                "REQ-D69-0001")));
        assertTrue(lost.getMessage().startsWith("AP_FLOW_RESUME_CAS_LOST"), "实=" + lost.getMessage());
        assertEquals(0, repository.casApplied);
        WorkflowStatePO paused = repository.findByRunId(ApprovalFlowFixtures.PAUSED_RUN).get(0);
        assertEquals(4, paused.getVersion(), "统计口径：挂起行版本（判负臂不得改动）");
        assertEquals(WorkflowRunState.WAITING_APPROVAL.code(), paused.getState());
    }

    /** FS-06 终态闸使「重写历史」不可能，故本代只能另起关联行。 */
    @Test
    @DisplayName("FS-06 终态行拒一切事件（含同键重放）——这正是关联行而非改写挂起行的在册依据")
    void terminalRowRejectsEverything() {
        WorkflowStatePO done = ApprovalFlowFixtures.stateRow("WFS-" + "cc".repeat(16),
                WorkflowRunState.SUCCEEDED, WorkflowNode.AUDIT, ApprovalFlowFixtures.DRAFT, 3, 2,
                "WS-" + "dd".repeat(16));
        IllegalArgumentException terminal = assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(done, WorkflowRunState.RUNNING, WorkflowNode.APPROVAL,
                        done.getLastEventKey(), null, null, done.getVersion(),
                        ApprovalFlowFixtures.NOW));
        assertTrue(terminal.getMessage().startsWith("WF_STATE_REJECT_TERMINAL_OUTGOING"),
                "同键重放也必须被终态闸拦下（在册 SM-3-7 口径），实=" + terminal.getMessage());
    }

    /** FS-07 敏感面闸继承。 */
    @Test
    @DisplayName("FS-07 恢复臂不留理由原文：关联行 error_summary 恒空串；带凭据字面的摘要被在册闸拒")
    void sensitiveSummaryGateIsInherited() {
        seedPausedRow();
        service(ApprovalFlowFixtures.result(ResultCode.SUCCESS, APPROVAL_ID,
                TicketDraftStatus.REJECTED, TicketDraftStatus.REJECTED, true), "")
                .applyApproval(new ApprovalSuspensionService.ResumeSpec(ApprovalFlowFixtures.TENANT,
                        ApprovalFlowFixtures.APPROVER, true, ApprovalFlowFixtures.DRAFT,
                        ApprovalFlowFixtures.PAUSED_RUN, ApprovalFlowFixtures.SESSION, "REJECTED",
                        "证据不足，需补充停机时的报警码", "TRC-D69-0001", "REQ-D69-0001"));
        WorkflowStatePO row = repository.findByRunId(ApprovalSuspensionService.associationRunIdOf(
                ApprovalFlowFixtures.TENANT, ApprovalFlowFixtures.DRAFT, APPROVAL_ID)).get(0);
        assertEquals("", row.getErrorSummary(), "驳回理由只留两轨审计，不进状态轴");
        assertFalse(row.getErrorSummary().contains("报警码"));

        WorkflowStatePO running = ApprovalFlowFixtures.stateRow("WFS-" + "11".repeat(16),
                WorkflowRunState.RUNNING, WorkflowNode.APPROVAL, ApprovalFlowFixtures.DRAFT, 2, 1,
                "WS-" + "22".repeat(16));
        assertThrows(IllegalArgumentException.class,
                () -> WorkflowStateMachine.apply(running, WorkflowRunState.FAILED,
                        WorkflowNode.APPROVAL, WorkflowStateEventPolicy.keyOf(
                                ApprovalFlowFixtures.TENANT, running.getRunId(),
                                WorkflowRunState.RUNNING, WorkflowRunState.FAILED,
                                WorkflowNode.APPROVAL.code(), 3),
                        WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE, "api_key=sk-1234567890 泄露",
                        running.getVersion(), ApprovalFlowFixtures.NOW));
        // 正面同臂：把凭据标记换成普通业务文案后必须放行，否则本代恢复臂连写失败摘要都做不到
        WorkflowStateMachine.Outcome ok = WorkflowStateMachine.apply(running, WorkflowRunState.FAILED,
                WorkflowNode.APPROVAL, WorkflowStateEventPolicy.keyOf(ApprovalFlowFixtures.TENANT,
                        running.getRunId(), WorkflowRunState.RUNNING, WorkflowRunState.FAILED,
                        WorkflowNode.APPROVAL.code(), 3),
                WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE, "审批审计写入不可用，本次恢复终止",
                running.getVersion(), ApprovalFlowFixtures.NOW);
        assertEquals(WorkflowRunState.FAILED.code(), ok.row().getState(),
                "FAILED 必带 error_code（在册 R5），本代用 APPROVAL_AUDIT_UNAVAILABLE 承载");
        assertEquals("APPROVAL_AUDIT_UNAVAILABLE", ok.row().getErrorCode());
    }

    /** FS-08 零扩枚扫描。 */
    @Test
    @DisplayName("FS-08 本包源码引用的执行态与失败码全部落在在册封闭集内（DEC-08 甲 零扩枚）")
    void noEnumExtensionInThisGeneration() throws Exception {
        Set<String> legalStates = new HashSet<>();
        for (WorkflowRunState s : WorkflowRunState.values()) {
            legalStates.add(s.name());
        }
        Set<String> legalFailures = new HashSet<>();
        for (WorkflowFailureCode c : WorkflowFailureCode.values()) {
            legalFailures.add(c.name());
        }
        assertTrue(Files.isDirectory(APPROVAL_DIR), "本代目录必须存在：" + APPROVAL_DIR.toAbsolutePath());
        List<String> unknown = new ArrayList<>();
        int files = 0;
        for (Path p : Files.list(APPROVAL_DIR).sorted().toList()) {
            if (!p.toString().endsWith(".java")) {
                continue;
            }
            files++;
            String body = ApprovalFlowFixtures.codeOnly(
                    Files.readString(p, StandardCharsets.UTF_8));
            for (String ref : ApprovalFlowFixtures.enumRefs(body, "WorkflowRunState")) {
                if (!legalStates.contains(ref)) {
                    unknown.add(p.getFileName() + "→WorkflowRunState." + ref);
                }
            }
            for (String ref : ApprovalFlowFixtures.enumRefs(body, "WorkflowFailureCode")) {
                if (!legalFailures.contains(ref)) {
                    unknown.add(p.getFileName() + "→WorkflowFailureCode." + ref);
                }
            }
        }
        assertEquals(List.of(), unknown, "统计口径：本包出现的在册外枚举引用");
        assertEquals(7, files, "统计口径：workflow/approval 目录下 main 源码件数（现扫）");
    }
}
