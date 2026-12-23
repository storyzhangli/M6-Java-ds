package com.zl.d70.workflow.route;

import com.zl.d70.tool.ToolCatalog;
import com.zl.d70.tool.ToolSurfaceFixture;
import com.zl.d70.workflow.model.WorkflowVerdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RT-6 族｜误分类清单的可复算性（6 例）。
 *
 * <p><b>本代对"误分类"的处置口径（必须先读）</b>：清单里的每一条都是<b>在册的已知歧义</b>，
 * 落点是澄清轨而非错误执行。真正的风险不是"存在误分类"，而是<b>误分类清单不可复算</b>——
 * 一旦它靠浮点阈值或随手补锚凑成，下代就没人知道哪些是设计后果、哪些是被调参调没的。
 * 所以本族一条也不测"分类有多准"，全部测"这张清单还能不能由代码重算出来"。</p>
 *
 * <p>清单源单在 {@link RouteFixture#AMBIGUOUS}；交付物③由现算器从本表导出，禁手抄。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@DisplayName("RT-6 族｜误分类清单：逐条复算、理由在册、歧义不被擅自取一")
class RouteMisclassificationTest {

    private final IntentRouter router = new IntentRouter();

    /** 6-01 清单逐条复算：分支、派发位、理由三轴全等。 */
    @Test
    @DisplayName("RT-6-01 清单在册 6 条逐条重算：落点与理由与登记值同轴")
    void rt6_01_ledger_is_recomputable() {
        List<String> drift = new ArrayList<>();
        for (RouteFixture.Ambiguous item : RouteFixture.AMBIGUOUS) {
            RouteDecision decision = router.route(
                    RouteRequest.ofTurn(item.text(), RouteFixture.FULL));
            if (decision.branch() != item.actual()) {
                drift.add(item.id() + " 落点漂移：登记=" + item.actual() + " 实=" + decision.branch());
            }
            if (!decision.rationale().contains(item.reason())) {
                drift.add(item.id() + " 理由漂移：登记=" + item.reason()
                        + " 实=" + decision.rationale());
            }
            if (decision.dispatched()) {
                drift.add(item.id() + " 在册歧义样例竟被派发");
            }
        }
        assertEquals(List.of(), drift, "误分类清单与代码不再一致（改判分必须同步改清单，反之亦然）："
                + drift);
    }

    /** 6-02 清单枚数现算：与在册声明同值，且每条编号唯一。 */
    @Test
    @DisplayName("RT-6-02 清单枚数＝6 且编号唯一（交付物③的枚数声明由此现算）")
    void rt6_02_ledger_size_and_ids() {
        assertEquals(6, RouteFixture.AMBIGUOUS.size(),
                "统计口径：在册歧义条目数。变了必须同步交付物③的枚数声明");
        Set<String> ids = new LinkedHashSet<>();
        for (RouteFixture.Ambiguous item : RouteFixture.AMBIGUOUS) {
            assertTrue(ids.add(item.id()), "清单编号重复：" + item.id());
            assertFalse(item.text().isBlank(), item.id());
            assertFalse(item.disposition().isBlank(), item.id() + " 每条必须给处置口径");
            assertNotNull(item.wanted(), item.id());
            assertNotNull(item.actual(), item.id());
        }
        long distinctTexts = RouteFixture.AMBIGUOUS.stream()
                .map(RouteFixture.Ambiguous::text).distinct().count();
        assertEquals(RouteFixture.AMBIGUOUS.size(), (int) distinctTexts, "清单文本禁重复");
    }

    /** 6-03 每条都是"歧义"而非"错判成另一业务轨"。 */
    @Test
    @DisplayName("RT-6-03 歧义样例一律落兜底轨：路由不得擅自取一意图")
    void rt6_03_ambiguity_lands_on_clarify_never_a_guess() {
        for (RouteFixture.Ambiguous item : RouteFixture.AMBIGUOUS) {
            RouteDecision decision = router.route(
                    RouteRequest.ofTurn(item.text(), RouteFixture.FULL));
            assertEquals(RouteBranch.CLARIFY, decision.branch(),
                    item.id() + "「" + item.text() + "」被取了一意图：" + RouteFixture.describe(decision));
            assertEquals(WorkflowVerdict.CLARIFY, decision.verdict());
            assertNotEquals(WorkflowVerdict.DENIED, decision.verdict(),
                    "歧义是澄清问题，不是权限问题，禁拿拒绝顶包");
            assertNotEquals(item.wanted(), item.actual(),
                    item.id() + " 若期望落点与实判相同，它就不是误分类，应从清单移除");
        }
    }

    /** 6-04 理由集封闭且被样例集全覆盖。 */
    @Test
    @DisplayName("RT-6-04 三枚在册理由各至少一枚样例命中，禁出现自造理由码")
    void rt6_04_reason_codes_are_closed_and_covered() {
        Set<String> registered = Set.of(IntentRouter.REASON_NO_ANCHOR,
                IntentRouter.REASON_LOW_MARGIN, IntentRouter.REASON_TIE);
        Set<String> seen = new LinkedHashSet<>();
        for (RouteFixture.Sample sample : RouteFixture.SAMPLES) {
            RouteDecision decision = RouteFixture.decide(sample);
            for (String reason : decision.rationale()) {
                if (registered.contains(reason)) {
                    seen.add(reason);
                }
            }
        }
        for (RouteFixture.Ambiguous item : RouteFixture.AMBIGUOUS) {
            assertTrue(registered.contains(item.reason()),
                    item.id() + " 清单理由不在 IntentRouter 在册集内：" + item.reason());
        }
        assertEquals(registered, seen,
                "统计口径：样例集实际触发的理由码集合。缺枚说明该支路没被测到");
    }

    /** 6-05 词面覆盖度现算：50 枚锚、四分支 title 对账零漂移、样例覆盖四轨。 */
    @Test
    @DisplayName("RT-6-05 覆盖度对账：锚表 50 枚、绑定工具 5 枚在目录、样例覆盖 4 业务轨")
    void rt6_05_coverage_axes() {
        assertEquals(50, RouteAnchors.totalLexicalAnchors(),
                "统计口径：意图动词锚枚数（四分支之和，现算）");
        ToolCatalog catalog = ToolSurfaceFixture.loadCatalog();
        assertEquals(List.of(), RouteCatalogBindings.unknownAgainst(catalog.names()),
                "绑定工具名必须逐枚在册");
        assertEquals(10, catalog.names().size(),
                "统计口径：catalog 在册工具枚数（DEC-10 乙 后＝10）");
        Set<RouteBranch> covered = new LinkedHashSet<>();
        for (RouteFixture.Sample sample : RouteFixture.SAMPLES) {
            covered.add(sample.branch());
        }
        assertEquals(5, covered.size(), "样例集必须覆盖全部 5 轨（含兜底轨）：" + covered);
    }

    /** 6-06 歧义可通过显式动作位消解，但消解不改另一轨分值（与 RT-5-06 同轴互证）。 */
    @Test
    @DisplayName("RT-6-06 歧义消解只有一条在册路径：显式动作位，禁靠调阈值")
    void rt6_06_disambiguation_is_via_action_flag_only() {
        RouteFixture.Ambiguous m1 = RouteFixture.AMBIGUOUS.get(0);
        RouteDecision withFlag = router.route(
                RouteRequest.ofDraftIntent(m1.text(), RouteFixture.FULL));
        assertEquals(RouteBranch.TICKET_DRAFT, withFlag.branch(),
                "「" + m1.text() + "」带建单动作位后应确定落草稿轨");
        assertEquals(WorkflowVerdict.DEFER_TO_HUMAN, withFlag.verdict());
        assertTrue(withFlag.dispatched());

        /* 反向：同句加动作位但身份无写面 → 仍须被拦（歧义消解不等于权限绕过）。 */
        RouteDecision deniedArm = router.route(
                RouteRequest.ofDraftIntent(m1.text(), RouteFixture.USER));
        assertEquals(RouteBranch.TICKET_DRAFT, deniedArm.branch());
        assertEquals(WorkflowVerdict.DENIED, deniedArm.verdict());
        assertFalse(deniedArm.dispatched());
    }
}
