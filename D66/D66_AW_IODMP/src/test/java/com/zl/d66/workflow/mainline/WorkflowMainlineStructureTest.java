package com.zl.d66.workflow.mainline;

import com.zl.d66.workflow.WorkflowDefinition;
import com.zl.d66.workflow.WorkflowEngine;
import com.zl.d66.workflow.model.WorkflowFailureCode;
import com.zl.d66.workflow.model.WorkflowNode;
import com.zl.d66.workflow.model.WorkflowStage;
import com.zl.d66.workflow.model.WorkflowVerdict;
import com.zl.d66.workflow.state.WorkflowStateEventPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ML-1 族：主链四轴与装配面的结构判据（无业务路径，纯形状）。
 *
 * <p>本族存在的意义是把"形状"从"行为"里拆出来单独钉住：行为测试（Chain 族）在链跑起来
 * 之后断言，一旦链本身被改形（折叠表错一格、端口多一个方法、依赖清单多一位），
 * 行为断言会以"看不懂的失败"呈现。这里先让形状类失败给出可读归因。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
@DisplayName("ML-1 四轴与装配结构")
class WorkflowMainlineStructureTest {

    // ==== 阶段轴（DEC-02 甲 的 8→5 折叠） ====

    @Test
    @DisplayName("ML-1-01 折叠表全射：八个节点各有唯一阶段，且阶段轴宽度为 5")
    void ml1_01_fold_table_is_total_and_single_valued() {
        assertEquals(MainlinePhase.WIDTH, MainlinePhase.values().length,
                "统计口径：阶段枚数基线＝5（DEC-02 甲）");
        Map1 fold = new Map1(MainlinePhase.foldTable());
        assertEquals(WorkflowDefinition.NODES.size(), fold.size(),
                "折叠表键集必须等于在册节点集（现算，禁写死）");
        for (WorkflowNode node : WorkflowDefinition.NODES) {
            assertNotNull(fold.get(node), node + " 无阶段映射");
            assertSame(fold.get(node), MainlinePhase.of(node), node + " 的 foldTable 与 of() 不同源");
        }
        assertEquals("OK", MainlinePhase.assertTotalMapping(),
                "全射自检是一句式回执（非计数），失败时以抛异常表达——返回串本身即口径");
    }

    /** 折叠表快照（避免把 Map 泛型写满一行）。 */
    private record Map1(java.util.Map<WorkflowNode, MainlinePhase> table) {
        int size() {
            return table.size();
        }

        MainlinePhase get(WorkflowNode node) {
            return table.get(node);
        }
    }

    @Test
    @DisplayName("ML-1-02 每阶段的节点集互斥且并集完整，顺序沿 EDGES 单调不减")
    void ml1_02_phase_partition_is_disjoint_and_monotonic() {
        List<WorkflowNode> covered = new ArrayList<>();
        int widths = 0;
        for (MainlinePhase phase : MainlinePhase.values()) {
            List<WorkflowNode> nodes = MainlinePhase.nodes(phase);
            assertFalse(nodes.isEmpty(), phase + " 不得为空阶段");
            widths += nodes.size();
            covered.addAll(nodes);
        }
        assertEquals(WorkflowDefinition.NODES.size(), widths, "折叠宽度总和必须等于节点数");
        assertEquals(covered.size(), Set.copyOf(covered).size(), "阶段间节点集必须互斥");

        List<MainlinePhase> happy = List.of(
                MainlinePhase.of(WorkflowNode.AUTHZ), MainlinePhase.of(WorkflowNode.CLASSIFY),
                MainlinePhase.of(WorkflowNode.CONTEXT_LOAD), MainlinePhase.of(WorkflowNode.RETRIEVE),
                MainlinePhase.of(WorkflowNode.RISK_GATE), MainlinePhase.of(WorkflowNode.EMIT),
                MainlinePhase.of(WorkflowNode.AUDIT));
        assertTrue(MainlinePhase.isMonotonic(happy), "正向主链的阶段序必须单调不减（禁回流）");
        assertFalse(MainlinePhase.isMonotonic(List.of(happy.get(3), happy.get(1))),
                "回流序列必须被判非单调");
        assertTrue(MainlinePhase.isMonotonic(List.of()), "空序列按单调处理（无逆序对）");
    }

    // ==== 结果轴（第四轴的派生表） ====

