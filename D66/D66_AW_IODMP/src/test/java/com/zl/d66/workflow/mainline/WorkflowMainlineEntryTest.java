package com.zl.d66.workflow.mainline;

import com.zl.d66.common.ResultCode;
import com.zl.d66.dto.ChatRequest;
import com.zl.d66.equipment.EquipmentChatService;
import com.zl.d66.equipment.dto.EquipmentChatResponse;
import com.zl.d66.equipment.model.EquipmentTicketCandidate;
import com.zl.d66.access.AuthContextHolder;
import com.zl.d66.knowledge.retrieval.RetrievalException;
import com.zl.d66.workflow.model.WorkflowFailureCode;
import com.zl.d66.workflow.model.WorkflowNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ML-10 族：生产入口改接后的行为保真（DEC-04 乙 的唯一回归网）。
 *
 * <p><b>为什么必须新立判据</b>：扫描实测 {@code EquipmentChatService} 与 {@code /api/chat}
 * 在本仓改动前的测试命中数为 0（{@code test} 目录零引用，e2e 包只有 main 侧运行器），
 * 也就是说改接没有任何既有回归网可依赖。本族因此不是"补强"，而是这条生产路径上
 * <b>第一份</b>自动化判据；缺它则 DEC-04 乙 等于无验证交付。</p>
 *
 * <p>保真轴按对外可见面逐条钉：响应 16 参的取值来源、{@code mode/model/mocked/citations}
 * 四轴、受控拒答的 HTTP 4001 通道、场景白名单仍由入口先抛（保持前代对外语义）。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
@DisplayName("ML-10 生产入口改接保真")
class WorkflowMainlineEntryTest {

    /** 每例结束清空身份上下文：{@code AuthContextHolder} 是 ThreadLocal，泄漏会让下一例假绿。 */
    @AfterEach
    void clearThreadIdentity() {
        AuthContextHolder.clear();
    }

    private static MainlineFixture ready() {
        return new MainlineFixture().withDefaultHits().withChatAnswer(
                "E-412 表示主轴过热，建议停机后检查冷却系统。[S1]");
    }

    private static ChatRequest request(String message, String scene, String sessionId,
                                       boolean retrieveEnabled) {
        ChatRequest request = new ChatRequest();
        request.setMessage(message);
        request.setScene(scene);
        request.setSessionId(sessionId);
        request.setRetrieveEnabled(Boolean.valueOf(retrieveEnabled));
        return request;
    }

    @Test
    @DisplayName("ML-10-01 入口协作者收敛到两枚，业务组件一律不再直接持有")
    void ml10_01_entry_collaborators_are_collapsed() {
        List<String> types = new ArrayList<>();
        for (Field field : EquipmentChatService.class.getDeclaredFields()) {
            if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            types.add(field.getType().getSimpleName());
        }
        assertTrue(types.contains("WorkflowMainline"), "入口必须持有主链：" + types);
        assertTrue(types.contains("ChatHistoryService"), "轮次锁与历史仍归入口：" + types);
        for (String banned : List.of("RagRetrievalService", "GenerationService",
                "EvidenceAssessmentService", "ContextAssemblyService", "PromptTemplateService",
                "RoleConversationService", "KnowledgeChatOrchestrator", "EquipmentInformationExtractor",
                "EquipmentClarificationPolicy", "EquipmentCandidateExtractor", "AccessGuard",
                "ToolCallLedger", "WorkflowStateRepository")) {
            assertFalse(types.contains(banned), "入口不得再直接持有 " + banned + "（实=" + types + "）");
        }
        assertTrue(types.size() <= 4,
                "入口实例字段应收敛在 4 枚以内（主链＋历史＋会话锁表），实=" + types);
    }

