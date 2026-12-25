package com.zl.d72.workflow.regress;

import com.zl.d72.workflow.model.WorkflowNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FR 族｜五类故障回归回放（交付物①②③的行为面）。
 *
 * <p>本族不自己写断言逻辑，只调用 {@link RegressReplayRunner} 现算，
 * 再对现算结果施加四条硬闸：① 全 24 例逐例 {@code HELD}（零 {@code DRIFT}）；
 * ② 零 {@code UNKNOWN}（依据缺失不许混进分母）；③ 在册码型期望零 {@code MISS}；
 * ④ 两轮独立回放的摘要串逐字相同（＝重启后同输入同结论）。</p>
 *
 * <p><b>失败即指名道姓</b>：每条断言的失败消息都带用例号与实值，
 * 满足项目规则「{@code FAIL} 必须附实际错误」，禁只报「有一例未过」。</p>
 */
@DisplayName("FR 族｜回归回放与两轮等价")
class FailureRegressReplayTest {

    /** 批次标识（取证轴，不参与等价比对；缺位即 UNKNOWN）。 */
    private static String batchId() {
        String b = System.getenv("D72_BATCH_ID");
        return b == null || b.isBlank() ? "UNKNOWN" : b.trim();
    }

    /** 单轮全量。 */
    @Test
    @DisplayName("FR-1 全 24 例逐例折叠为 HELD，零 DRIFT 零 UNKNOWN")
    void everyCaseHolds() {
        RegressRound round = RegressRound.run(batchId() + "-r1");
        List<String> drift = round.driftCaseIds();
        assertEquals(List.of(), drift, "回归漂移用例（逐条实值见交付物表格）");
        List<String> unknown = round.unknownCaseIds();
        assertEquals(List.of(), unknown, "依据缺失用例（不得混进通过面）");
        assertEquals(RegressScenario.CASE_COUNT, round.caseCount(), "统计口径：本轮用例数");
        Map<RegressVerdict, Integer> vc = round.verdictCounts();
        assertEquals(round.caseCount(), vc.get(RegressVerdict.HELD).intValue(),
                "统计口径：用例级 HELD 数 vs 用例总数，计数面＝" + vc);
        assertEquals(0, vc.get(RegressVerdict.DRIFT).intValue(), "统计口径：用例级 DRIFT 数");
        assertEquals(0, vc.get(RegressVerdict.NOT_RUN).intValue(), "统计口径：用例级 NOT_RUN 数");
        assertTrue(round.assertionCount() >= round.caseCount() * 3,
                "统计口径：断言总数应≥用例数×3，实=" + round.assertionCount() + "/" + round.caseCount());
    }

    /** 在册码型期望必须出现在实值串中（防「断言名写了、实值来自别处」）。 */
    @Test
    @DisplayName("FR-2 在册码型期望零 MISS")
    void inRegisterExpectationsAreAllHit() {
        RegressRound round = RegressRound.run(batchId() + "-r2");
        List<String> missed = new ArrayList<>();
        for (RegressResult r : round.results()) {
            if (r.inRegisterExpected() && "MISS".equals(r.expectedProbe())) {
                missed.add(r.scenario().caseId() + " 期望=" + r.scenario().expected());
            }
        }
        assertEquals(List.of(), missed, "在册机读码期望未落到实值（自标记号型不计入分母）");
        assertEquals(0, round.expectedMissCount(), "统计口径：MISS 数");
        assertTrue(round.inRegisterExpectedCount() >= 8,
                "统计口径：在册码型期望用例数（应覆盖点名的在册拒绝码），实="
                        + round.inRegisterExpectedCount());
    }

    /** 本代核心命题：两轮独立回放逐字等价（重启后判定不变）。 */
    @Test
    @DisplayName("FR-3 两轮独立回放的摘要串与逐例实值全等")
    void twoRoundsAreIdentical() {
        RegressRound a = RegressRound.run(batchId() + "-x1");
        RegressRound b = RegressRound.run(batchId() + "-x2");
        assertEquals(a.comparableDigest(), b.comparableDigest(),
                "两轮摘要串（剔除批次轴）必须逐字相同，否则回放路径存在进程私有可变态");
        assertEquals(a.assertionCounts(), b.assertionCounts(), "两轮断言计数面必须同值");
        assertEquals(a.faultCounts(), b.faultCounts(), "两轮分轴用例计数必须同值");
        List<String> diff = new ArrayList<>();
        for (int i = 0; i < a.results().size(); i++) {
            RegressResult ra = a.results().get(i);
            RegressResult rb = b.results().get(i);
            if (!ra.observedHead().equals(rb.observedHead())) {
                diff.add(ra.scenario().caseId() + ":" + ra.observedHead() + "↔" + rb.observedHead());
            }
        }
        assertEquals(List.of(), diff, "逐用例首条实值两轮须同值");
    }

