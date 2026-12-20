package com.zl.d67.workflow.route;

import com.zl.d67.tool.ToolCatalog;
import com.zl.d67.tool.ToolDefinitionSpec;
import com.zl.d67.tool.ToolRiskLevel;
import com.zl.d67.tool.ToolSideEffect;
import com.zl.d67.tool.ToolSurfaceFixture;
import com.zl.d67.workflow.mainline.MainlineClock;
import com.zl.d67.workflow.mainline.MainlineRequest;
import com.zl.d67.workflow.mainline.WorkflowMainline;
import com.zl.d67.workflow.model.WorkflowFailureCode;
import com.zl.d67.workflow.model.WorkflowVerdict;
import com.zl.d67.workflow.state.WorkflowStateEventPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RT-M 族｜路由层与既有在册面的同轴对账（8 例）。
 *
 * <p><b>为什么专门开一族对账</b>：本代的路由层是<b>净新增</b>的一层（扫描件 §5.5 实测
 * {@code IntentType}／{@code RouteKey}／{@code Router} 在 main 树 0 命中），而它两侧都是已经
 * 冻结的东西——工具目录（v10 十枚）、主链（六枚链长常量＋场景白名单）、状态机（D65）、
 * 台账表（D66 三张）。净新增层最典型的失败方式不是判错，而是<b>悄悄长出第二套说法</b>：
 * 自造分支码、自扩失败码、另起一套工具名。本族每条都拿路由层的在册值去和现读值做集合对账。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@DisplayName("RT-M 族｜与目录／主链／台账／状态机四面同轴对账，零第二套说法")
class RouteMainlineParityTest {

    private final IntentRouter router = new IntentRouter();

