package com.zl.d67.workflow.route;

import com.zl.d67.equipment.EquipmentFacts;
import com.zl.d67.tool.ToolCatalog;
import com.zl.d67.tool.ToolSurfaceFixture;
import com.zl.d67.workflow.model.WorkflowFailureCode;
import com.zl.d67.workflow.model.WorkflowVerdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RT-1 族｜路由层结构判据（10 例）。
 *
 * <p><b>本族钉的是"形状"，不是"效果"</b>：分支枚举封闭、档位阈值、锚集冻结、权限档同轴、
 * 绑定名单源、决策不变量。效果由 RT-2（样例）／RT-3（低置信）／RT-4（未授权）承担。
 * 分开的原因是可诊断性：形状红＝有人改了在册定义（要问是否授权），效果红＝判分逻辑坏了
 * （要查锚集与阈值）。两类混在一个族里，红了只能整族回滚。</p>
 *
 * <p><b>与主链的分工</b>（DEC-01 甲）：本代零扩 {@code WorkflowNode}／{@code WorkflowStage}
 * ／{@code WorkflowFailureCode}／{@code WorkflowVerdict}，路由层的权限拒绝与裁决全部映射到
 * <b>既有</b>在册码（{@link RouteGate} 5 档 → 3 枚 {@code TOOL_DENIED_*} ＋ 1 枚副作用码）。
 * 1-03 就是钉这条零扩枚的。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
@DisplayName("RT-1 族｜路由层结构：分支封闭、阈值、锚集单源、绑定对账与决策不变量")
class RouteStructureTest {