    @Test
    @DisplayName("ML-10-02 有证据轨响应 16 轴全取主链槽位，四轴保真且引用非空")
    void ml10_02_response_axes_come_from_mainline() {
        MainlineFixture fixture = ready();
        EquipmentChatService service = new EquipmentChatService(fixture.mainline(), fixture.history);
        AuthContextHolder.restore(fixture.authContext);
        EquipmentChatResponse response = service.chat(
                request(MainlineFixture.MSG_FULL, MainlineFixture.SCENE, "two-fixture-s1", true),
                "two-fixture-owner");

        assertEquals(16, EquipmentChatResponse.class.getRecordComponents().length,
                "统计口径：响应体 16 参（逐字对齐前代 response 面）");
        /* sessionId 轴的来源与入参不同：会话装载节点用 requireOwnedSession 回读的真实会话号，
           与生产同轴（前代亦如此）；夹具会话桩固定返回 <前缀>session，见 MainlineFixture。 */
        assertEquals("two-fixture-session", response.sessionId(),
                "sessionId 轴取会话视图，不取请求回显");
        assertEquals(MainlineFixture.SCENE, response.scene());
        assertEquals(WorkflowMainline.MODE_RAG, response.mode(),
                "有证据轨的 mode 轴固定 rag（登记 §16 的对外可见变化之一）");
        /* 模型轴是"透传位"：值取夹具真件替身的单一事实源（MainlineFixture 的 AiChatResult
           固定 remote/qwen-plus），主链与入口都不得改写它。本枚断言的意义在"轴没被换源"，
           不在这个字符串本身。 */
        assertEquals("qwen-plus", response.model());
        assertEquals(Boolean.FALSE, response.mocked());
        assertNotNull(response.citations());
        assertFalse(response.citations().isEmpty(),
                "有命中必须有引用；实得 answer=[" + response.answer() + "] mode=" + response.mode()
                        + " citations=" + response.citations());
        assertTrue(response.answer().contains("E-412"));
        assertTrue(response.answer().contains("[S1]"),
                "合法编号必须保留在答案里（未知编号才会被清洗删除）");
        assertFalse(response.clarificationRequired());
        assertTrue(response.knownFacts().size() >= 3, "事实抽取位必须由主链回填");
        assertNotNull(response.missingInformation());
        assertNotNull(response.uncertaintyNote());
        assertNotNull(response.possibleDirections());
        assertNotNull(response.templateId(), "模板位取 N3 的已备会话");
        assertNotNull(response.templateVersion(), "版本位取 N3 已备会话的模板版本");
        assertNotNull(response.templateUpdatedAt());
        EquipmentTicketCandidate candidate = response.candidateExtraction();
        assertNotNull(candidate, "候选抽取是设备场景的既有响应面，改接后不得丢失");
        assertEquals(WorkflowMainline.CHAIN_HAPPY, fixture.stepRepository.rows.size(),
                "入口跑的是正向七步链（步骤账 7 笔）");
    }

    @Test
    @DisplayName("ML-10-03 越权改判受控拒答：走既有 4001 通道且错误码取链上失败码")
    void ml10_03_unauthorized_becomes_controlled_4001() {
        MainlineFixture fixture = ready();
        fixture.withoutAuth();
        EquipmentChatService service = new EquipmentChatService(fixture.mainline(), fixture.history);
        AuthContextHolder.restore(fixture.authContext);
        RetrievalException ex = assertThrows(RetrievalException.class,
                () -> service.chat(request(MainlineFixture.MSG_FULL, MainlineFixture.SCENE,
                        "two-fixture-s2", true), "two-fixture-owner"));
        assertEquals(ResultCode.PARAM_INVALID, ex.getResultCode(),
                "拒答必须复用既有 4001 通道，禁本代新造对外错误形态");
        assertEquals(WorkflowFailureCode.TOOL_DENIED_CONTEXT.code(), ex.getErrorCode());
        assertEquals(2, fixture.stepRepository.rows.size(),
                "拒答同样要留下两步台账（账先于异常，禁静默中断）");
    }

    @Test
    @DisplayName("ML-10-04 场景越白名单仍由入口先抛 IAE，主链不被调用（前代语义保持）")
    void ml10_04_scene_gate_stays_at_entry() {
        MainlineFixture fixture = ready();
        EquipmentChatService service = new EquipmentChatService(fixture.mainline(), fixture.history);
        AuthContextHolder.restore(fixture.authContext);
        assertThrows(IllegalArgumentException.class,
                () -> service.chat(request(MainlineFixture.MSG_FULL,
                        MainlineFixture.SCENE_OUTSIDE, "two-fixture-s3", true),
                        "two-fixture-owner"));
        assertEquals(0, fixture.stepRepository.rows.size(), "入口拦下时主链一步都不该跑");
        assertThrows(IllegalArgumentException.class,
                () -> service.chat(request(MainlineFixture.MSG_FULL, null, null, true),
                        "two-fixture-owner"));
        assertTrue(WorkflowMainline.SUPPORTED_SCENES.contains(MainlineFixture.SCENE),
                "入口与主链共用同一份白名单（单源，禁两处各列一遍）");
    }

