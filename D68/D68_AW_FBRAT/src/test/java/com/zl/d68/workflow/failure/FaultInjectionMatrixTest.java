package com.zl.d68.workflow.failure;

import com.zl.d68.tool.ToolFailureKind;
import com.zl.d68.workflow.contract.WorkflowNodeContract;
import com.zl.d68.workflow.mainline.MainlineClock;
import com.zl.d68.workflow.mainline.MainlineRequest;
import com.zl.d68.workflow.mainline.MainlineResult;
import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.model.WorkflowNode;
import com.zl.d68.workflow.model.WorkflowStage;
import com.zl.d68.workflow.state.WorkflowRunState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FI 族｜故障注入矩阵（需求「注入故障并验证达到重试上限后终止；禁止无限循环」的执行证据）。
 *
 * <p><b>注入方式与「不许改生产件」的取舍</b>：本类经 {@link WorkflowRecoveryController.MainlineRunner}
 * 端口注入假执行体（DEC-10 甲），而不是给 {@code WorkflowMainline} 加故障开关。
 * 理由是生产代码里留一个 {@code if (faultInjected)} 分支，等于让恢复语义多一条只在测试里走过的路径
 * ——本代要证的恰恰是「<b>结构上</b>不可能无限循环」。</p>
 *
 * <p><b>关键判据是 FI-03 的第二半</b>：恒失败场景下不仅结论要终止，还必须断言
 * <b>第三次 run 的调用次数恒为 0</b>。只断言「最终 FAILED」是弱判据——
 * 一个跑了一千次才失败的实现同样能通过；调用次数才是「禁止无限循环」的直接证据
 * （与 D66 ML-3/4/5 的「零调用」判据同一取向）。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
@DisplayName("FI 族｜故障注入下的重驱次数、入账行数与终止理由")
class FaultInjectionMatrixTest {

    private static final String CHAIN = "WFC-fedcba9876543210fedcba9876543210";

    private static final long FIRST_EPOCH = 1_770_000_000_000L;

    /** 可重驱的合成策略（RETRIEVE 声明 TIMEOUT 可重驱，前缀全可重放）。 */
    private static RecoveryPolicy redriveCapable(int cap) {
        Map<WorkflowNode, WorkflowNodeContract> table = new LinkedHashMap<>();
        table.put(WorkflowNode.RETRIEVE, RecoveryTestFixtures.replayableOn(WorkflowNode.RETRIEVE,
                ToolFailureKind.TIMEOUT));
        return new RecoveryPolicy(RecoveryTestFixtures.contractTable(table), cap);
    }

    @Test
    @DisplayName("FI-01 正常收口链只跑一次，恢复层不介入")
    void healthyChainRunsOnce() {
        ScriptedRunner runner = new ScriptedRunner();
        runner.enqueue(RecoveryTestFixtures.okRun("WFS-" + "1".repeat(32),
                RecoveryTestFixtures.FULL_PATH));
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory();
        WorkflowRecoveryController controller = controller(runner, RecoveryPolicy.standard(), ledger,
                new TestClock(0L), 8000L);

        RecoveryOutcome outcome = controller.execute(CHAIN, RecoveryTestFixtures.request("WFS-"
                + "1".repeat(32)));
        assertEquals(1, outcome.attempts());
        assertEquals(1, runner.calls);
        assertEquals(1, ledger.attemptsOf(CHAIN));
        assertEquals(RecoveryDisposition.CLOSE_WITH_ANSWER, outcome.finalDecision().disposition());
        assertFalse(outcome.redriven());
        assertFalse(outcome.terminated());
    }

