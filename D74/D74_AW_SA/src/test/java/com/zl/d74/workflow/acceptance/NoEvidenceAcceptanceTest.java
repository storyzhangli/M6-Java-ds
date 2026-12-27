package com.zl.d74.workflow.acceptance;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 无证据场景臂（AC-N 系列；任务书场景②「无证据」）。
 *
 * <p>在册语义：检索零命中＝受控收口（≠失败、≠无权限）。主链以
 * {@code REFUSED_NO_EVIDENCE} 拒答后，演示链不得再触工具面——
 * 负向收口之后仍查询/建稿，等于用后段动作洗白前段拒答结论。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
class NoEvidenceAcceptanceTest {

    private StageAcceptanceFixture f;

    @BeforeEach
    void setUp() {
        f = new StageAcceptanceFixture();
        f.signInAsAdmin();
        f.mainlineFixture.withoutHits();
    }

    @AfterEach
    void tearDown() {
        f.signOut();
    }

    @Test
    @DisplayName("AC-N01 无证据：整体 BLOCKED（S3 起前置缺席），主链受控拒答在册")
    void noEvidenceWhole() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.NO_EVIDENCE,
                f.inputs("no-ev-1"));
        assertEquals(AcceptanceVerdict.BLOCKED, r.verdict(), r.toMachineRow());
        assertEquals(AcceptanceVerdict.PASS, r.stages().get(0).verdict());
        assertEquals("REFUSED_NO_EVIDENCE", r.stages().get(0).observations()
                .get("mainlineOutcome"));
    }

    @Test
    @DisplayName("AC-N02 步②：RETRIEVE 节点在场（空检索也是检索执行，拒答发生在收口段）")
    void retrievePresentButEmpty() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.NO_EVIDENCE,
                f.inputs("no-ev-2"));
        assertEquals(AcceptanceVerdict.PASS, r.stages().get(1).verdict(), r.toMachineRow());
        assertEquals("true", r.stages().get(1).observations().get("retrieveStepPresent"));
    }

    @Test
    @DisplayName("AC-N03 步③④⑤：依序 BLOCKED 且零触达（探针与写面计数=0）")
    void downstreamBlockedAndUntouched() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.NO_EVIDENCE,
                f.inputs("no-ev-3"));
        assertEquals(AcceptanceVerdict.BLOCKED, r.stages().get(2).verdict());
        assertEquals(AcceptanceVerdict.BLOCKED, r.stages().get(3).verdict());
        assertEquals(AcceptanceVerdict.BLOCKED, r.stages().get(4).verdict());
        assertEquals(0, f.deviceCalls.get());
        assertEquals(0, f.ticketCalls.get());
        assertEquals(0, f.draftAdapterCalls.get());
    }

    @Test
    @DisplayName("AC-N04 步⑥：无稿对账达成（draftStored=NONE，审批零行，报告 draftId=null）")
    void zeroWriteReconciliation() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.NO_EVIDENCE,
                f.inputs("no-ev-4"));
        assertNull(r.draftId());
        assertEquals(AcceptanceVerdict.PASS, r.stages().get(5).verdict(), r.toMachineRow());
        assertEquals("NONE", r.stateAxes().get("draftStored"));
        assertEquals("0", r.stateAxes().get("approvalRows"));
        assertEquals(0, f.drafts.totalRows());
        assertEquals(0, f.approvals.totalRows());
    }

    @Test
    @DisplayName("AC-N05 BLOCKED≠FAIL 口径钉：无失败码步（六步内 FAIL 计数=0）")
    void blockedIsNotFailure() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.NO_EVIDENCE,
                f.inputs("no-ev-5"));
        long fails = r.stages().stream()
                .filter(s -> s.verdict() == AcceptanceVerdict.FAIL).count();
        assertEquals(0, fails, "无证据是受控收口不是失败: " + r.toMachineRow());
        assertTrue(r.stages().stream().anyMatch(
                s -> s.verdict() == AcceptanceVerdict.BLOCKED));
    }
}