    @Test
    @DisplayName("ML-10-05 空消息落入参门：主链产出拒答，入口转 4001 且码为 TOOL_ARGS_INVALID")
    void ml10_05_blank_message_is_input_rejection() {
        MainlineFixture fixture = ready();
        EquipmentChatService service = new EquipmentChatService(fixture.mainline(), fixture.history);
        AuthContextHolder.restore(fixture.authContext);
        RetrievalException ex = assertThrows(RetrievalException.class,
                () -> service.chat(request("", MainlineFixture.SCENE, "two-fixture-s4", true),
                        "two-fixture-owner"));
        assertEquals(WorkflowFailureCode.TOOL_ARGS_INVALID.code(), ex.getErrorCode());
        assertEquals(2, fixture.stepRepository.rows.size());
        assertEquals(0, fixture.chat.calls, "空消息不得触达模型");
    }

    @Test
    @DisplayName("ML-10-06 澄清臂：clarificationRequired 与 rules 轨位保持，零模型零检索")
    void ml10_06_clarification_axes_preserved() {
        MainlineFixture fixture = ready();
        EquipmentChatService service = new EquipmentChatService(fixture.mainline(), fixture.history);
        AuthContextHolder.restore(fixture.authContext);
        EquipmentChatResponse response = service.chat(
                request(MainlineFixture.MSG_THIN, MainlineFixture.SCENE, "two-fixture-s5", true),
                "two-fixture-owner");

        assertTrue(response.clarificationRequired());
        assertEquals(WorkflowMainline.MODE_RULES, response.mode());
        assertEquals(WorkflowClarificationText.CLARIFY_MODEL_MARKER, response.model());
        assertTrue(response.answer().startsWith("目前还不能确定具体故障原因。"),
                "澄清四段文案单源于 WorkflowClarificationText，禁在入口重写");
        assertFalse(response.missingInformation().isEmpty());
        assertEquals(0, fixture.chat.calls, "澄清轨禁触模型");
        assertEquals(0, fixture.retrieval.calls, "澄清轨不进检索");
        assertEquals(5, fixture.stepRepository.rows.size(), "澄清臂链长 5");
    }

    @Test
    @DisplayName("ML-10-07 默认 retrieveEnabled=false：直答轨保住 mode/model/mocked 三轴原值")
    void ml10_07_direct_track_keeps_production_axes() {
        MainlineFixture fixture = ready();
        EquipmentChatService service = new EquipmentChatService(fixture.mainline(), fixture.history);
        AuthContextHolder.restore(fixture.authContext);
        EquipmentChatResponse response = service.chat(
                request(MainlineFixture.MSG_FULL, MainlineFixture.SCENE, "two-fixture-s6", false),
                "two-fixture-owner");

        assertEquals(0, fixture.retrieval.calls, "未开检索禁发生召回（默认配置的既有语义）");
        assertEquals(1, fixture.orchestrator.calls, "直答轨必须被调用");
        assertEquals("mock", response.mode(),
                "直答轨 mode 取真件原值，禁本代自造（这是改接后最容易静默丢掉的一轴）");
        assertEquals("stub-direct", response.model());
        assertEquals(Boolean.TRUE, response.mocked());
        assertNotNull(response.citations());
    }

