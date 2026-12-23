package com.zl.d70.workflow.execution;

import com.zl.d70.workflow.mainline.MainlineClock;
import com.zl.d70.workflow.mainline.MainlineStepPO;
import com.zl.d70.workflow.model.WorkflowNode;
import com.zl.d70.workflow.state.WorkflowRunState;
import com.zl.d70.workflow.state.WorkflowStateEventPolicy;
import com.zl.d70.workflow.state.WorkflowStateMachine;
import com.zl.d70.workflow.state.WorkflowStatePO;
import com.zl.d70.workflow.state.WorkflowStateRecorder;
import com.zl.d70.workflow.state.WorkflowStateRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ES 族｜执行记录恢复编排（ 代：执行记录与持久化状态）。
 *
 * <p><b>本族证明什么</b>：恢复动作的四类结局（生效／重放／让位／不可动作）是否可达且互斥，
 * 以及三条结构保证——①<b>非陈旧行零写</b>、②<b>每行至多一次写尝试</b>（"禁止无限循环"的
 * 结构形态）、③<b>未知缺陷不得洗成让位</b>（防伪绿）。夹具为内存假仓储，不连库，
 * 但走的正是 boot 族同一个 {@code closeOne} 方法，故两族结论可互校。</p>
 *
 * <p><b>统计口径</b>：写尝试次数由假仓储计数（{@code FakeStateRepository#casCalls}），
 * 与 {@link ExecutionScanOutcome#closed()} 双口径互检，两数不一致即本族红。</p>
 *
 * @author  项目迭代（执行记录与持久化状态）
 */
@DisplayName("ES 族｜单行四类结局、非陈旧零写与缺陷不外溢")
class ExecutionRecoveryServiceTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 23, 10, 0, 0);

    private static final String TENANT = "two-fixture-d70-exec";

    // ==================== ES-1 四类结局 ====================

    @Test
    @DisplayName("ES-1a 生效：陈旧行一次 CAS 推到 EXPIRED，摘要与键形可机检")
    void closedPathWritesExactlyOnce() {
        WorkflowStatePO row = staleRow(1);
        FakeStateRepository state = new FakeStateRepository(row, true);
        FakeRecordRepository records = new FakeRecordRepository(List.of(row), 60_000L, T0, null);

        ExecutionScanOutcome outcome =
                new ExecutionRecoveryService(records, state, fixedClock(T0)).recoverStale(TENANT, 10);

        assertEquals(1, outcome.closed(), "统计口径：生效收口行数");
        assertEquals(1, state.casCalls, "统计口径：CAS 调用次数（每行至多一次）");
        assertEquals(0, outcome.yielded());
        assertEquals(0, outcome.reused());
        assertEquals(0, outcome.skipped());
        WorkflowStatePO written = state.lastNext;
        assertNotNull(written, "必须有一次真实写尝试");
        assertEquals(WorkflowRunState.EXPIRED.code(), written.getState(), "目标态恒为 EXPIRED");
        assertEquals(row.getVersion() + 1, written.getVersion(), "版本必须由 CAS 入口 +1");
        assertEquals(row.getStepSeq() + 1, written.getStepSeq(), "步序必须严格 +1");
        assertTrue(WorkflowStateEventPolicy.isValidKey(written.getLastEventKey()),
                "事件键必须过在册形态闸：" + written.getLastEventKey());
        assertEquals(ExecutionRecoveryService.SUMMARY_STALE_EXPIRED, written.getErrorSummary());
        assertEquals(WorkflowStateRecorder.NO_FAILURE, written.getErrorCode(),
                "EXPIRED 不借失败码（本代零扩枚举）");
        assertEquals(T0, written.getUpdatedAt(), "推进时刻必须来自注入时钟");
        assertEquals(row.getStartedAt(), written.getStartedAt(), "建线时刻不得被改写");
        assertEquals(row.getRunId(), written.getRunId(), "实例轴不得漂移");
        outcome.assertConsistent();
    }

    @Test
    @DisplayName("ES-1b 让位：CAS 判负即止，不重试、不改数据、不计入生效")
    void yieldedOnCasLossDoesNotRetry() {
        WorkflowStatePO row = staleRow(2);
        FakeStateRepository state = new FakeStateRepository(row, false);
        FakeRecordRepository records = new FakeRecordRepository(List.of(row), 60_000L, T0, null);
        ExecutionScanOutcome outcome =
                new ExecutionRecoveryService(records, state, fixedClock(T0)).recoverStale(TENANT, 10);

        assertEquals(0, outcome.closed());
        assertEquals(1, outcome.yielded());
        assertEquals(1, state.casCalls, "判负后不得二次尝试（禁无限循环的结构保证）");
        outcome.assertConsistent();
    }

    @Test
    @DisplayName("ES-1c 让位：版本前置闸——扫描后被人推过一笔即让位，绝不按最新版本强行写")
    void versionPreGateYieldsInsteadOfForcing() {
        WorkflowStatePO scanned = staleRow(3);
        WorkflowStatePO advanced = WorkflowStateMachine.apply(scanned, WorkflowRunState.RUNNING,
                WorkflowNode.EMIT,
                WorkflowStateRecorder.eventKeyFor(scanned, WorkflowRunState.RUNNING,
                        WorkflowNode.EMIT),
                null, null, scanned.getVersion(), T0).row();
        assertEquals(scanned.getVersion() + 1, advanced.getVersion(), "夹具自检：裸读行版本已前进");
        FakeStateRepository state = new FakeStateRepository(advanced, true);
        FakeRecordRepository records = new FakeRecordRepository(List.of(scanned), 60_000L, T0,
                advanced);
        ExecutionScanOutcome outcome =
                new ExecutionRecoveryService(records, state, fixedClock(T0)).recoverStale(TENANT, 10);
        assertEquals(1, outcome.yielded());
        assertEquals(0, outcome.closed());
        assertEquals(0, state.casCalls, "版本不符时不得触达 CAS");
    }

    @Test
    @DisplayName("ES-1d 让位：裸读无行（并发方已处理或不可见）按让位计，不抛")
    void absentRowYields() {
        WorkflowStatePO row = staleRow(4);
        FakeStateRepository state = new FakeStateRepository(null, true);
        FakeRecordRepository records = FakeRecordRepository.absentRow(List.of(row), 60_000L, T0);
        ExecutionScanOutcome outcome =
                new ExecutionRecoveryService(records, state, fixedClock(T0)).recoverStale(TENANT, 10);
        assertEquals(1, outcome.yielded());
        assertEquals(0, outcome.closed());
        assertEquals(0, state.casCalls);
        outcome.assertConsistent();
    }

    @Test
    @DisplayName("ES-1e 重放：裸读已在终态时按 reused 计（重复触发零副作用，不外抛）")
    void terminalRowCountsAsReplay() {
        WorkflowStatePO open = staleRow(5);
        WorkflowStatePO expired = WorkflowStateMachine.apply(open, WorkflowRunState.EXPIRED,
                WorkflowNode.RETRIEVE,
                WorkflowStateRecorder.eventKeyFor(open, WorkflowRunState.EXPIRED,
                        WorkflowNode.RETRIEVE),
                null, ExecutionRecoveryService.SUMMARY_STALE_EXPIRED, open.getVersion(), T0).row();
        assertTrue(WorkflowRunState.of(expired.getState()).terminal(), "夹具自检：裸读行已终态");
        FakeStateRepository state = new FakeStateRepository(expired, true);
        FakeRecordRepository records = new FakeRecordRepository(List.of(open), 60_000L, T0, expired);
        ExecutionScanOutcome outcome =
                new ExecutionRecoveryService(records, state, fixedClock(T0)).recoverStale(TENANT, 10);
        assertEquals(1, outcome.reused(), "已终态即重复触发命中");
        assertEquals(0, outcome.closed());
        assertEquals(0, state.casCalls, "重放不得产生第二笔写");
        outcome.assertConsistent();
    }

    @Test
    @DisplayName("ES-1f 不可动作：节点轴不可解析按跳过计并落机读码，且绝不触库写")
    void unparsableNodeIsSkipped() {
        WorkflowStatePO row = staleRow(6);
        row.setCurrentNode("NOT_A_NODE");
        FakeStateRepository state = new FakeStateRepository(row, true);
        FakeRecordRepository records = new FakeRecordRepository(List.of(row), 60_000L, T0, null);
        ExecutionScanOutcome outcome =
                new ExecutionRecoveryService(records, state, fixedClock(T0)).recoverStale(TENANT, 10);
        assertEquals(1, outcome.skipped());
        assertEquals(0, outcome.closed());
        assertEquals(0, state.casCalls);
        assertTrue(outcome.notes().contains(ExecutionRecoveryService.NOTE_NODE_UNAVAILABLE),
                "跳过必须留可机读结论，实=" + outcome.notes());
    }

    // ==================== ES-2 结构保证与只读臂 ====================

    @Test
    @DisplayName("ES-2a 非陈旧行零写：新鲜行既不触 CAS 也不进陈旧桶")
    void freshRowIsNeverWritten() {
        WorkflowStatePO fresh = freshRow(7);
        FakeStateRepository state = new FakeStateRepository(fresh, true);
        FakeRecordRepository records = new FakeRecordRepository(List.of(fresh), 60_000L, T0, null);
        ExecutionScanOutcome outcome =
                new ExecutionRecoveryService(records, state, fixedClock(T0)).recoverStale(TENANT, 10);
        assertEquals(0, state.casCalls, "对非陈旧行动作即越权写");
        assertEquals(0, outcome.closed() + outcome.reused() + outcome.yielded() + outcome.skipped());
        assertEquals(1, outcome.countOf(ExecutionVerdict.IN_FLIGHT));
        assertEquals(0, outcome.countOf(ExecutionVerdict.STALE_UNFINISHED));
        assertEquals(1, outcome.scanned());
    }

    @Test
    @DisplayName("ES-2b 只扫描零写：scanOnly 四类动作计数恒 0，阈值回读自仓储")
    void scanOnlyNeverWrites() {
        WorkflowStatePO stale = staleRow(10);
        FakeStateRepository state = new FakeStateRepository(stale, true);
        FakeRecordRepository records = new FakeRecordRepository(List.of(stale), 60_000L, T0, null);
        ExecutionScanOutcome outcome =
                new ExecutionRecoveryService(records, state, fixedClock(T0)).scanOnly(TENANT, 10);
        assertEquals(0, state.casCalls, "只读臂一旦触写即红");
        assertEquals(0, outcome.closed() + outcome.reused() + outcome.yielded() + outcome.skipped());
        assertEquals(1, outcome.countOf(ExecutionVerdict.STALE_UNFINISHED));
        assertEquals(60_000L, outcome.staleMillis(), "阈值必须回读自仓储（单源）");
        outcome.assertConsistent();
    }

    @Test
    @DisplayName("ES-2c 缺陷不外溢：库面故障原样上抛，禁洗成让位计数制造假绿")
    void unknownDefectPropagates() {
        WorkflowStatePO row = staleRow(11);
        FakeStateRepository state = new FakeStateRepository(row, true) {
            @Override
            public boolean advanceCas(WorkflowStatePO next, int expectedVersion) {
                casCalls++;
                throw new IllegalStateException("模拟库面故障：连接中断");
            }
        };
        FakeRecordRepository records = new FakeRecordRepository(List.of(row), 60_000L, T0, null);
        ExecutionRecoveryService service =
                new ExecutionRecoveryService(records, state, fixedClock(T0));
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.recoverStale(TENANT, 10));
        assertTrue(ex.getMessage().contains("连接中断"),
                "真实故障原因必须原样上抛，实=" + ex.getMessage());
        assertEquals(1, state.casCalls, "故障只发生一次，不得重试");
    }

    @Test
    @DisplayName("ES-2d 脏数据不掩盖：步序缺失在装配期即拒（本包不吞数据事故）")
    void brokenDataIsRefusedNotCounted() {
        WorkflowStatePO row = staleRow(12);
        row.setStepSeq(null);
        FakeStateRepository state = new FakeStateRepository(row, true);
        FakeRecordRepository records = new FakeRecordRepository(List.of(row), 60_000L, T0, null);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new ExecutionRecoveryService(records, state, fixedClock(T0))
                        .recoverStale(TENANT, 10));
        assertTrue(ex.getMessage().startsWith("WF_EXEC_REJECT_STEP_BACKWARD"),
                "步序缺失必须由聚合闸显形，实=" + ex.getMessage());
        assertEquals(0, state.casCalls);
    }

    @Test
    @DisplayName("ES-2e 入参负向：批量越界与空租户谓词一律拒")
    void rejectsBadScanArguments() {
        FakeStateRepository state = new FakeStateRepository(null, true);
        FakeRecordRepository records = new FakeRecordRepository(List.of(), 60_000L, T0, null);
        ExecutionRecoveryService service =
                new ExecutionRecoveryService(records, state, fixedClock(T0));
        assertThrows(IllegalArgumentException.class, () -> service.scanOnly(TENANT, 0));
        assertThrows(IllegalArgumentException.class,
                () -> service.scanOnly(TENANT, ExecutionRecoveryService.SCAN_LIMIT_MAX + 1));
        assertThrows(IllegalArgumentException.class, () -> service.recoverStale("  ", 10));
        assertThrows(IllegalArgumentException.class, () -> records.findByRunId("", "x"));
        assertThrows(IllegalArgumentException.class, () -> records.readStateRow(TENANT, " "));
        assertThrows(NullPointerException.class,
                () -> new ExecutionRecoveryService(null, state, fixedClock(T0)));
        assertThrows(NullPointerException.class,
                () -> new ExecutionRecoveryService(records, null, fixedClock(T0)));
        assertThrows(NullPointerException.class,
                () -> new ExecutionRecoveryService(records, state, null));
    }

    // ==================== ES-3 时钟与件形 ====================

    @Test
    @DisplayName("ES-3a 观测时刻取自注入时钟：结论件的 observedAt 与阈值同钟同源")
    void observedAtComesFromInjectedClock() {
        FakeStateRepository state = new FakeStateRepository(null, true);
        FakeRecordRepository records = new FakeRecordRepository(List.of(), 900_000L, T0, null);
        ExecutionScanOutcome outcome =
                new ExecutionRecoveryService(records, state, fixedClock(T0)).scanOnly(TENANT, 10);
        assertEquals(T0, outcome.observedAt());
        assertEquals(0, outcome.scanned());
        assertEquals(0, outcome.totalByVerdict());
        assertTrue(outcome.staleGateActive());
    }

    @Test
    @DisplayName("ES-3b 结论枚举封闭：CloseResult 恰四值且无第 5 值")
    void closeResultIsClosedSet() {
        assertEquals(4, ExecutionRecoveryService.CloseResult.values().length,
                "统计口径：单行收口结局枚数（生效／重放／让位／不可动作）");
        List<String> names = new ArrayList<>();
        for (ExecutionRecoveryService.CloseResult r : ExecutionRecoveryService.CloseResult.values()) {
            names.add(r.name());
        }
        assertEquals(List.of("CLOSED", "REPLAYED", "YIELDED", "NODE_UNAVAILABLE"), names,
                "枚举序必须稳定（证据件按序出表）");
    }

    // ==================== 夹具 ====================

    /** RUNNING@RETRIEVE、末次推进早于观测时刻 30 分钟（必落陈旧桶）。 */
    private static WorkflowStatePO staleRow(int nonce) {
        WorkflowStatePO created = openRow(nonce, T0.minusMinutes(30));
        return WorkflowStateMachine.apply(created, WorkflowRunState.RUNNING,
                WorkflowNode.RETRIEVE,
                WorkflowStateRecorder.eventKeyFor(created, WorkflowRunState.RUNNING,
                        WorkflowNode.RETRIEVE),
                null, null, created.getVersion(), T0.minusMinutes(30)).row();
    }

    /** RUNNING@RETRIEVE、末次推进＝观测时刻（必落在途桶）。 */
    private static WorkflowStatePO freshRow(int nonce) {
        WorkflowStatePO created = openRow(nonce, T0);
        return WorkflowStateMachine.apply(created, WorkflowRunState.RUNNING,
                WorkflowNode.RETRIEVE,
                WorkflowStateRecorder.eventKeyFor(created, WorkflowRunState.RUNNING,
                        WorkflowNode.RETRIEVE),
                null, null, created.getVersion(), T0).row();
    }

    private static WorkflowStatePO openRow(int nonce, LocalDateTime at) {
        String runId = "WFS-" + hex(nonce);
        return WorkflowStateMachine.open(runId, TENANT, "u-d70-exec", "sess-d70-exec-" + nonce,
                "", WorkflowNode.RETRIEVE, "trace-d70-exec-" + nonce,
                WorkflowStateEventPolicy.keyOf(TENANT, runId, WorkflowRunState.CREATED,
                        WorkflowRunState.CREATED, WorkflowNode.RETRIEVE.code(),
                        WorkflowStateRecorder.INITIAL_STEP),
                at).row();
    }

    private static MainlineClock fixedClock(LocalDateTime at) {
        return new MainlineClock() {
            @Override
            public LocalDateTime now() {
                return at;
            }

            @Override
            public long nanoTime() {
                return 0L;
            }
        };
    }

    private static String hex(int nonce) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 32; i++) {
            sb.append(Character.forDigit((nonce * 17 + i * 5 + 1) % 16, 16));
        }
        return sb.toString();
    }

    /** 内存状态端口（只实现四个在册方法，CAS 结果可编程；禁触建行入口）。 */
    static class FakeStateRepository implements WorkflowStateRepository {

        private final WorkflowStatePO readBack;
        private final boolean casWins;
        int casCalls;
        WorkflowStatePO lastNext;

        FakeStateRepository(WorkflowStatePO readBack, boolean casWins) {
            this.readBack = readBack;
            this.casWins = casWins;
        }

        @Override
        public int insert(WorkflowStatePO row) {
            throw new UnsupportedOperationException("ES 族不得触达建行入口");
        }

        @Override
        public boolean advanceCas(WorkflowStatePO next, int expectedVersion) {
            casCalls++;
            lastNext = next;
            return casWins;
        }

        @Override
        public List<WorkflowStatePO> findByRunId(String runId) {
            return readBack == null ? List.of() : List.of(readBack);
        }

        @Override
        public long countByTenant(String tenantId) {
            return readBack == null ? 0L : 1L;
        }
    }

    /**
     * 内存读端口。
     *
     * <p>裸读返回三态：未指定＝与扫描行同值（正常路径）；显式传入＝模拟并发方已改写；
     * {@link #absentRow}＝模拟扫不到行（逼出让位臂）。三种语义不得混用同一个 {@code null}，
     * 否则「裸读一致」与「裸读缺行」两臂会互相掩盖。</p>
     *
     * @param rows       扫描集（装配成记录）
     * @param staleMillis 生效阈值
     * @param observedAt 观测时刻
     * @param bareRow    裸读返回值（{@code null}＝回读与扫描行同值）
     */
    static class FakeRecordRepository implements ExecutionRecordRepository {

        private final List<WorkflowStatePO> rows;
        private final long staleMillis;
        private final LocalDateTime observedAt;
        private final WorkflowStatePO bareRow;
        private final boolean readAbsent;
        int scanCalls;

        FakeRecordRepository(List<WorkflowStatePO> rows, long staleMillis,
                             LocalDateTime observedAt) {
            this(rows, staleMillis, observedAt, null, false);
        }

        FakeRecordRepository(List<WorkflowStatePO> rows, long staleMillis,
                             LocalDateTime observedAt, WorkflowStatePO bareRow) {
            this(rows, staleMillis, observedAt, bareRow, false);
        }

        FakeRecordRepository(List<WorkflowStatePO> rows, long staleMillis,
                             LocalDateTime observedAt, WorkflowStatePO bareRow,
                             boolean readAbsent) {
            this.rows = List.copyOf(rows);
            this.staleMillis = staleMillis;
            this.observedAt = observedAt;
            this.bareRow = bareRow;
            this.readAbsent = readAbsent;
        }

        /** 裸读扫不到行的形态（并发方已处理／租户谓词不命中）。 */
        static FakeRecordRepository absentRow(List<WorkflowStatePO> rows, long staleMillis,
                                              LocalDateTime observedAt) {
            return new FakeRecordRepository(rows, staleMillis, observedAt, null, true);
        }

        @Override
        public List<ExecutionRecord> scanOpen(String tenantId, int limit) {
            scanCalls++;
            requireTenant(tenantId);
            requireLimit(limit);
            List<ExecutionRecord> out = new ArrayList<>();
            for (WorkflowStatePO row : rows) {
                out.add(ExecutionRecord.of(row, stepsOf(row), null, observedAt, staleMillis));
            }
            return out;
        }

        @Override
        public List<ExecutionRecord> findByRunId(String tenantId, String runId) {
            requireTenant(tenantId);
            requireRun(runId);
            return List.of();
        }

        @Override
        public long countOpen(String tenantId) {
            requireTenant(tenantId);
            return rows.size();
        }

        @Override
        public WorkflowStatePO readStateRow(String tenantId, String runId) {
            requireTenant(tenantId);
            requireRun(runId);
            if (readAbsent) {
                return null;
            }
            if (bareRow != null) {
                return bareRow;
            }
            for (WorkflowStatePO row : rows) {
                if (row.getRunId().equals(runId)) {
                    return row;
                }
            }
            return null;
        }

        @Override
        public long staleMillis() {
            return staleMillis;
        }

        /** 步序轴与状态轴同源，保证节点轴不漂移（除刻意造漂移的用例）。 */
        private static List<MainlineStepPO> stepsOf(WorkflowStatePO row) {
            MainlineStepPO step = new MainlineStepPO();
            step.setRunId(row.getRunId());
            step.setTenantId(row.getTenantId());
            step.setSessionId(row.getSessionId());
            step.setTraceId(row.getTraceId());
            step.setStepSeq(row.getStepSeq());
            step.setNodeCode(row.getCurrentNode());
            step.setPhaseCode("EVIDENCE_RETRIEVAL");
            step.setStageCode("ANSWERED");
            step.setVerdictCode("ANSWER");
            step.setFailureCode("");
            step.setInputChars(16);
            step.setStartedAt(row.getStartedAt());
            step.setFinishedAt(row.getUpdatedAt());
            return List.of(step);
        }

        private static void requireTenant(String tenantId) {
            if (tenantId == null || tenantId.trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "WF_EXEC_REJECT_IDENTITY_BLANK: 租户谓词不可为空");
            }
        }

        private static void requireRun(String runId) {
            if (runId == null || runId.trim().isEmpty()) {
                throw new IllegalArgumentException("WF_EXEC_REJECT_IDENTITY_BLANK: runId 不可为空");
            }
        }

        private static void requireLimit(int limit) {
            if (limit < 1 || limit > MybatisExecutionRecordRepository.SCAN_LIMIT_MAX) {
                throw new IllegalArgumentException(
                        "WF_EXEC_REJECT_LIMIT_RANGE: 批量越界（实=" + limit + "）");
            }
        }
    }
}
