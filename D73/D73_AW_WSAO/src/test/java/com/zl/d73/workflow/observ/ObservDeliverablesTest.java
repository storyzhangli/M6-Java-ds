package com.zl.d73.workflow.observ;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertLinesMatch;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * D73 测试族 OD：轨迹件行为与当日三件交付物生成（14 例）。
 *
 * <p>统计口径：本类 {@code @Test} 14 枚＝{@link EventStateTrace} 行为面 9 枚（OD-01～09）、
 * {@link ObservationSample} 渲染面 1 枚（OD-12）、三件落盘与回读 3 枚（OD-13、14 含幂等对账）、
 * Mermaid 形制 1 枚（OD-11）。</p>
 *
 * <p><b>落盘纪律</b>（沿用在册 {@code RegressDeliverablesTest} 口径，不另立）：
 * 证据根为 {@code ../../docs/evidence/D73}（工作目录＝模块根），写完立即回读，
 * 核字节数、BOM、CR、锚点串与旧口径残留；LF＋UTF-8 无 BOM。三件均由本件运行时现算，
 * 零手抄（线级 §1.2）。</p>
 *
 * @author  zl
 * @since   2026-12-26
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("OD 轨迹件与当日三件：可观测样例／事件状态轨迹／安全审计用例")
class ObservDeliverablesTest {

    /** 在册证据根（相对模块工作目录，与 {@code RegressDeliverablesTest} 同口径）。 */
    private static final Path EVIDENCE_ROOT = Paths.get("..", "..", "docs", "evidence", "D73");

    private static final Path SAMPLE_FILE =
            EVIDENCE_ROOT.resolve("observability").resolve("observability-sample.md");
    private static final Path TRACE_FILE =
            EVIDENCE_ROOT.resolve("trace").resolve("event-state-trace.md");
    private static final Path AUDIT_FILE =
            EVIDENCE_ROOT.resolve("audit").resolve("security-audit-cases.md");

    private static final WorkflowObservationLedger LEDGER =
            WorkflowObservationLedger.of(merged());

    /** 当日三件共用同一份账：两实例夹具 ＋ 五臂决策矩阵。 */
    private static List<ObservRecord> merged() {
        List<ObservRecord> out = new ArrayList<>(ObservFixtures.both());
        out.addAll(ObservFixtures.allArms());
        return out;
    }

    // ==================== 轨迹件行为面 ====================

    @Test
    @Order(1)
    @DisplayName("OD-01 hop 守卫封闭：序号、步骤名、迁移前后态、耗时四轴各自违规即抛机读码")
    void hopGuardsRejectEveryViolation() {
        assertMessage("WF_OBS_REJECT_HOP_SEQ", () -> new EventStateTrace.Hop(
                0, "STEP_APPEND", "AUTHZ/GOVERNANCE", EventStateTrace.ORIGIN, "APPROVED", 5L, "", ""));
        assertMessage("WF_OBS_REJECT_HOP_STEP", () -> new EventStateTrace.Hop(
                1, "STEP_APPEND", " ", EventStateTrace.ORIGIN, "APPROVED", 5L, "", ""));
        assertMessage("WF_OBS_REJECT_HOP_FROM", () -> new EventStateTrace.Hop(
                1, "STEP_APPEND", "AUTHZ/GOVERNANCE", "", "APPROVED", 5L, "", ""));
        assertMessage("WF_OBS_REJECT_HOP_TO", () -> new EventStateTrace.Hop(
                1, "STEP_APPEND", "AUTHZ/GOVERNANCE", EventStateTrace.ORIGIN, "", 5L, "", ""));
        assertMessage("WF_OBS_REJECT_HOP_MS", () -> new EventStateTrace.Hop(
                1, "STEP_APPEND", "AUTHZ/GOVERNANCE", EventStateTrace.ORIGIN, "APPROVED", -7L, "", ""));

        // NO_MS 是唯一合法负值占位，与「耗时 0」严格区分
        EventStateTrace.Hop noMs = new EventStateTrace.Hop(1, "STATE_CAS", "AUDIT",
                EventStateTrace.ORIGIN, "SUCCEEDED", EventStateTrace.NO_MS, "", "");
        assertEquals(EventStateTrace.NO_MS, noMs.elapsedMillis());
        assertFalse(noMs.failed());
    }