    @Test
    @DisplayName("ML-1-03 结果轴派生表封闭：裁决优先、拒答再分轴、表外组合必抛")
    void ml1_03_outcome_table_is_closed() {
        assertEquals(9, MainlineOutcome.values().length, "统计口径：结果轴 9 枚");
        assertSame(MainlineOutcome.DENIED_BY_GUARD, MainlineOutcome.of(WorkflowStage.DENIED,
                WorkflowVerdict.DENIED, WorkflowFailureCode.TOOL_DENIED_ROLE),
                "裁决轴优先于失败码：DENIED 一律落拒答位，不被上游码洗白");
        assertSame(MainlineOutcome.CLARIFICATION_REQUIRED,
                MainlineOutcome.of(WorkflowStage.CLARIFY_REQUIRED, WorkflowVerdict.CLARIFY, null));
        assertSame(MainlineOutcome.APPROVAL_PENDING,
                MainlineOutcome.of(WorkflowStage.PENDING_APPROVAL, WorkflowVerdict.DEFER_TO_HUMAN, null));
        assertSame(MainlineOutcome.ANSWERED,
                MainlineOutcome.of(WorkflowStage.ANSWERED, WorkflowVerdict.ANSWER, null));
        assertSame(MainlineOutcome.AUDIT_UNAVAILABLE,
                MainlineOutcome.of(WorkflowStage.TOOL_OK, WorkflowVerdict.ANSWER,
                        WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE),
                "审计码必须先于 ANSWER 判定（R5 fail-closed）");
        assertSame(MainlineOutcome.REFUSED_GENERATION_TIMEOUT, MainlineOutcome.of(
                WorkflowStage.NO_USABLE_CONTEXT, WorkflowVerdict.REFUSE,
                WorkflowFailureCode.MODEL_TIMEOUT), "拒答族内超时优先级最高（重跑可能成立）");
        assertSame(MainlineOutcome.REFUSED_NO_EVIDENCE, MainlineOutcome.of(
                WorkflowStage.NO_HIT, WorkflowVerdict.REFUSE, WorkflowFailureCode.NO_EVIDENCE));
        assertSame(MainlineOutcome.REFUSED_CLASSIFICATION_INVALID, MainlineOutcome.of(
                WorkflowStage.ARGS_INVALID, WorkflowVerdict.REFUSE,
                WorkflowFailureCode.INTENT_CLASSIFY_FAILED));
        assertSame(MainlineOutcome.UPSTREAM_UNAVAILABLE, MainlineOutcome.of(
                WorkflowStage.GENERATION_FAILED, WorkflowVerdict.REFUSE,
                WorkflowFailureCode.GENERATION_VALIDATION_FAILED));
        assertThrows(IllegalArgumentException.class,
                () -> MainlineOutcome.of(WorkflowStage.TOOL_OK, WorkflowVerdict.REFUSE, null),
                "表外组合禁默认值兜底");
        assertThrows(IllegalArgumentException.class,
                () -> MainlineOutcome.of(WorkflowStage.TOOL_OK, null, null));
        assertTrue(MainlineOutcome.REFUSED_NO_EVIDENCE.isRefused());
        assertFalse(MainlineOutcome.ANSWERED.isRefused());
    }

    // ==== 主链与在册拓扑的一致性 ====

    /**
     * ML-1-04 的判据取向：链长不是参数而是 {@code WorkflowDefinition.TRANSITIONS} 的推论，
     * 因此这里既断言常量值、又断言"该序列在 EDGES 上合法"。只断前者会在拓扑被改动时
     * 得到一条看不懂的失败；只断后者会放过常量与实装不一致的情况。
     */
    @Test
    @DisplayName("ML-1-04 六臂链长常量全部是 EDGES 上的合法前缀，且不超过节点数")
    void ml1_04_chain_constants_are_legal_prefixes() {
        assertEquals(8, WorkflowDefinition.NODES.size(), "统计口径：节点数基线＝8");
        assertPrefix("正向", WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.CONTEXT_LOAD,
                WorkflowNode.RETRIEVE, WorkflowNode.RISK_GATE, WorkflowNode.EMIT, WorkflowNode.AUDIT);
        assertEquals(7, WorkflowMainline.CHAIN_HAPPY);
        assertPrefix("越权", WorkflowNode.AUTHZ, WorkflowNode.AUDIT);
        assertEquals(2, WorkflowMainline.CHAIN_DENIED);
        assertPrefix("分类失败", WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.AUDIT);
        assertEquals(3, WorkflowMainline.CHAIN_CLASSIFY_FAILED);
        assertPrefix("需澄清", WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.CONTEXT_LOAD,
                WorkflowNode.EMIT, WorkflowNode.AUDIT);
        assertEquals(5, WorkflowMainline.CHAIN_CLARIFY);
        assertPrefix("空检索", WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.CONTEXT_LOAD,
                WorkflowNode.RETRIEVE, WorkflowNode.EMIT, WorkflowNode.AUDIT);
        assertEquals(6, WorkflowMainline.CHAIN_NO_EVIDENCE);
        assertPrefix("工单", WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY, WorkflowNode.CONTEXT_LOAD,
                WorkflowNode.RETRIEVE, WorkflowNode.RISK_GATE, WorkflowNode.EMIT,
                WorkflowNode.APPROVAL, WorkflowNode.AUDIT);
        assertEquals(8, WorkflowMainline.CHAIN_DRAFT);
    }

