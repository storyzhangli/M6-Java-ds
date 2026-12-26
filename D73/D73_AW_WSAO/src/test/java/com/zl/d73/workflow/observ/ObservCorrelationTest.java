package com.zl.d73.workflow.observ;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertLinesMatch;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zl.d73.workflow.failure.LoopGuard;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * D73 测试族 OT：跨请求关联（18 例，主题验收项「跨请求关联」＋「执行轮数」的可判定面）。
 *
 * <p>统计口径：本类 {@code @Test} 18 枚（无参数化、无 {@code @Nested}）＝正向 3 枚（健康账／二跳解析／形态分布）、
 * 负向 13 枚（逐枚对应 13 枚可变异机读码，由 {@link ObservFixtures#mutants()} 单点变异现算）、
 * 边界 2 枚（确定性对账、空账与判定键闭合）。</p>
 *
 * <p><b>反假绿要点</b>：① 变异只动一个轴，故命中枚数必须恰为 1，放大即口径失准；
 * ② 断言三元组「机读码＋判定串＋属主键」，不只断言「非空」；
 * ③ 连带效应显式断言（如 {@code RUN_UNBOUND} 必同时抬升 {@code TRACE_MULTI_RUN}），
 * 不掩盖跨判定的耦合；④ 健康基线本身带 1 条在册 INFO（{@code traceB} 审批挂起跳 0 ms），
 * 因此断言的是「码种数」而非「发现数为 0」。</p>
 *
 * <p>外部口径参照：分布式调用关联键沿用的 TraceId 传递语义参见
 * 《W3C Trace Context | W3C 追踪上下文》：https://www.w3.org/TR/trace-context/
 * （本代不引入 W3C 头，仅以在册 {@code TraceIdFilter} 的 {@code X-Trace-Id} 口径为准）。</p>
 *
 * @author  zl
 * @since   2026-12-26
 */
@DisplayName("OT 跨请求关联：轨归属、run 绑定、轮数上界与十键判定")
class ObservCorrelationTest {

    /** 健康账在册固有的一条 INFO（恢复实例审批挂起跳耗时 0 ms）。 */
    private static final int BASELINE_INFO = 1;

    @Test
    @DisplayName("OT-01 健康账：两桶、七轨／九轨覆盖、仅耗时轴 1 条事实级")
    void healthyLedgerShape() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(ObservFixtures.both());

        assertEquals(29, ledger.size(), "统计口径：记录条数（A 桶 13 ＋ B 桶 16，现算）");
        assertEquals(List.of(ObservFixtures.TRACE_A, ObservFixtures.TRACE_B), ledger.traceIds(),
                "TraceId 桶序必须为记录首现序");
        assertTrue(ledger.consistent(), "健康实例不得有阻断级发现");
        assertEquals(1, ledger.codeHits().size(), "统计口径：命中码种数");
        assertEquals(BASELINE_INFO, ledger.codeHits().get(ObservFinding.Code.ZERO_DURATION),
                "在册事实：恢复实例第 6 跳（审批挂起）耗时 0 ms，必须登记为 INFO 而非丢弃");
        assertEquals(7, ledger.tracksOf(ObservFixtures.TRACE_A).size(), "统计口径：健康实例覆盖轨数");
        assertEquals(9, ledger.tracksOf(ObservFixtures.TRACE_B).size(), "统计口径：恢复实例覆盖轨数（9／9）");

        Map<String, String> v = ledger.verdicts();
        assertEquals(WorkflowObservationLedger.VERDICT_KEYS, List.copyOf(v.keySet()),
                "判定键必须按声明序全数出行");
        assertEquals("INFO(" + BASELINE_INFO + ")", v.get("DURATION_AXIS"));
        for (String key : List.of("CROSS_TRACK_OWNER", "RUN_BINDING", "BRIDGE_RESOLUTION", "STEP_SEQUENCE",
                "ROUND_CAP", "IDENTITY_TRUST", "MASKING", "TRACE_COVERAGE")) {
            assertEquals("OK", v.get(key), "健康账判定键 " + key + " 必须为 OK");
        }
    }

    @Test
    @DisplayName("OT-02 二跳解析：DRAFT／RECOVERY 无 TraceId 须经桥接键归桶，解析不出才进未解析桶")
    void bridgeResolutionRoutesByRunAxis() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(ObservFixtures.both());

        assertFalse(ledger.traceIds().contains(WorkflowObservationLedger.UNRESOLVED),
                "健康账两枚二跳记录都应解析成功");
        List<ObservRecord> draftA = ledger.recordsOf(ObservFixtures.TRACE_A, ObservTrack.DRAFT);
        assertEquals(1, draftA.size());
        assertEquals(ObservRecord.NO_ID, draftA.getFirst().traceId(),
                "草单轨库面无 trace_id 列，记录内 TraceId 必须为空（事实，非缺陷）");
        assertEquals(ObservFixtures.RUN_A, draftA.getFirst().runId(), "桥接键取值必须是可解析的 run");
        assertTrue(ledger.recordsOf(ObservFixtures.TRACE_B).stream()
                .anyMatch(r -> r.track() == ObservTrack.RECOVERY), "恢复轨须经 run_id 二跳并入 B 桶");
        // 桥接键在册形制：直轴必空、二跳必非空（封闭守卫，防两条归属路径并存）
        for (ObservTrack t : ObservTrack.directTracks()) {
            assertEquals("", t.bridgeKey(), t.name() + " 为直轴轨，桥接键必须为空");
        }
        for (ObservTrack t : ObservTrack.bridgeTracks()) {
            assertFalse(t.bridgeKey().isEmpty(), t.name() + " 为二跳轨，必须声明桥接键");

        }
    }

    @Test
    @DisplayName("OT-03 TraceId 形态分布：健康账全部为 32 位十六进制，前缀／宽松形态计数为 0")
    void traceShapeDistributionIsCounted() {
        List<ObservRecord> all = ObservFixtures.both();
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(all);

        long withTrace = all.stream().filter(r -> !r.traceId().isEmpty()).count();
        assertEquals(Map.of(ObservRecord.TraceShape.HEX32, (int) withTrace), ledger.shapeHits(),
                "统计口径：形态分布只计已解析记录（空 TraceId 不入分布）");
        assertEquals(2, ObservTrack.bridgeTracks().size(), "统计口径：二跳轴枚数（无 TraceId 列的轨）");
        assertEquals(2, all.stream().filter(r -> r.traceId().isEmpty()).count(),
                "空 TraceId 只允许出现在两枚二跳轨（A 桶草单 ＋ B 桶草单）");
        assertEquals(2, all.stream().filter(r -> r.traceId().isEmpty()
                && r.track().traceAxis() == ObservTraceAxis.BRIDGE).count(),
                "且必须全部为二跳轴记录");
        assertTrue(ledger.verdicts().get("TRACE_FORM").startsWith("OK(hex=" + withTrace + ",prefix=0,loose=0)"),
                "TRACE_FORM 键给形态三元组：" + ledger.verdicts().get("TRACE_FORM"));
    }

    @Test
    @DisplayName("OT-04 同 TraceId 复用到第二个 run → WF_OBS_TRACE_MULTI_RUN（WARN，跨请求关联的合法形制）")
    void sameTraceReusedAcrossRunsIsWarnNotBlock() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(ObservFixtures.mutant("MULTI_RUN"));

        assertEquals(1, hits(ledger, ObservFinding.Code.TRACE_MULTI_RUN));
        assertTrue(ledger.consistent(), "WARN 级不得判为关联破坏");
        assertEquals("WARN(1)", ledger.verdicts().get("RUN_BINDING"));
        assertTrue(only(ledger, ObservFinding.Code.TRACE_MULTI_RUN).detail().contains("2 枚 run"),
                "详情须给出 run 枚数：" + only(ledger, ObservFinding.Code.TRACE_MULTI_RUN).detail());
    }

    @Test
    @DisplayName("OT-05 跨轨租户不一致 → WF_OBS_TENANT_SPLIT（BLOCK，属主为该 TraceId）")
    void tenantSplitBreaksCorrelation() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(ObservFixtures.mutant("TENANT_SPLIT"));

        ObservFinding f = only(ledger, ObservFinding.Code.TENANT_SPLIT);
        assertEquals(ObservFinding.Severity.BLOCK, f.severity());
        assertEquals(ObservFixtures.TRACE_A, f.traceId(), "属主键必须是涉事 TraceId");
        assertEquals(ObservTrack.RUN, f.track(), "租户冲突的展示落点固定为运行台账轨");
        assertTrue(f.detail().contains("2 枚租户"), "详情须给出租户枚数：" + f.detail());
        assertEquals("BLOCK(1)", ledger.verdicts().get("CROSS_TRACK_OWNER"));
        assertFalse(ledger.consistent());
    }

    @Test
    @DisplayName("OT-06 带 user_id 轴的轨跨轨落两用户 → WF_OBS_USER_SPLIT（BLOCK）")
    void userSplitBreaksCorrelation() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(ObservFixtures.mutant("USER_SPLIT"));

        ObservFinding f = only(ledger, ObservFinding.Code.USER_SPLIT);
        assertEquals(ObservFixtures.TRACE_A, f.traceId());
        assertTrue(f.detail().contains("2 枚用户"), f.detail());
        assertEquals("BLOCK(1)", ledger.verdicts().get("CROSS_TRACK_OWNER"));
    }

    @Test
    @DisplayName("OT-07 库面无 user_id 列的轨落用户值 → WF_OBS_USER_COLUMN_FOREIGN（BLOCK，不可持久化）")
    void userValueOnTrackWithoutColumn() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(ObservFixtures.mutant("USER_FOREIGN"));

        ObservFinding f = only(ledger, ObservFinding.Code.USER_COLUMN_FOREIGN);
        assertEquals(ObservTrack.TOOL, f.track(), "涉事轨为工具台账轨（库面无该列）");
        assertFalse(ObservTrack.TOOL.carriesUserColumn(), "判据基线：该轨库面确无 user_id 列");
        assertEquals("BLOCK(1)", ledger.verdicts().get("CROSS_TRACK_OWNER"));
    }

    @Test
    @DisplayName("OT-08 直轴轨引用查无此行的 run → WF_OBS_RUN_UNBOUND，并连带抬升 TRACE_MULTI_RUN")
    void unboundRunAndItsCoupledMultiRun() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(ObservFixtures.mutant("RUN_UNBOUND"));

        ObservFinding f = only(ledger, ObservFinding.Code.RUN_UNBOUND);
        assertEquals(ObservTrack.APPROVAL, f.track(), "涉事轨为被变异的审批单轨");
        assertTrue(f.detail().contains("RUN 轨无此行"), f.detail());
        assertEquals(1, hits(ledger, ObservFinding.Code.TRACE_MULTI_RUN),
                "连带效应显式断言：幽灵 run 同时使该 trace 关联两枚 run");
        assertEquals("BLOCK(1)／WARN(1)", ledger.verdicts().get("RUN_BINDING"));
        assertFalse(ledger.consistent());
    }

    @Test
    @DisplayName("OT-09 该 TraceId 无 RUN 轨 → 缺主链 WARN，且二跳随桥源消失而判红（不放大为逐条 RUN_UNBOUND）")
    void missingRunTrackDoesNotFloodBindingAxis() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(
                ObservFixtures.mutant("RUN_TRACK_MISSING"));

        assertEquals(1, hits(ledger, ObservFinding.Code.RUN_TRACK_MISSING));
        assertEquals(1, hits(ledger, ObservFinding.Code.COVERAGE_PARTIAL));
        assertEquals(0, ledger.codeHits().getOrDefault(ObservFinding.Code.RUN_UNBOUND, 0),
                "无 RUN 轨时绑定轴判据显式跳过（否则十余条记录齐红，掩盖「缺主链」这一真因）");
        assertEquals("WARN(1)", ledger.verdicts().get("RUN_BINDING"), "只有缺主链一条，未解析出逐条 RUN_UNBOUND");
        // 在册依赖链：run_id → trace_id 的唯一桥源是 RUN 轨，主链缺失则二跳必随判红
        assertEquals(1, hits(ledger, ObservFinding.Code.BRIDGE_UNRESOLVED));
        assertEquals("BLOCK(1)", ledger.verdicts().get("BRIDGE_RESOLUTION"));
        assertFalse(ledger.consistent(), "缺主链实例的二跳不可解析，必须判关联破坏");
        assertTrue(ledger.traceIds().contains(WorkflowObservationLedger.UNRESOLVED));
    }

    @Test
    @DisplayName("OT-10 步骤序号空洞 → WF_OBS_STEP_SEQ_GAP（BLOCK，详情含全序与期望值）")
    void stepSequenceGap() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(ObservFixtures.mutant("STEP_SEQ_GAP"));

        ObservFinding f = only(ledger, ObservFinding.Code.STEP_SEQ_GAP);
        assertEquals(ObservTrack.STEP, f.track());
        assertTrue(f.detail().contains("步骤序号应为 4，实=5"), "定位到首个空洞：" + f.detail());
        assertTrue(f.detail().contains("[1, 2, 3, 5, 6, 7]"), "详情必须给全序：" + f.detail());
        assertEquals(0, ledger.codeHits().getOrDefault(ObservFinding.Code.STEP_SEQ_LAG, 0),
                "删中段序号不影响状态轨超前判定（max 仍为 7）");
        assertEquals("BLOCK(1)", ledger.verdicts().get("STEP_SEQUENCE"));
    }

    @Test
    @DisplayName("OT-11 状态轨超前步骤轨 → WF_OBS_STEP_SEQ_LAG（BLOCK，CAS 单写失守形态）")
    void stateAxisAheadOfStepAxis() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(ObservFixtures.mutant("STATE_AHEAD"));

        ObservFinding f = only(ledger, ObservFinding.Code.STEP_SEQ_LAG);
        assertEquals(ObservTrack.STATE, f.track());
        assertTrue(f.detail().contains("状态轨序号 9 超前步骤轨最大 7"), f.detail());
        assertFalse(ledger.consistent());
        assertEquals("BLOCK(1)", ledger.verdicts().get("STEP_SEQUENCE"));
    }

    @Test
    @DisplayName("OT-12 状态轨落后步骤轨 → WF_OBS_STEP_SEQ_BEHIND（WARN，末步未回写属可解释形制）")
    void stateAxisBehindStepAxis() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(ObservFixtures.mutant("STATE_BEHIND"));

        ObservFinding f = only(ledger, ObservFinding.Code.STEP_SEQ_BEHIND);
        assertTrue(f.detail().contains("状态轨序号 5 落后步骤轨最大 7"), f.detail());
        assertEquals("WARN(1)", ledger.verdicts().get("STEP_SEQUENCE"));
        assertTrue(ledger.consistent(), "落后只登记不阻断");
    }

    @Test
    @DisplayName("OT-13 恢复轮数越界 → WF_OBS_ROUND_OVER_CAP，上界单源取 LoopGuard.CHAIN_REDRIVE_CAP＋1")
    void recoveryRoundExceedsInBookCap() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(ObservFixtures.mutant("ROUND_OVER_CAP"));

        ObservFinding f = only(ledger, ObservFinding.Code.ROUND_OVER_CAP);
        assertEquals(ObservTrack.RECOVERY, f.track());
        assertEquals(LoopGuard.CHAIN_REDRIVE_CAP + 1,
                WorkflowObservationLedger.CHAIN_ATTEMPT_BOUND, "上界必须来自 LoopGuard 在册常量（禁本代自定）");
        assertTrue(f.detail().contains("attempt_no=3"), f.detail());
        assertTrue(f.detail().contains("在册上界 2"), f.detail());
        assertEquals("BLOCK(1)", ledger.verdicts().get("ROUND_CAP"));
        assertEquals(ObservFixtures.TRACE_B, f.traceId(), "轮数变异落在恢复实例桶上");
    }

    @Test
    @DisplayName("OT-14 身份来自客户端自报 → WF_OBS_IDENTITY_UNTRUSTED（BLOCK，数据权限验收项）")
    void clientSelfReportedIdentityIsRejected() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(
                ObservFixtures.mutant("IDENTITY_UNTRUSTED"));

        ObservFinding f = only(ledger, ObservFinding.Code.IDENTITY_UNTRUSTED);
        assertEquals(ObservTrack.STEP, f.track());
        assertTrue(f.detail().contains("AuthContext 口径禁止"), f.detail());
        assertEquals("BLOCK(1)", ledger.verdicts().get("IDENTITY_TRUST"));
        assertFalse(ledger.consistent());
        assertEquals(1, ledger.findings(ObservFinding.Severity.BLOCK).size(), "统计口径：阻断级发现条数");
    }

    @Test
    @DisplayName("OT-15 带失败码却未走脱敏口 → WF_OBS_SUMMARY_UNMASKED（BLOCK，日志脱敏验收项）")
    void failureWithoutMaskingIsRejected() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(ObservFixtures.mutant("SUMMARY_UNMASKED"));

        ObservFinding f = only(ledger, ObservFinding.Code.SUMMARY_UNMASKED);
        assertEquals(ObservTrack.TOOL, f.track());
        assertTrue(f.detail().contains("LogMaskingUtils 脱敏口"), f.detail());
        assertTrue(f.detail().contains("TOOL_UPSTREAM_ERROR"), "详情须指出在册失败码：" + f.detail());
        assertEquals("BLOCK(1)", ledger.verdicts().get("MASKING"));
    }

    @Test
    @DisplayName("OT-16 覆盖轴：缺状态轨只报 1 条 COVERAGE_PARTIAL，且不凭空触发序号比对的假红")
    void coverageAxisSkipsUndeterminableChecks() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(
                ObservFixtures.mutant("COVERAGE_PARTIAL"));

        ObservFinding f = only(ledger, ObservFinding.Code.COVERAGE_PARTIAL);
        assertEquals(ObservTrack.STATE, f.track(), "缺失轨即属主轨");
        assertTrue(f.detail().contains("缺必选轨 STATE"), f.detail());
        assertTrue(f.detail().contains("实覆盖 6／9"), f.detail());
        assertEquals("OK", ledger.verdicts().get("STEP_SEQUENCE"),
                "无从判定即不判定：无状态轨时不得凭空产出超前／落后");
        assertTrue(ledger.consistent());
    }

    @Test
    @DisplayName("OT-17 桥接键查无宿主 → 单条 WF_OBS_BRIDGE_UNRESOLVED 入未解析桶，禁丢弃")
    void unresolvedBridgeKeptInOwnBucket() {
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(
                ObservFixtures.mutant("BRIDGE_UNRESOLVED"));

        ObservFinding f = only(ledger, ObservFinding.Code.BRIDGE_UNRESOLVED);
        assertEquals(WorkflowObservationLedger.UNRESOLVED, f.traceId(), "未解析记录的属主桶为固定占位键");
        assertEquals(ObservTrack.DRAFT, f.track());
        assertTrue(f.detail().contains("桥接键 draft_id"), f.detail());
        assertEquals(List.of(WorkflowObservationLedger.UNRESOLVED), ledger.traceIds().stream()
                .filter(t -> t.contains("未解析")).toList(), "未解析桶必须可枚举");
        assertEquals(1, ledger.recordsOf(WorkflowObservationLedger.UNRESOLVED).size(), "记录不得被丢弃");
        assertEquals("OK", ledger.verdicts().get("TRACE_COVERAGE"),
                "未解析桶不跑覆盖判定（防把一条解析失败放大成整片红）");
        assertFalse(ledger.consistent());
    }

    @Test
    @DisplayName("OT-18 边界：同输入两轮建账逐行相等；空账零发现但十键齐出；未知判定键即抛")
    void determinismAndEmptyLedgerAndClosedKeys() {
        WorkflowObservationLedger a = WorkflowObservationLedger.of(ObservFixtures.mutant("USER_SPLIT"));
        WorkflowObservationLedger b = WorkflowObservationLedger.of(ObservFixtures.mutant("USER_SPLIT"));
        assertLinesMatch(a.findings().stream().map(ObservFinding::toRow).toList(),
                b.findings().stream().map(ObservFinding::toRow).toList());
        assertEquals(a.verdicts(), b.verdicts());
        assertEquals(a.summary(), b.summary());

        WorkflowObservationLedger empty = WorkflowObservationLedger.empty();
        assertEquals(0, empty.size());
        assertTrue(empty.consistent(), "空账零观测，不得凭空判红");
        assertEquals(WorkflowObservationLedger.VERDICT_KEYS, List.copyOf(empty.verdicts().keySet()),
                "统计口径：判定键恒为 11 枚，不随输入变化");
        assertTrue(empty.findings().isEmpty());
        assertLinesMatch(List.of("记录 0 条／TraceId 桶 0 个（含二跳未解析桶）／发现 0 条（阻断 0、告警 0、事实 0）"
                + "／来源 真实 0、桩 0、夹具 0；一致性=HELD"), List.of(empty.summary()));

        assertTrue(WorkflowObservationLedger.codesOf("TRACE_FORM").isEmpty(),
                "TRACE_FORM 键为形态分布轴，不挂任何机读码");
        assertEquals(18, WorkflowObservationLedger.VERDICT_KEYS.stream()
                .mapToInt(k -> WorkflowObservationLedger.codesOf(k).size()).sum(),
                "统计口径：11 键归属的码总数必须等于枚数 18（无重无漏由 OS 族断言）");
        assertThrows(IllegalArgumentException.class, () -> WorkflowObservationLedger.codesOf("NOT_A_KEY"),
                "未知判定键必须抛 WF_OBS_REJECT_VERDICT_KEY，不得静默给空集");
    }

    // ---------- 断言子程序 ----------

    private static int hits(WorkflowObservationLedger ledger, ObservFinding.Code code) {
        return ledger.codeHits().getOrDefault(code, 0);
    }

    private static ObservFinding only(WorkflowObservationLedger ledger, ObservFinding.Code code) {
        List<ObservFinding> fs = ledger.findings().stream().filter(f -> f.code() == code).toList();
        assertEquals(1, fs.size(), "统计口径：" + code.machineCode() + " 命中枚数（单点变异必须恰 1）");
        return fs.getFirst();
    }
}
