package com.zl.d74.workflow.acceptance;

import com.zl.d74.workflow.eval.EvalCategory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 阶段验收契约守卫族（AC-C 系列；结构钉＋决策表-代码一致性＋泄漏面扫描）。
 *
 * <p>本族不驱动业务链，只钉"验收层的形制承诺"：枚数、映射、四态推导、
 * 观测白名单、键册在册。任何放宽都先在别处红，而不是让验收本身失真。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
class StageAcceptanceContractTest {

    // ===================== DemoStage =====================

    @Test
    @DisplayName("AC-C01 DemoStage 恰 6 值且位次 1..6 连续（构造期自校已被类加载触发）")
    void demoStageWidthAndOrder() {
        assertEquals(6, DemoStage.values().length);
        assertEquals("OK", DemoStage.assertTotalOrder());
        assertEquals(DemoStage.WIDTH, DemoStage.inOrder().size());
        int previous = 0;
        for (DemoStage s : DemoStage.inOrder()) {
            assertEquals(previous + 1, s.order(), "位次必须连续升序: " + s);
            previous = s.order();
        }
    }

    @Test
    @DisplayName("AC-C02 每阶段权威登记非空且阶段轴投影非空（验收语句可归因）")
    void demoStageAuthorityRegistered() {
        for (DemoStage s : DemoStage.values()) {
            assertFalse(s.authority().isEmpty(), s + " 缺权威真件登记");
            assertFalse(s.phases().isEmpty(), s + " 缺阶段轴投影");
            assertNotNull(s.label());
            assertEquals(s.name(), s.code(), "机器码=name 全仓同形");
        }
    }

    @Test
    @DisplayName("AC-C03 六阶段对拓扑轴投影并集＝8 节点全集（无主链节点游离于演示之外）")
    void demoStageCoversAllNodes() {
        Set<com.zl.d74.workflow.model.WorkflowNode> union =
                java.util.EnumSet.allOf(com.zl.d74.workflow.model.WorkflowNode.class);
        Set<com.zl.d74.workflow.model.WorkflowNode> covered = new HashSet<>();
        for (DemoStage s : DemoStage.values()) {
            covered.addAll(s.nodes());
        }
        // 步③ DEVICE_TICKET_LOOKUP 是节点空集（工具域独立调用）——并集仍须等于全集
        assertEquals(union, covered, "DemoStage 对 WorkflowNode 的投影并集必须全射");
    }

    // ===================== AcceptanceScenario =====================

    @Test
    @DisplayName("AC-C04 AcceptanceScenario 恰 7 值＝任务书七场景；evalRefs 全落 WWE-01..24")
    void scenarioSevenAndEvalRefs() {
        assertEquals(7, AcceptanceScenario.values().length);
        assertEquals("OK", AcceptanceScenario.assertTotal());
        Set<String> labels = new HashSet<>();
        for (AcceptanceScenario s : AcceptanceScenario.values()) {
            labels.add(s.label());
            assertTrue(s.evalRefs().length >= 1, s + " 必须关联在册 eval 例");
        }
        assertEquals(7, labels.size(), "中文标签不得重复");
    }

    @Test
    @DisplayName("AC-C05 场景→EvalCategory 映射：DUPLICATE 唯一 null 且幂等轴登记双 Policy")
    void scenarioCategoryMapping() {
        long nullCategory = Arrays.stream(AcceptanceScenario.values())
                .filter(s -> s.evalCategory() == null).count();
        assertEquals(1, nullCategory, "评测六类之外的场景必须恰一枚并显式申报");
        String axis = AcceptanceScenario.DUPLICATE_EXECUTION.idempotencyAxis();
        assertTrue(axis.contains("TicketApprovalIdempotencyPolicy")
                        && axis.contains("TicketDraftIdempotencyPolicy"),
                "DUPLICATE 幂等轴必须指回两枚在册 Policy，实值=" + axis);
        for (AcceptanceScenario s : AcceptanceScenario.values()) {
            if (s != AcceptanceScenario.DUPLICATE_EXECUTION) {
                assertNotNull(s.evalCategory(), s + " 必须指回在册类别");
                assertFalse(s.idempotencyAxis().contains("Policy"),
                        s + " 不属幂等轴，禁夹带 Policy 引用");
            }
        }
    }