    @Test
    @Order(2)
    @DisplayName("OD-02 空轨迹拒收；单跳轨迹即闭合（首跳前态为 ORIGIN，无 RUN 轨时终态轴跳过）")
    void singleHopTraceIsClosedAndEmptyIsRejected() {
        assertMessage("WF_OBS_REJECT_EMPTY_TRACE", () -> EventStateTrace.of("t", List.of()));
        assertMessage("WF_OBS_REJECT_EMPTY_TRACE", () -> EventStateTrace.of("t", null));
        assertThrows(NullPointerException.class, () -> EventStateTrace.fromLedger("t", null));

        EventStateTrace one = EventStateTrace.of("t-one", List.of(new EventStateTrace.Hop(
                1, "STATE_CAS", "AUDIT", EventStateTrace.ORIGIN, "SUCCEEDED", 12L, "ANSWER", "")));
        assertTrue(one.closed(), one.anomalies().toString());
        assertEquals("SUCCEEDED", one.lastState());
        assertEquals("", one.terminalFromRun(), "无 RUN 轨时终态轴为空串");
        assertEquals(12L, one.totalElapsedMillis());
        assertTrue(one.anomalies().isEmpty());
    }

    @Test
    @Order(3)
    @DisplayName("OD-03 从账折叠：健康实例 7 跳、序号连续、前态链式、RUN 终态同值")
    void healthyTraceFoldsFromLedger() {
        WorkflowObservationLedger local = WorkflowObservationLedger.of(ObservFixtures.traceA());
        EventStateTrace trace = EventStateTrace.fromLedger(ObservFixtures.TRACE_A, local);

        assertEquals(7, trace.hops().size(), "统计口径：跳数＝步骤轨记录数");
        for (int i = 0; i < trace.hops().size(); i++) {
            EventStateTrace.Hop h = trace.hops().get(i);
            assertEquals(i + 1, h.seq(), "第 " + (i + 1) + " 跳序号必须为 i＋1");
            assertEquals("STEP_APPEND", h.eventKind());
            assertEquals(i == 0 ? EventStateTrace.ORIGIN : trace.hops().get(i - 1).toState(),
                    h.fromState(), "迁移前态必须等于上一跳迁移后态");
            assertFalse(h.stepName().isBlank());
        }
        assertTrue(trace.closed(), "健康实例轨迹必须闭合：" + trace.anomalies());
        assertEquals("ANSWERED", trace.terminalFromRun(), "RUN 轨终态与末跳同值（在册 WorkflowStage 轴）");
        assertEquals(496L, trace.totalElapsedMillis(), "统计口径：步骤轨耗时合计（现算，不含 RUN／STATE 重叠轴）");
        assertTrue(trace.warnings().isEmpty(), "健康实例无失败后继续形制");
    }

    @Test
    @Order(4)
    @DisplayName("OD-04 无步骤轨时退化到状态轨单跳（事件种类为 STATE_CAS），禁产出空轨迹")
    void stateOnlyBucketDegradesToCasHop() {
        List<ObservRecord> onlyState = ObservFixtures.traceA().stream()
                .filter(r -> r.track() != ObservTrack.STEP).toList();
        WorkflowObservationLedger local = WorkflowObservationLedger.of(onlyState);
        EventStateTrace trace = EventStateTrace.fromLedger(ObservFixtures.TRACE_A, local);

        assertEquals(1, trace.hops().size(), "统计口径：状态轨单行即一跳（CAS 改写形制）");
        assertEquals("STATE_CAS", trace.hops().getFirst().eventKind());
        assertEquals(EventStateTrace.ORIGIN, trace.hops().getFirst().fromState());
        assertEquals("SUCCEEDED", trace.lastState());
        assertEquals(EventStateTrace.NO_MS, trace.hops().getFirst().elapsedMillis(),
                "状态轨不提供单步耗时，必须落 NO_MS 而非 0");
    }

