package com.zl.d69.workflow.route;

import com.zl.d69.equipment.EquipmentFacts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RT-3 族｜低置信一律落澄清轨（8 例）。
 *
 * <p>任务书对"低置信度时澄清"的要求，在本代被拆成两个可判定的问题：
 * ①<b>什么算低</b>——由 {@link RouteConfidence#of(int, int)} 的整数阈值决定（RT-1-04 钉阈值）；
 * ②<b>低了会怎样</b>——本族钉后果：不派发、无失败码、理由在册、与权限无关。</p>
 *
 * <p><b>本族最有价值的一条是 RT-3-04</b>：把设备名与现象词整句喂进去，路由必须判为零锚。
 * 这正是 DEC-06 乙（复用既有提取器词面、不新建路由侧设备词表）的行为后果——
 * 若有人日后往锚表里塞「液压站」「漏油」这类设备词，本条当场红。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@DisplayName("RT-3 族｜低置信：不派发、理由在册、与权限轴正交")
class RouteLowConfidenceTest {

    private final IntentRouter router = new IntentRouter();

    private RouteDecision turn(String text, RoutePrincipal principal, EquipmentFacts facts) {
        return router.route(RouteRequest.ofTurn(text, principal), facts);
    }

    /** 3-01 无关句零锚 → 兜底轨，理由 NO_ANCHOR_HIT。 */
    @Test
    @DisplayName("RT-3-01 零锚句落兜底轨：不派发、无失败码、理由 NO_ANCHOR_HIT")
    void rt3_01_no_anchor_falls_to_clarify() {
        RouteDecision decision = turn("今天天气不错", RouteFixture.FULL, RouteFixture.NO_FACTS);
        assertEquals(RouteBranch.CLARIFY, decision.branch(), RouteFixture.describe(decision));
        assertEquals(RouteConfidence.LOW, decision.confidence());
        assertTrue(decision.isClarify());
        assertFalse(decision.dispatched(), "低置信绝不能派发执行体（R3 硬判据）");
        assertEquals(0, decision.signals().anchors().size(), "零锚即无锚可记");
        assertEquals(List.of(IntentRouter.REASON_NO_ANCHOR), decision.rationale(),
                "理由必须在 IntentRouter 在册三枚之内，禁自由文本");
        assertEquals("", decision.failureCodeOrBlank(), "澄清不是拒绝，不得带失败码");
    }

    /** 3-02 空串与纯空白同样落兜底轨（不抛、不派发）。 */
    @Test
    @DisplayName("RT-3-02 空串与全空白输入：落兜底轨而非抛错")
    void rt3_02_blank_input_is_clarify_not_exception() {
        for (String text : List.of("", "   ", "\t\n ")) {
            RouteDecision decision = turn(text, RouteFixture.FULL, RouteFixture.NO_FACTS);
            assertEquals(RouteBranch.CLARIFY, decision.branch(), "输入=[" + text + "]");
            assertEquals(List.of(IntentRouter.REASON_NO_ANCHOR), decision.rationale());
            assertEquals(text.length(), decision.signals().inputChars());
        }
    }

    /** 3-03 null 文本经 RouteRequest 归一为空串后仍落兜底轨（null 不得穿透到打分器）。 */
    @Test
    @DisplayName("RT-3-03 null 文本被请求对象归一，不产生 NPE 也不产生分支")
    void rt3_03_null_text_is_normalized() {
        RouteRequest request = RouteRequest.ofTurn(null, RouteFixture.ANON);
        assertEquals("", request.message(), "RouteRequest 紧凑构造器必须把 null 归成空串");
        RouteDecision decision = router.route(request, null);
        assertEquals(RouteBranch.CLARIFY, decision.branch());
        assertEquals(0, decision.signals().inputChars());
        assertThrows(IllegalArgumentException.class,
                () -> RouteRequest.ofTurn("x", null),
                "身份投影为 null 必须拒（RouteRequest 紧凑构造器抛 RT_REQUEST_PRINCIPAL_ABSENT；"
                        + "无身份要显式 anonymous()，禁靠 null 表达）");
    }

    /** 3-04 DEC-06 乙 的行为后果：只给设备词与现象词，路由必须判零锚。 */
    @Test
    @DisplayName("RT-3-04 只含设备名与现象词的句子仍为零锚（路由侧无第二套词表）")
    void rt3_04_device_words_are_not_route_anchors() {
        RouteDecision decision = turn("数控机床的液压系统漏油过热冒烟",
                RouteFixture.FULL, RouteFixture.NO_FACTS);
        assertEquals(RouteBranch.CLARIFY, decision.branch(),
                "设备词与现象词不该把路由推上任何分支：" + RouteFixture.describe(decision));
        assertEquals(List.of(IntentRouter.REASON_NO_ANCHOR), decision.rationale(),
                "DEC-06 乙：设备词表在提取器，路由锚表零复用其词面");
    }

    /** 3-05 并列即低置信：margin 0 时高分也不算数。 */
    @Test
    @DisplayName("RT-3-05 两轨并列（新建工单）：margin 0 → LOW → ANCHOR_TIE")
    void rt3_05_tie_is_low_even_with_hits() {
        RouteDecision decision = turn("帮我新建工单", RouteFixture.FULL, RouteFixture.NO_FACTS);
        assertEquals(RouteBranch.CLARIFY, decision.branch(), RouteFixture.describe(decision));
        assertEquals(0, decision.signals().margin(), "并列的领先幅度必须是 0，不是 1");
        assertEquals(List.of(IntentRouter.REASON_TIE), decision.rationale());
        assertFalse(decision.dispatched());
        /* 并列时 signals 仍保留打分真相（top 是被声明序选出的先者），供清单复算。 */
        RouteSignals signals = decision.signals();
        assertTrue(signals.topScore() >= RouteConfidence.TOP_MEDIUM,
                "并列样例的顶分本可达标，落兜底是因为领先不足");
        assertEquals(RouteBranch.TICKET_QUERY, signals.top(),
                "统计口径：并列时 top 取声明序先者（工单查询在工单草稿之前）");
        assertEquals(RouteBranch.TICKET_DRAFT, signals.runnerUp());
    }

    /** 3-06 第二形并列：跨分支锚叠加拉平。 */
    @Test
    @DisplayName("RT-3-06 「工单草稿」两锚各 3 分并列，落澄清而非猜一个")
    void rt3_06_second_tie_shape() {
        RouteDecision decision = turn("工单草稿", RouteFixture.FULL, RouteFixture.NO_FACTS);
        assertEquals(RouteBranch.CLARIFY, decision.branch(), RouteFixture.describe(decision));
        assertEquals(List.of(IntentRouter.REASON_TIE), decision.rationale());
        assertEquals(3, decision.signals().topScore());
        assertEquals(2, decision.signals().anchors().size(), "命中两枚锚（工单／草稿）");
    }

    /** 3-07 顶分不足：只有 1 枚弱事实轴支撑，落 LOW_MARGIN（三枚理由在册的最后一枚）。 */
    @Test
    @DisplayName("RT-3-07 顶分不足 2 分（仅 DEVICE_TYPE 一枚弱轴）→ LOW → LOW_MARGIN")
    void rt3_07_single_fact_axis_is_not_enough() {
        RouteDecision decision = turn("机床有点不对劲",
                RouteFixture.FULL, RouteFixture.typeOnly());
        assertEquals(RouteBranch.CLARIFY, decision.branch(), RouteFixture.describe(decision));
        assertEquals(1, decision.signals().topScore(),
                "DEVICE_TYPE 权重为 1，单独支撑不起一次派发");
        assertEquals(RouteBranch.TICKET_DRAFT, decision.signals().top(),
                "signals 仍记录「分数最高的是哪枚」，供交付物③复算（决策层把它压回兜底轨）");
        assertEquals(RouteConfidence.LOW, decision.confidence());
        assertEquals(List.of(IntentRouter.REASON_LOW_MARGIN), decision.rationale(),
                "非零分且有领先幅度却仍低档，理由必须是 LOW_MARGIN");

        /* 同轴的另一形：只有设备号（无任何意图词与类型词）→ 全轴零分 → NO_ANCHOR_HIT。
           这一对是 DEVICE_IDENTITY 不加权设计的直接后果（RT-1-06 的在册未加权清单）。 */
        RouteDecision identity = turn("MX-9000 这台机器",
                RouteFixture.FULL, RouteFixture.identityOnly());
        assertEquals(RouteBranch.CLARIFY, identity.branch());
        assertEquals(0, identity.signals().topScore(), "设备号不参与判分，故顶分恒 0");
        assertEquals(List.of(IntentRouter.REASON_NO_ANCHOR), identity.rationale());

        /* 反向对照：故障码＋现象两枚轴合计 4 分、领先 3 → 足以派发知识轨。 */
        RouteDecision byFacts = turn("这台又出情况了",
                RouteFixture.FULL, RouteFixture.faultAndSymptom());
        assertEquals(RouteBranch.KNOWLEDGE_QA, byFacts.branch(), RouteFixture.describe(byFacts));
        assertEquals(4, byFacts.signals().topScore(), "FAULT_CODE 2 ＋ SYMPTOM 2");
        assertEquals(RouteConfidence.HIGH, byFacts.confidence());
        assertTrue(byFacts.dispatched(), "零词锚但两枚设备事实达标，仍应派发（事实轴不是装饰品）");
    }

    /** 3-08 低置信与权限轴正交：任何身份下的兜底轨结果同形。 */
    @Test
    @DisplayName("RT-3-08 身份五形下的低置信结果全等（置信先于权限判定）")
    void rt3_08_clarify_is_identity_independent() {
        List<RouteDecision> decisions = List.of(
                turn("今天天气不错", RouteFixture.FULL, RouteFixture.NO_FACTS),
                turn("今天天气不错", RouteFixture.USER, RouteFixture.NO_FACTS),
                turn("今天天气不错", RouteFixture.ADMIN_NO_SCOPE, RouteFixture.NO_FACTS),
                turn("今天天气不错", RouteFixture.PLAIN, RouteFixture.NO_FACTS),
                turn("今天天气不错", RouteFixture.ANON, RouteFixture.NO_FACTS));
        for (RouteDecision decision : decisions) {
            assertEquals(RouteBranch.CLARIFY, decision.branch());
            assertFalse(decision.isDenied(), "低置信不得被判成拒绝（身份不是澄清的理由）");
            assertEquals(List.of(IntentRouter.REASON_NO_ANCHOR), decision.rationale());
        }
        assertEquals(1, decisions.stream().map(RouteFixture::describe).distinct().count(),
                "五形身份的决策快照必须全等（含分值、锚集、理由）");
    }
}