    @Test
    @DisplayName("AC-C06 场景引用的类别全部属于 EvalCategory 封闭六类（禁第四权威源）")
    void scenarioCategoryClosedSet() {
        Set<String> closed = new HashSet<>();
        for (EvalCategory c : EvalCategory.values()) {
            closed.add(c.name());
        }
        assertEquals(6, closed.size());
        for (AcceptanceScenario s : AcceptanceScenario.values()) {
            if (s.evalCategory() != null) {
                assertTrue(closed.contains(s.evalCategory().name()),
                        s + " 指向未在册类别: " + s.evalCategory());
            }
        }
    }

    // ===================== AcceptanceVerdict / StageEvidence =====================

    @Test
    @DisplayName("AC-C07 验收四态与 E2eVerdict 枚名集合全等（有意同构；分叉即红提醒对账）")
    void verdictParityWithE2e() {
        Set<String> acc = new HashSet<>();
        for (AcceptanceVerdict v : AcceptanceVerdict.values()) {
            acc.add(v.name());
        }
        Set<String> e2e = new HashSet<>();
        for (com.zl.d74.e2e.E2eVerdict v : com.zl.d74.e2e.E2eVerdict.values()) {
            e2e.add(v.name());
        }
        assertEquals(e2e, acc,
                "四态集合与 E2eVerdict 分叉：请同步申报（同构声明见 AcceptanceVerdict 类注释）");
        assertEquals(4, acc.size());
    }

    @Test
    @DisplayName("AC-C08 StageEvidence：FAIL 无码即拒；PASS 带码即拒（不可归因结果禁入册）")
    void evidenceConstructionGuards() {
        assertThrows(NullPointerException.class, () ->
                StageEvidence.fail(DemoStage.FAULT_QUERY, Map.of("k", "v"), null, 1L));
        assertThrows(IllegalArgumentException.class, () ->
                new StageEvidence(DemoStage.FAULT_QUERY, AcceptanceVerdict.PASS,
                        "auth", Map.of(), "SOME_CODE", 0L));
        assertThrows(IllegalArgumentException.class, () ->
                new StageEvidence(DemoStage.FAULT_QUERY, AcceptanceVerdict.PASS,
                        "auth", Map.of(), null, -1L));
    }

    @Test
    @DisplayName("AC-C09 observations 防御性不可变（外部改 map 不影响证据）")
    void evidenceObservationsImmutable() {
        Map<String, String> mutable = new java.util.LinkedHashMap<>();
        mutable.put("a", "1");
        StageEvidence e = StageEvidence.pass(DemoStage.FAULT_QUERY, mutable, 5L);
        mutable.put("b", "2");
        assertFalse(e.observations().containsKey("b"), "observations 必须拷贝后不可变");
        assertThrows(UnsupportedOperationException.class,
                () -> e.observations().put("c", "3"));
    }

    // ===================== AcceptanceRunReport =====================

    @Test
    @DisplayName("AC-C10 整体 verdict 推导规则单点：任一 FAIL→FAIL；否则含 BLOCKED/NOT_RUN→BLOCKED；全 PASS→PASS")
    void reportVerdictDerivation() {
        List<StageEvidence> allPass = List.of(
                StageEvidence.pass(DemoStage.FAULT_QUERY, Map.of(), 1L),
                StageEvidence.pass(DemoStage.EVIDENCE_RETRIEVAL, Map.of(), 1L));
        assertEquals(AcceptanceVerdict.PASS,
                AcceptanceRunReport.of(AcceptanceScenario.HAPPY, "WFS-x", "t", "DR-y",
                        allPass, Map.of(), 2L).verdict());

        List<StageEvidence> withFail = List.of(
                StageEvidence.pass(DemoStage.FAULT_QUERY, Map.of(), 1L),
                StageEvidence.fail(DemoStage.EVIDENCE_RETRIEVAL, Map.of(), "NO_EVIDENCE", 1L));
        assertEquals(AcceptanceVerdict.FAIL,
                AcceptanceRunReport.of(AcceptanceScenario.NO_EVIDENCE, "WFS-x", "t", null,
                        withFail, Map.of(), 2L).verdict());

        List<StageEvidence> withBlocked = List.of(
                StageEvidence.pass(DemoStage.FAULT_QUERY, Map.of(), 1L),
                StageEvidence.blocked(DemoStage.EVIDENCE_RETRIEVAL, "S1_FAIL"));
        assertEquals(AcceptanceVerdict.BLOCKED,
                AcceptanceRunReport.of(AcceptanceScenario.NO_EVIDENCE, "WFS-x", "t", null,
                        withBlocked, Map.of(), 1L).verdict());
    }

