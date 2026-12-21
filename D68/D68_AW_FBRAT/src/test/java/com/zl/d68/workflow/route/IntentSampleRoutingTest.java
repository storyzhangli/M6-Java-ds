package com.zl.d68.workflow.route;

import com.zl.d68.workflow.model.WorkflowVerdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RT-2 族｜24 条意图样例的路由效果判据（交付物②的执行面）。
 *
 * <p><b>判据取的是三元组而非单值</b>：{@code 分支 × 裁决 × 是否派发}。只断分支是不够的——
 * 判到工单草稿但裁决给 ANSWER（＝写面被当成读面直接完成），或者判到知识问答却没派发执行体
 * （＝路由结果没人接），都是红线的生产事故，光看分支名一律看不出来。</p>
 *
 * <p><b>样例表单源在 {@link RouteFixture#SAMPLES}</b>（DEC-09 甲）：本族、交付物②的表格、
 * 交付物③的清单三处同源，样例增删只改夹具一处。禁在本类里再抄一份文本，
 * 那是上一代"文档与测试不同步"的直接成因。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@DisplayName("RT-2 族｜意图样例路由：分支×裁决×派发三元组逐条对账")
class IntentSampleRoutingTest {

    static Stream<RouteFixture.Sample> samples() {
        return RouteFixture.SAMPLES.stream();
    }

    /** 24 条样例逐条判分（参数化，每条一个执行例）。 */
    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    @DisplayName("RT-2 样例路由结果与在册表逐项一致")
    void rt2_sample_routing(RouteFixture.Sample sample) {
        RouteDecision decision = RouteFixture.decide(sample);

        assertEquals(sample.branch(), decision.branch(),
                () -> sample.id() + "「" + sample.text() + "」期望分支 " + sample.branch()
                        + "；实判 " + RouteFixture.describe(decision)
                        + "；备注：" + sample.note());
        assertEquals(sample.verdict(), decision.verdict(),
                () -> sample.id() + " 裁决漂移；" + RouteFixture.describe(decision));
        assertEquals(sample.dispatched(), decision.dispatched(),
                () -> sample.id() + " 派发位漂移（决定有没有执行体被触碰）；"
                        + RouteFixture.describe(decision));

        /* 每条样例都过的四条通用不变量。 */
        assertEquals(RouteConfidence.of(decision.signals().topScore(), decision.signals().margin()),
                decision.confidence(), sample.id() + " 档位必须能由分值反推");
        if (decision.dispatched()) {
            assertTrue(decision.branch().isExecutable(),
                    sample.id() + " 派发到不可执行轨");
            assertNotEquals(WorkflowVerdict.DENIED, decision.verdict());
            assertNull(decision.failureCode(), sample.id() + " 派发态不得带失败码");
        }
        if (decision.branch() == RouteBranch.CLARIFY) {
            assertEquals(RouteConfidence.LOW, decision.confidence(),
                    sample.id() + " 落兜底轨必须是因为低置信，不得是别的原因");
            assertFalse(decision.dispatched());
        }
        assertEquals(sample.text().length(), decision.signals().inputChars(),
                sample.id() + " 长度事实与入参不符（台账只存这一个输入侧数字）");
    }

    /** 名册自证：条数下限、编号唯一、备注非空、四分支与兜底轨都被覆盖。 */
    @Test
    @DisplayName("RT-2-99 名册自证：样例数≥20、编号唯一、五轨全覆盖、无空备注")
    void rt2_roster_is_self_consistent() {
        List<RouteFixture.Sample> samples = RouteFixture.SAMPLES;
        assertTrue(samples.size() >= 20,
                "统计口径：在册样例条数＝" + samples.size() + "，任务书要求≥20");
        assertEquals(24, samples.size(), "在册样例恰 24 条（改动须同步交付物②③的枚数声明）");

        List<String> duplicated = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (RouteFixture.Sample sample : samples) {
            if (ids.contains(sample.id())) {
                duplicated.add(sample.id());
            }
            ids.add(sample.id());
            assertFalse(sample.text().isBlank(), "样例文本不得为空：" + sample.id());
            assertFalse(sample.note().isBlank(), "样例必须写明这条在钉什么：" + sample.id());
            assertNotNull(sample.principal(), sample.id());
            assertNotNull(sample.branch(), sample.id());
            assertNotNull(sample.verdict(), sample.id());
        }
        assertEquals(List.of(), duplicated, "样例编号禁重复（重复即清单不可寻址）");

        Map<RouteBranch, Integer> distribution = RouteFixture.branchDistribution();
        for (RouteBranch branch : RouteBranch.ALL_BRANCHES) {
            assertTrue(distribution.getOrDefault(branch, 0) > 0,
                    "分支未被任何样例覆盖：" + branch + "（分布＝" + distribution + "）");
        }
        assertEquals(samples.size(), distribution.values().stream().mapToInt(Integer::intValue).sum(),
                "分布求和必须等于名册条数（漏轨或多计都会在这里断）");
        assertTrue(RouteFixture.clarifySampleCount() >= 4,
                "兜底轨样例不得少于 4 条：低置信是路由层的默认安全态，覆盖薄就等于没测");

        Map<String, Long> verdictCount = new LinkedHashMap<>();
        for (RouteFixture.Sample sample : samples) {
            verdictCount.merge(sample.verdict().name(), 1L, Long::sum);
        }
        assertTrue(verdictCount.containsKey(WorkflowVerdict.DEFER_TO_HUMAN.name())
                        && verdictCount.containsKey(WorkflowVerdict.ANSWER.name())
                        && verdictCount.containsKey(WorkflowVerdict.CLARIFY.name()),
                "三种在册裁决都必须出现在样例集里：" + verdictCount);
    }
}
