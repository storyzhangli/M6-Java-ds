package com.zl.d73.workflow.observ;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertLinesMatch;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * D73 测试族 OA：安全审计用例册（14 例，当日交付物③「审计用例」的机制面）。
 *
 * <p>统计口径：本类 {@code @Test} 14 枚＝册机制 5 枚（OA-01～05）、三态判定与计数闭合 3 枚
 * （OA-03、04、06）、逐轴断言 5 枚（OA-07～11，覆盖 23 枚用例里的 18 枚产品用例与 1 枚排除用例）、
 * 状态耗时轴 1 枚（OA-12）。册由 {@link ObservFixtures#auditBook()} 单口构建，OD 族落盘同源。</p>
 *
 * <p><b>本族的存在理由</b>：审计结论若由人写「通过」即不可验证。册的形制强制期望侧与实算侧
 * 各有独立来源，判定由 {@link SecurityAuditCase.Verdict#of} 逐字现算，且必须内置反例自检
 * （OA-13）——否则一套「全绿」的册本身就是最大的假绿。</p>
 *
 * @author  zl
 * @since   2026-12-26
 */
@DisplayName("OA 审计用例册：三态判定、六轴闭合与反例自检")
class ObservAuditBookTest {

    /** 产品用例（期望取自契约，实算取自健康账）。 */
    private static final List<String> PRODUCT_CASES = List.of(
            "A01", "A02", "A03", "A04", "A05", "A06", "A07", "A08", "A09",
            "A11", "A12", "A13", "A14", "A15", "A17", "A18");

    /** 反例自检用例（变异账触发，判漂移才是正确行为）。 */
    private static final List<String> NEGATIVE_SELF_CHECKS = List.of("A19", "A20", "A21", "A22", "A23");

    @Test
    @DisplayName("OA-01 册规模：23 枚、编号 A01～A23 连续无重号，与 cases() 自行数一致")
    void bookSizeAndIdsAreClosed() {
        SecurityAuditCaseBook book = ObservFixtures.auditBook();

        assertEquals(23, book.size(), "统计口径：册内用例枚数");
        assertEquals(book.size(), book.cases().size());
        List<String> ids = book.cases().stream().map(SecurityAuditCase::caseId).toList();
        assertEquals(23, Set.copyOf(ids).size(), "编号必须唯一");
        for (int i = 0; i < ids.size(); i++) {
            assertEquals(String.format("A%02d", i + 1), ids.get(i),
                    "编号必须按声明序连续，禁跳号（防删用例不登记）");
        }
    }

    @Test
    @DisplayName("OA-02 用例号形制封闭：A＋两位数字，任何变体一律拒收")
    void caseIdFormIsEnforced() {
        for (String bad : List.of("A1", "A001", "B01", "a01", "OA-01", "")) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> SecurityAuditCase.of(bad, "任意名", SecurityAuditCase.Axis.CORRELATION, "OK", "OK"),
                    bad + " 不应被接受");
            assertTrue(e.getMessage().startsWith("WF_OBS_REJECT_CASE_ID"), e.getMessage());
        }
        assertThrows(IllegalArgumentException.class,
                () -> SecurityAuditCase.of("A99", " ", SecurityAuditCase.Axis.CORRELATION, "OK", "OK"),
                "用例名不得为空");
    }

    @Test
    @DisplayName("OA-03 判定由期望↔实算逐字现算：相等成立、不等漂移、空期望未执行")
    void verdictIsComputedNotDeclared() {
        assertSame(SecurityAuditCase.Verdict.HELD,
                SecurityAuditCase.of("A01", "t", SecurityAuditCase.Axis.CORRELATION, "OK", "OK").verdict());
        assertSame(SecurityAuditCase.Verdict.DRIFT,
                SecurityAuditCase.of("A01", "t", SecurityAuditCase.Axis.CORRELATION, "OK", "BLOCK(1)").verdict());
        assertSame(SecurityAuditCase.Verdict.NOT_RUN,
                SecurityAuditCase.of("A01", "t", SecurityAuditCase.Axis.CORRELATION, "", "").verdict());
        assertSame(SecurityAuditCase.Verdict.NOT_RUN,
                SecurityAuditCase.of("A01", "t", SecurityAuditCase.Axis.CORRELATION, null, "OK").verdict(),
                "空期望必须落未执行，禁当通过（线级 §4：NOT RUN 不是完成状态）");
    }

    @Test
    @DisplayName("OA-04 判定不得外挂：手写 verdict 与两侧比对结果不符即抛机读码")
    void verdictCannotBeOverridden() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new SecurityAuditCase("A01", "自证式用例", SecurityAuditCase.Axis.MASKING,
                        "OK", "BLOCK(2)", SecurityAuditCase.Verdict.HELD));
        assertTrue(e.getMessage().startsWith("WF_OBS_REJECT_VERDICT_MISMATCH"), e.getMessage());
        assertTrue(e.getMessage().contains("A01"), "报错须定位用例号：" + e.getMessage());

        SecurityAuditCase skip = SecurityAuditCase.notRun("A02", "显式排除", SecurityAuditCase.Axis.MASKING,
                "NOT_RUN：门控未开");
        assertSame(SecurityAuditCase.Verdict.NOT_RUN, skip.verdict(), "唯一合法旁路是显式登记未执行");
        assertEquals("", skip.actual(), "未执行用例的实算侧必须留空（两侧同填原因会被现算成成立）");
        assertTrue(skip.expectation().startsWith("NOT_RUN："), "原因文本落在期望侧：" + skip.expectation());
    }

    @Test
    @DisplayName("OA-05 六轴齐出：axisCounts 键集等于封闭轴集，零命中轴也出行")
    void allSixAxesArePresented() {
        SecurityAuditCaseBook book = ObservFixtures.auditBook();

        assertEquals(6, SecurityAuditCase.Axis.values().length, "统计口径：审计轴枚数");
        assertEquals(3, SecurityAuditCase.Verdict.values().length, "统计口径：判定三态");
        assertEquals(Set.copyOf(List.of(SecurityAuditCase.Axis.values())),
                Set.copyOf(book.axisCounts().keySet()), "六轴必须全数出行");
        for (SecurityAuditCase.Axis axis : SecurityAuditCase.Axis.values()) {
            int[] row = book.axisCounts().get(axis);
            assertTrue(row[0] + row[1] + row[2] > 0, axis.name() + " 轴不得零用例");
        }
    }

    @Test
    @DisplayName("OA-06 计数闭合：轴三列之和＝用例总数，且与三态计数逐值相等")
    void countsReconcile() {
        SecurityAuditCaseBook book = ObservFixtures.auditBook();

        int sum = book.axisCounts().values().stream().mapToInt(r -> r[0] + r[1] + r[2]).sum();
        assertEquals(book.size(), sum, "统计口径：轴计数总和必须等于册内用例数");

        Map<SecurityAuditCase.Verdict, Integer> v = book.verdictCounts();
        assertEquals(3, v.size());
        assertEquals(book.size(), v.values().stream().mapToInt(Integer::intValue).sum());
        assertEquals(v.get(SecurityAuditCase.Verdict.DRIFT), book.drifted().size(), "漂移计数与清单同值");
        assertEquals(v.get(SecurityAuditCase.Verdict.NOT_RUN), book.notRun().size(), "未执行计数与清单同值");
        assertEquals(book.size() - v.get(SecurityAuditCase.Verdict.HELD)
                - v.get(SecurityAuditCase.Verdict.NOT_RUN), v.get(SecurityAuditCase.Verdict.DRIFT));
    }

    @Test
    @DisplayName("OA-07 跨请求关联轴：A01～A04 全部成立（含未解析桶为空的反查）")
    void correlationAxisHolds() {
        assertAxisHeld(SecurityAuditCase.Axis.CORRELATION, List.of("A01", "A02", "A03", "A04"));
    }

    @Test
    @DisplayName("OA-08 关联轴形制轴：轨数／耗时轴数／序号轴数与 DDL 现扫事实逐值一致")
    void traceAxisFormMatchesSchemaScan() {
        assertAxisHeld(SecurityAuditCase.Axis.TRACE_AXIS, List.of("A05", "A06", "A07"));
        SecurityAuditCase a05 = caseById("A05");
        assertEquals("7／2／0", a05.expectation(), "期望侧为 scan-01 §5.4 的 DDL 现扫结论（独立于轨册）");
        assertEquals(a05.expectation(), a05.actual());
    }

    @Test
    @DisplayName("OA-09 日志脱敏轴：失败摘要判定、六类取样、非法正文不回显原值三面成立")
    void maskingAxisHolds() {
        assertAxisHeld(SecurityAuditCase.Axis.MASKING, List.of("A08", "A09", "A10"));
        assertEquals("UNPARSEABLE_SAFE", caseById("A10").actual());
        assertEquals("6／0", caseById("A09").actual(), "统计口径：六类取样零漂移");
    }

    @Test
    @DisplayName("OA-10 执行轮数轴：上界未越、实测轮数＝1、健康实例步骤序号连续 7 跳")
    void roundsAxisHolds() {
        assertAxisHeld(SecurityAuditCase.Axis.ROUNDS, List.of("A11", "A12", "A13"));
        assertEquals(2, WorkflowObservationLedger.CHAIN_ATTEMPT_BOUND,
                "统计口径：在册上界＝LoopGuard.CHAIN_REDRIVE_CAP＋1");
        assertEquals("7", caseById("A13").actual());
    }

    @Test
    @DisplayName("OA-11 数据权限轴：身份与服务端用户列成立，真库隔离臂显式登记未执行并给原因")
    void dataPermissionAxisHoldsAndRegistersNotRun() {
        for (String id : List.of("A14", "A15")) {
            SecurityAuditCase c = caseById(id);
            assertSame(SecurityAuditCase.Verdict.HELD, c.verdict(), id + " 应成立：" + c.actual());
            assertEquals(SecurityAuditCase.Axis.DATA_PERMISSION, c.axis());
        }
        assertEquals("2", caseById("A15").actual(), "统计口径：自带 user_id 列的轨数（run／state）");

        SecurityAuditCase skip = caseById("A16");
        assertSame(SecurityAuditCase.Verdict.NOT_RUN, skip.verdict());
        assertTrue(skip.expectation().startsWith("NOT_RUN："), "未执行必须写原因：" + skip.expectation());
        assertTrue(skip.expectation().contains("boot-observ-trace.md"), "原因须指向真库臂留痕件");
        assertEquals(1, ObservFixtures.auditBook().notRun().size(), "统计口径：未执行用例枚数");
    }

    @Test
    @DisplayName("OA-12 状态与耗时轴：健康轨迹闭合，恢复轨迹含 1 条失败后继续形制")
    void stateDurationAxisHolds() {
        assertAxisHeld(SecurityAuditCase.Axis.STATE_DURATION, List.of("A17", "A18"));
        assertEquals("1", caseById("A18").actual(), "统计口径：恢复实例失败后继续的跳位枚数");
    }

    @Test
    @DisplayName("OA-13 反例自检：五枚变异用例必须判漂移，册不得一律给通过")
    void negativeSelfChecksMustDrift() {
        SecurityAuditCaseBook book = ObservFixtures.auditBook();

        assertEquals(5, book.drifted().size(), "统计口径：漂移枚数（全部来自反例自检）");
        assertEquals(NEGATIVE_SELF_CHECKS,
                book.drifted().stream().map(SecurityAuditCase::caseId).toList(),
                "漂移集合必须恰为反例自检五枚，出现产品用例漂移即当日物不得判通过");
        for (SecurityAuditCase c : book.drifted()) {
            assertTrue(c.title().startsWith("反例自检"), c.caseId() + " 漂移用例必须显式标注为自检");
            assertTrue(List.of("OK", "HELD").contains(c.expectation()),
                    c.caseId() + " 期望侧恒为契约要求值（未变异时应成立），实=" + c.expectation());
            assertTrue(c.actual().startsWith("BLOCK") || "DRIFT".equals(c.actual()),
                    "实算侧必须为判红串：" + c.actual());
        }
        assertFalse(book.allHeld(), "含漂移的册不得自称干净");
        assertTrue(book.drifted().stream().noneMatch(c -> PRODUCT_CASES.contains(c.caseId())),
                "产品用例零漂移");
        assertEquals(NEGATIVE_SELF_CHECKS.size(),
                book.cases().stream().filter(c -> c.title().startsWith("反例自检")).count(),
                "统计口径：反例自检登记枚数必须与漂移枚数同值");
    }

    @Test
    @DisplayName("OA-14 落盘前自检闸：夹具身份原值零泄漏、渲染列宽同形、两轮构建逐行一致")
    void renderIsLeakFreeAndDeterministic() {
        SecurityAuditCaseBook first = ObservFixtures.auditBook();
        SecurityAuditCaseBook second = ObservFixtures.auditBook();

        assertLinesMatch(List.of(first.renderTable().split("\n")), List.of(second.renderTable().split("\n")));
        assertEquals(first.summary(), second.summary());
        assertTrue(first.summary().contains("用例 23 条（成立 17、漂移 5、未执行 1）"), first.summary());
        assertTrue(first.summary().contains("轴覆盖 6／6"));

        String table = first.renderTable();
        for (String leak : List.of(ObservFixtures.TENANT, ObservFixtures.USER, ObservFixtures.SESSION,
                ObservFixtures.STATE_A, ObservFixtures.DRAFT_A)) {
            assertFalse(table.contains(leak), "审计册正文禁含夹具身份与业务键原值：" + leak);
        }
        assertEquals(7, SecurityAuditCase.headerRow().chars().filter(ch -> ch == '|').count(),
                "统计口径：审计册 6 列＝7 竖线");
        assertEquals(7, SecurityAuditCase.separatorRow().chars().filter(ch -> ch == '|').count());
        for (SecurityAuditCase c : first.cases()) {
            assertEquals(7, c.toRow().chars().filter(ch -> ch == '|').count(),
                    c.caseId() + " 行竖线数须与表头同宽：" + c.toRow());
            assertFalse(c.carriesRawSecret(ObservFixtures.SESSION));
            assertFalse(c.carriesRawSecret(null), "null 探针必须返回 false（禁抛）");
            assertTrue(c.carriesRawSecret(c.actual()), "自检闸必须能检出任一侧已落盘的机读值");
        }

        String axis = first.renderAxisTable();
        assertEquals(5, axis.split("\n")[1].chars().filter(ch -> ch == '|').count(),
                "统计口径：轴汇总表 4 列＝5 竖线");
        assertEquals(8, axis.split("\n").length, "统计口径：表头＋分隔行＋6 轴行");
    }

    // ---------- 断言子程序 ----------

    private void assertAxisHeld(SecurityAuditCase.Axis axis, List<String> ids) {
        SecurityAuditCaseBook book = ObservFixtures.auditBook();
        for (String id : ids) {
            SecurityAuditCase c = book.cases().stream()
                    .filter(x -> x.caseId().equals(id)).findFirst().orElseThrow();
            assertSame(SecurityAuditCase.Verdict.HELD, c.verdict(),
                    id + " 期望 " + c.expectation() + "，实算 " + c.actual());
            assertEquals(axis, c.axis(), id + " 必须归属 " + axis.name() + " 轴");
        }
        int[] row = book.axisCounts().get(axis);
        assertEquals(ids.size(), row[0],
                "统计口径：" + axis.name() + " 轴成立枚数必须等于该轴产品用例数（漂移只允许出现在反例自检）");
    }

    private SecurityAuditCase caseById(String id) {
        return ObservFixtures.auditBook().cases().stream()
                .filter(c -> c.caseId().equals(id)).findFirst().orElseThrow();
    }
}