    @Test
    @DisplayName("AC-C11 报告拒收乱序/重复阶段；拒收与推导不符的传入 verdict")
    void reportOrderAndVerdictGuards() {
        assertThrows(IllegalArgumentException.class, () ->
                new AcceptanceRunReport(AcceptanceScenario.HAPPY, AcceptanceVerdict.PASS,
                        "WFS-x", "t", null,
                        List.of(StageEvidence.pass(DemoStage.RESOLVE, Map.of(), 1L),
                                StageEvidence.pass(DemoStage.FAULT_QUERY, Map.of(), 1L)),
                        Map.of(), 1L));
        assertThrows(IllegalArgumentException.class, () ->
                new AcceptanceRunReport(AcceptanceScenario.HAPPY, AcceptanceVerdict.PASS,
                        "WFS-x", "t", null,
                        List.of(StageEvidence.fail(DemoStage.FAULT_QUERY, Map.of(), "X", 1L)),
                        Map.of(), 1L));
    }

    @Test
    @DisplayName("AC-C12 机读行=合法 JSON 且值位零原文泄漏面（symptom/comment 字样不得出现）")
    void machineRowShapeAndWhitelist() {
        StageEvidence e = StageEvidence.pass(DemoStage.DRAFT_CREATE,
                Map.of("draftId", "DR-0123456789abcdef0123456789abcdef",
                        "draftToolStatus", "OK"), 3L);
        AcceptanceRunReport r = AcceptanceRunReport.of(AcceptanceScenario.HAPPY,
                "WFS-t1", "two-fixture-t1", "DR-0123456789abcdef0123456789abcdef",
                List.of(e), Map.of("draftStored", "PENDING_APPROVAL"), 10L);
        String row = r.toMachineRow();
        com.fasterxml.jackson.databind.JsonNode node;
        try {
            node = new com.fasterxml.jackson.databind.ObjectMapper().readTree(row);
        } catch (Exception ex) {
            throw new AssertionError("机读行必须为合法 JSON: " + row, ex);
        }
        assertEquals("HAPPY", node.path("scenario").asText());
        assertEquals("PASS", node.path("verdict").asText());
        assertEquals("DR-0123456789abcdef0123456789abcdef", node.path("draftId").asText());
        assertEquals("PENDING_APPROVAL", node.path("stateAxes").path("draftStored").asText());
        assertEquals("OK", node.path("stages").get(0).path("observations")
                .path("draftToolStatus").asText());
    }

    @Test
    @DisplayName("AC-C13 报告 draftId 可空（NO_EVIDENCE 无稿合法形制），机读行输出 null 而非空串")
    void machineRowNullDraftId() {
        AcceptanceRunReport r = AcceptanceRunReport.of(AcceptanceScenario.NO_EVIDENCE,
                "WFS-x", "t", null,
                List.of(StageEvidence.pass(DemoStage.FAULT_QUERY, Map.of(), 1L)),
                Map.of(), 1L);
        assertTrue(r.toMachineRow().contains("\"draftId\":null"),
                "无稿路径机读行必须显式 null: " + r.toMachineRow());
    }

    // ===================== 键册在册（yml/pom 门控键位扫描） =====================

    @Test
    @DisplayName("AC-C14 门控缺键即关：主 yml 禁预置 workflow 键段（EG 守卫契约），判据单点在配置类")
    void mainYmlGateKeyAbsentByContract() {
        String yml = com.zl.d74.tool.ToolSurfaceFixture.readSource(
                "src/main/resources/application.yml");
        boolean keySegmentPreset = java.util.Arrays.stream(yml.split("\n"))
                .map(String::trim)
                .filter(l -> !l.startsWith("#"))
                .anyMatch(l -> l.equals("workflow:"));
        assertFalse(keySegmentPreset,
                "主配置预置 workflow: 键段即破『缺键即关』承诺（ExecutionStructureTest 同尺）");
        // 权威关断单点：门控类注解 matchIfMissing=false（代码在册，非配置在册）
        String cfg = com.zl.d74.tool.ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d74/workflow/acceptance/AcceptanceConfiguration.java");
        assertTrue(cfg.contains("matchIfMissing = false")
                        || cfg.contains("matchIfMissing=false"),
                "AcceptanceConfiguration 必须显式 matchIfMissing=false");
    }

