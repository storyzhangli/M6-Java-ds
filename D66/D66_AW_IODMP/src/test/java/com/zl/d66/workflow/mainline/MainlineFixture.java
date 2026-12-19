package com.zl.d66.workflow.mainline;

import com.zl.d66.access.AccessGuard;
import com.zl.d66.access.AccessPolicyService;
import com.zl.d66.access.AuthContext;
import com.zl.d66.access.AuthContextHolder;
import com.zl.d66.common.ResultCode;
import com.zl.d66.config.AiProperties;
import com.zl.d66.config.ModelCallProperties;
import com.zl.d66.conversation.RoleConversationService;
import com.zl.d66.dto.ChatRequest;
import com.zl.d66.equipment.EquipmentCandidateExtractor;
import com.zl.d66.equipment.EquipmentClarificationPolicy;
import com.zl.d66.equipment.EquipmentInformationExtractor;
import com.zl.d66.history.ChatHistoryService;
import com.zl.d66.history.config.HistoryProperties;
import com.zl.d66.history.model.ChatSession;
import com.zl.d66.history.model.HistoryMessage;
import com.zl.d66.knowledge.CitationRegistry;
import com.zl.d66.knowledge.KnowledgeChatOrchestrator;
import com.zl.d66.knowledge.retrieval.RetrievalException;
import com.zl.d66.knowledge.retrieval.config.RetrievalProperties;
import com.zl.d66.knowledge.retrieval.dto.RetrievalHitView;
import com.zl.d66.knowledge.retrieval.dto.RetrievalQueryRequest;
import com.zl.d66.knowledge.retrieval.dto.RetrievalResponse;
import com.zl.d66.knowledge.retrieval.service.SimilarityRetrievalService;
import com.zl.d66.model.ModelFailureCategory;
import com.zl.d66.model.ModelFailureClassifier;
import com.zl.d66.model.RetryableModelException;
import com.zl.d66.prompt.PromptTemplateService;
import com.zl.d66.prompt.model.PromptScenes;
import com.zl.d66.prompt.model.PromptTemplateEntity;
import com.zl.d66.prompt.model.TemplateVariable;
import com.zl.d66.rag.config.RagProperties;
import com.zl.d66.rag.service.ContextAssemblyService;
import com.zl.d66.rag.service.EvidenceAssessmentService;
import com.zl.d66.rag.service.GenerationService;
import com.zl.d66.rag.service.RagRetrievalService;
import com.zl.d66.service.AiChatResult;
import com.zl.d66.service.AiChatService;
import com.zl.d66.service.ChatInvocation;
import com.zl.d66.service.ThinkingSettings;
import com.zl.d66.tool.ToolCatalog;
import com.zl.d66.tool.ToolCatalogLoader;
import com.zl.d66.tool.audit.ToolCallLedger;
import com.zl.d66.tool.config.ToolProperties;
import com.zl.d66.workflow.model.WorkflowFailureCode;
import com.zl.d66.workflow.risk.WorkflowRiskAdvisory;
import com.zl.d66.workflow.state.WorkflowRunState;
import com.zl.d66.workflow.state.WorkflowStatePO;
import com.zl.d66.workflow.state.WorkflowStateRepository;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 主链测试工装（DEC-03 乙 的落地件：<b>除边界位外全部装配真件</b>）。
 *
 * <p><b>桩位清单与理由</b>（本仓纪律：桩只能落在"外部世界"边界，不能落在被测逻辑内部）：</p>
 * <ul>
 *   <li><b>召回</b>＝{@link StubRetrieval}（{@code SimilarityRetrievalService} 子类）。
 *       其下是 PG 向量库与 embedding 外呼；{@code RagRetrievalService} 的映射与
 *       {@code EvidenceAssessmentService} 的七段判定<b>全部真跑</b>。该真件链本身已由
 *       D59/D60 族覆盖，本代不重复测它。</li>
 *   <li><b>模型</b>＝{@link StubChat}（{@code AiChatService} 实现）。{@code GenerationService}
 *       仍是真件，因此"无可用上下文不得生成"的前置闸与引用注册表的清洗逻辑都被真实执行。</li>
 *   <li><b>直答轨</b>＝{@link StubOrchestrator}（{@code KnowledgeChatOrchestrator} 子类）。</li>
 *   <li><b>历史/会话/模板</b>＝三个子类替身：它们是 MySQL 写侧与模板表读取，
 *       DEC-07 甲 要求 ML 族零库面写入，同时又要让写侧调用变成可断言的计数点。</li>
 *   <li><b>两面账</b>＝{@link MemoryStateRepository}／{@link MemoryStepRepository}。
 *       状态合法性判定仍由真件 {@code WorkflowStateMachine} 完成（替身只实现端口，
 *       不实现状态机），故 ML 族测到的状态语义就是生产语义。</li>
 * </ul>
 *
 * <p><b>真件位清单（13 枚，交付物②的表体来源）</b>：{@code AccessGuard}／
 * {@code EquipmentInformationExtractor}／{@code EquipmentClarificationPolicy}／
 * {@code EquipmentCandidateExtractor}／{@code RagRetrievalService}／
 * {@code EvidenceAssessmentService}／{@code ContextAssemblyService}／{@code GenerationService}／
 * {@code ToolCatalog}／{@code WorkflowRiskAdvisory}／{@code ToolCallLedger}／
 * {@code ModelFailureClassifier}／{@code WorkflowMainline}。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
