package com.zl.d74.workflow.acceptance;

import com.zl.d74.common.ResultCode;
import com.zl.d74.tool.approval.TicketApprovalResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 审批拒绝场景臂（AC-R 系列；任务书场景⑦「审批拒绝」＋终态不可逆核对）。
 *
 * <p>验收链覆盖 REJECT+comment 生效路径；终态不可逆与 comment 必填两条
 * service 层负向由本类直调审批真件补钉（验收链一次 run 只走一遍决策，
 * 二次决策位不在 run 形制内）。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
class ApprovalRejectedAcceptanceTest {

    private StageAcceptanceFixture f;

    @BeforeEach
    void setUp() {
        f = new StageAcceptanceFixture();
        f.signInAsAdmin();
    }

    @AfterEach
    void tearDown() {
        f.signOut();
    }

    @Test
    @DisplayName("AC-R01 驳回生效：SUCCESS+effective（九行表写路径成功行），双轴 REJECTED")
    void rejectApplied() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.APPROVAL_REJECTED,
                f.inputs("rj-1"));
        assertEquals(AcceptanceVerdict.PASS, r.verdict(), r.toMachineRow());
        StageEvidence s5 = r.stages().get(4);
        assertEquals("SUCCESS", s5.observations().get("approvalCode"));
        assertEquals("true", s5.observations().get("effective"));
        assertEquals("REJECTED", s5.observations().get("draftStored"));
        assertEquals("REJECTED", s5.observations().get("draftView"));
    }

    @Test
    @DisplayName("AC-R02 步⑥仓储重读对账：REJECTED 落库＋生效行=1（不信任步⑤返回面）")
    void rejectReconciled() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.APPROVAL_REJECTED,
                f.inputs("rj-2"));
        assertEquals("REJECTED", r.stateAxes().get("draftStored"), r.toMachineRow());
        assertEquals("1", r.stateAxes().get("approvalEffectiveRows"));
        assertNotNull(f.drafts.findByKey(r.draftId()));
    }

    @Test
    @DisplayName("AC-R03 驳回必带 comment：缺意见→APPROVAL_ARGS_INVALID（非静默驳回）")
    void rejectRequiresComment() {
        TicketApprovalResult res = f.approvalService.approve(
                "two-fixture-t1", "two-fixture-approver", freshDraftId(),
                "REJECTED", null, "trace-rj-3", "req-rj-3");
        assertEquals(ResultCode.APPROVAL_ARGS_INVALID, res.code(),
                "空意见驳回必须被值域闸拒: " + res.code());
    }

    @Test
    @DisplayName("AC-R04 终态不可逆：REJECTED 后再批 APPROVED→ALREADY_DECIDED，生效轴零漂移")
    void terminalStateIrreversible() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.APPROVAL_REJECTED,
                f.inputs("rj-4"));
        String draftId = r.draftId();
        long rowsBefore = f.approvals.totalRows();
        long effBefore = Long.parseLong(r.stateAxes().get("approvalEffectiveRows"));
        TicketApprovalResult second = f.approvalService.approve(
                "two-fixture-t1", "two-fixture-approver", draftId,
                "APPROVED", "改主意了", "trace-rj-4b", "req-rj-4b");
        assertEquals(ResultCode.APPROVAL_ALREADY_DECIDED, second.code(),
                "终态后的异决策必须 4095，实值=" + second.code());
        // 在册语义（§7.4 异决策=异键）：二审走写路径 CAS 判负，可追加 non-effective
        // 留痕行——但生效行唯一性与草稿终态不得漂移，这才是"不可逆"的对账主体。
        assertTrue(f.approvals.totalRows() >= rowsBefore);
        assertEquals(effBefore, countEffectiveRows(draftId), "生效行必须零漂移");
        assertEquals("REJECTED", f.drafts.findByKey(draftId).getStatus());
    }

    private long countEffectiveRows(String draftId) {
        return f.approvals.findByDraftId("two-fixture-t1", draftId).stream()
                .filter(po -> Boolean.TRUE.equals(po.getEffective())).count();
    }

    @Test
    @DisplayName("AC-R05 意见文本不入观测白名单（comment 只过境，机读行零原文）")
    void commentNeverLeaked() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.APPROVAL_REJECTED,
                f.inputs("rj-5"));
        assertTrue(!r.toMachineRow().contains("已复核证据链"),
                "审批意见出现在机读行: " + r.toMachineRow());
    }

    /** 独立造一枚未决草稿（避免与验收链同键互踩；键轴差异=faultCode）。 */
    private String freshDraftId() {
        java.util.Map<String, Object> args = new java.util.LinkedHashMap<>();
        args.put("deviceIdentifier", "DEV-D74-A");
        args.put("faultCode", "E-900");
        args.put("faultOccurredAt", "2026-12-26T09:30:00Z");
        args.put("symptomSummary", "独立负向用例草稿");
        com.zl.d74.tool.ToolExecutionResult created =
                f.tools.invoke(new com.zl.d74.tool.ToolInvocationRequest(
                        "create_ticket_draft", null, args, false));
        for (Object item : created.items()) {
            if (item instanceof com.zl.d74.tool.adapter.CreateTicketDraftToolAdapter.DraftView v) {
                return v.draftId();
            }
        }
        throw new IllegalStateException("D74ACC_FRESH_DRAFT_FAILED status=" + created.status());
    }
}