    @Test
    @DisplayName("FI-02 首跑瞬态失败＋二跑成功：两次 run、两个 runId、同 traceId，结果取末次")
    void redriveOnTransientFailure() {
        String firstRun = "WFS-" + "2".repeat(32);
        MainlineRequest first = RecoveryTestFixtures.request(firstRun);
        MainlineResult failed = RecoveryTestFixtures.failingRun(firstRun,
                RecoveryTestFixtures.READ_ONLY_PREFIX, WorkflowNode.RETRIEVE,
                WorkflowFailureCode.TOOL_TIMEOUT, WorkflowStage.TIMEOUT);
        ScriptedRunner runner = new ScriptedRunner();
        runner.enqueue(failed);
        // 第二次 run 由控制器派生新 runId，夹具按"收到的实际请求"生成结果
        runner.onSecond = request -> RecoveryTestFixtures.okRun(request.runId(),
                RecoveryTestFixtures.FULL_PATH);
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory();
        WorkflowRecoveryController controller = controller(runner, redriveCapable(1), ledger,
                new TestClock(0L), 8000L);

        RecoveryOutcome outcome = controller.execute(CHAIN, first);
        assertEquals(2, outcome.attempts());
        assertEquals(2, runner.calls);
        assertEquals(2, ledger.attemptsOf(CHAIN));
        assertEquals(List.of("REDRIVE_ALLOWED", "NO_FAILURE"), outcome.reasons());
        assertNotEquals(firstRun, outcome.finalRunId(), "重驱必须换 runId（DEC-13 甲）");
        assertEquals(firstRun, outcome.traceAxisRunId(), "trace 轴必须保持在册首跑值");
        assertEquals(firstRun, runner.requests.get(1).traceId(), "重驱继承 traceId，两台账同轴");
        assertSame(outcome.results().get(1), outcome.result(), "业务结果必须取末次 run");
        assertEquals(WorkflowRunState.RUNNING, outcome.decisions().get(0).closingState());
        assertEquals(WorkflowRunState.SUCCEEDED, outcome.finalDecision().closingState());
    }

    @Test
    @DisplayName("FI-03 恒失败：恰好两次 run 后以「上限耗尽」终止，第三次调用数恒为 0")
    void persistentFailureStopsAtCap() {
        String firstRun = "WFS-" + "3".repeat(32);
        ScriptedRunner runner = new ScriptedRunner();
        runner.alwaysFail = true;
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory();
        WorkflowRecoveryController controller = controller(runner, redriveCapable(1), ledger,
                new TestClock(0L), 8000L);

        RecoveryOutcome outcome = controller.execute(CHAIN, RecoveryTestFixtures.request(firstRun));
        assertEquals(2, outcome.attempts(), "允许 run 数＝首跑 1＋重驱 1");
        assertEquals(2, runner.calls, "调用次数即上限证据，不得出现第三次");
        assertEquals(RecoveryReason.BLOCKED_BY_ATTEMPT_CAP, outcome.finalDecision().reason());
        assertEquals(WorkflowRunState.FAILED, outcome.finalDecision().closingState());
        assertTrue(outcome.terminated());
        assertEquals(2, ledger.attemptsOf(CHAIN));
        // 上限＝2 时同一形状应多跑一次（证明上限确实生效，而非恒等于 2）
        ScriptedRunner wider = new ScriptedRunner();
        wider.alwaysFail = true;
        ChainAttemptLedger widerLedger = new ChainAttemptLedger.InMemory(2);
        WorkflowRecoveryController cap2 = controller(wider, redriveCapable(2), widerLedger,
                new TestClock(0L), 8000L);
        RecoveryOutcome three = cap2.execute(CHAIN, RecoveryTestFixtures.request(firstRun));
        assertEquals(3, three.attempts());
        assertEquals(3, wider.calls);
    }

    @Test
    @DisplayName("FI-04 链预算耗尽：一次 run 即以 EXPIRED 收口，且不再重驱")
    void chainBudgetExhaustedExpires() {
        String run = "WFS-" + "4".repeat(32);
        ScriptedRunner runner = new ScriptedRunner();
        runner.enqueue(RecoveryTestFixtures.failingRun(run, RecoveryTestFixtures.READ_ONLY_PREFIX,
                WorkflowNode.RETRIEVE, WorkflowFailureCode.TOOL_TIMEOUT, WorkflowStage.TIMEOUT));
        // 时钟一次跳 5 秒 > 链预算 2 秒，第 5 闸命中
        TestClock clock = new TestClock(5_000L);
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory();
        WorkflowRecoveryController controller = controller(runner, redriveCapable(1), ledger, clock,
                1000L);

        RecoveryOutcome outcome = controller.execute(CHAIN, RecoveryTestFixtures.request(run));
        assertEquals(1, outcome.attempts());
        assertEquals(1, runner.calls);
        assertEquals(RecoveryReason.BLOCKED_BY_CHAIN_BUDGET, outcome.finalDecision().reason());
        assertEquals(WorkflowRunState.EXPIRED, outcome.finalDecision().closingState());
        assertTrue(outcome.finalDecision().closingState().terminal(),
                "EXPIRED 必须是终态（在册 4 枚终态之一）");
    }

