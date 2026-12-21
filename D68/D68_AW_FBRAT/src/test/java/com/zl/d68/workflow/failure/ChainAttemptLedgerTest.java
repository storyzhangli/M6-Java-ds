package com.zl.d68.workflow.failure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.zl.d68.workflow.failure.mapper.ChainAttemptMapper;
import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.model.WorkflowNode;
import com.zl.d68.workflow.state.WorkflowRunState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CL 族｜链尝试台账（内存臂，与库臂共用同一组结构闸）。
 *
 * <p><b>本代新增的「重复事件」判据落在这里</b>：同链同尝试号只允许一行——
 * 全等则幂等返 0，不等则拒。这条判据在 D67 的对应物是「同 trace 一条判定」，
 * 但本代的键多了一维（{@code chain_id + attempt_no}），因为它承载的是<b>跨 run</b> 的进度。</p>
 *
 * <p><b>CL-11 用替身 Mapper 证明「校验先于库面」</b>：伪造码值必须在进入
 * {@code mapper.insert} <b>之前</b>就被拒（调用计数恒 0）。否则「结构闸有效」
 * 只是从异常类型反推的猜测——真库里塞进脏值才是这张表的实际后果。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
@DisplayName("CL 族｜链尝试台账的入账闸、幂等与双臂同判据")
class ChainAttemptLedgerTest {

    private static final String CHAIN = "WFC-0f1e2d3c4b5a69780f1e2d3c4b5a6978";

    private static final String RUN_A = "WFS-0f1e2d3c4b5a69780f1e2d3c4b5a6978";

