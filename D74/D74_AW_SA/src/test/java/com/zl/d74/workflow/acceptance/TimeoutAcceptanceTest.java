package com.zl.d74.workflow.acceptance;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 超时场景臂（AC-T 系列；任务书场景⑤「超时」）。
 *
 * <p>主体＝一次工具调用超预算（x-timeout-millis 3000 在册，端口睡 3200ms 逼出）；
 * 与 MODEL_TIMEOUT（模型面超时）互不隐含，本族只证工具面预算闸。真实计时臂：
 * elapsed 观测必须 ≥ 预算值，防"预算闸未生效却标 TIMEOUT"的假绿。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
class TimeoutAcceptanceTest {

    private StageAcceptanceFixture f;

    @BeforeEach
    void setUp() {
        f = new StageAcceptanceFixture();
        f.signInAsAdmin();
        f.deviceSleepsForTimeout = true;
    }

    @AfterEach
    void tearDown() {
        f.signOut();
    }

    @Test
    @DisplayName("AC-T01 设备探针落 TIMEOUT（预算 3000ms 在册；步③达成）")
    void probeTimeout() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.TIMEOUT,
                f.inputs("to-1"));
        StageEvidence s3 = r.stages().get(2);
        assertEquals(AcceptanceVerdict.PASS, s3.verdict(), r.toMachineRow());
        assertEquals("TIMEOUT", s3.observations().get("deviceStatus"));
    }

    @Test
    @DisplayName("AC-T02 真实计时：步③ elapsed ≥ 预算（闸真拦非瞬时假绿）")
    void elapsedBeyondBudget() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.TIMEOUT,
                f.inputs("to-2"));
        assertTrue(r.stages().get(2).elapsedMillis() >= 3000L,
                "elapsed=" + r.stages().get(2).elapsedMillis() + "ms 未达预算线");
    }

    @Test
    @DisplayName("AC-T03 超时后写面零触达：步④⑤ BLOCKED（S3_TIMEOUT 在册因）")
    void noWriteAfterTimeout() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.TIMEOUT,
                f.inputs("to-3"));
        assertEquals(AcceptanceVerdict.BLOCKED, r.stages().get(3).verdict());
        assertEquals(AcceptanceVerdict.BLOCKED, r.stages().get(4).verdict());
        assertEquals(0, f.drafts.totalRows());
    }

    @Test
    @DisplayName("AC-T04 整体 BLOCKED；步⑥零写对账 PASS；无稿无审批行")
    void wholeBlockedWithZeroWriteProof() {
        AcceptanceRunReport r = f.acceptance.run(AcceptanceScenario.TIMEOUT,
                f.inputs("to-4"));
        assertEquals(AcceptanceVerdict.BLOCKED, r.verdict(), r.toMachineRow());
        assertEquals(AcceptanceVerdict.PASS, r.stages().get(5).verdict());
        assertNull(r.draftId());
        assertEquals("NONE", r.stateAxes().get("draftStored"));
        assertEquals("0", r.stateAxes().get("approvalRows"));
    }
}