    @Test
    @DisplayName("FI-05 空检索注入：不重驱，以受控产出收口（重复外呼变不出证据）")
    void emptyEvidenceIsNotRetried() {
        String run = "WFS-" + "5".repeat(32);
        ScriptedRunner runner = new ScriptedRunner();
        runner.enqueue(RecoveryTestFixtures.failingRun(run, RecoveryTestFixtures.FULL_PATH,
                WorkflowNode.RETRIEVE, WorkflowFailureCode.NO_EVIDENCE, WorkflowStage.NO_HIT));
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory();
        WorkflowRecoveryController controller = controller(runner, redriveCapable(1), ledger,
                new TestClock(0L), 8000L);
        RecoveryOutcome outcome = controller.execute(CHAIN, RecoveryTestFixtures.request(run));
        assertEquals(1, outcome.attempts());
        assertEquals(RecoveryDisposition.CLOSE_WITH_ANSWER, outcome.finalDecision().disposition());
        assertEquals(RecoveryReason.FALLBACK_BY_EMPTY_EVIDENCE, outcome.finalDecision().reason());
    }

    @Test
    @DisplayName("FI-06 业务冲突注入：转人工，一次 run 收口")
    void businessConflictDefers() {
        String run = "WFS-" + "6".repeat(32);
        ScriptedRunner runner = new ScriptedRunner();
        runner.enqueue(RecoveryTestFixtures.failingRun(run, RecoveryTestFixtures.FULL_PATH,
                WorkflowNode.APPROVAL, WorkflowFailureCode.APPROVAL_IDEMPOTENCY_CONFLICT,
                WorkflowStage.REJECTED));
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory();
        WorkflowRecoveryController controller = controller(runner, redriveCapable(1), ledger,
                new TestClock(0L), 8000L);
        RecoveryOutcome outcome = controller.execute(CHAIN, RecoveryTestFixtures.request(run));
        assertEquals(1, outcome.attempts());
        assertEquals(RecoveryDisposition.DEFER_TO_HUMAN, outcome.finalDecision().disposition());
        assertEquals(FailureSource.BUSINESS_CONFLICT, outcome.finalDecision().source());
    }

    @Test
    @DisplayName("FI-07 入账行数恒等于 run 次数（先入账再决策，中断也不漏账）")
    void ledgerRowsEqualRunCount() {
        for (int cap = 0; cap <= 2; cap++) {
            ScriptedRunner runner = new ScriptedRunner();
            runner.alwaysFail = true;
            ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory(cap);
            WorkflowRecoveryController controller = controller(runner, redriveCapable(cap), ledger,
                    new TestClock(0L), 8000L);
            RecoveryOutcome outcome = controller.execute(CHAIN,
                    RecoveryTestFixtures.request("WFS-" + "7".repeat(32)));
            assertEquals(runner.calls, outcome.attempts(), "cap=" + cap);
            assertEquals(runner.calls, ledger.findByChainId(CHAIN).size(), "cap=" + cap);
            List<Integer> seq = new ArrayList<>();
            for (ChainAttemptRecord row : ledger.findByChainId(CHAIN)) {
                seq.add(row.attemptNo());
            }
            assertEquals(List.of(1, 2, 3).subList(0, runner.calls), seq,
                    "cap=" + cap + " 尝试号必须连续从 1 起");
        }
    }