    private static void assertPrefix(String axis, WorkflowNode... nodes) {
        assertTrue(WorkflowEngine.isLegalPrefix(List.of(nodes)),
                axis + " 臂的节点序列不在 D64 EDGES 上（链长常量已漂）");
        assertTrue(nodes.length <= WorkflowDefinition.NODES.size(), axis + " 臂超过节点数");
    }

    @Test
    @DisplayName("ML-1-05 主链八节点与 WorkflowContracts 八行一一对应，契约权威串非空")
    void ml1_05_eight_nodes_match_eight_contracts() {
        assertEquals(8, WorkflowMainline.contractSize(), "统计口径：在册契约行 8（WorkflowContracts.size）");
        assertEquals(WorkflowMainline.dependencySize(), 20,
                "统计口径：依赖清单 20 位（含 3 枚可空位）");
        for (WorkflowNode node : WorkflowDefinition.NODES) {
            assertNotNull(MainlinePhase.of(node), node + " 缺阶段映射");
            assertFalse(com.zl.d66.workflow.contract.WorkflowContracts.of(node).authority().isBlank(),
                    node + " 的契约权威实现串为空（交付物②的表体来源）");
        }
    }

    // ==== 依赖清单与配置 ====

    @Test
    @DisplayName("ML-1-06 依赖清单：可空位只有两面账与身份权威，工单审批服务不在册")
    void ml1_06_dependency_surface_has_no_approval_service() {
        MainlineFixture fixture = new MainlineFixture();
        MainlineDependencies deps = fixture.buildDependencies();
        assertEquals(MainlineDependencies.size(), 20);
        assertEquals(MainlineDependencies.mandatorySize(), 14,
                "统计口径：必填位＝20－3（accessGuard／stateRepository／stepRepository 可空）");
        assertNotNull(deps.accessGuard(), "工装默认按 app.access.enabled=true 装配身份权威");
        MainlineDependencies stripped = deps.withoutLedgers();
        assertNull(stripped.stateRepository(), "withoutLedgers 必须清状态轴位");
        assertNull(stripped.stepRepository(), "withoutLedgers 必须清步骤账位");
        assertNotNull(stripped.accessGuard(),
                "withoutLedgers 的射程只有两枚账面位；身份权威由装配开关决定，不由账开关决定");
        assertNotNull(stripped.generationService(), "除三枚可空位外一律保留");
        assertSame(deps.catalog(), stripped.catalog());
        for (java.lang.reflect.RecordComponent component : MainlineDependencies.class.getRecordComponents()) {
            assertFalse(com.zl.d66.tool.approval.TicketApprovalService.class.equals(component.getType()),
                    "主链禁持工单审批服务（在册口径：工作流不得自动批准）");
            assertFalse(component.getType().getName().startsWith("com.zl.d66.tool.approval"),
                    "主链依赖不得来自工单包：" + component.getName());
        }
    }

    @Test
    @DisplayName("ML-1-07 配置校验在装配期收口，六项非法形态各有专属码")
    void ml1_07_config_validation_is_exhaustive() {
        new MainlineConfig().validate();
        assertConfigRejected(config -> config.setMaxSteps(0));
        assertConfigRejected(config -> config.setMaxSteps(1), "下限 2：一步链无法包含收口");
        assertConfigRejected(config -> config.setMaxSteps(65), "上限 64：超上限等于放弃步数护栏");
        assertConfigRejected(config -> config.setStepDeadlineMillis(0L));
        assertConfigRejected(config -> config.setEvidenceTopK(0));
        assertConfigRejected(config -> config.setGateToolName("  "));
        assertConfigRejected(config -> config.setGateToolName(null));
    }

    private static void assertConfigRejected(java.util.function.Consumer<MainlineConfig> mutate) {
        assertConfigRejected(mutate, "默认形变");
    }

