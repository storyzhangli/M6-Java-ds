package com.zl.d74.workflow.acceptance;

import com.zl.d74.tool.ToolStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工具失败场景臂（AC-F 系列；任务书场景④「工具失败」）。
 *
 * <p>注入位点＝设备端口抛异常（外部世界故障），在册形制＝工具面受控
 * {@code ERROR}（禁伪装 EMPTY，KP4）；后续写面不得被驱动（失败注入之后
 * 还建稿会污染对账基线）。步⑥对账主体＝零写证明。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
class ToolFailureAcceptanceTest {

    private StageAcceptanceFixture f;

    @BeforeEach
    void setUp() {
        f = new StageAcceptanceFixture();
        f.signInAsAdmin();
        f.deviceThrows = true;
    }

    @AfterEach
    void tearDown() {
        f.signOut();
    }

    @Test
    @DisplayName("AC-F01 设备端口异常→受控 ERROR（码面在册，非 EMPTY 非伪装成功）")
    void devicePortErrorControlled() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.TOOL_FAILURE,
                f.inputs("tf-1"));
        StageEvidence s3 = r.stages().get(2);
        assertEquals(AcceptanceVerdict.PASS, s3.verdict(), r.toMachineRow());
        assertEquals("ERROR", s3.observations().get("deviceStatus"));
        assertEquals(1, f.deviceCalls.get());
    }

    @Test
    @DisplayName("AC-F02 失败后写面零触达：步④⑤ BLOCKED（S3_TOOL_FAILURE 在册因）")
    void noWriteAfterFailure() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.TOOL_FAILURE,
                f.inputs("tf-2"));
        assertEquals(AcceptanceVerdict.BLOCKED, r.stages().get(3).verdict());
        assertEquals(AcceptanceVerdict.BLOCKED, r.stages().get(4).verdict());
        assertEquals(0, f.draftAdapterCalls.get());
        assertEquals(0, f.drafts.totalRows());
        assertEquals(0, f.approvals.totalRows());
    }

    @Test
    @DisplayName("AC-F03 主链不受工具面故障影响（注入面隔离：本场景草稿轨关闭，回答轨 7 步）")
    void mainlineIsolation() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.TOOL_FAILURE,
                f.inputs("tf-3"));
        assertEquals("ANSWERED", r.stages().get(0).observations()
                .get("mainlineOutcome"), r.toMachineRow());
        assertEquals("7", r.stages().get(0).observations().get("stepCount"));
    }

    @Test
    @DisplayName("AC-F04 整体 BLOCKED 非 FAIL：受控失败＝步③达成，后段前置缺席")
    void wholeBlockedNotFail() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.TOOL_FAILURE,
                f.inputs("tf-4"));
        assertEquals(AcceptanceVerdict.BLOCKED, r.verdict(), r.toMachineRow());
        long fails = r.stages().stream()
                .filter(s -> s.verdict() == AcceptanceVerdict.FAIL).count();
        assertEquals(0, fails);
        assertEquals(AcceptanceVerdict.PASS, r.stages().get(5).verdict(),
                "零写对账必须达成: " + r.toMachineRow());
        assertNull(r.draftId());
    }

    @Test
    @DisplayName("AC-F05 ERROR≠EMPTY：端口异常落 ERROR 码位（受控失败，禁伪装空结果）")
    void errorCodeNotWashed() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.TOOL_FAILURE,
                f.inputs("tf-5"));
        String status = r.stages().get(2).observations().get("deviceStatus");
        assertEquals("ERROR", status,
                "端口异常被归并成非 ERROR 码位（四码不互洗）: " + status);
    }

    @Test
    @DisplayName("AC-F06 端口抛异常不外泄到验收层（run 正常返回报告，零抛出）")
    void exceptionContained() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.TOOL_FAILURE,
                f.inputs("tf-6"));
        assertEquals(6, r.stages().size());
        assertEquals(ToolStatus.ERROR,
                ToolStatus.valueOf(r.stages().get(2).observations().get("deviceStatus")));
    }
}