    private static final String RUN_B = "WFS-1a2b3c4d5e6f70811a2b3c4d5e6f7081";

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 21, 10, 0, 0);

    @Test
    @DisplayName("CL-01 合法行入账：返 1、可按链读回、链数与次数同步")
    void appendAcceptsWellFormedRow() {
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory();
        assertEquals(1, ledger.append(row(1, RUN_A, RecoveryDisposition.RETRY_REDRIVE,
                RecoveryReason.REDRIVE_ALLOWED, WorkflowRunState.RUNNING,
                WorkflowFailureCode.TOOL_TIMEOUT)));
        assertEquals(1, ledger.attemptsOf(CHAIN));
        assertEquals(1, ledger.chainCount());
        List<ChainAttemptRecord> held = ledger.findByChainId(CHAIN);
        assertEquals(1, held.size());
        assertEquals(RUN_A, held.get(0).runId());
        assertEquals("RETRY_REDRIVE", held.get(0).disposition());
        assertEquals(WorkflowRunState.RUNNING.code(), held.get(0).closingState());
        assertTrue(held.get(0).budgetRemainedMs() >= 0L, "预算列不得为负");
    }

    @Test
    @DisplayName("CL-02 跳号即拒（尝试号必须连续，跳号＝在链外伪造进度）")
    void gapIsRejected() {
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory();
        // 双臂同判据：跳号与改写在两臂上都走 IllegalStateException（机读前缀区分具体拒绝理由）
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> ledger.append(row(3, RUN_A, RecoveryDisposition.TERMINATE,
                        RecoveryReason.BLOCKED_BY_ATTEMPT_CAP, WorkflowRunState.FAILED,
                        WorkflowFailureCode.TOOL_TIMEOUT)));
        assertTrue(ex.getMessage().startsWith("WF_ATTEMPT_REJECT_GAP"), "实=" + ex.getMessage());
        assertEquals(0, ledger.attemptsOf(CHAIN), "被拒的行不得留下半行");
    }

    @Test
    @DisplayName("CL-03 同号重放且结论全等 → 幂等返 0，不落第二行")
    void identicalReplayIsIdempotent() {
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory();
        ChainAttemptRecord first = row(1, RUN_A, RecoveryDisposition.TERMINATE,
                RecoveryReason.BLOCKED_BY_ATTEMPT_CAP, WorkflowRunState.FAILED,
                WorkflowFailureCode.TOOL_TIMEOUT);
        assertEquals(1, ledger.append(first));
        ChainAttemptRecord replay = new ChainAttemptRecord(first.chainId(), first.runId(),
                first.tenantId(), first.attemptNo(), first.source(), first.failureCode(),
                first.failedNode(), first.disposition(), first.reason(), first.closingState(),
                first.executedNodes(), first.budgetRemainedMs(), T0.plusHours(3));
        assertEquals(0, ledger.append(replay), "剔除时刻后全等即幂等（重放不制造第二行）");
        assertEquals(1, ledger.attemptsOf(CHAIN));
    }

    @Test
    @DisplayName("CL-04 同号但结论不同 → 拒（同一次尝试不可能给出两种判定）")
    void sameAttemptDifferentConclusionIsRejected() {
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory(2);
        ledger.append(row(1, RUN_A, RecoveryDisposition.TERMINATE,
                RecoveryReason.BLOCKED_BY_ATTEMPT_CAP, WorkflowRunState.FAILED,
                WorkflowFailureCode.TOOL_TIMEOUT));
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> ledger.append(row(1, RUN_A, RecoveryDisposition.RETRY_REDRIVE,
                        RecoveryReason.REDRIVE_ALLOWED, WorkflowRunState.RUNNING,
                        WorkflowFailureCode.TOOL_TIMEOUT)));
        assertTrue(ex.getMessage().startsWith("WF_ATTEMPT_REJECT_REROLL"), "实=" + ex.getMessage());
    }

    @Test
    @DisplayName("CL-05 越出允许 run 数的行不得入账（cap=1 时第 3 次即拒；cap=2 时第 3 次合法）")
    void runCapIsEnforcedOnAppend() {
        ChainAttemptLedger cap1 = new ChainAttemptLedger.InMemory(1);
        cap1.append(row(1, RUN_A, RecoveryDisposition.RETRY_REDRIVE, RecoveryReason.REDRIVE_ALLOWED,
                WorkflowRunState.RUNNING, WorkflowFailureCode.TOOL_TIMEOUT));
        cap1.append(row(2, RUN_B, RecoveryDisposition.TERMINATE, RecoveryReason.BLOCKED_BY_ATTEMPT_CAP,
                WorkflowRunState.FAILED, WorkflowFailureCode.TOOL_TIMEOUT));
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> cap1.append(row(3, RUN_B, RecoveryDisposition.TERMINATE,
                        RecoveryReason.BLOCKED_BY_ATTEMPT_CAP, WorkflowRunState.FAILED,
                        WorkflowFailureCode.TOOL_TIMEOUT)));
        assertTrue(ex.getMessage().startsWith("WF_LOOP_GUARD_TRIP"), "实=" + ex.getMessage());
        assertEquals(2, cap1.attemptsOf(CHAIN), "合法的最后一次必须已入账（不被误当成越限）");

        ChainAttemptLedger cap2 = new ChainAttemptLedger.InMemory(2);
        cap2.append(row(1, RUN_A, RecoveryDisposition.RETRY_REDRIVE, RecoveryReason.REDRIVE_ALLOWED,
                WorkflowRunState.RUNNING, WorkflowFailureCode.TOOL_TIMEOUT));
        cap2.append(row(2, RUN_B, RecoveryDisposition.RETRY_REDRIVE, RecoveryReason.REDRIVE_ALLOWED,
                WorkflowRunState.RUNNING, WorkflowFailureCode.TOOL_TIMEOUT));
        assertEquals(1, cap2.append(row(3, RUN_B, RecoveryDisposition.TERMINATE,
                RecoveryReason.BLOCKED_BY_ATTEMPT_CAP, WorkflowRunState.FAILED,
                WorkflowFailureCode.TOOL_TIMEOUT)), "cap=2 时第 3 次仍在允许 run 数内");
    }

    @Test
    @DisplayName("CL-06 码列越界一律拒（四枚码列各造一枚伪造值，含 RETRY_FOREVER）")
    void unknownCodesAreRejected() {
        List<String> rejected = new ArrayList<>();
        rejected.add(tryAppend(b -> new ChainAttemptRecord(CHAIN, RUN_A, "two-fixture-tenant", 1,
                "SOURCE_NOT_REAL", b.failureCode(), b.failedNode(), b.disposition(), b.reason(),
                b.closingState(), b.executedNodes(), b.budgetRemainedMs(), T0)));
        rejected.add(tryAppend(b -> new ChainAttemptRecord(CHAIN, RUN_A, "two-fixture-tenant", 1,
                b.source(), "CODE_NOT_REAL", b.failedNode(), b.disposition(), b.reason(),
                b.closingState(), b.executedNodes(), b.budgetRemainedMs(), T0)));
        rejected.add(tryAppend(b -> new ChainAttemptRecord(CHAIN, RUN_A, "two-fixture-tenant", 1,
                b.source(), b.failureCode(), b.failedNode(), "RETRY_FOREVER", b.reason(),
                b.closingState(), b.executedNodes(), b.budgetRemainedMs(), T0)));
        rejected.add(tryAppend(b -> new ChainAttemptRecord(CHAIN, RUN_A, "two-fixture-tenant", 1,
                b.source(), b.failureCode(), b.failedNode(), b.disposition(), "REASON_NOT_REAL",
                b.closingState(), b.executedNodes(), b.budgetRemainedMs(), T0)));
        rejected.add(tryAppend(b -> new ChainAttemptRecord(CHAIN, RUN_A, "two-fixture-tenant", 1,
                b.source(), b.failureCode(), b.failedNode(), b.disposition(), b.reason(),
                "TIME_TRAVELLING", b.executedNodes(), b.budgetRemainedMs(), T0)));
        for (String message : rejected) {
            assertTrue(message.startsWith("WF_ATTEMPT_REJECT_CODE"), "应为码列拒，实=" + message);
        }
        assertEquals(5, rejected.size());
    }

    @Test
    @DisplayName("CL-07 无失败行以空串占位合法（禁「无」/NA/NULL 三套并存）")
    void noFailureRowUsesEmptyPlaceholder() {
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory();
        ChainAttemptRecord none = new ChainAttemptRecord(CHAIN, RUN_A, "two-fixture-tenant", 1,
                ChainAttemptRecord.NONE, ChainAttemptRecord.NONE, ChainAttemptRecord.NONE,
                RecoveryDisposition.CLOSE_WITH_ANSWER.name(), RecoveryReason.NO_FAILURE.name(),
                WorkflowRunState.SUCCEEDED.code(), 8, 1000L, T0);
        assertEquals(1, ledger.append(none));
        assertEquals(ChainAttemptRecord.NONE, ledger.findByChainId(CHAIN).get(0).failureCode());
        // 半空（有码无源）必须被拒——否则台账出现「失败但不知属哪族」的不可解释行
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> ledger.append(new ChainAttemptRecord(CHAIN, RUN_B, "two-fixture-tenant", 2,
                        ChainAttemptRecord.NONE, WorkflowFailureCode.TOOL_TIMEOUT.name(),
                        WorkflowNode.RETRIEVE.name(), RecoveryDisposition.TERMINATE.name(),
                        RecoveryReason.BLOCKED_BY_ATTEMPT_CAP.name(), WorkflowRunState.FAILED.code(),
                        4, 0L, T0)));
        assertTrue(ex.getMessage().startsWith("WF_ATTEMPT_REJECT_PAIRING"), "实=" + ex.getMessage());
    }

    @Test
    @DisplayName("CL-08 标识与身份轴闸：链/跑形态、租户归一、身份缺失不得为空串")
    void identityAndShapeGates() {
        ChainAttemptRecord base = row(1, RUN_A, RecoveryDisposition.TERMINATE,
                RecoveryReason.DEFER_BY_BUSINESS_CONFLICT, WorkflowRunState.SUCCEEDED,
                WorkflowFailureCode.EVIDENCE_CONFLICT);
        assertTrue(ChainAttemptRecord.identity(null).equals("UNATTRIBUTED"),
                "身份缺失必须归一为在册哨兵（复用 WorkflowMainline.UNATTRIBUTED 单源）");
        assertTrue(base.tenantId().startsWith("two-fixture-"));
        assertThrows(IllegalArgumentException.class, () -> ChainAttemptLedger.requireShape(
                new ChainAttemptRecord("WFC-short", base.runId(), base.tenantId(), 1, base.source(),
                        base.failureCode(), base.failedNode(), base.disposition(), base.reason(),
                        base.closingState(), 1, 0L, T0)));
        assertThrows(IllegalArgumentException.class, () -> ChainAttemptLedger.requireShape(
                new ChainAttemptRecord(base.chainId(), "WFS-short", base.tenantId(), 1, base.source(),
                        base.failureCode(), base.failedNode(), base.disposition(), base.reason(),
                        base.closingState(), 1, 0L, T0)));
        assertThrows(IllegalArgumentException.class, () -> ChainAttemptLedger.requireShape(
                new ChainAttemptRecord(base.chainId(), base.runId(), "", 1, base.source(),
                        base.failureCode(), base.failedNode(), base.disposition(), base.reason(),
                        base.closingState(), 1, 0L, T0)));
    }

    @Test
    @DisplayName("CL-09 数值与时刻轴闸：负节点数、负预算、缺时刻均拒")
    void numericAndTimeGates() {
        ChainAttemptRecord base = row(1, RUN_A, RecoveryDisposition.TERMINATE,
                RecoveryReason.BLOCKED_BY_CHAIN_BUDGET, WorkflowRunState.EXPIRED,
                WorkflowFailureCode.TOOL_TIMEOUT);
        assertThrows(IllegalArgumentException.class, () -> ChainAttemptLedger.requireShape(
                new ChainAttemptRecord(base.chainId(), base.runId(), base.tenantId(), 1, base.source(),
                        base.failureCode(), base.failedNode(), base.disposition(), base.reason(),
                        base.closingState(), -1, 0L, T0)));
        assertThrows(IllegalArgumentException.class, () -> ChainAttemptLedger.requireShape(
                new ChainAttemptRecord(base.chainId(), base.runId(), base.tenantId(), 1, base.source(),
                        base.failureCode(), base.failedNode(), base.disposition(), base.reason(),
                        base.closingState(), 1, -1L, T0)));
        assertThrows(IllegalArgumentException.class, () -> ChainAttemptLedger.requireShape(
                new ChainAttemptRecord(base.chainId(), base.runId(), base.tenantId(), 1, base.source(),
                        base.failureCode(), base.failedNode(), base.disposition(), base.reason(),
                        base.closingState(), 1, 0L, null)));
    }

    @Test
    @DisplayName("CL-10 读面：缺链返空表（空表不等于失败），多行按尝试号升序")
    void readSideOnEmptyAndOrdering() {
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory(2);
        String otherChain = "WFC-99887766554433229988776655443322";
        assertTrue(ledger.findByChainId(otherChain).isEmpty(), "缺链必须回空表而非抛");
        assertEquals(0, ledger.attemptsOf(otherChain));
        ledger.append(row(1, RUN_A, RecoveryDisposition.RETRY_REDRIVE, RecoveryReason.REDRIVE_ALLOWED,
                WorkflowRunState.RUNNING, WorkflowFailureCode.TOOL_TIMEOUT));
        ledger.append(row(2, RUN_B, RecoveryDisposition.RETRY_REDRIVE, RecoveryReason.REDRIVE_ALLOWED,
                WorkflowRunState.RUNNING, WorkflowFailureCode.TOOL_TIMEOUT));
        ledger.append(row(3, RUN_B, RecoveryDisposition.TERMINATE, RecoveryReason.BLOCKED_BY_ATTEMPT_CAP,
                WorkflowRunState.FAILED, WorkflowFailureCode.TOOL_TIMEOUT));
        List<Integer> seq = new ArrayList<>();
        for (ChainAttemptRecord r : ledger.findByChainId(CHAIN)) {
            seq.add(r.attemptNo());
        }
        assertEquals(List.of(1, 2, 3), seq);
        assertEquals(1, ledger.chainCount());
        assertThrows(IllegalArgumentException.class, () -> ledger.findByChainId("nope"));
    }

    @Test
    @DisplayName("CL-11 库臂同判据：伪造行在触达 mapper 之前即被拒（insert 调用数恒 0）")
    void mybatisArmValidatesBeforeReachingDatabase() {
        AtomicInteger inserts = new AtomicInteger();
        ChainAttemptMapper fake = fakeMapper(inserts);
        MybatisChainAttemptLedger ledger = new MybatisChainAttemptLedger(fake, 1);
        ChainAttemptRecord forged = new ChainAttemptRecord(CHAIN, RUN_A, "two-fixture-tenant", 1,
                FailureSource.TOOL_FAILURE.name(), WorkflowFailureCode.TOOL_TIMEOUT.name(),
                WorkflowNode.RETRIEVE.name(), "RETRY_FOREVER", RecoveryReason.REDRIVE_ALLOWED.name(),
                WorkflowRunState.RUNNING.code(), 4, 1000L, T0);
        assertThrows(IllegalArgumentException.class, () -> ledger.append(forged));
        assertEquals(0, inserts.get(), "结构闸必须早于库面（脏值不得到达 insert）");

        assertEquals(1, ledger.append(row(1, RUN_A, RecoveryDisposition.RETRY_REDRIVE,
                RecoveryReason.REDRIVE_ALLOWED, WorkflowRunState.RUNNING,
                WorkflowFailureCode.TOOL_TIMEOUT)));
        assertEquals(1, inserts.get(), "合法行应恰好一次 insert（统计口径：mapper.insert 调用数）");
        assertEquals(1, ledger.redriveCap());
    }

    @Test
    @DisplayName("CL-12 双臂同值：同一组行在内存臂与库臂得到相同的接受/拒绝判定")
    void bothArmsAgreeOnAcceptance() {
        List<ChainAttemptRecord> probes = List.of(
                row(1, RUN_A, RecoveryDisposition.RETRY_REDRIVE, RecoveryReason.REDRIVE_ALLOWED,
                        WorkflowRunState.RUNNING, WorkflowFailureCode.TOOL_TIMEOUT),
                new ChainAttemptRecord(CHAIN, RUN_A, "two-fixture-tenant", 2, "NOT_A_SOURCE",
                        WorkflowFailureCode.TOOL_TIMEOUT.name(), WorkflowNode.RETRIEVE.name(),
                        RecoveryDisposition.TERMINATE.name(), RecoveryReason.BLOCKED_BY_ATTEMPT_CAP.name(),
                        WorkflowRunState.FAILED.code(), 1, 0L, T0));
        ChainAttemptLedger memory = new ChainAttemptLedger.InMemory(2);
        ChainAttemptLedger database = new MybatisChainAttemptLedger(fakeMapper(new AtomicInteger()), 2);
        for (ChainAttemptRecord probe : probes) {
            assertEquals(accepts(memory, probe), accepts(database, probe),
                    "双臂对同一行的接受性必须一致，否则内存穷举测试失真：" + probe);
        }
        assertFalse(accepts(memory, new ChainAttemptRecord(CHAIN, RUN_A, "two-fixture-tenant", 9,
                FailureSource.TOOL_FAILURE.name(), WorkflowFailureCode.TOOL_TIMEOUT.name(),
                WorkflowNode.RETRIEVE.name(), RecoveryDisposition.TERMINATE.name(),
                RecoveryReason.BLOCKED_BY_ATTEMPT_CAP.name(), WorkflowRunState.FAILED.code(),
                1, 0L, T0)), "序号断裂在双臂都不可入账");
    }

    // ---------- 夹具 ----------

    private static ChainAttemptRecord row(int attemptNo, String runId, RecoveryDisposition disposition,
                                          RecoveryReason reason, WorkflowRunState state,
                                          WorkflowFailureCode code) {
        return new ChainAttemptRecord(CHAIN, runId, "two-fixture-tenant", attemptNo,
                FailureSource.of(code).name(), code.name(), WorkflowNode.RETRIEVE.name(),
                disposition.name(), reason.name(), state.code(), 4, 1000L, T0);
    }

    private static String tryAppend(java.util.function.Function<ChainAttemptRecord,
            ChainAttemptRecord> mutator) {
        ChainAttemptLedger ledger = new ChainAttemptLedger.InMemory(2);
        ChainAttemptRecord base = new ChainAttemptRecord(CHAIN, RUN_A, "two-fixture-tenant", 1,
                FailureSource.TOOL_FAILURE.name(), WorkflowFailureCode.TOOL_TIMEOUT.name(),
                WorkflowNode.RETRIEVE.name(), RecoveryDisposition.TERMINATE.name(),
                RecoveryReason.BLOCKED_BY_ATTEMPT_CAP.name(), WorkflowRunState.FAILED.code(),
                4, 0L, T0);
        try {
            ledger.append(mutator.apply(base));
            return "ACCEPTED";
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return ex.getMessage() == null ? ex.getClass().getName() : ex.getMessage();
        }
    }

    private static boolean accepts(ChainAttemptLedger ledger, ChainAttemptRecord probe) {
        try {
            ledger.append(probe);
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /** 替身 Mapper（JDK 动态代理，只统计 insert 调用；本仓既有测试同形制）。 */
    private static ChainAttemptMapper fakeMapper(AtomicInteger inserts) {
        return (ChainAttemptMapper) Proxy.newProxyInstance(
                ChainAttemptMapper.class.getClassLoader(),
                new Class<?>[]{ChainAttemptMapper.class},
                (proxy, method, args) -> {
                    if ("insert".equals(method.getName())) {
                        inserts.incrementAndGet();
                        return 1;
                    }
                    if ("toString".equals(method.getName())) {
                        return "ChainAttemptMapper$Fake";
                    }
                    if ("hashCode".equals(method.getName())) {
                        return System.identityHashCode(proxy);
                    }
                    if ("equals".equals(method.getName())) {
                        return proxy == args[0];
                    }
                    if (method.getReturnType() == int.class) {
                        return 0;
                    }
                    if (method.getReturnType() == long.class) {
                        return 0L;
                    }
                    if (method.getReturnType() == boolean.class) {
                        return false;
                    }
                    if (BaseMapper.class.isAssignableFrom(method.getDeclaringClass())
                            && List.class.equals(method.getReturnType())) {
                        return List.of();
                    }
                    return null;
                });
    }
}