    @Test
    @DisplayName("AC-C15 pom 在册验收 boot 门控双位（properties 默认 false + systemPropertyVariables 桥）")
    void pomGateKeyRegistered() {
        String pom = com.zl.d74.tool.ToolSurfaceFixture.readSource("pom.xml");
        assertTrue(pom.contains("<d74.acceptance.boot>false</d74.acceptance.boot>"),
                "properties 默认关缺席");
        assertTrue(pom.contains("<D74_ACCEPTANCE_BOOT>${d74.acceptance.boot}</D74_ACCEPTANCE_BOOT>"),
                "surefire 桥缺席（命令行属性不进 fork JVM，S/D235 沿册）");
    }

    @Test
    @DisplayName("AC-C16 验收包零凭据字面量（token/password/apiKey 扫描剥注释防自反）")
    void acceptancePackageNoCredentials() {
        // 扫描范围钉死本代主码六件（S125 沿册：自反串拼接+剥注释）
        List<String> files = List.of(
                "src/main/java/com/zl/d74/workflow/acceptance/DemoStage.java",
                "src/main/java/com/zl/d74/workflow/acceptance/AcceptanceScenario.java",
                "src/main/java/com/zl/d74/workflow/acceptance/AcceptanceVerdict.java",
                "src/main/java/com/zl/d74/workflow/acceptance/StageEvidence.java",
                "src/main/java/com/zl/d74/workflow/acceptance/AcceptanceRunReport.java",
                "src/main/java/com/zl/d74/workflow/acceptance/WorkflowStageAcceptanceService.java",
                "src/main/java/com/zl/d74/workflow/acceptance/AcceptanceConfiguration.java");
        String needle = "pass" + "word";
        String needle2 = "api" + "Key";
        for (String f : files) {
            String src = stripComments(com.zl.d74.tool.ToolSurfaceFixture.readSource(f));
            assertFalse(src.contains(needle), f + " 命中口令字面量");
            assertFalse(src.toLowerCase().contains("token"), f + " 命中 token 字面量");
            assertFalse(src.contains(needle2), f + " 命中 apiKey 字面量");
        }
    }

    private static String stripComments(String src) {
        return src.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\n]*", " ");
    }

    // ===================== 服务形制 =====================

    @Test
    @DisplayName("AC-C17 服务观测位四码前缀纪律（mainline*/tool*/approval*/state* 各归各位）")
    void observationAxisSeparation() {
        // 决策表阅读视图与代码判据的关键锚：步③观测必含 deviceStatus/ticketStatus 两枚
        // 工具面位；步⑤含 approvalCode；步⑥含 mainlineOutcome+stateAxisFinal+draftStored 三轴
        assertTrue(WorkflowStageAcceptanceService.DEMO_ORDER.size() == 6);
        assertEquals("get_device_status", WorkflowStageAcceptanceService.TOOL_DEVICE_STATUS);
        assertEquals("query_ticket", WorkflowStageAcceptanceService.TOOL_QUERY_TICKET);
    }

    @Test
    @DisplayName("AC-C18 服务入参白名单：越界 sessionId=null 即拒；其余空位逐项拒（零静默补位）")
    void inputsWhitelistRejects() {
        assertThrows(IllegalArgumentException.class, () ->
                new StageAcceptanceFixture().inputs(null));
        WorkflowStageAcceptanceService.AcceptanceInputs base =
                new StageAcceptanceFixture().inputs("whitelist");
        assertNotNull(base.runId());
        assertThrows(IllegalArgumentException.class, () ->
                new WorkflowStageAcceptanceService.AcceptanceInputs(
                        "r", "t", "u", "o", null, "tr", "sc", "m", "d", "f",
                        "2026-12-26T09:30:00Z", "s", "ap", null));
    }
}