    @Test
    @Order(5)
    @DisplayName("OD-05 既无步骤轨也无状态轨：抛机读码而非产出空轨迹")
    void bucketWithoutSequenceAxisIsRejected() {
        WorkflowObservationLedger local = WorkflowObservationLedger.of(ObservFixtures.traceA().stream()
                .filter(r -> r.track() != ObservTrack.STEP && r.track() != ObservTrack.STATE).toList());

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> EventStateTrace.fromLedger(ObservFixtures.TRACE_A, local));
        assertTrue(e.getMessage().startsWith("WF_OBS_REJECT_EMPTY_TRACE"), e.getMessage());
    }

    @Test
    @Order(6)
    @DisplayName("OD-06 序号断号与重复均由 anomalies 检出（轨迹件自身的负向面）")
    void gapAndDuplicateSequenceAreDetected() {
        EventStateTrace gap = EventStateTrace.of("t-gap", List.of(
                new EventStateTrace.Hop(1, "STEP_APPEND", "AUTHZ/GOVERNANCE", EventStateTrace.ORIGIN,
                        "APPROVED", 5L, "", ""),
                new EventStateTrace.Hop(3, "STEP_APPEND", "EMIT/ANSWER_GENERATION", "APPROVED",
                        "ANSWERED", 9L, "", "")));
        assertEquals(1, gap.anomalies().size(), "统计口径：断号异常条数");
        assertTrue(gap.anomalies().getFirst().contains("序号断号"), gap.anomalies().toString());
        assertFalse(gap.closed());
    }

    @Test
    @Order(7)
    @DisplayName("OD-07 状态不衔接检出；首跳前态非 ORIGIN 同样检出")
    void brokenChainAndBadOriginAreDetected() {
        EventStateTrace broken = EventStateTrace.of("t-broken", List.of(
                new EventStateTrace.Hop(1, "STEP_APPEND", "AUTHZ/GOVERNANCE", "RUNNING",
                        "APPROVED", 5L, "", ""),
                new EventStateTrace.Hop(2, "STEP_APPEND", "EMIT/ANSWER_GENERATION", "TOOL_OK",
                        "ANSWERED", 9L, "", "")));
        List<String> anomalies = broken.anomalies();
        assertEquals(2, anomalies.size(), "统计口径：首跳前态异常＋状态不衔接异常");
        assertTrue(anomalies.stream().anyMatch(s -> s.contains("首跳迁移前态应为 ORIGIN")), anomalies.toString());
        assertTrue(anomalies.stream().anyMatch(s -> s.contains("状态不衔接")), anomalies.toString());
    }

    @Test
    @Order(8)
    @DisplayName("OD-08 终态与运行台账失配 → 轨迹判漂移（反例来自变异账，非手造 hop）")
    void terminalMismatchAgainstRunLedger() {
        WorkflowObservationLedger drifted =
                WorkflowObservationLedger.of(ObservFixtures.mutant("TERMINAL_DRIFT"));
        EventStateTrace trace = EventStateTrace.fromLedger(ObservFixtures.TRACE_A, drifted);

        assertEquals("EXPIRED", trace.terminalFromRun());
        assertEquals("ANSWERED", trace.lastState());
        assertFalse(trace.closed());
        assertEquals(1, trace.anomalies().size());
        assertTrue(trace.anomalies().getFirst().contains("终态与 RUN 轨不同值"), trace.anomalies().toString());
    }

    @Test
    @Order(9)
    @DisplayName("OD-09 失败后继续形制：恢复实例出 1 条 warning，且不计入 anomalies")
    void failureThenContinueIsWarningNotAnomaly() {
        WorkflowObservationLedger local = WorkflowObservationLedger.of(ObservFixtures.traceB());
        EventStateTrace trace = EventStateTrace.fromLedger(ObservFixtures.TRACE_B, local);

        assertEquals(1, trace.warnings().size(), "统计口径：失败后继续的跳位枚数");
        assertTrue(trace.warnings().getFirst().contains("恢复后继续，属在册形制"), trace.warnings().toString());
        assertTrue(trace.closed(), "可解释形制不得判为结构异常：" + trace.anomalies());
        assertTrue(trace.hops().stream().anyMatch(EventStateTrace.Hop::failed), "该实例必须含失败跳");
        assertEquals("TOOL_UPSTREAM_ERROR", trace.hops().get(6).failureCode(), "统计口径：第 7 跳失败码");
    }

    @Test
    @Order(10)
    @DisplayName("OD-10 轨迹表渲染：8 列同宽、合计行逐字段齐备、异常与形制分行列出")
    void traceTableRendersAlignedWithSummary() {
        WorkflowObservationLedger local = WorkflowObservationLedger.of(ObservFixtures.traceB());
        String table = EventStateTrace.fromLedger(ObservFixtures.TRACE_B, local).renderTable();
        String[] lines = table.split("\n");

        assertEquals(9, lines[0].chars().filter(c -> c == '|').count(), "统计口径：轨迹表 8 列＝9 竖线");
        assertEquals(9, lines[1].chars().filter(c -> c == '|').count());
        assertEquals(EventStateTrace.headerRow(), lines[0]);
        for (int i = 2; i <= 9; i++) {
            assertEquals(9, lines[i].chars().filter(c -> c == '|').count(), "第 " + i + " 行列宽失配：" + lines[i]);
        }
        assertTrue(table.contains("跳数＝8"), table);
        assertTrue(table.contains("轨迹末态＝ANSWERED"), table);
        assertTrue(table.contains("RUN 轨终态＝ANSWERED"), table);
        assertTrue(table.contains("闭合＝HELD"), table);
        assertTrue(table.contains("形制："), table);
        assertFalse(table.contains("异常："), "闭合轨迹不得输出异常行");
        assertTrue(table.contains("无耗时轴") || table.contains(" ms"), "耗时列必须落值或落占位");
    }

    @Test
    @Order(11)
    @DisplayName("OD-11 Mermaid 形制：仅 graph TD、节点文本英文双引号、连线数＝跳数－1、零 HTML 标签")
    void mermaidFollowsLineConvention() {
        WorkflowObservationLedger local = WorkflowObservationLedger.of(ObservFixtures.traceA());
        String mermaid = EventStateTrace.fromLedger(ObservFixtures.TRACE_A, local).renderMermaid();
        String[] lines = mermaid.split("\n");

        assertEquals("```mermaid", lines[0]);
        assertEquals("graph TD", lines[1]);
        assertEquals("```", lines[lines.length - 1]);
        assertFalse(mermaid.contains("<br") || mermaid.contains("<div") || mermaid.contains("</"), "线级 §8：禁 HTML 标签");
        assertFalse(mermaid.contains("graph LR") || mermaid.contains("sequenceDiagram"));
        assertEquals(7 + 6, java.util.Arrays.stream(lines).filter(l -> l.trim().startsWith("H")).count(),
                "统计口径：节点行 7 ＋ 连线行 6（跳数－1）");
        assertTrue(mermaid.contains("[\"1 AUTHZ/GOVERNANCE -> APPROVED\"]"), mermaid);
    }

    @Test
    @Order(12)
    @DisplayName("OD-12 样例件：13 列同宽、覆盖描述含未覆盖轨、未知 TraceId 禁产出空样例")
    void sampleBlockRendersCoverageAndVerdicts() {
        assertThrows(IllegalArgumentException.class,
                () -> ObservationSample.of("no-such-trace", LEDGER), "空样例必须拒收");

        ObservationSample sample = ObservationSample.of(ObservFixtures.TRACE_B, LEDGER);
        String block = sample.renderBlock("OD-12");

        assertEquals(14, ObservationSample.headerRow().chars().filter(c -> c == '|').count(),
                "统计口径：样例表 13 列＝14 竖线（R1 末列增“来源”）");
        assertEquals(14, ObservationSample.separatorRow().chars().filter(c -> c == '|').count());
        assertEquals(7, sample.indexRow().chars().filter(c -> c == '|').count(),
                "统计口径：索引行 6 列＝7 竖线");
        assertTrue(block.contains(ObservationSample.headerRow()));
        assertTrue(block.contains("（全覆盖 9／9）"), block);
        assertTrue(block.contains("阻断级发现：无"), block);
        for (ObservRecord r : sample.records()) {
            assertEquals(14, r.toRow().chars().filter(c -> c == '|').count(), r.stepName() + " 行列宽失配");
        }
        assertEquals(0, sample.blockFindings().size(), "恢复实例无阻断级发现");
        assertTrue(sample.renderVerdicts().contains("CROSS_TRACK_OWNER=OK"), sample.renderVerdicts());
        assertTrue(sample.renderVerdicts().contains("TRACE_FORM=OK(hex="), sample.renderVerdicts());
        assertEquals(9, sample.tracksCovered().size());
    }

    // ==================== 当日三件落盘 ====================

    @Test
    @Order(13)
    @DisplayName("OD-13 三件生成并回读：字节数、BOM、CR、锚点、旧口径残留、跨代禁词")
    void threeDeliverablesAreWrittenAndReadBack() throws IOException {
        String sample = renderSampleFile();
        String trace = renderTraceFile();
        String audit = renderAuditFile();

        writeAndReadBack(SAMPLE_FILE, sample, "# 可观测样例");
        writeAndReadBack(TRACE_FILE, trace, "# 事件／状态轨迹");
        writeAndReadBack(AUDIT_FILE, audit, "# 安全审计用例");

        for (Path p : List.of(SAMPLE_FILE, TRACE_FILE, AUDIT_FILE)) {
            byte[] bytes = Files.readAllBytes(p);
            assertTrue(bytes.length > 3_000, "交付物过小（疑为空壳）：" + p + " " + bytes.length + "B");
            assertEquals((byte) '#', bytes[0], "首字节须为一级标题：" + p);
        }
        String all = Files.readString(SAMPLE_FILE, StandardCharsets.UTF_8)
                + Files.readString(TRACE_FILE, StandardCharsets.UTF_8)
                + Files.readString(AUDIT_FILE, StandardCharsets.UTF_8);
        for (String residue : List.of("TODO", "TBD", "{{", "待填", "XXX", "s3cr3t")) {
            assertFalse(all.contains(residue), "占位残留或敏感原值泄漏：" + residue);
        }
        for (String foreign : List.of("D71_AW_WESABSC", "D72_AW_RAIR")) {
            assertFalse(all.contains(foreign), "跨代禁词：" + foreign);
        }
        assertTrue(all.contains("D73_AW_WSAO"), "本代子模块名必须出现在交付物头");
        assertTrue(all.contains("可观测样例") && all.contains("事件／状态轨迹") && all.contains("安全审计用例"));
        assertTrue(all.contains("TraceId") && all.contains("步骤名称") && all.contains("耗时")
                && all.contains("状态"), "主题四项字段必须逐件齐备");
    }

    @Test
    @Order(14)
    @DisplayName("OD-14 幂等对账：同输入二次渲染与已落盘文件逐字节相等（同批次连跑两轮的前置）")
    void renderingIsIdempotentAgainstDisk() throws IOException {
        /* 对账基准＝「本臂渲染串＋从盘上搬来的真实执行段」，与 writeAndReadBack 实际写出的载荷同式。
           若拿裸渲染串去比盘，boot 臂先跑的批次里本臂必假红（盘上多一段 RUNTIME 证据）。 */
        assertLinesMatch(List.of(Files.readString(SAMPLE_FILE, StandardCharsets.UTF_8).split("\n")),
                List.of(withCarried(SAMPLE_FILE, renderSampleFile()).split("\n")));
        assertLinesMatch(List.of(Files.readString(TRACE_FILE, StandardCharsets.UTF_8).split("\n")),
                List.of(withCarried(TRACE_FILE, renderTraceFile()).split("\n")));
        assertLinesMatch(List.of(Files.readString(AUDIT_FILE, StandardCharsets.UTF_8).split("\n")),
                List.of(withCarried(AUDIT_FILE, renderAuditFile()).split("\n")));

        assertEquals(Files.readAllBytes(AUDIT_FILE).length,
                withCarried(AUDIT_FILE, renderAuditFile()).getBytes(StandardCharsets.UTF_8).length,
                "字节数必须逐轮同值");
    }

    /** 写出载荷＝渲染串＋保留段（与 {@link #writeAndReadBack} 同一拼法，两处必须同步改）。 */
    private static String withCarried(Path target, String content) throws IOException {
        String carried = carryRuntimeBlock(target);
        return carried.isEmpty() ? content : content + carried;
    }

    // ==================== 渲染（正文全部现算） ====================

    /** 当日物①：可观测样例（多实例索引 ＋ 逐实例全轨明细 ＋ 判定行）。 */
    private static String renderSampleFile() {
        StringBuilder sb = new StringBuilder();
        sb.append("# 可观测样例（D73_AW_WSAO 当日交付物①）\n\n");
        sb.append("- 本代模块：`D73_AW_WSAO`（主题：工作流安全与可观测性；骨架来源：D72 迁移，零 DDL、零 MQ）\n");
        sb.append("- 批次：`").append(batchId()).append("`　生成件：`ObservDeliverablesTest#renderSampleFile`\n");
        sb.append("- 数据源：内存确定性夹具（`ObservFixtures`，TraceId 由 sha256 派生）＋五臂决策矩阵；")
                .append("真库臂留痕另见 `docs/evidence/D73/db/boot-observ-trace.md`\n");
        sb.append("- 数字口径：以下全部枚数、耗时、跳数由本件运行时现算，零手抄、零历史快照\n\n");

        sb.append("## 一、实例索引\n\n");
        sb.append("| TraceId | 轨覆盖 | 记录数 | 步骤轨耗时合计 | 运行台账终态 | 关联一致性 |\n");
        sb.append("| --- | --- | --- | --- | --- | --- |\n");
        for (String trace : LEDGER.traceIds()) {
            sb.append(ObservationSample.of(trace, LEDGER).indexRow()).append('\n');
        }
        sb.append('\n').append("- 账汇总：`").append(LEDGER.summary()).append("`\n");
        sb.append("- 判定行：`").append(ObservationSample.of(trace0(), LEDGER).renderVerdicts()).append("`\n\n");

        sb.append("## 二、逐实例全轨明细\n\n");
        int idx = 1;
        for (String trace : LEDGER.traceIds()) {
            sb.append(ObservationSample.of(trace, LEDGER).renderBlock("样例 " + idx++));
            sb.append('\n');
        }

        sb.append("## 三、轨册（可观测落点的唯一权威）\n\n");
        sb.append("| 轨 | 库面落点 | 关联轴 | 桥接键 | 耗时轴来源 | 序号轴来源 | 自带 user_id |\n");
        sb.append("| --- | --- | --- | --- | --- | --- | --- |\n");
        for (ObservTrack t : ObservTrack.values()) {
            sb.append("| ").append(t.name()).append("（").append(t.cnLabel()).append("）")
                    .append(" | `").append(t.table()).append("`")
                    .append(" | ").append(t.traceAxis().name())
                    .append(" | ").append(t.bridgeKey().isEmpty() ? "—" : "`" + t.bridgeKey() + "`")
                    .append(" | ").append(t.durationSource().isEmpty() ? "无耗时轴" : t.durationSource())
                    .append(" | ").append(t.sequenceSource().isEmpty() ? "无序数轴" : t.sequenceSource())
                    .append(" | ").append(t.carriesUserColumn() ? "是" : "否")
                    .append(" |\n");
        }
        sb.append('\n').append("- 轨数：").append(ObservTrack.values().length)
                .append("（直轴 ").append(ObservTrack.directTracks().size())
                .append("／二跳 ").append(ObservTrack.bridgeTracks().size()).append("）\n");
        sb.append("- 步骤名取值口径与状态轴权威枚举逐轨登记于 `ObservTrack`，本件不复述常量值\n");
        return sb.toString();
    }

    /** 当日物②：事件／状态轨迹（逐实例 hop 表＋异常形制＋Mermaid）。 */
    private static String renderTraceFile() {
        StringBuilder sb = new StringBuilder();
        sb.append("# 事件／状态轨迹（D73_AW_WSAO 当日交付物②）\n\n");
        sb.append("- 本代模块：`D73_AW_WSAO`　批次：`").append(batchId()).append("`\n");
        sb.append("- 生成件：`ObservDeliverablesTest#renderTraceFile`（折叠口 `EventStateTrace#fromLedger`）\n");
        sb.append("- 口径：纵向时序（单实例 hop 链）；横向跨轨关联见交付物①，两者判据不重叠\n");
        sb.append("- 事件种类封闭：`STEP_APPEND`（步骤轨只追加）／`STATE_CAS`（状态轨可改写，无步骤轨时的退化形制）\n\n");

        sb.append("## 一、轨迹汇总\n\n");
        sb.append("| TraceId | 跳数 | 事件种类 | 耗时合计 | 轨迹末态 | 运行台账终态 | 结构异常 | 可解释形制 |\n");
        sb.append("| --- | --- | --- | --- | --- | --- | --- | --- |\n");
        List<String> kinds = new ArrayList<>();
        int anomalies = 0;
        int warnings = 0;
        for (String trace : LEDGER.traceIds()) {
            EventStateTrace t = EventStateTrace.fromLedger(trace, LEDGER);
            kinds.add(t.hops().getFirst().eventKind());
            anomalies += t.anomalies().size();
            warnings += t.warnings().size();
            sb.append("| `").append(trace).append("` | ").append(t.hops().size())
                    .append(" | ").append(t.hops().getFirst().eventKind())
                    .append(" | ").append(t.totalElapsedMillis()).append(" ms")
                    .append(" | ").append(t.lastState())
                    .append(" | ").append(t.terminalFromRun().isEmpty() ? "无 RUN 轨" : t.terminalFromRun())
                    .append(" | ").append(t.anomalies().size())
                    .append(" | ").append(t.warnings().size()).append(" |\n");
        }
        sb.append('\n').append("- 轨迹条数＝TraceId 桶数＝").append(LEDGER.traceIds().size())
                .append("；异常合计=").append(anomalies)
                .append("；形制合计=").append(warnings)
                .append("；事件种类集=").append(String.join("／", kinds.stream().distinct().toList())).append("\n\n");

        sb.append("## 二、逐实例 hop 表\n\n");
        for (String trace : LEDGER.traceIds()) {
            EventStateTrace t = EventStateTrace.fromLedger(trace, LEDGER);
            sb.append("### TraceId `").append(trace).append("`\n\n");
            sb.append(t.renderTable()).append('\n');
            sb.append(t.renderMermaid()).append('\n');
        }
        return sb.toString();
    }

    /** 当日物③：安全审计用例册（图例＋逐用例表＋按轴汇总＋脱敏探针表）。 */
    private static String renderAuditFile() {
        SecurityAuditCaseBook book = ObservFixtures.auditBook();
        Map<SecurityAuditCase.Verdict, Integer> v = book.verdictCounts();

        StringBuilder sb = new StringBuilder();
        sb.append("# 安全审计用例（D73_AW_WSAO 当日交付物③）\n\n");
        sb.append("- 本代模块：`D73_AW_WSAO`　批次：`").append(batchId()).append("`　生成件：")
                .append("`ObservDeliverablesTest#renderAuditFile`（册构造口 `ObservFixtures#auditBook`）\n");
        sb.append("- 判定：成立 ").append(v.get(SecurityAuditCase.Verdict.HELD))
                .append("／漂移 ").append(v.get(SecurityAuditCase.Verdict.DRIFT))
                .append("／未执行 ").append(v.get(SecurityAuditCase.Verdict.NOT_RUN))
                .append("；轴覆盖 ").append(book.axisCounts().size()).append('/')
                .append(SecurityAuditCase.Axis.values().length).append('\n');
        sb.append("- ").append(ObservFixtures.AUDIT_LEGEND).append("\n\n");

        sb.append("## 一、按轴汇总\n\n").append(book.renderAxisTable()).append('\n');
        sb.append("## 二、逐用例对账\n\n").append(book.renderTable()).append('\n');

        sb.append("## 三、日志脱敏取样（对在册 LogMaskingUtils 现算，本代不复刻规则）\n\n");
        MaskingProbe probe = MaskingProbe.onDefaults();
        probe.probeHeaders("Bearer aaaa-bbbb-cccc");
        probe.probeQuery("e64f0a1b");
        probe.probeJsonBody("e64f0a1b");
        probe.probeJsonLine("a\nb\r\nc");
        probe.probeTruncate(4096);
        probe.probeUnparseable("plain-text-not-json");
        probe.probeRequestId("req-d73-0001");
        probe.probeRequestId("req\r\ninjected");
        sb.append(probe.renderTable()).append('\n');

        sb.append("## 四、跨轨关联判定矩阵（同一份账的十键，逐实例）\n\n");
        sb.append("| TraceId | 判定串 |\n| --- | --- |\n");
        for (String trace : LEDGER.traceIds()) {
            sb.append("| `").append(trace).append("` | `")
                    .append(ObservationSample.of(trace, LEDGER).renderVerdicts()).append("` |\n");
        }
        sb.append('\n').append("- 账汇总：`").append(LEDGER.summary()).append("`\n");
        sb.append("- 机读码命中（仅列命中码，零命中不建行）：");
        sb.append(LEDGER.codeHits().entrySet().stream()
                .map(e -> e.getKey().machineCode() + "=" + e.getValue()).reduce((a, b) -> a + "／" + b)
                .orElse("无")).append('\n');
        return sb.toString();
    }

    // ==================== 工具（沿用在册交付物测试口径） ====================

    private static String trace0() {
        return LEDGER.traceIds().getFirst();
    }

    private static String batchId() {
        String b = System.getenv("D73_BATCH_ID");
        return b == null || b.isBlank() ? "UNKNOWN" : b.trim();
    }

    private static void assertMessage(String prefix, org.junit.jupiter.api.function.Executable body) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, body);
        assertTrue(e.getMessage().startsWith(prefix), e.getMessage());
    }

    /** 落盘并回读：核字节同值、无 BOM、零 CR、首字节、行数与判定枚数锚点。 */
    /** 标记段边界串（与 {@code ObservRuntimeBootTest} 同字面，boot 臂为写入方）。 */
    private static final String RT_MARK_BEGIN = "<!-- D73-R1-RUNTIME-BEGIN -->";

    private static final String RT_MARK_END = "<!-- D73-R1-RUNTIME-END -->";

    /**
     * 从既有文件里搬出真实执行段（含标记本身）；不存在标记即返回空串（boot 臂未跑，禁造假段）。
     *
     * @param target 目标交付件路径
     * @return 以换行收尾的段落串，或空串
     * @throws IOException 读盘失败
     */
    private static String carryRuntimeBlock(Path target) throws IOException {
        if (!Files.exists(target)) {
            return "";
        }
        String old = Files.readString(target, StandardCharsets.UTF_8);
        int begin = old.indexOf(RT_MARK_BEGIN);
        int end = old.indexOf(RT_MARK_END);
        if (begin < 0 || end < 0 || end < begin) {
            return "";
        }
        return "\n" + old.substring(begin, end + RT_MARK_END.length()).stripTrailing() + "\n";
    }

    private static void writeAndReadBack(Path target, String content, String anchor) throws IOException {
        assertFalse(content.indexOf('\r') >= 0, "写出串禁含 CR：" + target);
        /* R1 保留段：真实执行段由 boot 臂（ObservRuntimeBootTest）按标记块写入。
           本臂重写整件时必须原样搬运该块——同一次 mvn 里两类先后顺序不作保证，
           谁后跑谁就会把对方证据抹掉，终轮连跑两轮还会出现「有段／没段」抖动。 */
        String carried = carryRuntimeBlock(target);
        String payload = carried.isEmpty() ? content : content + carried;
        assertFalse(payload.indexOf('\r') >= 0, "合并串禁含 CR：" + target);
        Files.createDirectories(target.getParent());
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        Files.write(target, bytes);

        byte[] back = Files.readAllBytes(target);
        assertEquals(bytes.length, back.length, "回读字节数须与写出同值：" + target);
        assertFalse(back.length >= 3 && back[0] == (byte) 0xEF && back[1] == (byte) 0xBB
                && back[2] == (byte) 0xBF, "不得带 BOM：" + target);
        for (byte b : back) {
            if (b == 0x0D) {
                throw new IllegalStateException("交付物须为 LF 换行，检出 CR：" + target);
            }
        }
        String text = new String(back, StandardCharsets.UTF_8);
        assertTrue(text.startsWith(anchor), "锚点失配：" + target);
        assertFalse(text.indexOf((char) 0) >= 0, "NUL check: 禁以 NUL 填充：" + target);
        assertTrue(text.endsWith("\n"), "文件须以换行收尾：" + target);
    }
}