public final class MainlineFixture {

    /** 正向臂固定输入（型号/编号/故障码/现象/状态齐备，使澄清判定为"不需澄清"）。 */
    public static final String MSG_FULL = "数控机床 型号：CK-6150 编号：SN-88213 报警码 E-412 主轴过热 已停机";

    /** 澄清臂固定输入（无设备身份、无现象信号）。 */
    public static final String MSG_THIN = "设备好像有点不对劲，说不清楚";

    /** 分类失败臂固定输入（不含字母或数字＝零可分类信号）。 */
    public static final String MSG_NOISE = "？！。，…";

    /** 在册场景（客服）。 */
    public static final String SCENE = PromptScenes.EQUIPMENT_CUSTOMER_SERVICE;

    /** 工程师场景（在册第二枚）。 */
    public static final String SCENE_ENGINEER = PromptScenes.EQUIPMENT_TECHNICAL_ENGINEER;

    /** 越界场景（用于入参白名单臂）。 */
    public static final String SCENE_OUTSIDE = "programming";

    /** 合成键前缀（本仓纪律：合成数据必须可识别、可按谓词清理）。 */
    public static final String SYNTHETIC_PREFIX = "two-fixture-";

    public final List<RetrievalHitView> hits = new ArrayList<>();
    public final List<AiChatResult> chatResults = new ArrayList<>();
    public RuntimeException retrievalFailure;
    public RuntimeException chatFailure;
    public RuntimeException orchestratorFailure;
    public boolean orchestratorReturnsNull;
    public RuntimeException conversationFailure;
    public boolean accessEnabled = true;
    public AuthContext authContext;
    public MainlineConfig config;
    public MainlineClock clock = MainlineClock.fixed(1_700_000_000_000L, 0L);
    public Path ledgerDir;
    /** 台账路径覆写位（ML 用指向"父目录不存在的文件"来逼出写失败，验 R5 fail-closed）。 */
    public Path ledgerPath;

    public final StubRetrieval retrieval = new StubRetrieval();
    public final StubChat chat = new StubChat();
    public final StubOrchestrator orchestrator = new StubOrchestrator();
    public final StubHistory history = new StubHistory();
    public final StubConversation conversation = new StubConversation();
    public final StubTemplates templates = new StubTemplates();
    public final MemoryStateRepository stateRepository = new MemoryStateRepository();
    public final MemoryStepRepository stepRepository = new MemoryStepRepository();

    private WorkflowMainline mainline;
    private MainlineDependencies dependencies;

    public MainlineFixture() {
        this(new MainlineConfig());
    }

    public MainlineFixture(MainlineConfig config) {
        this.config = config;
        this.config.validate();
        this.authContext = new AuthContext(SYNTHETIC_PREFIX + "u1", SYNTHETIC_PREFIX + "t1",
                SYNTHETIC_PREFIX + "d1", Set.of(), AuthContext.ROLE_USER);
        try {
            this.ledgerDir = Files.createTempDirectory(SYNTHETIC_PREFIX + "ledger-");
        } catch (IOException ex) {
            throw new IllegalStateException("主链工装的台账临时目录创建失败", ex);
        }
    }

