package com.zl.d74.workflow.acceptance;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 重复执行场景臂（AC-D 系列；任务书场景⑥「重复执行」＝幂等轴）。
 *
 * <p>两条幂等轴同场景缝合：①建稿二连击同键复用同一 draftId（
 * {@code TicketDraftIdempotencyPolicy}＋uk 单源，重复不是失败）；②同决策审批
 * 重放回显 {@code APPROVAL_IDEMPOTENT_REPLAY}（{@code TicketApprovalIdempotencyPolicy}，
 * 重放先于写路径）。行数与状态零漂移＝验收主体。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
class DuplicateExecutionAcceptanceTest {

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
    @DisplayName("AC-D01 建稿二连击：同 draftId 复用，适配器触达 2 次而仓储行数=1")
    void draftIdempotency() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.DUPLICATE_EXECUTION,
                f.inputs("dup-1"));
        StageEvidence s4 = r.stages().get(3);
        assertEquals(AcceptanceVerdict.PASS, s4.verdict(), r.toMachineRow());
        assertEquals("true", s4.observations().get("sameDraftId"));
        assertEquals("1", s4.observations().get("rowsAfterDuplicate"));
        assertEquals(2, f.draftAdapterCalls.get());
        assertEquals(1, f.drafts.totalRows());
        assertNotNull(r.draftId());
    }

    @Test
    @DisplayName("AC-D02 审批重放：REPLAY 码回显且首次生效不漂移（九行表重放行在册）")
    void approvalReplayEcho() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.DUPLICATE_EXECUTION,
                f.inputs("dup-2"));
        StageEvidence s5 = r.stages().get(4);
        assertEquals(AcceptanceVerdict.PASS, s5.verdict(), r.toMachineRow());
        assertEquals("SUCCESS", s5.observations().get("approvalCode"));
        assertEquals("APPROVAL_IDEMPOTENT_REPLAY", s5.observations().get("replayCode"));
        assertEquals("true", s5.observations().get("effective"));
    }

    @Test
    @DisplayName("AC-D03 行数对账：重放不产生第二条审批行（审批表全表=1）")
    void noRowDrift() {
        f.acceptance.run(AcceptanceScenario.DUPLICATE_EXECUTION, f.inputs("dup-3"));
        assertEquals(1, f.approvals.totalRows(),
                "重放路径必须零追加（写路径在重放判定前止步）");
    }

    @Test
    @DisplayName("AC-D04 整体 PASS＋终态一致（APPROVED 单例，重放前后状态轴不动）")
    void wholePassAndStateConsistent() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.DUPLICATE_EXECUTION,
                f.inputs("dup-4"));
        assertEquals(AcceptanceVerdict.PASS, r.verdict(), r.toMachineRow());
        assertEquals("APPROVED", r.stateAxes().get("draftStored"));
        assertTrue(Long.parseLong(r.stateAxes().get("approvalEffectiveRows")) >= 1);
    }
}