    /** 1-01 分支枚数与声明序封闭（ALL_BUSINESS+兜底＝5，且序稳定）。 */
    @Test
    @DisplayName("RT-1-01 分支枚举恰 5 枚且声明序锁定：4 业务分支＋CLARIFY 兜底")
    void rt1_01_branch_set_is_closed_and_ordered() {
        assertEquals(5, RouteBranch.values().length,
                "统计口径：RouteBranch.values() 枚数（4 业务＋1 兜底）。加一枚就是加分支，须回任务书");
        assertEquals(List.of(RouteBranch.KNOWLEDGE_QA, RouteBranch.DEVICE_STATUS,
                        RouteBranch.TICKET_QUERY, RouteBranch.TICKET_DRAFT, RouteBranch.CLARIFY),
                Arrays.asList(RouteBranch.values()),
                "声明序即并列裁决序（IntentScorer 取先者），改序等于改判分规则");
        assertEquals(4, RouteBranch.BUSINESS_BRANCHES.size(), "业务分支恰 4 枚");
        assertEquals(RouteBranch.ALL_BRANCHES, List.of(RouteBranch.values()),
                "ALL_BRANCHES 必须是 values() 的全集同序，不得漏枚");
        for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
            assertFalse(RouteBranch.ALL_BRANCHES.indexOf(branch)
                    > RouteBranch.ALL_BRANCHES.indexOf(RouteBranch.CLARIFY),
                    "兜底轨必须排在最后（并列取先者的比较基准）");
            assertTrue(branch.isExecutable(), "业务分支必须可派发：" + branch);
            assertNotEquals(RouteBranch.CLARIFY, branch);
        }
        assertEquals(RouteBranch.CLARIFY, RouteBranch.of("CLARIFY"));
        assertThrows(IllegalArgumentException.class, () -> RouteBranch.of("KNOWLEDGE"),
                "越册分支码必须在入口就拒，不得静默落兜底");
    }

    /** 1-02 兜底轨的三处零声明（不可执行、零词面锚、零事实锚）。 */
    @Test
    @DisplayName("RT-1-02 兜底轨结构上刷不了分：不可执行＋零词面锚＋零事实锚")
    void rt1_02_clarify_cannot_self_score() {
        assertFalse(RouteBranch.CLARIFY.isExecutable(),
                "CLARIFY 不可执行——这是低置信零执行的结构性保证，不靠调用方自觉");
        assertEquals(List.of(), RouteAnchors.lexicalAnchors(RouteBranch.CLARIFY),
                "兜底轨不得挂词面锚，否则它能自己刷分把澄清判成派发");
        assertEquals(Map.of(), RouteAnchors.factAxes(RouteBranch.CLARIFY),
                "兜底轨不得挂事实锚（同上）");
        assertEquals(RouteGate.NONE, RouteBranch.CLARIFY.gate(),
                "兜底轨无权限闸：任何人都能收到澄清话术，拒绝是派发轨的事");
        assertEquals(WorkflowVerdict.CLARIFY, RouteBranch.CLARIFY.verdictOnAllow());
        assertNull(RouteGate.NONE.denialCode(), "NONE 档不得携带失败码");
    }

    /** 1-03 权限档→在册失败码同轴，且三枚枚举零扩枚。 */
    @Test
    @DisplayName("RT-1-03 五档权限映射全落在既有码上，Verdict 6／FailureCode 18 零扩枚")
    void rt1_03_gates_map_to_existing_codes_only() {
        assertEquals(5, RouteGate.values().length, "统计口径：RouteGate 枚数");
        Map<RouteGate, WorkflowFailureCode> expected = new LinkedHashMap<>();
        expected.put(RouteGate.NONE, null);
        expected.put(RouteGate.CONTEXT, WorkflowFailureCode.TOOL_DENIED_CONTEXT);
        expected.put(RouteGate.SCOPE, WorkflowFailureCode.TOOL_DENIED_SCOPE);
        expected.put(RouteGate.ROLE, WorkflowFailureCode.TOOL_DENIED_ROLE);
        expected.put(RouteGate.WRITE, WorkflowFailureCode.TOOL_SIDE_EFFECT_FORBIDDEN);
        for (Map.Entry<RouteGate, WorkflowFailureCode> entry : expected.entrySet()) {
            assertEquals(entry.getValue(), entry.getKey().denialCode(),
                    "档位映射漂移：" + entry.getKey());
            assertTrue(new RouteAuthorization().denialCodeOnAxis(entry.getKey()),
                    "拒绝码必须在 WorkflowFailureCode 在册集内：" + entry.getKey());
        }
        assertEquals(18, WorkflowFailureCode.values().length,
                "本代 DEC：零扩失败码。18 是 D66 B2 后的在册值，变了就说明有人为路由新开码");
        assertEquals(6, WorkflowVerdict.values().length,
                "本代 DEC：零扩裁决码（路由只复用 ANSWER／CLARIFY／DEFER_TO_HUMAN／DENIED）");
        assertEquals(WorkflowVerdict.DEFER_TO_HUMAN, RouteBranch.TICKET_DRAFT.verdictOnAllow(),
                "草稿轨的放行裁决必须是转人工，不得是 ANSWER——写面永远不由路由层判成已完成");
        for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
            assertTrue(branch.gate().requiresIdentity(), "业务分支一律要求身份在场：" + branch);
        }
    }

    /** 1-04 置信阈值的边界矩阵（整数比较，禁浮点）。 */
    @Test
    @DisplayName("RT-1-04 档位阈值边界逐项现算：LOW/MEDIUM/HIGH 的分界与 mustClarify 同轴")
    void rt1_04_confidence_thresholds_are_exact() {
        assertEquals(3, RouteConfidence.values().length);
        assertEquals(4, RouteConfidence.TOP_HIGH);
        assertEquals(2, RouteConfidence.MARGIN_HIGH);
        assertEquals(2, RouteConfidence.TOP_MEDIUM);
        assertEquals(1, RouteConfidence.MARGIN_MEDIUM);
        assertEquals(RouteConfidence.HIGH, RouteConfidence.of(4, 2));
        assertEquals(RouteConfidence.MEDIUM, RouteConfidence.of(4, 1), "分够而领先不足 → MEDIUM");
        assertEquals(RouteConfidence.MEDIUM, RouteConfidence.of(2, 1));
        assertEquals(RouteConfidence.LOW, RouteConfidence.of(2, 0), "并列即低置信");
        assertEquals(RouteConfidence.LOW, RouteConfidence.of(9, 0), "高分并列仍低置信");
        assertEquals(RouteConfidence.LOW, RouteConfidence.of(1, 1), "顶分不足 2 → LOW");
        assertEquals(RouteConfidence.LOW, RouteConfidence.of(0, 0), "零分 → LOW");
        assertEquals(RouteConfidence.HIGH, RouteConfidence.of(100, 2), "单调性：远超阈值仍 HIGH");
        for (RouteConfidence tier : RouteConfidence.values()) {
            assertEquals(tier == RouteConfidence.LOW, tier.mustClarify(),
                    "mustClarify 只能对 LOW 为真：" + tier);
        }
        /* 阈值必须是整数比较（DEC-04 甲）：浮点阈值会让误分类清单随平台不可复现。 */
        String source = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d67/workflow/route/RouteConfidence.java");
        assertEquals(0, ToolSurfaceFixture.count(source, "double "),
                "RouteConfidence 内禁 double（阈值以浮点表达即不可复现）");
        assertEquals(0, ToolSurfaceFixture.count(source, "float "));
    }

    /** 1-05 锚集冻结：逐枚逐字对账（改锚＝改判分规则，必须留痕）。 */
    @Test
    @DisplayName("RT-1-05 意图动词锚表逐字冻结在册：50 枚、四分支分布 14/13/11/12")
    void rt1_05_anchor_table_is_frozen_verbatim() {
        Map<RouteBranch, List<String>> expected = new LinkedHashMap<>();
        expected.put(RouteBranch.KNOWLEDGE_QA, List.of(
                "怎么修", "如何修", "怎么处理", "怎么排查", "为什么", "原因", "手册", "资料",
                "步骤", "方法", "标准", "工艺", "说明", "怎样"));
        expected.put(RouteBranch.DEVICE_STATUS, List.of(
                "状态", "在不在线", "是否在线", "现在怎么样", "运行参数", "读数", "几度",
                "多少度", "温度是", "稼动", "负载率", "当前值", "还在跑"));
        expected.put(RouteBranch.TICKET_QUERY, List.of(
                "工单", "单号", "进度", "派单", "审批到", "谁在处理", "处理到哪", "查单",
                "报修记录", "历史工单", "维修记录"));
        expected.put(RouteBranch.TICKET_DRAFT, List.of(
                "报修", "建单", "开单", "提单", "新建工单", "创建工单", "发起维修",
                "录入故障", "生成工单", "帮我登记", "提交维修", "草稿"));

        Map<RouteBranch, List<String>> view = RouteAnchors.lexicalView();
        for (Map.Entry<RouteBranch, List<String>> entry : expected.entrySet()) {
            assertEquals(entry.getValue(), view.get(entry.getKey()),
                    "锚集漂移即判分规则变更，须回任务书登记：" + entry.getKey());
        }
        assertEquals(List.of(), view.get(RouteBranch.CLARIFY));
        int total = RouteAnchors.totalLexicalAnchors();
        assertEquals(50, total, "统计口径：四分支锚表枚数之和（现算，非手填）");
        assertEquals(14, view.get(RouteBranch.KNOWLEDGE_QA).size());
        assertEquals(13, view.get(RouteBranch.DEVICE_STATUS).size());
        assertEquals(11, view.get(RouteBranch.TICKET_QUERY).size());
        assertEquals(12, view.get(RouteBranch.TICKET_DRAFT).size());
        for (List<String> anchors : view.values()) {
            assertEquals(anchors.size(), Set.copyOf(anchors).size(), "锚集内禁重复枚");
        }
    }

    /** 1-06 设备词面单一来源（DEC-06 乙 的实证：路由锚表不含任何设备名／现象词）。 */
    @Test
    @DisplayName("RT-1-06 DEC-06 乙 实证：路由锚表零设备名零现象词，只投影提取器输出轴")
    void rt1_06_no_second_device_lexicon() {
        /* 这两张表是 EquipmentInformationExtractor 的在册词面（该类里它们是 private，
           本处只做"路由锚表不得包含它们"的反向对账，不构成第二处使用）。 */
        List<String> deviceWords = List.of("数控机床", "加工中心", "伺服电机", "冷却系统",
                "机器人", "变频器", "输送线", "液压系统", "空压机", "水泵", "PLC", "传感器");
        List<String> symptomWords = List.of("过热", "温度高", "高温", "发热", "报警", "故障灯",
                "异响", "噪声", "振动", "抖动", "停机", "不转", "卡滞", "卡住", "漏液", "漏油",
                "压力不足", "压力异常", "流量下降", "冒烟", "跳闸", "断电", "位置偏差", "漂移",
                "过载", "无法启动", "速度异常");

        List<String> violations = new ArrayList<>();
        for (Map.Entry<RouteBranch, List<String>> entry : RouteAnchors.lexicalView().entrySet()) {
            for (String anchor : entry.getValue()) {
                for (String word : deviceWords) {
                    if (anchor.contains(word)) {
                        violations.add(entry.getKey() + "/" + anchor + "/设备词/" + word);
                    }
                }
                for (String word : symptomWords) {
                    if (anchor.contains(word)) {
                        violations.add(entry.getKey() + "/" + anchor + "/现象词/" + word);
                    }
                }
            }
        }
        assertEquals(List.of(), violations,
                "路由层一旦自造设备词或现象词，同一个「漏油」就有两处权威（提取器与路由），"
                        + "必然漂移——DEC-06 乙 要防的正是这个");

        assertEquals(8, RouteAnchors.FactAxis.values().length,
                "统计口径：EquipmentFacts 的只读投影轴枚数");
        /* 每枚 FactAxis 都必须能由 EquipmentFacts 的在册组件/判定方法支撑（反射对账）。 */
        for (RouteAnchors.FactAxis axis : RouteAnchors.FactAxis.values()) {
            String component = switch (axis) {
                case DEVICE_TYPE -> "deviceType";
                case DEVICE_IDENTITY -> "deviceModel";
                case FAULT_CODE -> "faultCode";
                case SYMPTOM -> "observedSymptoms";
                case STATE -> "currentState";
                case HIGH_RISK -> "highRiskMentioned";
                case ONSET -> "onset";
                case FREQUENCY -> "frequency";
            };
            assertTrue(Arrays.stream(EquipmentFacts.class.getRecordComponents())
                            .anyMatch(c -> c.getName().equals(component)),
                    "事实轴指向的组件不在 EquipmentFacts 内：" + axis + "→" + component);
        }
        assertTrue(Arrays.stream(EquipmentFacts.class.getDeclaredMethods())
                        .anyMatch(m -> m.getName().equals("hasDeviceIdentity")),
                "DEVICE_IDENTITY 轴复用判定方法 hasDeviceIdentity（DEC-06 乙 的复用点）");

        /* 事实加权表逐字冻结（改权重＝改判分规则，与锚表同级）。 */
        Map<RouteAnchors.FactAxis, Integer> expectedFacts = new LinkedHashMap<>();
        expectedFacts.put(RouteAnchors.FactAxis.FAULT_CODE, RouteAnchors.WEIGHT_FACT);
        expectedFacts.put(RouteAnchors.FactAxis.SYMPTOM, RouteAnchors.WEIGHT_FACT);
        assertEquals(expectedFacts, RouteAnchors.factAxes(RouteBranch.KNOWLEDGE_QA));
        assertEquals(Map.of(RouteAnchors.FactAxis.STATE, RouteAnchors.WEIGHT_FACT),
                RouteAnchors.factAxes(RouteBranch.DEVICE_STATUS));
        assertEquals(Map.of(), RouteAnchors.factAxes(RouteBranch.TICKET_QUERY),
                "工单查询只认词面：设备号既不证明他要查单，也不证明他要建单");
        Map<RouteAnchors.FactAxis, Integer> draftFacts = new LinkedHashMap<>();
        draftFacts.put(RouteAnchors.FactAxis.FAULT_CODE, 1);
        draftFacts.put(RouteAnchors.FactAxis.DEVICE_TYPE, 1);
        assertEquals(draftFacts, RouteAnchors.factAxes(RouteBranch.TICKET_DRAFT));
        assertEquals(Map.of(), RouteAnchors.factAxes(RouteBranch.CLARIFY));

        /* 四枚在册轴故意不加权，且必须逐枚说明——漏一句日后就成了"顺手给状态轨加点分"。 */
        List<RouteAnchors.FactAxis> unweighted = new ArrayList<>();
        for (RouteAnchors.FactAxis axis : RouteAnchors.FactAxis.values()) {
            boolean used = false;
            for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
                used = used || RouteAnchors.factAxes(branch).containsKey(axis);
            }
            if (!used) {
                unweighted.add(axis);
            }
        }
        assertEquals(List.of(RouteAnchors.FactAxis.DEVICE_IDENTITY, RouteAnchors.FactAxis.HIGH_RISK,
                        RouteAnchors.FactAxis.ONSET, RouteAnchors.FactAxis.FREQUENCY),
                unweighted,
                "在册但未加权的轴集：设备号对意图无判别力；风险由主链 N5 与 assess_request_risk 判，"
                        + "路由判风险即造出第三处权威");
        assertEquals(2, RouteAnchors.WEIGHT_FACT, "事实轴权重与词面锚（3）不得同级：设备事实是辅证");
        assertEquals(4, RouteAnchors.WEIGHT_ACTION, "显式建单位是最强在册事实，必须高于任一单枚词锚");
    }

    /** 1-07 分支↔工具绑定与 catalog 现读名集对账。 */
    @Test
    @DisplayName("RT-1-07 绑定名逐枚在 catalog 在册集内，CLARIFY 零绑定")
    void rt1_07_bindings_are_catalog_backed() {
        ToolCatalog catalog = ToolSurfaceFixture.loadCatalog();
        assertEquals(List.of(), RouteCatalogBindings.unknownAgainst(catalog.names()),
                "分支绑定了一个目录里没有的工具名（第 10 枚工具改名时这里先红，不等运行期）");
        assertEquals(5, RouteCatalogBindings.rowCount(), "统计口径：路由表在册行数＝分支枚数");
        assertEquals(RouteBranch.ALL_BRANCHES, RouteCatalogBindings.branchOrder());
        assertEquals(List.of(), RouteCatalogBindings.toolsOf(RouteBranch.CLARIFY),
                "兜底轨不得绑定工具：它不派发");
        assertEquals(Set.of("search_fault_manual", "get_device_status", "query_ticket",
                        "get_ticket_detail", "create_ticket_draft"),
                RouteCatalogBindings.boundToolNames(),
                "统计口径：绑定到的工具名去重集（5 枚）。新增分支须同时新增本行");
        for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
            assertFalse(RouteCatalogBindings.toolsOf(branch).isEmpty(),
                    "业务分支不得空绑（空绑的分支等于不可达分支）：" + branch);
            for (String tool : RouteCatalogBindings.toolsOf(branch)) {
                assertNotNull(catalog.get(tool), "绑定名不在 catalog：" + tool);
            }
        }
    }

    /** 1-08 中文 title 锚对账（DEC-06 乙 的防漂移闸）。 */
    @Test
    @DisplayName("RT-1-08 每枚业务分支至少一枚绑定工具 title 含本分支锚，零漂移")
    void rt1_08_titles_still_contain_route_anchors() {
        ToolCatalog catalog = ToolSurfaceFixture.loadCatalog();
        Map<String, String> titleByName = new LinkedHashMap<>();
        catalog.list().forEach(spec -> titleByName.put(spec.toolName(), spec.title()));
        Map<RouteBranch, List<String>> titles = RouteCatalogBindings.titles(titleByName);
        assertEquals(List.of(), RouteAnchors.titleAnchorsMatched(titles),
                "工具中文名与路由锚表已脱钩：说明有人改了 title 或删了锚，判分依据不再说明真相");
        assertEquals(11, RouteAnchors.lexicalAnchors(RouteBranch.TICKET_DRAFT).indexOf("草稿"),
                "「草稿」锚在册末位（DEC-06 乙 与 create_ticket_draft 的 title 对账补入）");
    }

    /** 1-09 路由层零端口注入（结构性保证"未授权不触碰执行体"）。 */
    @Test
    @DisplayName("RT-1-09 IntentRouter 只有打分器与权限档两个协作者，零工具/零库端口")
    void rt1_09_router_holds_no_execution_ports() throws Exception {
        List<String> fields = new ArrayList<>();
        for (Field field : IntentRouter.class.getDeclaredFields()) {
            if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            fields.add(field.getType().getSimpleName());
        }
        assertEquals(List.of("IntentScorer", "RouteAuthorization"), fields,
                "统计口径：IntentRouter 实例字段类型集。注入任何工具端口都会让"
                        + "「未授权不触碰执行体」从结构事实降级为运行期约定");
        // 只扫 import 轴：javadoc 里会出现 ToolInvokeService／Repository 等词（说明为何不注入），
        // 若按全文 contains 判定会把注释当依赖，形成假绿/假红双向不可信。
        List<String> imports = new ArrayList<>();
        for (String line : ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d67/workflow/route/IntentRouter.java").split("\n", -1)) {
            String text = line.trim();
            if (text.startsWith("import ")) {
                imports.add(text);
            }
        }
        for (String forbidden : List.of("import com.zl.d67.tool.", "import java.sql",
                "import org.springframework.jdbc", "JdbcTemplate", "ToolInvokeService")) {
            List<String> hits = imports.stream().filter(x -> x.contains(forbidden)).toList();
            assertEquals(List.of(), hits, "路由核心引用了执行面符号：" + hits
                    + "（统计口径：IntentRouter.java 的 import 行数＝" + imports.size() + "）");
        }
    }

    /** 1-10 决策构造期的四条不变量。 */
    @Test
    @DisplayName("RT-1-10 决策不变量：低置信不落业务轨、拒绝必带在册码、非拒绝不得带码")
    void rt1_10_decision_invariants() {
        RouteSignals high = new IntentScorer().score("说明书里的装配步骤在哪页", null, false);
        assertEquals(RouteConfidence.HIGH,
                RouteConfidence.of(high.topScore(), high.margin()), "前置：该样例必须落在 HIGH");

        RouteDecision ok = new RouteDecision(RouteBranch.KNOWLEDGE_QA, RouteConfidence.HIGH,
                WorkflowVerdict.ANSWER, null, high, true, List.of("ANCHOR_HIT"));
        assertFalse(ok.isClarify());
        assertFalse(ok.isDenied());
        assertEquals("", ok.failureCodeOrBlank());

        /* 四条非法组合：逐条必抛，且各有一条专属码可定位。 */
        assertThrows(IllegalStateException.class, () -> new RouteDecision(
                        RouteBranch.KNOWLEDGE_QA, RouteConfidence.LOW, WorkflowVerdict.ANSWER,
                        null, high, false, List.of("X")),
                "低置信却写业务分支，必须拒（R3 的构造期落点）");
        assertThrows(IllegalStateException.class, () -> new RouteDecision(
                        RouteBranch.TICKET_DRAFT, RouteConfidence.LOW, WorkflowVerdict.CLARIFY,
                        null, high, true, List.of("X")),
                "低置信还标派发，必须拒");
        assertThrows(IllegalStateException.class, () -> new RouteDecision(
                        RouteBranch.TICKET_QUERY, RouteConfidence.HIGH, WorkflowVerdict.DENIED,
                        null, high, false, List.of("X")),
                "拒绝不带失败码，必须拒（拒绝必须可归因到某一档闸）");
        assertThrows(IllegalStateException.class, () -> new RouteDecision(
                        RouteBranch.KNOWLEDGE_QA, RouteConfidence.HIGH, WorkflowVerdict.ANSWER,
                        WorkflowFailureCode.TOOL_DENIED_SCOPE, high, true, List.of("X")),
                "非拒绝却带失败码，必须拒（两轴互洗即账不可信）");
        assertThrows(IllegalStateException.class, () -> new RouteDecision(
                        RouteBranch.CLARIFY, RouteConfidence.HIGH, WorkflowVerdict.CLARIFY,
                        null, high, true, List.of("X")),
                "兜底轨标派发，必须拒（与 1-02 的 isExecutable 同一件事的运行期面）");
        assertThrows(IllegalArgumentException.class, () -> new RouteDecision(
                        null, RouteConfidence.HIGH, WorkflowVerdict.ANSWER, null, high, false,
                        List.of("X")), "四轴缺一即拒");
        assertThrows(IllegalStateException.class,
                () -> RouteDecision.denied(RouteBranch.TICKET_QUERY, RouteConfidence.HIGH, high, null),
                "工厂法造出的拒绝行也必须过同一道不变量（不得留后门）");
    }
}