    // ==== 装配 ====

    /** 装配主链（懒建；一个工装实例对应一台主链，禁跨用例复用同一实例以外的状态）。 */
    public WorkflowMainline mainline() {
        if (mainline == null) {
            dependencies = buildDependencies();
            mainline = new WorkflowMainline(dependencies);
        }
        return mainline;
    }

    /** 依赖清单（供 ML-1 反射核形参面）。 */
    public MainlineDependencies dependencies() {
        mainline();
        return dependencies;
    }

    /** 关账视图（零库面写入臂用）。 */
    public MainlineDependencies withoutLedgers() {
        return dependencies().withoutLedgers();
    }

    /** 关账主链（同一依赖图，仅两面账端口置空）。 */
    public WorkflowMainline mainlineWithoutLedgers() {
        return new WorkflowMainline(withoutLedgers());
    }

    /** 装配依赖清单（公开位：ML-8 的装配期自检需要直接构造一台主链而不复用工装实例）。 */
    public MainlineDependencies buildDependencies() {
        ToolCatalog catalog = realCatalog();
        RagProperties rag = new RagProperties();
        rag.setTopK(Integer.valueOf(config.getEvidenceTopK()));
        rag.validate();
        EquipmentClarificationPolicy policy = new EquipmentClarificationPolicy();
        return new MainlineDependencies(
                accessEnabled ? new AccessGuard(new AccessPolicyService()) : null,
                new EquipmentInformationExtractor(),
                policy,
                new EquipmentCandidateExtractor(),
                templates,
                conversation,
                history,
                new RagRetrievalService(retrieval, rag),
                new EvidenceAssessmentService(policy, rag),
                new ContextAssemblyService(rag),
                catalog,
                new WorkflowRiskAdvisory(catalog),
                new GenerationService(chat),
                orchestrator,
                new ToolCallLedger(ledgerPath == null
                        ? ledgerDir.resolve("mainline-ledger.jsonl") : ledgerPath),
                stateRepository,
                stepRepository,
                new ModelFailureClassifier(new ModelCallProperties()),
                config,
                clock);
    }

    /** 真 {@code ToolCatalog}（读在册 {@code tool-catalog.json}，零改写；写面未授权＝fail-closed）。 */
    public static ToolCatalog realCatalog() {
        ToolProperties properties = new ToolProperties();
        properties.setEnabled(true);
        return new ToolCatalog(new ToolCatalogLoader().load(), properties, false);
    }

    // ==== 固定输入 ====

    /** 正向入参（开检索）。 */
    public MainlineRequest happy(String runId) {
        return request(runId, MSG_FULL, SCENE, true, false);
    }

    /** 通用入参。 */
    public MainlineRequest request(String runId, String message, String scene,
                                   boolean retrieveEnabled, boolean draftRequested) {
        return new MainlineRequest(runId, SYNTHETIC_PREFIX + "t1", SYNTHETIC_PREFIX + "u1",
                SYNTHETIC_PREFIX + "owner", MainlineRequest.NO_SESSION, runId, scene, message,
                List.of(), retrieveEnabled, draftRequested);
    }

    /** 一条足以让证据判为"直接支持"的命中（分数高于在册 {@code relevantScore} 默认 0.15）。 */
    public static RetrievalHitView hit(String chunkId, String content, double score) {
        return new RetrievalHitView(1, chunkId, "doc-" + chunkId, "v1", 0,
                "数控机床维护手册", List.of(3), null, "STRUCTURE_AWARE", content,
                Double.valueOf(score), Double.valueOf(1.0d - score), "SEMANTIC", "COSINE");
    }

    /** 默认正向命中集（与固定输入的故障码/设备类型词面重合）。 */
    public MainlineFixture withDefaultHits() {
        hits.add(hit("CK6150-E412", "数控机床 E-412 报警表示主轴过热，检查冷却系统与负载。", 0.91d));
        hits.add(hit("CK6150-HEAT", "主轴过热处置：停机后测量温升，清理散热器。", 0.77d));
        return this;
    }

