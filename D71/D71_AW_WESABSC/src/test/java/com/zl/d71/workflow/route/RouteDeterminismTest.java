package com.zl.d71.workflow.route;

import com.zl.d71.workflow.mainline.MainlineClock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RT-5 族｜同输入必同输出（8 例）。
 *
 * <p><b>本代为什么单开一族测确定性</b>：交付物③「误分类清单」的价值全在可复算——
 * 今天记的那批歧义样例，下代必须还能复算出同一批。只要判分里混进任何不可控输入
 * （哈希迭代序、系统时钟、身份、并发态），清单就退化成一次性的截图。
 * 所以 D66 的确定性族在本代被继承并加严：除了"重复调用全等"，还钉住
 * <b>并列取先者的依据是声明序而非 {@code Map} 迭代序</b>（{@link RouteAnchors} 用
 * {@code Map.of} 造表，其迭代序不保证——真正定序的是 {@code BUSINESS_BRANCHES} 的遍历）。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@DisplayName("RT-5 族｜判分确定性：重复全等、定序依据、身份与时钟不参与判分")
class RouteDeterminismTest {

    private final IntentRouter router = new IntentRouter();

    /** 5-01 单条输入重复 200 次，决策快照逐字全等。 */
    @Test
    @DisplayName("RT-5-01 同一句话 200 次判定：快照字符串全等（无任何隐藏态）")
    void rt5_01_repeat_same_input_is_identical() {
        RouteRequest request = RouteRequest.ofTurn(
                "帮我新建工单", RouteFixture.FULL);
        List<String> distinct = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            String snapshot = RouteFixture.describe(router.route(request));
            if (!distinct.contains(snapshot)) {
                distinct.add(snapshot);
            }
        }
        assertEquals(1, distinct.size(), "200 次判定出现多种结果：" + distinct);
    }

    /** 5-02 全样例集重放三轮，逐条全等（整表可复算）。 */
    @Test
    @DisplayName("RT-5-02 24 条样例集重放三轮：每条快照全等（清单可复算的前提）")
    void rt5_02_whole_roster_replays() {
        for (RouteFixture.Sample sample : RouteFixture.SAMPLES) {
            String first = RouteFixture.describe(RouteFixture.decide(sample));
            for (int round = 0; round < 3; round++) {
                assertEquals(first, RouteFixture.describe(RouteFixture.decide(sample)),
                        sample.id() + " 第 " + (round + 2) + " 轮重放漂移");
            }
        }
    }

    /** 5-03 锚集是去重后的自然序快照（证据件与断言同序），且同词重复只计一次命中。 */
    @Test
    @DisplayName("RT-5-03 命中锚集去重并按自然序排列；同词重复不重复计分")
    void rt5_03_anchor_list_is_deduped_and_sorted() {
        RouteSignals signals = new IntentScorer().score(
                "怎么修，怎么修，怎么处理", null, false);
        List<String> anchors = signals.anchors();
        assertEquals(anchors.stream().sorted().toList(), anchors,
                "锚集必须是有序快照，否则同一句话两轮写出两份清单");
        assertEquals(anchors.size(), List.copyOf(anchors).size(), "锚集内禁重复枚");
        assertEquals(List.of("怎么修", "怎么处理"), anchors,
                "统计口径：命中锚的去重集按码位自然序（怎么修 U+4FEE 先于 处理 U+5904）");
        assertEquals(6, signals.topScore(),
                "判分依据是「该锚是否出现」，同词出现两次也只算一枚——否则长句刷词即可操纵路由");
        assertEquals(RouteBranch.KNOWLEDGE_QA, signals.top());
        assertEquals(6, signals.margin(), "另一轨零分，领先即满分");
    }

    /** 5-04 并列取先者的依据是声明序，不是映射迭代序。 */
    @Test
    @DisplayName("RT-5-04 并列时取 RouteBranch 声明序先者（与 Map.of 迭代序无关）")
    void rt5_04_tie_break_is_declaration_order() {
        /* 「工单」属查询轨（声明序第 3），「草稿」属草稿轨（第 4）：并列必须由声明序决胜。 */
        RouteSignals signals = new IntentScorer().score("工单草稿", null, false);
        assertEquals(signals.topScore(), signals.runnerScore(), "前置：该句必须并列");
        assertEquals(RouteBranch.TICKET_QUERY, signals.top(),
                "并列取先者＝取 ALL_BRANCHES 里靠前的一枚，禁依赖哈希序");
        assertEquals(RouteBranch.TICKET_DRAFT, signals.runnerUp());

        /* 再取一枚不同序位的并列对（知识轨 vs 状态轨）复验同一规则。 */
        RouteSignals second = new IntentScorer().score("状态怎么修", null, false);
        assertEquals(3, second.topScore());
        assertEquals(RouteBranch.KNOWLEDGE_QA, second.top(),
                "知识问答在声明序里排第一，并列时必赢");
        assertEquals(RouteBranch.DEVICE_STATUS, second.runnerUp());
    }

    /** 5-05 分值表恒含五轨键，兜底轨恒 0。 */
    @Test
    @DisplayName("RT-5-05 scoreByBranch 恒 5 键且 CLARIFY 恒 0（兜底轨不自证）")
    void rt5_05_score_map_shape() {
        for (RouteFixture.Sample sample : RouteFixture.SAMPLES) {
            RouteSignals signals = new IntentScorer().score(
                    sample.text(), sample.facts(), sample.draft());
            assertEquals(5, signals.scoreByBranch().size(),
                    sample.id() + " 分值表必须覆盖五轨（缺键会让 scoreOf 静默返 0 掩盖漏算）");
            assertEquals(0, signals.scoreOf(RouteBranch.CLARIFY),
                    sample.id() + " 兜底轨不得有分");
            assertEquals(signals.topScore(), signals.scoreOf(signals.top()),
                    sample.id() + " top 与分值表必须自洽");
            assertEquals(signals.topScore() - signals.runnerScore(), signals.margin(),
                    sample.id() + " margin 必须由两分值相减得出");
        }
    }

    /** 5-06 显式动作位对目标轨单调不减，且不改其它轨分值。 */
    @Test
    @DisplayName("RT-5-06 draftRequested 只抬草稿轨分值（＋4），不动其它轨")
    void rt5_06_action_flag_is_monotonic_and_local() {
        String text = "帮我新建工单";
        RouteSignals off = new IntentScorer().score(text, null, false);
        RouteSignals on = new IntentScorer().score(text, null, true);
        assertEquals(off.scoreOf(RouteBranch.TICKET_QUERY), on.scoreOf(RouteBranch.TICKET_QUERY),
                "动作位不得污染查询轨分值");
        assertEquals(off.scoreOf(RouteBranch.KNOWLEDGE_QA), on.scoreOf(RouteBranch.KNOWLEDGE_QA));
        assertEquals(off.scoreOf(RouteBranch.DEVICE_STATUS), on.scoreOf(RouteBranch.DEVICE_STATUS));
        assertEquals(off.scoreOf(RouteBranch.TICKET_DRAFT) + RouteAnchors.WEIGHT_ACTION,
                on.scoreOf(RouteBranch.TICKET_DRAFT),
                "动作位是固定 ＋4，不是乘法或浮点微调");
        assertEquals(RouteBranch.CLARIFY, router.route(RouteRequest.ofTurn(text, RouteFixture.FULL))
                .branch(), "前置：不带动作位时该句落澄清");
        assertEquals(RouteBranch.TICKET_DRAFT,
                router.route(RouteRequest.ofDraftIntent(text, RouteFixture.FULL)).branch(),
                "带动作位后并列被消除，草稿轨胜出");
    }

    /** 5-07 身份只改裁决，不改判分。 */
    @Test
    @DisplayName("RT-5-07 五种身份下分值与档位全等（置信轴与权限轴互不污染）")
    void rt5_07_identity_does_not_touch_scores() {
        String text = "3 号线的稼动和负载率各是多少";
        String baseline = null;
        for (RoutePrincipal principal : List.of(RouteFixture.FULL, RouteFixture.USER,
                RouteFixture.ADMIN_NO_SCOPE, RouteFixture.PLAIN, RouteFixture.ANON)) {
            RouteDecision decision = router.route(RouteRequest.ofTurn(text, principal));
            String scoreSnapshot = decision.signals().topScore() + "/"
                    + decision.signals().margin() + "/" + decision.confidence().name() + "/"
                    + decision.branch().name();
            if (baseline == null) {
                baseline = scoreSnapshot;
            }
            assertEquals(baseline, scoreSnapshot,
                    "身份改变了判分或档位：权限轴渗进了置信轴");
        }
        assertNotEquals(router.route(RouteRequest.ofTurn(text, RouteFixture.FULL)).verdict(),
                router.route(RouteRequest.ofTurn(text, RouteFixture.ANON)).verdict(),
                "反向自证：身份必须仍能改变裁决，否则本条测的是常量");
    }

    /** 5-08 台账行的时钟来自注入，同固定时钟重放全等。 */
    @Test
    @DisplayName("RT-5-08 判定时刻由外部时钟注入：固定时钟重放，行内容全等")
    void rt5_08_clock_is_injected() {
        RouteDecision decision = router.route(RouteRequest.ofTurn(
                "查单 GX-2261 的处理进度", RouteFixture.FULL));
        MainlineClock clock = MainlineClock.fixed(1_700_000_000_000L, 0L);
        RouteDecisionJournal first = new RouteDecisionJournal(
                RouteFixture.repo(List.of(), 1, false), clock);
        RouteDecisionJournal second = new RouteDecisionJournal(
                RouteFixture.repo(List.of(), 1, false), MainlineClock.fixed(1_700_000_000_000L, 9_999L));

        var rowA = first.toRow(decision, RouteFixture.TRACE, RouteFixture.TENANT, "sess-1");
        var rowB = second.toRow(decision, RouteFixture.TRACE, RouteFixture.TENANT, "sess-1");
        assertEquals(rowA.getDecidedAt(), rowB.getDecidedAt(),
                "同一固定历元的两次建行时刻必须全等（nanoTime 起点不得混进日期轴）");
        assertNotEquals(rowA.getDecisionId(), rowB.getDecisionId(),
                "行标识每次现取（不复用），否则同 trace 重放会被 decision_id 键误撞");

        var systemRow = new RouteDecisionJournal(
                RouteFixture.repo(List.of(), 1, false), MainlineClock.system())
                .toRow(decision, RouteFixture.TRACE, RouteFixture.TENANT, null);
        assertNotNull(systemRow.getDecidedAt(), "缺省走系统时钟也必须给出时刻");
        assertEquals(decision.signals().anchors().size(), rowA.getAnchorCount().intValue(),
                "锚计数落的是去重后的枚数（与锚集同一口径，禁一次计数一个集合）");
        assertEquals(text0Chars(decision), rowA.getInputChars().intValue(),
                "长度事实落的是本轮文本字符数（台账里唯一的输入侧数字）");
    }

    /** 台账输入侧只存长度这一个事实（R6 落地面，此处现取避免手填）。 */
    private static int text0Chars(RouteDecision decision) {
        return decision.signals().inputChars();
    }
}
