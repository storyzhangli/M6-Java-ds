package com.zl.d74.workflow.acceptance;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 正常链验收臂（AC-H 系列；任务书场景①「正常」＋状态核对）。
 *
 * <p>驱动形：ADMIN 可信身份 → 真主链 8 步工单轨 → 真工具面查询 → 真草稿适配器
 * （幂等单源）→ 真审批链（SUCCESS+生效）→ 仓储重读三轴对账。全部判据来自
 * 真件在生产语义下给出的可观测结论（DEC-03 乙），非夹具自洽。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
class HappyPathAcceptanceTest {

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
    @DisplayName("AC-H01 正常六步全链：整体 PASS，报告 draftId 与三轴在册")
    void happyWholePass() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.HAPPY, f.inputs("happy"));
        assertEquals(AcceptanceVerdict.PASS, r.verdict(), fullDump(r));
        assertEquals(6, r.stages().size(), fullDump(r));
        assertNotNull(r.draftId());
        assertTrue(r.draftId().matches("DR-[0-9a-f]{32}"), r.draftId());
    }

    @Test
    @DisplayName("AC-H02 步①：主链 8 步工单轨，outcome=APPROVAL_PENDING，阶段序单调")
    void happyMainlineArm() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.HAPPY, f.inputs("h2"));
        StageEvidence s1 = r.stages().get(0);
        assertEquals(AcceptanceVerdict.PASS, s1.verdict(), fullDump(r));
        assertEquals("8", s1.observations().get("stepCount"),
                "工单轨应为在册 8 步（CHAIN_DRAFT）：" + fullDump(r));
        assertEquals("APPROVAL_PENDING", s1.observations().get("mainlineOutcome"));
        String phaseSeq = s1.observations().get("phaseSeq");
        assertTrue(phaseSeq.startsWith("INPUT_VALIDATE>INTENT_CLASSIFY>EVIDENCE_RETRIEVAL"),
                phaseSeq);
    }

    @Test
    @DisplayName("AC-H03 步②：RETRIEVE 节点在场（正向臂检索真实执行）")
    void happyRetrieveStep() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.HAPPY, f.inputs("h3"));
        StageEvidence s2 = r.stages().get(1);
        assertEquals(AcceptanceVerdict.PASS, s2.verdict(), fullDump(r));
        assertEquals("true", s2.observations().get("retrieveStepPresent"));
        assertEquals("true", s2.observations().get("contextLoadStepPresent"));
    }

    @Test
    @DisplayName("AC-H04 步③：设备/工单两探针 OK（端口计数各 +1，非 mock 判定层）")
    void happyToolProbe() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.HAPPY, f.inputs("h4"));
        StageEvidence s3 = r.stages().get(2);
        assertEquals(AcceptanceVerdict.PASS, s3.verdict(), fullDump(r));
        assertEquals("OK", s3.observations().get("deviceStatus"));
        assertEquals("OK", s3.observations().get("ticketStatus"));
        assertEquals(1, f.deviceCalls.get());
        assertEquals(1, f.ticketCalls.get());
    }

    @Test
    @DisplayName("AC-H05 步④：真适配器产 PENDING_APPROVAL 草稿（DR- 形制+单行）")
    void happyDraftCreated() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.HAPPY, f.inputs("h5"));
        StageEvidence s4 = r.stages().get(3);
        assertEquals(AcceptanceVerdict.PASS, s4.verdict(), fullDump(r));
        assertEquals("OK", s4.observations().get("draftToolStatus"));
        assertEquals("true", s4.observations().get("draftIdPresent"));
        assertEquals(1, f.drafts.totalRows());
        assertEquals(1, f.draftAdapterCalls.get());
    }

    @Test
    @DisplayName("AC-H06 步⑤：ADMIN 批准 SUCCESS+effective，stored/view 双轴 APPROVED")
    void happyApprovalApplied() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.HAPPY, f.inputs("h6"));
        StageEvidence s5 = r.stages().get(4);
        assertEquals(AcceptanceVerdict.PASS, s5.verdict(), fullDump(r));
        assertEquals("SUCCESS", s5.observations().get("approvalCode"));
        assertEquals("true", s5.observations().get("effective"));
        assertEquals("APPROVED", s5.observations().get("draftStored"));
        assertEquals("APPROVED", s5.observations().get("draftView"));
    }

    @Test
    @DisplayName("AC-H07 步⑥：仓储重读三轴对齐（APPROVED/SUCCEEDED/生效行=1）——不信任步⑤返回面")
    void happyStateReconciliation() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.HAPPY, f.inputs("h7"));
        StageEvidence s6 = r.stages().get(5);
        assertEquals(AcceptanceVerdict.PASS, s6.verdict(), fullDump(r));
        assertEquals("APPROVED", r.stateAxes().get("draftStored"));
        assertEquals("SUCCEEDED", r.stateAxes().get("stateAxisFinal"), fullDump(r));
        assertEquals("1", r.stateAxes().get("approvalEffectiveRows"));
        assertEquals("APPROVAL_PENDING", r.stateAxes().get("mainlineOutcome"));
        assertEquals("true", r.stateAxes().get("audited"));
    }

    @Test
    @DisplayName("AC-H08 状态轴行联动：合形制 runId 才建状态行（DEC-14 乙 在册口径复证）")
    void stateAxisCoupling() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.HAPPY, f.inputs("h8"));
        assertTrue(Integer.parseInt(r.stateAxes().get("stateRows")) >= 1, fullDump(r));
        assertNotNull(f.lastState(r.runId()));
        // 反证：不合 WFS-+32hex 形制的 runId，状态轴静默不联动（pattern 闸在册）
        var off = new WorkflowStageAcceptanceService.AcceptanceInputs(
                "WFS-not-hex-runid-001", "two-fixture-t1", "two-fixture-u1",
                "two-fixture-o", "", "tr-off", com.zl.d74.workflow.mainline.MainlineFixture.SCENE,
                com.zl.d74.workflow.mainline.MainlineFixture.MSG_FULL,
                "DEV-D74-A", "E-412", "2026-12-26T09:30:00Z", "症状",
                "two-fixture-approver", null);
        AcceptanceRunReport r2 = f.acceptance.run(AcceptanceScenario.HAPPY, off);
        assertEquals("0", r2.stateAxes().get("stateRows"),
                "越形制 runId 必须零状态行（联动闸而非静默成功）");
    }

    @Test
    @DisplayName("AC-H09 机读行全链无原文（symptom/提问正文不出现在任何观测位）")
    void machineRowNoRawText() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.HAPPY, f.inputs("h9"));
        String row = r.toMachineRow();
        assertTrue(!row.contains("主轴温度持续高于阈值"), "症状原文泄漏: " + row);
        assertTrue(!row.contains("数控机床 型号"), "提问原文泄漏: " + row);
        assertTrue(!row.contains("已复核证据链"), "审批意见原文泄漏: " + row);
    }

    private static String fullDump(AcceptanceRunReport r) {
        return r.toMachineRow();
    }
}