    /**
 * 模型返回（答案须带在册形态的引用标记 {@code [S1]}，使
 * {@code GenerationService} 的真实引用清洗与来源登记被跑到；
 * 写成 {@code [1]} 不会被 {@code CitationRegistry} 的正则命中，引用轴会静默为空）。
 */
    public MainlineFixture withChatAnswer(String content) {
        chatResults.add(new AiChatResult("remote", "qwen-plus", false, false, content, null));
        return this;
    }

    /** 让模型抛"读超时"（在册 {@code RetryableModelException} 三参形态）。 */
    public MainlineFixture withChatTimeout() {
        chatFailure = new RetryableModelException(ModelFailureCategory.READ_TIMEOUT,
                Integer.valueOf(408), Duration.ofMillis(500L));
        return this;
    }

    /** 让直答轨抛超时（EMIT 超时臂的真异常口径）。 */
    public MainlineFixture withOrchestratorTimeout() {
        orchestratorFailure = new RetryableModelException(ModelFailureCategory.DEADLINE_EXCEEDED,
                null, Duration.ofMillis(500L));
        return this;
    }

    /** 让召回抛上游不可用。 */
    /** 清空召回集（空检索臂）。 */
    public MainlineFixture withoutHits() {
        hits.clear();
        return this;
    }
    public MainlineFixture withRetrievalFailure() {
        this.retrievalFailure = new RetrievalException(ResultCode.PARAM_INVALID,
                "synthetic retrieval failure", "VECTOR_INDEX_FAILED");
        return this;
    }

    /** 替换身份（越权臂用：非 ADMIN 且无设备范围）。 */
    /**
     * 在可信身份上下文内执行一段体（模拟鉴权过滤器已写入 {@code AuthContextHolder} 的生产形状）。
     *
     * <p>生产入口 {@code EquipmentChatService#chat} 自己不写上下文——它假设上游过滤器已写。
     * ML-10 若直接把入口裸调，就会得到"身份缺失 → 拒答"的假象；本方法是那层过滤器的替身。</p>
     */
    public <T> T underAuth(java.util.function.Supplier<T> body) {
        AuthContextHolder.restore(authContext);
        try {
            return body.get();
        } finally {
            AuthContextHolder.clear();
        }
    }
    public MainlineFixture withAuth(AuthContext context) {
        this.authContext = context;
        return this;
    }

    /** 清空身份（模拟未经过滤器，N1 应 fail-closed 落 {@code TOOL_DENIED_CONTEXT}）。 */
    public MainlineFixture withoutAuth() {
        this.authContext = null;
        return this;
    }

    /** 跑一次并保证身份上下文被清理（本工装写 ThreadLocal，不清会串到别的用例）。 */
    public MainlineResult run(MainlineRequest request) {
        AuthContextHolder.restore(authContext);
        try {
            return mainline().run(request);
        } finally {
            AuthContextHolder.clear();
        }
    }

    /** 台账行的节点序列（步序断言用）。 */
    public List<String> ledgerNodes() {
        List<String> nodes = new ArrayList<>();
        for (MainlineStepPO row : stepRepository.rows) {
            nodes.add(row.getNodeCode());
        }
        return nodes;
    }

    /** 台账行的阶段序列。 */
    public List<String> ledgerPhases() {
        List<String> phases = new ArrayList<>();
        for (MainlineStepPO row : stepRepository.rows) {
            phases.add(row.getPhaseCode());
        }
        return phases;
    }

    /** 状态轴终态投影（断言消息可读）。 */
    public String finalState(String runId) {
        WorkflowStatePO row = stateRepository.rows.get(runId);
        return row == null ? "ABSENT" : WorkflowRunState.of(row.getState()).name();
    }

    /** 业务失败码的库面投影（{@code error_code} 列口径）。 */
    public String stateErrorCode(String runId) {
        WorkflowStatePO row = stateRepository.rows.get(runId);
        return row == null ? null : row.getErrorCode();
    }

    /** 在册失败码（供断言可读性，避免测试里散落字面量）。 */
    public static String code(WorkflowFailureCode value) {
        return value == null ? "" : value.code();
    }

    // ==== 桩位实现 ====

