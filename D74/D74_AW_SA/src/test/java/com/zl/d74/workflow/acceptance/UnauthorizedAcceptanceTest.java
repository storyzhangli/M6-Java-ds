package com.zl.d74.workflow.acceptance;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 越权场景臂（AC-U 系列；任务书场景③「越权」三子臂缝合）。
 *
 * <p><b>闸的落点分层（P1 架构判定在册）</b>：审批角色闸在 controller
 * {@code requireAdmin}，service 层无角色码——所以本场景在 service 层的越权表达
 * 是「身份缺席」形制：①主链无身份 DENIED 臂（N1 fail-closed）；②工具面双探针
 * DENIED（G 闸真拦）；③无稿审批与不存在同型不可见（D-05/I7，4042 同码）。
 * 三子臂共同兑现「越权不产生任何副作用」。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
class UnauthorizedAcceptanceTest {

    private StageAcceptanceFixture f;

    @BeforeEach
    void setUp() {
        f = new StageAcceptanceFixture();
        // 身份缺席：不登录 + 主链无身份臂（holder 由 mainline.run 的 restore 面决定）
        f.signOut();
        f.mainlineFixture.withoutAuth();
    }

    @Test
    @DisplayName("AC-U01 越权：整体 PASS＝闸拦达成；步②检索段未进入（越权臂步序≤2）")
    void unauthorizedWholePass() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.UNAUTHORIZED,
                f.inputs("un-1"));
        assertEquals(AcceptanceVerdict.PASS, r.verdict(), r.toMachineRow());
        assertEquals("false", r.stages().get(1).observations().get("retrieveStepPresent"),
                "鉴权拒后不得进检索段: " + r.toMachineRow());
    }

    @Test
    @DisplayName("AC-U02 步③：双探针 DENIED（身份缺席调工具面，OK/EMPTY 即闸穿）")
    void toolSurfaceDenied() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.UNAUTHORIZED,
                f.inputs("un-2"));
        StageEvidence s3 = r.stages().get(2);
        assertEquals(AcceptanceVerdict.PASS, s3.verdict(), r.toMachineRow());
        assertEquals("DENIED", s3.observations().get("deviceStatus"));
        assertEquals("DENIED", s3.observations().get("ticketStatus"));
    }

    @Test
    @DisplayName("AC-U03 步④：建稿 DENIED 且零草稿（非授权身份不得产生待审稿）")
    void noDraftSideEffect() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.UNAUTHORIZED,
                f.inputs("un-3"));
        StageEvidence s4 = r.stages().get(3);
        assertEquals(AcceptanceVerdict.PASS, s4.verdict(), r.toMachineRow());
        assertEquals("DENIED", s4.observations().get("draftToolStatus"));
        assertEquals("false", s4.observations().get("draftIdPresent"));
        assertEquals(0, f.drafts.totalRows());
        assertEquals(0, f.draftAdapterCalls.get());
    }

    @Test
    @DisplayName("AC-U04 步⑤：无稿审批与不存在同型同码（D-05 不可见性，非 403 泄露）")
    void approvalBlindArm() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.UNAUTHORIZED,
                f.inputs("un-4"));
        StageEvidence s5 = r.stages().get(4);
        assertEquals(AcceptanceVerdict.PASS, s5.verdict(), r.toMachineRow());
        assertEquals("APPROVAL_DRAFT_NOT_FOUND", s5.observations().get("approvalCode"));
        assertEquals("false", s5.observations().get("effective"));
    }

    @Test
    @DisplayName("AC-U05 步⑥：全轴零副作用对账（无稿、审批零行；闸拦即链路成功在册语义）")
    void resolveZeroSideEffects() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.UNAUTHORIZED,
                f.inputs("un-5"));
        assertNull(r.draftId());
        assertEquals("NONE", r.stateAxes().get("draftStored"));
        assertEquals("0", r.stateAxes().get("approvalRows"));
        assertEquals("0", r.stateAxes().get("approvalEffectiveRows"));
        // 在册口径（主链权威，非本层自造）：状态轴 SUCCEEDED＝"链跑完且治理动作正确"，
        // 越权被正确拒绝同样落 SUCCEEDED——本场景的对账主体是副作用轴恒零，不是轴值本身。
        assertEquals(0, f.drafts.totalRows());
        assertEquals(0, f.approvals.totalRows());
        assertEquals(0, f.draftAdapterCalls.get());
    }
}