    /** M-01 分支绑定的风险档、副作用档与闸位三者同源。 */
    @Test
    @DisplayName("RT-M-01 四轨绑定的风险档与闸位同源：写面唯一枚走 WRITE 闸")
    void rm01_binding_risk_axis_matches_gate() {
        ToolCatalog catalog = ToolSurfaceFixture.loadCatalog();
        for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
            for (String tool : RouteCatalogBindings.toolsOf(branch)) {
                ToolDefinitionSpec spec = catalog.get(tool);
                assertNotNull(spec, "绑定名不在目录：" + tool);
                boolean writeTool = branch == RouteBranch.TICKET_DRAFT;
                assertEquals(writeTool, branch.gate() == RouteGate.WRITE,
                        branch + " 的闸位与写面身份不匹配");
                // 在册权威用 Java 白名单常量（ToolCatalog:44）；运行期 admittedWriteTools 还要
                // 再乘配置闸 allow-write（测试态默认关），故只作子集对账——D66 R4 反向臂同一语义。
                assertEquals(writeTool, ToolCatalog.WRITE_ALLOWED_TOOLS.contains(tool),
                        tool + " 的 Java 写面白名单命中与分支闸位不匹配（两处权威必须同轴）");
                assertEquals(writeTool, spec.sideEffect() == ToolSideEffect.DB_WRITE,
                        tool + " 目录副作用档（DB_WRITE）与分支写面身份不匹配");
                if (!writeTool) {
                    assertTrue(spec.riskLevel() == ToolRiskLevel.R1_READONLY_STATIC
                                    || spec.riskLevel() == ToolRiskLevel.R2_READONLY_SCOPED,
                            "非写轨绑定了非只读工具：" + tool + "→" + spec.riskLevel());
                }
            }
        }
        assertEquals(Set.of("create_ticket_draft"), ToolCatalog.WRITE_ALLOWED_TOOLS,
                "统计口径：Java 权威写面白名单枚数＝1（ToolCatalog.WRITE_ALLOWED_TOOLS）——"
                        + "本代路由层不得新增第二枚写面");
        assertTrue(ToolCatalog.WRITE_ALLOWED_TOOLS.containsAll(catalog.writeAdmittedTools()),
                "运行期放行集只能是 Java 白名单子集，不得自造写面枚（实测："
                        + catalog.writeAdmittedTools() + "）");
    }

    /** M-02 决策用到的裁决与失败码全在既有枚举内。 */
    @Test
    @DisplayName("RT-M-02 五轨放行裁决与四枚拒绝码逐枚在既有枚举内（零扩枚）")
    void rm02_codes_stay_on_registered_axes() {
        Set<String> verdicts = new LinkedHashSet<>();
        for (RouteBranch branch : RouteBranch.ALL_BRANCHES) {
            verdicts.add(branch.verdictOnAllow().name());
        }
        assertEquals(Set.of("ANSWER", "CLARIFY", "DEFER_TO_HUMAN"), verdicts,
                "统计口径：五轨放行裁决的去重集（REFUSE／CONFLICT 属主链出口，本代不用）");

        Set<String> denialCodes = new LinkedHashSet<>();
        for (RouteGate gate : RouteGate.values()) {
            if (gate.denialCode() != null) {
                denialCodes.add(gate.denialCode().name());
            }
        }
        assertEquals(Set.of("TOOL_DENIED_CONTEXT", "TOOL_DENIED_SCOPE", "TOOL_DENIED_ROLE",
                "TOOL_SIDE_EFFECT_FORBIDDEN"), denialCodes,
                "统计口径：路由拒绝码集（4 枚，全为既有码）");
        for (String code : denialCodes) {
            assertTrue(RouteGate.isOnAxisFailureCode(code), "越册拒绝码：" + code);
        }
        assertEquals(18, WorkflowFailureCode.values().length, "本代零扩失败码");
        assertEquals(6, WorkflowVerdict.values().length, "本代零扩裁决码");
    }

    /** M-03 路由层对主链只借一个时钟类，不借拓扑。 */
    @Test
    @DisplayName("RT-M-03 route 包对 workflow.mainline 的 import 面只有 MainlineClock")
    void rm03_only_clock_is_shared() {
        List<String> violations = new ArrayList<>();
        for (String name : List.of("IntentRouter", "IntentScorer", "RouteAnchors",
                "RouteCatalogBindings", "RouteAuthorization", "RouteDecision",
                "RouteDecisionJournal", "MybatisRouteDecisionRepository", "RouteConfiguration",
                "RouteDecisionRepository", "RouteDecisionPO")) {
            String source = ToolSurfaceFixture.readSource(
                    "src/main/java/com/zl/d67/workflow/route/" + name + ".java");
            for (String line : source.split("\n", -1)) {
                String text = line.trim();
                if (text.startsWith("import com.zl.d67.workflow.mainline.")
                        && !text.equals("import com.zl.d67.workflow.mainline.MainlineClock;")) {
                    violations.add(name + "→" + text);
                }
            }
        }
        assertEquals(List.of(), violations,
                "路由层一旦 import 主链执行件，就开始持有第二套拓扑（DEC-01 甲 禁的正是这个）："
                        + violations);
    }

    /** M-04 决策三形各落一行台账，行内码值与决策对象逐轴相等。 */
    @Test
    @DisplayName("RT-M-04 派发／澄清／拒绝三形的台账行与决策对象逐轴相等")
    void rm04_row_matches_decision_axis_by_axis() {
        RouteDecisionJournal journal = new RouteDecisionJournal(
                RouteFixture.repo(List.of(), 1, false), MainlineClock.fixed(1_700_000_000_000L, 0L));

        List<RouteDecision> three = List.of(
                router.route(RouteRequest.ofTurn("说明书里的装配步骤在哪页", RouteFixture.FULL)),
                router.route(RouteRequest.ofTurn("今天天气不错", RouteFixture.FULL)),
                router.route(RouteRequest.ofTurn("查单 GX-2261 的处理进度", RouteFixture.USER)));

        for (RouteDecision decision : three) {
            RouteDecisionPO row = journal.toRow(decision, RouteFixture.TRACE,
                    RouteFixture.TENANT, "sess-x");
            assertEquals(decision.branch().name(), row.getBranchCode());
            assertEquals(decision.confidence().name(), row.getConfidenceCode());
            assertEquals(decision.verdict().name(), row.getVerdictCode());
            assertEquals(decision.failureCodeOrBlank(), row.getFailureCode());
            assertEquals(decision.signals().topScore(), row.getTopScore().intValue());
            assertEquals(decision.signals().margin(), row.getMargin().intValue());
            assertEquals(decision.signals().anchors().size(), row.getAnchorCount().intValue());
            assertEquals(decision.signals().inputChars(), row.getInputChars().intValue());
            assertEquals(RouteConfidence.of(row.getTopScore(), row.getMargin()).name(),
                    row.getConfidenceCode(), "行内档位与分值必须可互算（仓储闸门同轴判据）");
        }
        assertEquals(WorkflowVerdict.ANSWER, three.get(0).verdict());
        assertEquals(WorkflowVerdict.CLARIFY, three.get(1).verdict());
        assertEquals(WorkflowVerdict.DENIED, three.get(2).verdict());
    }

    /** M-05 标识前缀互斥：路由行标识不是链标识，状态机不认它。 */
    @Test
    @DisplayName("RT-M-05 RTD- 与 WFS- 前缀互斥，路由台账标识不可能冒充 run")
    void rm05_identifier_namespaces_are_disjoint() {
        String decisionId = RouteDecisionJournal.newDecisionId();
        String runId = MainlineRequest.newRunId();
        assertTrue(decisionId.startsWith("RTD-"), decisionId);
        assertTrue(runId.startsWith("WFS-"), runId);
        assertEquals(36, decisionId.length(), "统计口径：RTD-＋32 位十六进制＝36 字符");
        assertEquals(36, runId.length());
        assertNotEquals(decisionId, runId);
        assertTrue(WorkflowStateEventPolicy.RUN_ID_PATTERN.matcher(runId).matches(),
                "既有判定未变：WFS-＋32 位十六进制仍是合法 run 标识");
        assertFalse(WorkflowStateEventPolicy.RUN_ID_PATTERN.matcher(decisionId).matches(),
                "RTD- 不得被状态机认作 run 标识（否则路由台账行会被推进状态机）");

        RouteDecisionPO forged = RouteFixture.validRow();
        forged.setDecisionId(runId);
        assertThrows(IllegalArgumentException.class,
                () -> RouteFixture.repo(List.of(), 1, false).append(forged),
                "把 WFS- 形态当 decisionId 写入必须被拒（两轴不得互用）");
    }

    /** M-06 本代台账列轴与 D66 主链步序表的差异必须逐项有意。 */
    @Test
    @DisplayName("RT-M-06 与 two_mainline_step 的列轴差异逐项在册：无 run/step，多 anchor_count")
    void rm06_ledger_column_diff_is_deliberate() {
        List<String> route = RouteFixture.declaredColumns();
        List<String> step = List.of("id", "run_id", "tenant_id", "session_id", "trace_id",
                "step_seq", "node_code", "phase_code", "stage_code", "verdict_code",
                "failure_code", "input_chars", "started_at", "finished_at");

        Set<String> onlyRoute = new LinkedHashSet<>(route);
        onlyRoute.removeAll(step);
        Set<String> onlyStep = new LinkedHashSet<>(step);
        onlyStep.removeAll(route);
        assertEquals(Set.of("decision_id", "branch_code", "confidence_code", "top_score",
                        "margin", "anchor_count", "decided_at"), onlyRoute,
                "本表新增列轴（每枚都对应路由层一个在册概念）");
        assertEquals(Set.of("run_id", "step_seq", "node_code", "phase_code", "stage_code",
                        "started_at", "finished_at"), onlyStep,
                "本表刻意不带的列轴：路由发生在建链之前，没有步序与节点，也没有起止对");
        assertEquals(List.of("id", "trace_id", "tenant_id", "session_id", "verdict_code",
                        "failure_code", "input_chars"),
                route.stream().filter(step::contains).toList(),
                "两表共用的同轴列（列序按本表声明序，trace_id 先于 tenant_id）——"
                        + "trace_id 同轴是四轨互检在本代的延伸落点");
    }

    /** M-07 主链在册形状未被路由层改动。 */
    @Test
    @DisplayName("RT-M-07 主链六枚链长常量、场景白名单与依赖／契约面未被本代改动")
    void rm07_mainline_shape_untouched() {
        assertEquals(7, WorkflowMainline.CHAIN_HAPPY);
        assertEquals(2, WorkflowMainline.CHAIN_DENIED);
        assertEquals(3, WorkflowMainline.CHAIN_CLASSIFY_FAILED);
        assertEquals(5, WorkflowMainline.CHAIN_CLARIFY);
        assertEquals(6, WorkflowMainline.CHAIN_NO_EVIDENCE);
        assertEquals(8, WorkflowMainline.CHAIN_DRAFT);
        assertEquals(2, WorkflowMainline.SUPPORTED_SCENES.size(),
                "统计口径：主链场景白名单枚数（D66 在册 2 枚设备场景，本代零扩场景——分支不等于场景）");
        assertEquals(20, WorkflowMainline.dependencySize(),
                "统计口径：MainlineDependencies 记录组件数（现扫 D67＝20，D66 同件亦＝20，"
                        + "故路由层未扩张主链依赖位）");
        assertEquals(8, WorkflowMainline.contractSize(),
                "统计口径：WorkflowContracts.all() 行数＝WorkflowNode 枚数（D67/D66 皆 8）");
        assertEquals(WorkflowVerdict.CLARIFY, RouteBranch.CLARIFY.verdictOnAllow(),
                "路由兜底轨与主链澄清轨同源裁决，但常量各自单源（改一处不盲改另一处）");
    }

    /** M-08 判定与落账分离：路由器无仓储引用，Journal 才持仓储。 */
    @Test
    @DisplayName("RT-M-08 判定零副作用：IntentRouter 无仓储字段，重复判定全等")
    void rm08_decision_is_side_effect_free() {
        assertEquals(List.of(), fieldTypes(IntentRouter.class, "Repository"),
                "路由器不得持有仓储，否则每次判定都带写盘副作用（RT-5 的重复全等即不成立）");
        List<String> journalFields = fieldTypes(RouteDecisionJournal.class, null);
        assertTrue(journalFields.contains("RouteDecisionRepository")
                        && journalFields.contains("MainlineClock"),
                "统计口径：RouteDecisionJournal 实例字段类型集＝" + journalFields);

        RouteDecision before = router.route(RouteRequest.ofTurn(
                "帮我建一张报修单", RouteFixture.FULL));
        List<String> again = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            again.add(RouteFixture.describe(router.route(RouteRequest.ofTurn(
                    "帮我建一张报修单", RouteFixture.FULL))));
        }
        assertEquals(1, Set.copyOf(again).size(), "五次判定结果全等（判定是纯函数）");
        assertEquals(before.rationale(), router.route(RouteRequest.ofTurn(
                "帮我建一张报修单", RouteFixture.FULL)).rationale());
    }

    private static List<String> fieldTypes(Class<?> type, String filter) {
        List<String> names = new ArrayList<>();
        for (Field field : type.getDeclaredFields()) {
            if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            if (filter == null || field.getType().getSimpleName().contains(filter)) {
                names.add(field.getType().getSimpleName());
            }
        }
        return List.copyOf(names);
    }
}