    /** 召回替身：只替"向量库＋embedding"，映射与证据判定仍是真件。 */
    final class StubRetrieval extends SimilarityRetrievalService {
        int calls;
        RetrievalQueryRequest lastRequest;

        StubRetrieval() {
            super(null, null, new RetrievalProperties());
        }

        @Override
        public RetrievalResponse search(RetrievalQueryRequest request) {
            calls++;
            lastRequest = request;
            if (retrievalFailure != null) {
                throw retrievalFailure;
            }
            return new RetrievalResponse(request.query(), request.topK(), request.topK(),
                    null, List.copyOf(hits), hits.size(), 5L, "SEMANTIC", "COSINE", null);
        }
    }

    /** 模型替身：只实现两个抽象方法并覆写 {@code chat(ChatInvocation, ThinkingSettings)}。 */
    final class StubChat implements AiChatService {
        int calls;
        ChatInvocation lastInvocation;

        @Override
        public com.zl.d66.dto.ChatReplyResponse chat(String message) {
            throw new UnsupportedOperationException("主链工装不经此轨调用模型");
        }

        @Override
        public Flux<String> streamChat(String message) {
            return Flux.empty();
        }

        @Override
        public AiChatResult chat(ChatInvocation invocation, ThinkingSettings settings) {
            calls++;
            lastInvocation = invocation;
            if (chatFailure != null) {
                throw chatFailure;
            }
            if (!chatResults.isEmpty()) {
                return chatResults.get(Math.min(calls - 1, chatResults.size() - 1));
            }
            return new AiChatResult("mock", "stub-model", true, false,
                    "主轴过热处置建议：先停机降温再查冷却系统。[S1]", null);
        }
    }

    /** 直答轨替身（无检索时的既有生产路径）。 */
    final class StubOrchestrator extends KnowledgeChatOrchestrator {
        int calls;
        Boolean lastRetrieveEnabled;

        StubOrchestrator() {
            super(null, null, new AiProperties());
        }

        @Override
        public SyncOutcome chat(ChatInvocation invocation, ThinkingSettings settings,
                                boolean retrieveEnabled) {
            calls++;
            lastRetrieveEnabled = Boolean.valueOf(retrieveEnabled);
            if (orchestratorFailure != null) {
                throw orchestratorFailure;
            }
            if (orchestratorReturnsNull) {
                return null;
            }
            return new SyncOutcome(new AiChatResult("mock", "stub-direct", true, false,
                    "根据手册，主轴过热应先停机降温。", null), new CitationRegistry(List.of()));
        }
    }

    /** 历史写侧替身（把收口动作变成可断言的计数）。 */
    static final class StubHistory extends ChatHistoryService {
        final List<String> completed = new ArrayList<>();
        final List<String> failed = new ArrayList<>();

        StubHistory() {
            super(null, null, new HistoryProperties());
        }

        @Override
        public HistoryMessage completeTurn(TurnStart turn, String assistantContent, String model) {
            completed.add(model + "|" + (assistantContent == null ? -1 : assistantContent.length()));
            return new HistoryMessage();
        }

        @Override
        public void failTurn(TurnStart turn, String errorCode, String errorMessage) {
            failed.add(errorCode + "|" + errorMessage);
        }

        @Override
        public List<HistoryMessage> getContextWindow(String sessionId) {
            return List.of();
        }

        @Override
        public ChatSession requireOwnedSession(String owner, String sessionId) {
            ChatSession session = new ChatSession();
            session.setSessionId(sessionId);
            session.setScene(SCENE);
            session.setOwnerId(owner);
            return session;
        }
    }

    /** 会话装载替身（{@code prepare} 是主链唯一调用点）。 */
    final class StubConversation extends RoleConversationService {
        int calls;

        StubConversation() {
            super(null, null);
        }

        @Override
        public PreparedConversation prepare(ChatRequest request, String owner) {
            calls++;
            if (conversationFailure != null) {
                throw conversationFailure;
            }
            ChatSession session = new ChatSession();
            session.setSessionId(SYNTHETIC_PREFIX + "session");
            session.setScene(request.getScene());
            session.setOwnerId(owner);
            session.setTemplateId("TPL-" + request.getScene());
            session.setTemplateVersion(3);
            return new PreparedConversation(session,
                    new ChatInvocation("sys", request.getMessage(), List.of()),
                    new ChatHistoryService.TurnStart(session, null));
        }
    }