    private static void assertConfigRejected(java.util.function.Consumer<MainlineConfig> mutate,
                                             String why) {
        MainlineConfig config = new MainlineConfig();
        mutate.accept(config);
        IllegalStateException ex = assertThrows(IllegalStateException.class, config::validate, why);
        assertTrue(ex.getMessage().startsWith("ML_DEF_CONFIG"),
                "配置违规必须落 ML_DEF_CONFIG_* 码，禁裸文案：" + ex.getMessage());
    }

    @Test
    @DisplayName("ML-1-08 端口面零漂移：MainlineStepRepository 的公开方法集与注册表逐字相同")
    void ml1_08_step_repository_surface_is_single_sourced() {
        List<String> declared = new ArrayList<>();
        for (Method method : MainlineStepRepository.class.getDeclaredMethods()) {
            if (method.isSynthetic()) {
                continue;
            }
            declared.add(method.getName() + "/" + method.getParameterCount());
        }
        assertEquals(Set.copyOf(declared), MainlineStepRepository.METHOD_SURFACE,
                "端口新增方法必须同步注册表（DEC-12 甲：注册表是核对锚点，不是文档）");
        assertEquals(4, MainlineStepRepository.METHOD_SURFACE.size(),
                "统计口径：端口 4 方法 append／findByRunId／countByRunId／countByTenant");
    }

    @Test
    @DisplayName("ML-1-09 主链常量单源：模式位、审计动作、风险级别与场景集均无第二处字面量")
    void ml1_09_constants_are_axis_values() {
        assertEquals("rag", WorkflowMainline.MODE_RAG);
        assertEquals("rules", WorkflowMainline.MODE_RULES);
        assertEquals("workflow_mainline_run", WorkflowMainline.AUDIT_ACTION);
        assertEquals("R2", WorkflowMainline.LEDGER_RISK_LEVEL);
        assertEquals("DB_WRITE", WorkflowMainline.LEDGER_SIDE_EFFECT);
        assertTrue(WorkflowMainline.SUPPORTED_SCENES.contains(MainlineFixture.SCENE));
        assertTrue(WorkflowMainline.SUPPORTED_SCENES.contains(MainlineFixture.SCENE_ENGINEER));
        assertFalse(WorkflowMainline.SUPPORTED_SCENES.contains(MainlineFixture.SCENE_OUTSIDE));
        assertEquals(WorkflowMainline.SUPPORTED_SCENES.size(),
                Set.copyOf(WorkflowMainline.SUPPORTED_SCENES).size(), "场景白名单禁重复项");
        assertThrows(NullPointerException.class, () -> WorkflowMainline.SUPPORTED_SCENES.contains(null),
                "白名单是 Set.of 不可变集（禁运行期被改写），contains(null) 必抛");
    }

    @Test
    @DisplayName("ML-1-10 请求面：runId 形态、分类窗口构成与 toString 脱敏三项自证")
    void ml1_10_request_surface_self_evidence() {
        for (int i = 0; i < 20; i++) {
            assertTrue(WorkflowStateEventPolicy.RUN_ID_PATTERN.matcher(MainlineRequest.newRunId())
                            .matches(),
                    "newRunId 必须逐字过 D65 的 RUN_ID_PATTERN（形态规则单源，禁入口另写一份）");
        }
        MainlineRequest request = MainlineRequest.of("WFS-" + "ab".repeat(16), "two-fixture-t1",
                "two-fixture-u1", "two-fixture-owner", MainlineRequest.NO_SESSION,
                "TRC-0001", MainlineFixture.SCENE, MainlineFixture.MSG_FULL,
                List.of("上一轮提问", "上一轮回答"));
        assertEquals(List.of("上一轮提问", "上一轮回答", MainlineFixture.MSG_FULL),
                request.messagesForClassification(), "分类窗口＝历史＋当前（顺序不可换）");
        int window = request.messagesForClassification().stream().mapToInt(String::length).sum();
        assertEquals(window, request.inputChars(),
                "inputChars 口径＝分类窗口内全部消息字符数（台账列以此为准，禁只算当前句）");
        assertTrue(request.inputChars() > MainlineFixture.MSG_FULL.length(),
                "含历史时窗口口径必须大于单句口径");
        assertFalse(request.toString().contains(MainlineFixture.MSG_FULL),
                "请求 toString 禁含消息原文");
        assertTrue(request.toString().contains("WFS-"), "runId 必须可见（可核对性优先）");
        assertFalse(request.previousMessages().isEmpty());
    }
}