    @Test
    @DisplayName("FI-08 执行体返回 null 即抛，不当成「跑过且没事」")
    void nullResultIsRejected() {
        ScriptedRunner runner = new ScriptedRunner();
        runner.returnNull = true;
        WorkflowRecoveryController controller = controller(runner, RecoveryPolicy.standard(),
                new ChainAttemptLedger.InMemory(), new TestClock(0L), 8000L);
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> controller.execute(CHAIN, RecoveryTestFixtures.request("WFS-" + "8".repeat(32))));
        assertTrue(ex.getMessage().startsWith("WF_RECOVERY_NULL_RESULT"), "实=" + ex.getMessage());
    }

    @Test
    @DisplayName("FI-09 链标识形态与单 run 预算在装配期即校验（不留到运行期）")
    void controllerAssemblyGuards() {
        ScriptedRunner runner = new ScriptedRunner();
        WorkflowRecoveryController controller = controller(runner, RecoveryPolicy.standard(),
                new ChainAttemptLedger.InMemory(), new TestClock(0L), 8000L);
        assertThrows(IllegalArgumentException.class,
                () -> controller.execute("WFS-" + "9".repeat(32),
                        RecoveryTestFixtures.request("WFS-" + "9".repeat(32))),
                "runId 形态不得冒充链标识");
        assertThrows(IllegalArgumentException.class,
                () -> controller.execute("WFC-not-a-valid-chain",
                        RecoveryTestFixtures.request("WFS-" + "9".repeat(32))));
        assertThrows(IllegalArgumentException.class,
                () -> controller(runner, RecoveryPolicy.standard(), new ChainAttemptLedger.InMemory(),
                        new TestClock(0L), 0L));
        assertEquals(16, controller.chainStepUpperBound(), "8 节点×(1+1)＝16");
        assertEquals(16000L, controller.chainDeadlineMillis());
        assertEquals("InMemory", controller.ledgerKind());
    }

    @Test
    @DisplayName("FI-10 结论件自证：判定序断裂或收口后仍有 run 即拒")
    void outcomeGuardsAreLive() {
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory();
        String chain = CHAIN;
        RecoveryDecision closing = RecoveryPolicy.standard().decide(RecoveryContext.noFailure(chain,
                "WFS-" + "a".repeat(32), 1, RecoveryTestFixtures.FULL_PATH, 1000L));
        assertThrows(IllegalArgumentException.class, () -> new RecoveryOutcome(chain, 2,
                List.of(), List.of(closing), "WFS-" + "a".repeat(32)), "空 results 不是一次链");
        assertThrows(IllegalArgumentException.class, () -> new RecoveryOutcome(chain, 1,
                List.of(RecoveryTestFixtures.okRun("WFS-" + "a".repeat(32),
                        RecoveryTestFixtures.FULL_PATH)),
                List.of(closing, closing), "WFS-" + "a".repeat(32)), "两判定一 run 即轴断裂");
        assertEquals(1, ledger.chainCount() == 0 ? 1 : 0, "未入账时链数为 0（空表不是失败）");
    }

    // ---------- 夹具 ----------

    private static WorkflowRecoveryController controller(WorkflowRecoveryController.MainlineRunner runner,
                                                          RecoveryPolicy policy,
                                                          ChainAttemptLedger ledger,
                                                          MainlineClock clock, long perRunMillis) {
        return new WorkflowRecoveryController(runner, policy, ledger, clock, perRunMillis);
    }

    /** 可编程执行体（记录收到的每个请求，据脚本产出结果）。 */
    private static final class ScriptedRunner implements WorkflowRecoveryController.MainlineRunner {

        private final List<MainlineResult> script = new ArrayList<>();

        private final List<MainlineRequest> requests = new ArrayList<>();

        private java.util.function.Function<MainlineRequest, MainlineResult> onSecond;

        private boolean alwaysFail;

        private boolean returnNull;

        private int calls;

        void enqueue(MainlineResult result) {
            script.add(result);
        }

        @Override
        public MainlineResult run(MainlineRequest request) {
            requests.add(request);
            calls++;
            if (returnNull) {
                return null;
            }
            if (alwaysFail) {
                return RecoveryTestFixtures.failingRun(request.runId(),
                        RecoveryTestFixtures.READ_ONLY_PREFIX, WorkflowNode.RETRIEVE,
                        WorkflowFailureCode.TOOL_TIMEOUT, WorkflowStage.TIMEOUT);
            }
            if (calls == 2 && onSecond != null) {
                return onSecond.apply(request);
            }
            return script.get(calls - 1);
        }
    }

    /** 可控单调时钟（一次推进整段毫秒，用来精确命中预算闸；零生产开关）。 */
    private static final class TestClock implements MainlineClock {

        private final long advanceNanos;

        private long reads;

        TestClock(long advanceMillis) {
            this.advanceNanos = advanceMillis * 1_000_000L;
        }

        @Override
        public LocalDateTime now() {
            return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(FIRST_EPOCH
                    + reads * advanceNanos / 1_000_000L), java.time.ZoneId.systemDefault());
        }

        @Override
        public long nanoTime() {
            long value = reads * advanceNanos;
            reads++;
            return value;
        }
    }
}