    /** 模板替身（声明三个在册变量位，用以验证"只写声明过的变量"这条纪律）。 */
    static final class StubTemplates extends PromptTemplateService {
        int calls;

        StubTemplates() {
            super(null, null, null);
        }

        @Override
        public PromptTemplateEntity resolveEnabledRoleTemplate(String scene) {
            calls++;
            PromptTemplateEntity entity = new PromptTemplateEntity();
            entity.setTemplateId("TPL-" + scene);
            entity.setScene(scene);
            entity.setName("主链工装模板");
            entity.setContent("角色模板：{known_information} {missing_information} {uncertainty_note}");
            entity.setUpdatedAt(LocalDateTime.of(2026, 12, 19, 10, 0));
            entity.setVariables(List.of(
                    new TemplateVariable("known_information", true, "已知信息", null),
                    new TemplateVariable("missing_information", true, "缺失信息", null),
                    new TemplateVariable("uncertainty_note", false, "不确定说明", null)));
            return entity;
        }
    }

    /**
     * 状态轴端口替身：只实现"版本相等才前进"这一条，合法性判定仍由真件状态机完成。
     *
     * <p>{@code forceCasLoss} 用于 ML-9 的并发败方臂——真库面 CAS 需要两条并行链，
     * 在零库面写入的约束下用端口位注入等价条件。</p>
     */
    static final class MemoryStateRepository implements WorkflowStateRepository {
        final Map<String, WorkflowStatePO> rows = new LinkedHashMap<>();
        int inserts;
        int casWins;
        int casLosses;
        boolean forceCasLoss;

        @Override
        public int insert(WorkflowStatePO row) {
            inserts++;
            rows.put(row.getRunId(), row);
            return 1;
        }

        @Override
        public boolean advanceCas(WorkflowStatePO next, int expectedVersion) {
            WorkflowStatePO current = rows.get(next.getRunId());
            if (current == null || forceCasLoss
                    || current.getVersion() == null || current.getVersion() != expectedVersion) {
                casLosses++;
                return false;
            }
            casWins++;
            rows.put(next.getRunId(), next);
            return true;
        }

        @Override
        public List<WorkflowStatePO> findByRunId(String runId) {
            WorkflowStatePO row = rows.get(runId);
            return row == null ? List.of() : List.of(row);
        }

        @Override
        public long countByTenant(String tenantId) {
            return rows.values().stream().filter(r -> tenantId.equals(r.getTenantId())).count();
        }
    }

    /** 步骤台账端口替身（唯一键 {@code run_id+step_seq} 的冲突语义在此复刻，供重放臂用）。 */
    static final class MemoryStepRepository implements MainlineStepRepository {
        final List<MainlineStepPO> rows = new ArrayList<>();
        final Map<String, Integer> seqIndex = new LinkedHashMap<>();
        int appends;
        int rejections;
        boolean forceFailure;

        @Override
        public int append(MainlineStepPO row) {
            if (forceFailure) {
                rejections++;
                throw new IllegalStateException("synthetic append failure");
            }
            String key = row.getRunId() + "|" + row.getStepSeq();
            if (seqIndex.containsKey(key)) {
                rejections++;
                throw new IllegalStateException("synthetic duplicate key: " + key);
            }
            seqIndex.put(key, Integer.valueOf(rows.size()));
            row.setId(Long.valueOf(rows.size() + 1L));
            rows.add(row);
            appends++;
            return 1;
        }

        @Override
        public List<MainlineStepPO> findByRunId(String runId) {
            return rows.stream().filter(r -> runId.equals(r.getRunId()))
                    .sorted((a, b) -> Integer.compare(a.getStepSeq(), b.getStepSeq())).toList();
        }

        @Override
        public long countByRunId(String runId) {
            return rows.stream().filter(r -> runId.equals(r.getRunId())).count();
        }

        @Override
        public long countByTenant(String tenantId) {
            return rows.stream().filter(r -> tenantId.equals(r.getTenantId())).count();
        }
    }
}