    /** 五类故障轴逐轴有用例（brief 点名的五类都要被注入到）。 */
    @Test
    @DisplayName("FR-4 五类故障轴覆盖对账")
    void allFiveFaultAxesAreCovered() {
        Map<RegressFaultKind, Integer> per = new EnumMap<>(RegressFaultKind.class);
        for (RegressResult r : RegressRound.run(batchId() + "-ax").results()) {
            per.merge(r.scenario().fault(), 1, Integer::sum);
        }
        for (RegressFaultKind k : RegressFaultKind.values()) {
            assertTrue(per.getOrDefault(k, 0) >= 2, "轴 " + k.title() + " 用例数=" + per.get(k)
                    + "（brief 五类故障每类至少两例）");
        }
        assertEquals(RegressFaultKind.WIDTH, per.size(), "统计口径：本轮命中的故障轴枚数");
    }

    /** 每例的触达节点与非空断言集。 */
    @Test
    @DisplayName("FR-5 逐例断言集非空且触达节点在册")
    void everyCaseHasAssertionsAndNodes() {
        List<String> bad = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (RegressResult r : RegressRound.run(batchId() + "-nd").results()) {
            if (r.assertions().isEmpty()) {
                bad.add(r.scenario().caseId() + ":空断言集");
            }
            if (r.scenario().nodes().isEmpty()) {
                bad.add(r.scenario().caseId() + ":空触达节点");
            }
            for (WorkflowNode n : r.scenario().nodes()) {
                if (RecoverableNodeCatalog.entries().stream().noneMatch(e -> e.node() == n)) {
                    bad.add(r.scenario().caseId() + ":节点未登记 " + n);
                }
            }
            for (RegressAssertion a : r.assertions()) {
                if (!names.add(a.name())) {
                    bad.add("断言名重复:" + a.name());
                }
                if (a.authority().isEmpty()) {
                    bad.add(a.name() + ":缺判定权威");
                }
            }
        }
        assertEquals(List.of(), bad, "逐例形制判据（断言名全局唯一，防两例互覆）");
        assertFalse(names.isEmpty(), "统计口径：断言名集合非空");
    }

    /** 负向：未跑断言的用例号必须抛，禁静默跳过（假绿入口之一）。 */
    @Test
    @DisplayName("FR-6 未知用例号即抛（禁静默跳过）")
    void unknownCaseIdThrows() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> RegressReplayRunner.replayOne(
                        new RegressScenario("D72-R99", RegressFaultKind.PROCESS_RESTART,
                                "负向夹具", Set.of(WorkflowNode.AUTHZ), RegressScenario.NO_AXIS_CASE,
                                "RegressReplayRunner#replayOne", "RG_NEGATIVE", "负向：未登记用例号")),
                "Runner 对未登记用例号必须抛而非返回空结果");
        assertTrue(ex.getMessage().contains("RG_RUNNER_UNKNOWN_CASE"), "实际异常：" + ex.getMessage());
    }

    /** 负向：空断言集与空轮不得入账。 */
    @Test
    @DisplayName("FR-7 空断言集与空轮均被拒（禁以零冒充全绿）")
    void emptyEvidenceIsRejected() {
        RegressScenario s = RegressScenario.of("D72-R01");
        assertThrows(IllegalArgumentException.class, () -> new RegressResult(s, List.of()),
                "空断言集必须被 RegressResult 拒收（形制越界属参数非法）");
        assertThrows(IllegalStateException.class, () -> new RegressRound(batchId() + "-neg", List.of()),
                "空轮必须被 RegressRound 拒收（在册码 RG_ROUND_REJECT_EMPTY）");
        assertThrows(IllegalArgumentException.class, () -> new RegressRound("   ", List.of()),
                "缺批次标识的轮次不得入账（不可归属即不可取证）");
    }

    /** 判定态解析面（证据件回读时用的同一套码，禁自造别名）。 */
    @Test
    @DisplayName("FR-8 判定码逐字可解析，非法即拒")
    void verdictCodesRoundTrip() {
        for (RegressVerdict v : RegressVerdict.values()) {
            assertEquals(v, RegressVerdict.of(v.code()), "码串须逐字回解析：" + v);
        }
        assertThrows(IllegalArgumentException.class, () -> RegressVerdict.of("PASS"),
                "禁把 PASS 当判定码（本代四态是 HELD／DRIFT／NOT_RUN／UNKNOWN）");
        assertThrows(IllegalArgumentException.class, () -> RegressVerdict.of(null), "null 不得兜成 HELD");
        assertThrows(IllegalArgumentException.class, () -> RegressVerdict.of("he ld"), "禁大小写宽容");
    }
}