    @Test
    @DisplayName("ML-10-08 入口永不进工单轨：候选位仍在，但 APPROVAL 节点不由本链触发")
    void ml10_08_entry_never_enters_approval_node() {
        MainlineFixture fixture = ready();
        EquipmentChatService service = new EquipmentChatService(fixture.mainline(), fixture.history);
        AuthContextHolder.restore(fixture.authContext);
        EquipmentChatResponse response = service.chat(
                request(MainlineFixture.MSG_FULL, MainlineFixture.SCENE, "two-fixture-s7", true),
                "two-fixture-owner");

        assertNotNull(response.candidateExtraction());
        /* 单独一台工装跑同形入参：证明"入口链永不进 APPROVAL"是 draftRequested 的取值后果，
           而不是 EMIT 判定偶然绕开——两处结论分开钉，避免同一实例的账面互相污染。 */
        MainlineFixture probe = ready();
        MainlineResult probeResult = probe.run(probe.happy("WFS-" + "e8".repeat(16)));
        assertFalse(probeResult.nodeSequence().contains(WorkflowNode.APPROVAL),
                "入口侧 draftRequested 恒为 false：审批发生在另一条链（TicketApprovalService#approve）");
        assertEquals(WorkflowMainline.CHAIN_HAPPY, probeResult.nodeSequence().size());
    }

    @Test
    @DisplayName("ML-10-09 源码级零第二套逻辑：业务判定与文案一律不在入口重复出现")
    void ml10_09_entry_source_carries_no_second_logic() throws IOException {
        String source = entrySource();
        for (String forbidden : List.of("目前还不能确定具体故障原因", "EquipmentInformationExtractor",
                "EvidenceAssessmentService", "GenerationService", "RagRetrievalService",
                "KnowledgeChatOrchestrator", "PromptTemplateService", "AccessGuard",
                "retrieveEnabled() ?")) {
            assertFalse(source.contains(forbidden),
                    "入口出现第二套业务逻辑的痕迹：" + forbidden);
        }
        assertTrue(source.contains("WorkflowMainline"));
        assertTrue(source.contains("WorkflowClarificationText"),
                "澄清文案必须引用单源件，禁在入口拼字符串");
        assertTrue(source.contains("SUPPORTED_SCENES"),
                "场景白名单判据取主链常量（同一份名单）");
        assertFalse(source.contains("System.currentTimeMillis"), "入口禁自取时钟");
    }

    @Test
    @DisplayName("ML-10-10 同会话连续两轮：锁面与轮次账各自成对，会话主键稳定")
    void ml10_10_same_session_two_turns() {
        MainlineFixture fixture = ready();
        EquipmentChatService service = new EquipmentChatService(fixture.mainline(), fixture.history);
        AuthContextHolder.restore(fixture.authContext);
        EquipmentChatResponse first = service.chat(
                request(MainlineFixture.MSG_FULL, MainlineFixture.SCENE, "two-fixture-s8", true),
                "two-fixture-owner");
        EquipmentChatResponse second = service.chat(
                request(MainlineFixture.MSG_FULL, MainlineFixture.SCENE, "two-fixture-s8", true),
                "two-fixture-owner");

        assertEquals(first.sessionId(), second.sessionId());
        assertEquals(2, fixture.conversation.calls, "两轮各自装载一次会话");
        assertEquals(2, fixture.history.completed.size(), "每轮必须各自收口（禁共用一条终态账）");
        // 第二轮改用同一条正向输入：夹具按消息文本判定意图，换文本会走澄清臂（5 步）而非正向臂（7 步）
        assertEquals(14, fixture.stepRepository.rows.size(),
                "两轮正向链各 7 步；实得=" + nodeSequence(fixture));
    }


    /** 台账行的可读序列（仅供失败信息定位，不参与判定）。 */
    private static String nodeSequence(MainlineFixture fixture) {
        StringBuilder sb = new StringBuilder();
        for (MainlineStepPO row : fixture.stepRepository.rows) {
            sb.append(row.getStepSeq()).append(":").append(row.getNodeCode()).append("/")
                    .append(row.getPhaseCode()).append("/")
                    .append(row.getStageCode()).append("  ");
        }
        return sb.toString();
    }
    /** 读入口源码（同包测试可直接读工作树文件；扫描对象是落盘文本，不是类元数据）。 */
    private static String entrySource() throws IOException {
        java.nio.file.Path path = java.nio.file.Path.of(
                "src/main/java/com/zl/d66/equipment/EquipmentChatService.java");
        if (!java.nio.file.Files.exists(path)) {
            path = java.nio.file.Path.of(
                    "E:/AI/project/AI-Learning-two-lp/M6-Java-ds/D66/D66_AW_IODMP/"
                            + "src/main/java/com/zl/d66/equipment/EquipmentChatService.java");
        }
        return java.nio.file.Files.readString(path);
    }
}
