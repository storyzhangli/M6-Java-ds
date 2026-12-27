package com.zl.d74.workflow.mainline;

import com.zl.d74.access.AccessGuard;
import com.zl.d74.access.AuthContext;
import com.zl.d74.conversation.RoleConversationService;
import com.zl.d74.dto.ChatRequest;
import com.zl.d74.dto.CitationDto;
import com.zl.d74.equipment.EquipmentCandidateExtractor;
import com.zl.d74.equipment.EquipmentClarificationPolicy;
import com.zl.d74.equipment.EquipmentFacts;
import com.zl.d74.equipment.EquipmentInformationExtractor;
import com.zl.d74.equipment.model.EquipmentTicketCandidate;
import com.zl.d74.history.ChatHistoryService;
import com.zl.d74.knowledge.KnowledgeChatOrchestrator;
import com.zl.d74.knowledge.retrieval.RetrievalException;
import com.zl.d74.model.ModelFailure;
import com.zl.d74.model.ModelFailureCategory;
import com.zl.d74.model.ModelFailureClassifier;
import com.zl.d74.prompt.PromptTemplateService;
import com.zl.d74.prompt.model.PromptScenes;
import com.zl.d74.prompt.model.PromptTemplateEntity;
import com.zl.d74.prompt.model.TemplateVariable;
import com.zl.d74.service.ThinkingSettings;
import com.zl.d74.rag.dto.RagRequest;
import com.zl.d74.rag.model.AssembledContext;
import com.zl.d74.rag.model.EvidenceAssessment;
import com.zl.d74.rag.model.GenerationOutcome;
import com.zl.d74.rag.model.RagDecision;
import com.zl.d74.rag.model.RetrievedChunk;
import com.zl.d74.rag.service.ContextAssemblyService;
import com.zl.d74.rag.service.EvidenceAssessmentService;
import com.zl.d74.rag.service.GenerationService;
import com.zl.d74.rag.service.RagRetrievalService;
import com.zl.d74.tool.ToolCatalog;
import com.zl.d74.tool.audit.ToolCallLedger;
import com.zl.d74.tool.audit.ToolCallLedgerEntry;
import com.zl.d74.tool.port.model.RiskAssessView;
import com.zl.d74.workflow.WorkflowDefinition;
import com.zl.d74.workflow.WorkflowEngine;
import com.zl.d74.workflow.WorkflowEngine.Decision;
import com.zl.d74.workflow.WorkflowEngine.RunResult;
import com.zl.d74.workflow.contract.WorkflowContracts;
import com.zl.d74.workflow.mainline.MainlineConfig;
import com.zl.d74.workflow.mainline.MainlineResult;
import com.zl.d74.workflow.mainline.MainlineState;
import com.zl.d74.workflow.mainline.MybatisMainlineStepRepository;
import com.zl.d74.workflow.mainline.WorkflowClarificationText;
import com.zl.d74.workflow.model.WorkflowFailureCode;
import com.zl.d74.workflow.model.WorkflowNode;
import com.zl.d74.workflow.model.WorkflowStage;
import com.zl.d74.workflow.model.WorkflowVerdict;
import com.zl.d74.workflow.risk.WorkflowRiskAdvisory;
import com.zl.d74.workflow.state.WorkflowRunState;
import com.zl.d74.workflow.state.WorkflowStateEventPolicy;
import com.zl.d74.workflow.state.WorkflowStateMachine;
import com.zl.d74.workflow.state.WorkflowStatePO;
import com.zl.d74.workflow.state.WorkflowStateRecorder;
import com.zl.d74.workflow.state.WorkflowStateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 确定性主流程编排件（当日交付物①「Workflow 主链」；任务书 §2.2／§2.3，DEC-01 甲 ＋ DEC-03 乙）。
 *
 * <p><b>一句话职责</b>：把「输入校验 → 意图分类 → 证据检索 → 答案生成」这条固定链，
 * 用<b>已在册真件</b>接成一个可由固定输入完整驱动的编排体，并把每一步的结论同时投影到
 * 内存结果视图、{@code two_mainline_step} 步骤台账（DEC-06 乙）与
 * {@code two_workflow_state} 当前位状态行（DEC-14 乙）。</p>
 *
 * <h3>三条决定本件形态的裁决</h3>
 * <ol>
 *   <li><b>DEC-01 甲（拓扑单源）</b>：本件<b>不持有</b>任何转移表。下一步走哪由
 *       {@link WorkflowEngine#run(String, WorkflowEngine.NodeDecider)} 决定，本件只提供
 *       一枚固定 decider——给定节点，本件产出 {@code (verdict, stage, code)}，
 *       后继节点由 {@link WorkflowDefinition#next(WorkflowNode, WorkflowVerdict)} 查表得出。
 *       因此"跳过 RETRIEVE 直连 EMIT"这类走法在类型面上不存在（任务书 §8 死路 1／5）。
 *       四条引擎不变量（节点不重入、AUDIT 恰一次且收口、步数上限、阶段与失败码必须在
 *       该节点的契约集内）由引擎强制，本件一处都不重复实现。</li>
 *   <li><b>DEC-03 乙（适配与编排合一）</b>：构造参数是 19 位在册真件
 *       （见 {@link MainlineDependencies}），没有 {@code MainlineStep} SPI。代价是单测要手工
 *       装配真件图，收益是<b>被测的就是生产路径</b>——桩件测到的是"桩返回什么"，
 *       测不到真件的门禁语义（场景白名单、{@code ToolCatalog} 的写档成对闸、
 *       证据充分性判定）。桩位只允许出现在<b>库面端口</b>与<b>模型/向量库端口</b>两处边界，
 *       这也正是 DEC-07 甲（boot 臂零库面写入）能同时成立的前提。</li>
 *   <li><b>DEC-06 乙 ＋ DEC-14 乙（两面账）</b>：每步执行完立即落两笔账，两笔都是
 *       <b>best-effort</b>——台账笔失败只计数（{@code ML_LEDGER_BEST_EFFORT}），状态笔 CAS
 *       判负只计数（并发语义归 D65 的 SM-5，本件不得把"账没记上"升级成"请求失败"）。
 *       唯一例外是 {@code AUDIT} 节点自身：{@code ToolCallLedger#write} 返回 false 或抛异常
 *       必须让整链落 {@code APPROVAL_AUDIT_UNAVAILABLE}（R5 fail-closed）。</li>
 * </ol>
 *
 * <h3>六臂固定步序（本件的验收对象，§2.3；长度是 {@code TRANSITIONS} 的推论而非参数）</h3>
 * <pre>
 * 正向      AUTHZ&gt;CLASSIFY&gt;CONTEXT_LOAD&gt;RETRIEVE&gt;RISK_GATE&gt;EMIT&gt;AUDIT        7
 * 越权      AUTHZ&gt;AUDIT                                                        2
 * 分类失败  AUTHZ&gt;CLASSIFY&gt;AUDIT                                               3
 * 需澄清    AUTHZ&gt;CLASSIFY&gt;CONTEXT_LOAD&gt;EMIT&gt;AUDIT                            5
 * 空检索    AUTHZ&gt;CLASSIFY&gt;CONTEXT_LOAD&gt;RETRIEVE&gt;EMIT&gt;AUDIT                   6
 * 模型超时  正向 7（EMIT 落 TIMEOUT/MODEL_TIMEOUT）                            7
 * 工单轨    正向 7 ＋ APPROVAL                                                 8
 * </pre>
 *
 * <h3>敏感面（R6 在本件的具体形状）</h3>
 * <ul>
 *   <li>入参原文只在内存过境，两笔账都只写 {@code input_chars} 这一长度事实；</li>
 *   <li>状态行的 {@code error_summary} 由本件供给<b>固定中文话术</b>（不含异常原文——
 *       异常原文可能内嵌用户输入或 SQL，前代 {@code failTurn} 用
 *       {@code ex.getClass().getSimpleName()} 是同一考虑），再由 D65 侧脱敏＋512 截断兜底；</li>
 *   <li>日志只打 runId／节点／计数，禁打消息体与 {@link MainlineState} 之外的产出全文。</li>
 * </ul>
 *
 * @author  项目迭代（确定性主流程实现）
 */
public final class WorkflowMainline {

    private static final Logger LOG = LoggerFactory.getLogger(WorkflowMainline.class);

    /** 正向主链长度（§2.3 锚点）。 */
    public static final int CHAIN_HAPPY = 7;

    /** 越权臂长度（AUTHZ 直收 AUDIT）。 */
    public static final int CHAIN_DENIED = 2;

    /** 分类失败臂长度。 */
    public static final int CHAIN_CLASSIFY_FAILED = 3;

    /** 需澄清臂长度（澄清轨不进 RETRIEVE，与 {@code TRANSITIONS[CONTEXT_LOAD].CLARIFY} 同因）。 */
    public static final int CHAIN_CLARIFY = 5;

    /** 空检索臂长度（零命中不进 RISK_GATE）。 */
    public static final int CHAIN_NO_EVIDENCE = 6;

    /** 工单轨长度（唯一进入 APPROVAL 的臂）。 */
    public static final int CHAIN_DRAFT = 8;

    /** 主链在册场景集（与 {@code EquipmentChatService#requireEquipmentScene} 同一权威源）。 */
    public static final Set<String> SUPPORTED_SCENES = Set.of(
            PromptScenes.EQUIPMENT_CUSTOMER_SERVICE, PromptScenes.EQUIPMENT_TECHNICAL_ENGINEER);

    /** 答案轨的模型位标识（响应体 {@code mode} 轴；RAG 路径无 {@code AiChatResult.mode}，故固定）。 */
    public static final String MODE_RAG = "rag";

    /** 澄清轨的 {@code mode} 轴取值（前代 {@code chatLocked:108} 原字面量，禁改写响应面）。 */
    public static final String MODE_RULES = "rules";

    /** 审计台账行的动作名（非工具名：本链不经 {@code ToolInvokeService}，差异登记 §16）。 */
    public static final String AUDIT_ACTION = "workflow_mainline_run";

    /** 台账行的在册风险档（本链自身属"仅写账"档，与 {@code ToolRiskLevel.R2} 同义）。 */
    static final String LEDGER_RISK_LEVEL = "R2";

    /** 台账行的在册副作用档（写审计账＝DB_WRITE 同档；本链不调写工具，故 remoteCalled=false）。 */
    static final String LEDGER_SIDE_EFFECT = "DB_WRITE";

    private final MainlineDependencies deps;

    public WorkflowMainline(MainlineDependencies deps) {
        this.deps = Objects.requireNonNull(deps, "deps 不可为 null");
        int nodes = WorkflowDefinition.NODES.size();
        if (deps.config().getMaxSteps() < nodes) {
            throw new IllegalStateException("ML_DEF_CONFIG_STEPS: maxSteps=" + deps.config().getMaxSteps()
                    + " 小于在册节点数 " + nodes + "，主链必然撞 WF_INVARIANT_STEP_LIMIT");
        }
        if (WorkflowContracts.all().size() != nodes) {
            throw new IllegalStateException("ML_DEF_CONTRACT_SIZE: 契约登记数 "
                    + WorkflowContracts.all().size() + " 与节点数 " + nodes + " 不等");
        }
    }

    /**
     * 跑一次固定主流程。
     *
     * @param request 入参（非空；{@code runId} 需过 {@code WFS-} 形态才会联动状态轴，否则该轴本步跳过）
     * @return 结果视图（步序、阶段折叠、五轴结论、只读槽位与计数）
     * @throws IllegalStateException 引擎不变量违例（拓扑被绕过／决策越契约集）
     */
    public MainlineResult run(MainlineRequest request) {
        Objects.requireNonNull(request, "request 不可为 null");
        MainlineClock clock = deps.clock();

        MainlineState state = MainlineState.start(request);
        List<MainlineStepRecord> steps = new ArrayList<>(WorkflowDefinition.NODES.size());
        List<Decision> decisions = new ArrayList<>(WorkflowDefinition.NODES.size());
        long chainStart = clock.nanoTime();
        /* 状态轴游标与链上业务失败码：容量 1 的数组仅为让 decider lambda 可写（run 单线程）。 */
        WorkflowStatePO[] cursor = new WorkflowStatePO[1];
        WorkflowFailureCode[] chainFailure = new WorkflowFailureCode[1];

        RunResult result = WorkflowEngine.run(request.runId(), (node, previousStage, history) -> {
            long stepStart = clock.nanoTime();
            LocalDateTime startedAt = clock.now();
            int callsBefore = state.nodeCalls();
            Decision decision = decide(node, request, state, decisions, chainStart, stepStart);
            long finished = clock.nanoTime();
            LocalDateTime finishedAt = clock.now();
            if (decision.failed()) {
                chainFailure[0] = decision.failureCode();
            }

            MainlineStepRecord record = new MainlineStepRecord(history.size(), node,
                    MainlinePhase.of(node), decision.stage(), decision.verdict(),
                    decision.failureCode(), state.nodeCalls() - callsBefore,
                    Math.max(0L, (finished - stepStart) / 1_000_000L));
            steps.add(record);
            decisions.add(decision);

            appendLedgerRow(request, state, record, startedAt, finishedAt);
            advanceStateAxis(request, state, cursor, chainFailure[0], node, decision, clock);
            return decision;
        });

        return assemble(state, steps, result);
    }

    // ========================================================================
    // 八节点决策面（与 WorkflowContracts 的八行一一对应）
    // ========================================================================

    private Decision decide(WorkflowNode node, MainlineRequest request, MainlineState state,
                            List<Decision> previous, long chainStart, long stepStart) {
        return switch (node) {
            case AUTHZ -> authorize(request, state);
            case CLASSIFY -> classify(request, state);
            case CONTEXT_LOAD -> loadContext(request, state, lastVerdict(previous));
            case RETRIEVE -> retrieve(request, state);
            case RISK_GATE -> riskGate(state);
            case EMIT -> emit(request, state, chainStart, stepStart);
            case APPROVAL -> approval(state);
            case AUDIT -> audit(request, state, previous);
        };
    }

    /**
     * N1 鉴权＝输入校验段（契约权威 {@code AccessGuard#require}）。
     *
     * <p>两道闸顺序刻意：<b>先场景白名单与长度门，后可信身份</b>。白名单是纯参数判定，
     * 越界时连身份解析都不必发生（fail-closed，且不泄露"该租户是否存在"的时序差异）；
     * 若先取身份，一条 {@code scene=programming} 的请求会先把凭据表读一遍才被拒。</p>
     *
     * <p><b>身份权威缺席时的处理</b>（本代实测决定，登记 §16）：{@code AccessGuard} bean 由
     * {@code app.access.enabled} 控制，主配置默认 {@code false}（{@code application.yml:419}）。
     * 缺席不等于"放行"——本件以入口的 {@code owner} 构造一枚<b>最小身份视图</b>
     * （{@code userId=owner}、{@code tenantId=owner}、{@code role=USER}、无设备范围），
     * 并把 {@code devIdentity} 标志置真：台账与状态行的身份位仍有值可核对，
     * 但这条链<b>不声称做过权限判定</b>（既不会因此放行越权设备范围，也不产生 ADMIN 身份）。
     * 之所以不选"缺席即拒"：那会让 D66 交付在默认配置下整条主链不可跑，
     * 而"默认配置可跑"是本仓 boot 证据链的前提（{@code application-tool.yml} 才置 true）。</p>
     */
    private Decision authorize(MainlineRequest request, MainlineState state) {
        if (!SUPPORTED_SCENES.contains(request.scene()) || request.inputChars() == 0) {
            return Decision.failed(WorkflowVerdict.DENIED, WorkflowStage.ARGS_INVALID,
                    WorkflowFailureCode.TOOL_ARGS_INVALID);
        }
        if (deps.accessGuard() == null) {
            state.principal(devIdentity(request));
            state.devIdentity(true);
            LOG.warn("ML_AUTH_AUTHORITY_ABSENT: run={} 未装配 AccessGuard，"
                    + "以入口 owner 构造最小身份视图（不声称已鉴权）", request.runId());
            return Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
        }
        try {
            AuthContext context = deps.accessGuard().require();
            state.nodeCall();
            state.principal(context);
            return Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
        } catch (RetrievalException ex) {
            state.nodeCall();
            WorkflowFailureCode code = "AUTH_CONTEXT_MISSING".equals(ex.getErrorCode())
                    ? WorkflowFailureCode.TOOL_DENIED_CONTEXT
                    : WorkflowFailureCode.TOOL_DENIED_ROLE;
            return Decision.failed(WorkflowVerdict.DENIED, WorkflowStage.DENIED, code);
        }
    }

    /** 最小身份视图（仅 {@code AccessGuard} 缺席时使用；设备范围为空集＝无任何设备可见域）。 */
    private static AuthContext devIdentity(MainlineRequest request) {
        String identity = identityOrEmpty(request.owner().isEmpty() ? request.userId() : request.owner());
        return new AuthContext(identity, identity, "", Set.of(), AuthContext.ROLE_USER);
    }

    /**
     * N2 问题分类＝意图分类段（契约权威 {@code EquipmentCandidateExtractor#extract}；
     * 前置两枚规则件与本节点是一个语义单元，契约里也只登记了一行）。
     *
     * <p>{@code INTENT_CLASSIFY_FAILED} 的触发条件是实测出来的，不是猜的：
     * {@code EquipmentClarificationPolicy#assess} 只要缺身份或缺现象就返回
     * {@code required=true}，因此"零事实"永远走澄清轨而不会走分类失败轨。
     * 本代把分类失败定义为<b>连可分类信号都没有</b>（全部消息不含字母或数字，
     * 即纯标点/空白），这才能与"有输入但信息不足"（澄清）区分开；
     * 两条臂的 stage 也不同（{@code ARGS_INVALID} vs {@code TOOL_EMPTY}）。</p>
     */
    private Decision classify(MainlineRequest request, MainlineState state) {
        List<String> messages = request.messagesForClassification();
        EquipmentFacts facts = deps.informationExtractor().extract(messages);
        state.nodeCall();
        EquipmentClarificationPolicy.Assessment assessment = deps.clarificationPolicy().assess(facts);
        state.nodeCall();
        EquipmentTicketCandidate candidate = deps.candidateExtractor().extract(facts, assessment, messages.size());
        state.nodeCall();

        state.facts(facts);
        state.clarification(assessment);
        state.candidate(candidate);
        state.possibleDirections(deps.candidateExtractor().possibleDirections(facts));
        state.nodeCall();
        state.clarificationAnswer(WorkflowClarificationText.buildClarificationAnswer(facts, assessment));

        if (!facts.hasDeviceIdentity() && !facts.hasSymptoms() && !hasClassifiableSignal(messages)) {
            return Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.ARGS_INVALID,
                    WorkflowFailureCode.INTENT_CLASSIFY_FAILED);
        }
        if (assessment.required()) {
            return Decision.proceed(WorkflowVerdict.CLARIFY, WorkflowStage.CLARIFY_REQUIRED);
        }
        return Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
    }

    /**
     * N3 上下文装载（链路第一个写侧；契约权威 {@code RoleConversationService#prepare}）。
     *
     * <p>本件在 {@code prepare} 之前只解析一次模板以取"变量声明位"，
     * {@code prepare} 内部会再解析同一枚模板（{@code RoleConversationService:63} 的既有形状）。
     * 本代不改它：多一次纯内存解析换零改动面，符合最小必要修改；
     * 差异登记 §16，不在业务路径上做"顺手优化"。</p>
     */
    private Decision loadContext(MainlineRequest request, MainlineState state,
                                 WorkflowVerdict classifyVerdict) {
        try {
            PromptTemplateEntity template =
                    deps.promptTemplateService().resolveEnabledRoleTemplate(request.scene());
            state.nodeCall();
            state.template(template);
            RoleConversationService.PreparedConversation prepared = deps.roleConversationService()
                    .prepare(enrich(request, template, state), request.owner());
            state.nodeCall();
            state.prepared(prepared);
            if (classifyVerdict == WorkflowVerdict.CLARIFY) {
                return Decision.proceed(WorkflowVerdict.CLARIFY, WorkflowStage.TOOL_OK);
            }
            return Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
        } catch (RetrievalException | IllegalArgumentException ex) {
            state.nodeCall();
            return Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.ARGS_INVALID,
                    WorkflowFailureCode.TOOL_ARGS_INVALID);
        } catch (RuntimeException ex) {
            state.nodeCall();
            return Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.TOOL_ERROR,
                    WorkflowFailureCode.TOOL_UPSTREAM_ERROR);
        }
    }

    /**
     * N4 证据检索（契约权威 {@code EvidenceAssessmentService#assess}，召回在其前置）。
     *
     * <p>三态互斥是硬口径（契约注释原话）：{@code NO_HIT}／{@code NO_USABLE_CONTEXT}／
     * {@code EVIDENCE_CONFLICT} 分别对应零召回、召回但不足、召回但互相打架。
     * <b>禁把零命中改写成检索失败</b>（那会把可重跑的读侧问题伪装成上游故障），
     * 也禁把冲突择一洗白成可用证据。</p>
     */
    private Decision retrieve(MainlineRequest request, MainlineState state) {
        if (!request.retrieveEnabled()) {
            /* 未开启引用检索＝无据直答轨：本步零召回（retrievalCalls 必须为 0），
               结论用 proceed 而非 failed——本轮答案随后由 EMIT 的直答轨给出，
               把它记成失败会让状态轴收口为 FAILED，与"已交付答案"矛盾。 */
            state.retrieved(List.of());
            return Decision.proceed(WorkflowVerdict.CLARIFY, WorkflowStage.NO_HIT);
        }
        List<RetrievedChunk> retrieved;
        try {
            retrieved = deps.retrievalService().retrieve(new RagRequest(request.latestMessage(),
                    deps.config().getEvidenceTopK(), null, null, null));
            state.nodeCall();
            state.retrievalCall();
        } catch (RuntimeException ex) {
            state.nodeCall();
            return retrievalFailure(ex);
        }
        state.retrieved(retrieved);
        if (retrieved.isEmpty()) {
            return Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.NO_HIT,
                    WorkflowFailureCode.NO_EVIDENCE);
        }
        EvidenceAssessment assessment = deps.evidenceAssessmentService().assess(retrieved, state.facts());
        state.nodeCall();
        state.evidence(assessment);
        AssembledContext assembled = deps.assemblyService().assemble(retrieved);
        state.nodeCall();
        state.assembled(assembled);

        if (assessment.decision() == RagDecision.CONFLICT) {
            return Decision.failed(WorkflowVerdict.CONFLICT, WorkflowStage.EVIDENCE_CONFLICT,
                    WorkflowFailureCode.EVIDENCE_CONFLICT);
        }
        if (assessment.decision() == RagDecision.REFUSE || !assembled.usable()) {
            return Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.NO_USABLE_CONTEXT,
                    WorkflowFailureCode.INSUFFICIENT_EVIDENCE);
        }
        if (assessment.decision() == RagDecision.CLARIFY) {
            return Decision.proceed(WorkflowVerdict.CLARIFY, WorkflowStage.TOOL_OK);
        }
        return Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
    }

    /**
     * N5 风险判断（契约权威 {@code ToolCatalog#get}，经 {@code WorkflowRiskAdvisory} 只读投影）。
     *
     * <p>本节点只回答一件事：本次链路想用的工具名，其<b>契约声明</b>是否允许。
     * 它不构成放行凭据——{@link RiskAssessView#advisoryOnly()} 由 record 构造器锁死
     * {@code true}，真实调用仍须过 {@code ToolInvokeService#invoke} 的 G1–G4。
     * 正因"判错也不致命"，它才允许被放进固定主链（任务书 R4）。</p>
     */
    private Decision riskGate(MainlineState state) {
        String toolName = deps.config().getGateToolName();
        if (deps.riskAdvisory() == null) {
            // 工具域未部署（app.tool.enabled=false）：无契约声明可核验，本节点判「不适用」。
            // 不记 catalogLookup——该计数轴的语义是「查过一次在册契约」，没查就不能计。
            state.nodeCall();
            LOG.warn("N5 风险档核验不适用：工具域未启用（app.tool.enabled=false），本次链路不含工具调用");
            return Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
        }
        RiskAssessView view;
        try {
            view = deps.riskAdvisory().advise(toolName);
            state.nodeCall();
            state.catalogLookup();
        } catch (RuntimeException ex) {
            state.nodeCall();
            return Decision.failed(WorkflowVerdict.DENIED, WorkflowStage.TOOL_ERROR,
                    WorkflowFailureCode.TOOL_UPSTREAM_ERROR);
        }
        if (!view.registered()) {
            return Decision.failed(WorkflowVerdict.DENIED, WorkflowStage.UNSUPPORTED,
                    WorkflowFailureCode.TOOL_ARGS_INVALID);
        }
        if (LEDGER_SIDE_EFFECT.equals(view.sideEffect()) && !view.writeAdmitted()) {
            return Decision.failed(WorkflowVerdict.DENIED, WorkflowStage.DENIED,
                    WorkflowFailureCode.TOOL_SIDE_EFFECT_FORBIDDEN);
        }
        return Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
    }

    /**
     * N6 回答产出（契约权威 {@code GenerationService#generate}）。
     *
     * <p>四条轨在此分叉，判定顺序固定为 <b>澄清 → 无证据受控 → 预算闸 → 生成</b>：
     * 前两轨零模型调用，只有第四轨才真的调模型。这就是"生成调用计数可被断言成
     * 0 或 1"的结构性原因，也是空检索臂必须排在超时臂之前判定的原因
     * （否则无据请求会白烧一次模型，DEC-07 甲 的"零外呼"就不成立）。</p>
     */
    private Decision emit(MainlineRequest request, MainlineState state,
                          long chainStart, long stepStart) {
        EquipmentClarificationPolicy.Assessment assessment = state.clarification();
        if (assessment != null && assessment.required() && state.clarificationAnswer() != null) {
            state.answer(state.clarificationAnswer());
            /* mode/rules 与 model/deterministic-equipment-rules 的分工照抄前代 chatLocked:108：
               mode 是"轨道名"，model 是"该轨道的伪模型位"，两者不可互换。 */
            state.mode(MODE_RULES);
            state.model(WorkflowClarificationText.CLARIFY_MODEL_MARKER);
            state.mocked(Boolean.TRUE);
            state.citations(List.of());
            return Decision.proceed(WorkflowVerdict.CLARIFY, WorkflowStage.ANSWERED);
        }
        if (state.assembled() == null || !state.assembled().usable()) {
            /* 分轨点（唯一一处）：未开启检索＝无据直答轨（既有生产行为，异常可见故能落超时口径）；
               开启检索但无可用上下文＝受控返回（零模型调用）。 */
            if (!request.retrieveEnabled()) {
                return directAnswer(request, state);
            }
            state.answer(WorkflowClarificationText.buildNoEvidenceAnswer(
                    MainlineOutcome.REFUSED_NO_EVIDENCE));
            state.mode(MODE_RAG);
            state.mocked(Boolean.FALSE);
            state.citations(List.of());
            return Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.NO_USABLE_CONTEXT,
                    /* 码位取 EMIT 在册集内的 TOOL_DATA_UNAVAILABLE：NO_EVIDENCE／INSUFFICIENT_EVIDENCE
                       属检索段（RETRIEVE）的失败集，写在 EMIT 会被 WorkflowEngine 的
                       WF_INVARIANT_CODE_OFF_CONTRACT 直接拒——本代实装逼出的口径修正。 */
                    WorkflowFailureCode.TOOL_DATA_UNAVAILABLE);
        }
        long consumedMillis = Math.max(0L, (stepStart - chainStart) / 1_000_000L);
        long budget = deps.config().getStepDeadlineMillis();
        if (consumedMillis >= budget) {
            state.answer(WorkflowClarificationText.buildNoEvidenceAnswer(
                    MainlineOutcome.REFUSED_GENERATION_TIMEOUT));
            state.mode(MODE_RAG);
            state.mocked(Boolean.FALSE);
            state.citations(List.of());
            return Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.TIMEOUT,
                    WorkflowFailureCode.MODEL_TIMEOUT);
        }
        GenerationOutcome outcome;
        try {
            outcome = deps.generationService().generate(state.assembled(), request.latestMessage());
            state.nodeCall();
            state.modelCall();
        } catch (RuntimeException ex) {
            state.nodeCall();
            state.modelCall();
            return Decision.failed(WorkflowVerdict.REFUSE,
                    isTimeout(ex) ? WorkflowStage.TIMEOUT : WorkflowStage.TOOL_ERROR,
                    isTimeout(ex) ? WorkflowFailureCode.MODEL_TIMEOUT
                            : WorkflowFailureCode.TOOL_UPSTREAM_ERROR);
        }
        if (outcome == null || outcome.failed()) {
            state.mode(MODE_RAG);
            state.mocked(Boolean.TRUE);
            state.citations(List.of());
            return Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.GENERATION_FAILED,
                    WorkflowFailureCode.GENERATION_VALIDATION_FAILED);
        }
        state.answer(outcome.content());
        state.mode(MODE_RAG);
        state.model(outcome.model());
        state.mocked(Boolean.valueOf(outcome.mocked()));
        state.citations(outcome.citedSources());
        return answerDecision(request, state);
    }

    /**
     * 无据直答轨（未开启引用检索时的既有生产行为）。
     *
     * <p>为什么必须有这条轨（实测结论，见 {@code MainlineDependencies} 类注释）：
     * {@code GenerationService} 的第一道闸是 {@code AssembledContext#usable}，
     * 它结构上无法回答"无上下文的普通提问"。而 {@code /api/equipment/chat} 的
     * {@code retrieveEnabled} 默认就是 {@code false}，若主链只有生成轨，
     * 默认配置下的设备对话会全部退化为"未检索到资料"。</p>
     *
     * <p>本轨的响应四轴（{@code mode}/{@code model}/{@code mocked}/{@code citations}）
     * 逐字取既有 {@code AiChatResult}，因此前代 {@code chatLocked} 的响应面在此保持不变；
     * 且本轨异常<b>不被吞</b>（与 {@code GenerationService} 内部 catch 相反），
     * 所以"模型超时"这一负向在本轨上可按真件异常口径断言。</p>
     */
    private Decision directAnswer(MainlineRequest request, MainlineState state) {
        if (state.prepared() == null || state.prepared().invocation() == null) {
            state.answer(WorkflowClarificationText.buildNoEvidenceAnswer(
                    MainlineOutcome.UPSTREAM_UNAVAILABLE));
            state.mode(MODE_RAG);
            state.mocked(Boolean.FALSE);
            state.citations(List.of());
            return Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.TOOL_ERROR,
                    WorkflowFailureCode.TOOL_UPSTREAM_ERROR);
        }
        KnowledgeChatOrchestrator.SyncOutcome outcome;
        try {
            outcome = deps.orchestrator().chat(state.prepared().invocation(),
                    ThinkingSettings.legacyDefault(), false);
            state.nodeCall();
            state.modelCall();
        } catch (RuntimeException ex) {
            state.nodeCall();
            state.modelCall();
            return Decision.failed(WorkflowVerdict.REFUSE,
                    isTimeout(ex) ? WorkflowStage.TIMEOUT : WorkflowStage.TOOL_ERROR,
                    isTimeout(ex) ? WorkflowFailureCode.MODEL_TIMEOUT
                            : WorkflowFailureCode.TOOL_UPSTREAM_ERROR);
        }
        if (outcome == null || outcome.result() == null) {
            state.mode(MODE_RAG);
            state.mocked(Boolean.TRUE);
            state.citations(List.of());
            return Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.GENERATION_FAILED,
                    WorkflowFailureCode.GENERATION_VALIDATION_FAILED);
        }
        state.answer(outcome.result().content());
        state.mode(outcome.result().mode());
        state.model(outcome.result().model());
        state.mocked(Boolean.valueOf(outcome.result().mocked()));
        state.citations(outcome.citations());
        return answerDecision(request, state);
    }

    /** 两轨共用的收口判定：是否转工单轨（唯一一处草稿轨分支，禁在两轨各写一遍）。 */
    private Decision answerDecision(MainlineRequest request, MainlineState state) {
        if (request.draftRequested() && deps.config().isDraftTrackEnabled()) {
            state.draftProduced(true);
            return Decision.proceed(WorkflowVerdict.DEFER_TO_HUMAN, WorkflowStage.PENDING_APPROVAL);
        }
        return Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.ANSWERED);
    }

    /**
     * N7 人工审批节点（本代零写面）。
     *
     * <p>按 {@code WorkflowContracts.APPROVAL} 的在册口径「工作流只能等待与回显，
     * 不得自动批准」，本节点结论恒为 {@code PENDING_APPROVAL} 且零真件调用——
     * 审批动作留给 {@code TicketApprovalService#approve} 的 API 入口，那是另一条链的射程。
     * {@code ML-10} 用 {@code nodeCalls} 增量与"依赖清单无该类型"两条判据钉死这条承诺。</p>
     */
    private Decision approval(MainlineState state) {
        return Decision.proceed(WorkflowVerdict.DEFER_TO_HUMAN, WorkflowStage.PENDING_APPROVAL);
    }

    /**
     * N8 审计落账（唯一 fail-closed 节点；契约权威 {@code ToolCallLedger#write}）。
     *
     * <p>两笔账在此收口，不可跳过性不同：① 轮次终态（{@code completeTurn}/{@code failTurn}）
     * 失败<b>不</b>推翻业务结论——它已由 N3 的会话语义负责，前代 {@code chatLocked} 的 catch
     * 块同样是"记失败再上抛"；② 审计台账写失败<b>必须</b>让整链判
     * {@code APPROVAL_AUDIT_UNAVAILABLE}，因为账没了就等于这次执行没有发生过（R5）。</p>
     */
    private Decision audit(MainlineRequest request, MainlineState state, List<Decision> previous) {
        WorkflowFailureCode businessFailure = lastBusinessFailure(previous);
        try {
            closeTurn(state, businessFailure);
        } catch (RuntimeException ex) {
            LOG.warn("ML_TURN_CLOSE_BEST_EFFORT: run={} 轮次收口失败（类型={}），不影响业务结论",
                    request.runId(), ex.getClass().getSimpleName());
        }
        if (deps.ledger() == null) {
            // 工具域未部署：文件台账位缺席。行侧账（two_mainline_step）与状态轴已在本节点前逐步写入，
            // 「这次执行发生过」仍有账可查，故不构成 fail-closed 的 AUDIT_UNAVAILABLE。
            state.nodeCall();
            LOG.warn("N8 文件台账未装配（app.tool.enabled=false），本轮仅行侧账与状态轴留痕：run={}",
                    request.runId());
            return Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
        }
        try {
            boolean written = deps.ledger().write(buildLedgerEntry(request, state, businessFailure));
            state.nodeCall();
            state.ledgerWrite();
            if (!written) {
                return Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.TOOL_ERROR,
                        WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE);
            }
            return Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
        } catch (RuntimeException ex) {
            state.nodeCall();
            return Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.TOOL_ERROR,
                    WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE);
        }
    }

    // ========================================================================
    // 两面账（DEC-06 乙 ＋ DEC-14 乙）
    // ========================================================================

    /** 步骤台账笔（best-effort；开关关或写失败都不改变业务结论）。 */
    private void appendLedgerRow(MainlineRequest request, MainlineState state,
                                 MainlineStepRecord record, LocalDateTime startedAt,
                                 LocalDateTime finishedAt) {
        if (!deps.config().isStepLedgerEnabled() || deps.stepRepository() == null) {
            return;
        }
        MainlineStepPO po = new MainlineStepPO();
        po.setRunId(request.runId());
        po.setTenantId(tenantOf(request, state));
        po.setSessionId(request.sessionId());
        po.setTraceId(request.traceId());
        po.setStepSeq(record.seq());
        po.setNodeCode(record.node().code());
        po.setPhaseCode(record.phase().code());
        po.setStageCode(record.stage() == null ? "" : record.stage().code());
        po.setVerdictCode(record.verdict() == null ? "" : record.verdict().code());
        po.setFailureCode(record.failureCodeOrEmpty());
        po.setInputChars(request.inputChars());
        po.setStartedAt(startedAt);
        po.setFinishedAt(finishedAt);
        try {
            deps.stepRepository().append(po);
            state.ledgerWrite();
        } catch (RuntimeException ex) {
            state.ledgerFailure();
            LOG.warn("ML_LEDGER_BEST_EFFORT: run={} seq={} 落账失败（类型={}），业务结论不变",
                    request.runId(), record.seq(), ex.getClass().getSimpleName());
        }
    }

    /**
     * 状态轴推进（每步一次，事件键与 CAS 条件全部沿用 D65 的单源实现）。
     *
     * <p>本件用 {@link WorkflowStateMachine} 而不是自己拼 {@link WorkflowStatePO}：
     * 合法性判定（{@code WorkflowStateTransitions.assertLegal}）、终态闸、幂等键、
     * 步序与版本前进都已在 D65 收口。若这里再写一套"简单版推进"，就出现第二套状态语义——
     * 恰好违背本代主题。</p>
     *
     * <p><b>中间步为何不落终态</b>：{@code WorkflowRunState} 的终态行拒绝一切后续事件，
     * 中途落 {@code FAILED} 会让收口必抛。因此中间步只走
     * {@code RUNNING}/{@code WAITING_INPUT}/{@code WAITING_APPROVAL}，
     * 只有 AUDIT 步落 {@code SUCCEEDED}/{@code FAILED}；又因首步需要
     * {@code open}＋{@code apply} 两笔，故 {@code stateAxisWrites == chainLength}。</p>
     */
    private void advanceStateAxis(MainlineRequest request, MainlineState state,
                                 WorkflowStatePO[] cursor, WorkflowFailureCode chainFailure,
                                 WorkflowNode node, Decision decision, MainlineClock clock) {
        if (!deps.config().isStateAxisEnabled() || deps.stateRepository() == null) {
            return;
        }
        try {
            LocalDateTime now = clock.now();
            if (cursor[0] == null) {
                if (!WorkflowStateEventPolicy.RUN_ID_PATTERN.matcher(request.runId()).matches()) {
                    /* 台账笔允许任意 runId，状态笔必须过 WFS 形态：两表口径不同是 D65 的在册事实，
                       本件在此显式收口，禁把非法 runId 塞进状态表让 D65 的守卫背锅。 */
                    state.stateAxisSkip();
                    LOG.warn("ML_STATE_AXIS_SKIP: run={} 不符 WFS 形态，状态轴本步跳过（台账轴不受影响）",
                            request.runId());
                    return;
                }
                cursor[0] = openStateAxis(request, state, now);
                state.stateAxisWrite();
                applyStep(request, state, cursor, node, WorkflowRunState.RUNNING, null, chainFailure, now);
                return;
            }
            WorkflowStatePO current = cursor[0];
            WorkflowRunState from = WorkflowRunState.of(current.getState());
            WorkflowRunState target = targetState(node, decision, chainFailure);
            if (target == from && from != WorkflowRunState.RUNNING) {
                /* RUNNING 自环在册合法（且 Recorder 要求沿 EDGES 前进，本链恒满足），
                   因此"执行态没变"仍要落一笔账——这是 stateAxisWrites == chainLength 的前提。
                   而 WAITING_* 无自环边，硬写必抛，故只在等待态原地不动时跳过。 */
                state.stateAxisSkip();
                return;
            }
            applyStep(request, state, cursor, node, target, decision, chainFailure, now);
        } catch (RuntimeException ex) {
            state.stateAxisFailure();
            LOG.warn("ML_STATE_AXIS_BEST_EFFORT: run={} node={} 联动失败（类型={}），业务结论不变",
                    request.runId(), node.code(), ex.getClass().getSimpleName());
        }
    }

    /** 状态轴单笔推进（事件键与 CAS 条件全部由在册 {@code keyOf}／{@code advanceCas} 决定）。 */
    private void applyStep(MainlineRequest request, MainlineState state, WorkflowStatePO[] cursor,
                           WorkflowNode node, WorkflowRunState target, Decision decision,
                           WorkflowFailureCode chainFailure, LocalDateTime now) {
        WorkflowStatePO current = cursor[0];
        WorkflowRunState from = WorkflowRunState.of(current.getState());
        String eventKey = WorkflowStateEventPolicy.keyOf(current.getTenantId(), request.runId(),
                from, target, node.code(), current.getStepSeq() + 1);
        WorkflowStateMachine.Outcome outcome = WorkflowStateMachine.apply(current, target, node,
                eventKey, axisFailureCode(decision, chainFailure), summaryFor(node, target),
                current.getVersion(), now);
        if (!deps.stateRepository().advanceCas(outcome.row(), current.getVersion())) {
            state.stateAxisFailure();
            LOG.warn("ML_STATE_AXIS_CAS_LOST: run={} node={} CAS 判负（D65 DEC-06 不重试口径）",
                    request.runId(), node.code());
            return;
        }
        cursor[0] = outcome.row();
        state.stateAxisWrite();
    }

    /** 建状态行（首步 {@code open}，节点固定 AUTHZ＝{@code initial} 的在册要求）。 */
    private WorkflowStatePO openStateAxis(MainlineRequest request, MainlineState state,
                                          LocalDateTime now) {
        String runId = request.runId();
        String tenantId = tenantOf(request, state);
        WorkflowStatePO row = WorkflowStateMachine.open(runId, tenantId, userOf(request, state),
                request.sessionId(), WorkflowStateRecorder.NO_FAILURE, WorkflowNode.AUTHZ,
                request.traceId(), WorkflowStateEventPolicy.keyOf(tenantId, runId,
                        WorkflowRunState.CREATED, WorkflowRunState.CREATED,
                        WorkflowNode.AUTHZ.code(), WorkflowStateRecorder.INITIAL_STEP),
                now).row();
        deps.stateRepository().insert(row);
        return row;
    }

    /**
     * 落账用的租户位：优先 {@code AUTHZ} 解析出的 {@link AuthContext}，退回入参位。
     *
     * <p>入口侧（{@code /api/equipment/chat}）在鉴权前拿不到租户——{@code owner} 是历史归属串而非
     * 租户号。因此 {@code MainlineRequest.tenantId} 允许为空串，真正的租户值由 N1 的权威
     * {@code AccessGuard#require} 提供。把"入参租户"当唯一来源会让台账与状态行写成空租户，
     * 破坏 DEC-14 乙 要求的按租户可核对性；反之若让入参覆盖权威值，等于允许调用方
     * 伪造归因位。故顺序固定为「权威优先、入参兜底」。身份缺失时（N1 之前即失败）两笔账
     * 的租户位为空串——{@code two_mainline_step.tenant_id} 允许空串，前代 {@code WFN} 系列
     * 对身份列的"禁含竖线"约束在这里以 {@link #identityOrEmpty} 承接。</p>
     */
    private static String tenantOf(MainlineRequest request, MainlineState state) {
        AuthContext principal = state.principal();
        return principal != null && principal.tenantId() != null && !principal.tenantId().isBlank()
                ? identityOrEmpty(principal.tenantId()) : identityOrEmpty(request.tenantId());
    }

    /** 落账用的用户位（同上，权威优先）。 */
    private static String userOf(MainlineRequest request, MainlineState state) {
        AuthContext principal = state.principal();
        return principal != null && principal.userId() != null && !principal.userId().isBlank()
                ? identityOrEmpty(principal.userId()) : identityOrEmpty(request.userId());
    }

    /** 身份位无法归因时的固定哨兵（D65 的在册口径是"身份列不可为空"）。 */
    public static final String UNATTRIBUTED = "UNATTRIBUTED";

    /**
     * 身份列消毒：去竖线（{@code WorkflowStateRecorder.requireIdentity} 的在册约束），
     * 并把空值归一成哨兵。
     *
     * <p>哨兵不是"编造一个租户"：越权臂是唯一拿不到租户的臂（身份解析本身就失败了），
     * 而 D65 拒空身份。若让空串直传，效果是这一臂的状态行与步骤行<b>静默消失</b>——
     * 账面看像"没发生过"，正是 R5 要防的形态。写哨兵让"无法归因"成为一条可查询事实，
     * 也让测试工装与生产入口在同一身份形状上得到同一链长（否则工装非空、生产为空，
     * 判据会随部署开关漂移）。</p>
     */
    private static String identityOrEmpty(String raw) {
        String cleaned = raw == null ? "" : raw.replace("|", "");
        return cleaned.isBlank() ? UNATTRIBUTED : cleaned;
    }

    /**
     * 节点→目标状态（与 {@code WorkflowRunState} 的在册语义逐条对齐；终态只在 AUDIT 落）。
     *
     * <p><b>受控拒答落 SUCCEEDED 而非 FAILED（本代口径，登记 §16）</b>：
     * 执行态轴回答的是"链路有没有按设计跑完并收口"，业务结论轴（{@code outcome}／
     * 台账行的 {@code failure_code}）回答的才是"这一轮给用户的答案是什么性质"。
     * 越权拒答、证据不足、生成超时都是主链<b>按设计交付</b>的受控结论——若一律记 FAILED，
     * 运维看板会把"正常的拒答"和"审计没落账"混成同一类，而后者才是真正需要报警的
     * （R5：账没了等于这次执行没发生过）。因此只有 {@code AUDIT} 步自身失败才判 FAILED；
     * 业务失败码仍写进状态行的 {@code error_code}，可核对性不丢。</p>
     *
     * <p>判据<b>只看 stage 不看 verdict</b>：无证据直答轨在 {@code RETRIEVE} 用
     * {@code CLARIFY} 走在册的 {@code RETRIEVE→EMIT} 边，但那条边不代表"在等用户补信息"；
     * 真正的等待位是 {@code WorkflowStage.CLARIFY_REQUIRED}（只在 {@code CLASSIFY} 出现）。</p>
     */
    private static WorkflowRunState targetState(WorkflowNode node, Decision decision,
                                               WorkflowFailureCode chainFailure) {
        if (node == WorkflowNode.AUDIT) {
            return decision.failureCode() != null
                    ? WorkflowRunState.FAILED : WorkflowRunState.SUCCEEDED;
        }
        if (decision.stage() == WorkflowStage.PENDING_APPROVAL) {
            return WorkflowRunState.WAITING_APPROVAL;
        }
        if (decision.stage() == WorkflowStage.CLARIFY_REQUIRED) {
            return WorkflowRunState.WAITING_INPUT;
        }
        return WorkflowRunState.RUNNING;
    }

    /** 状态行的 {@code error_code} 取值（终态 FAILED 必须非空，否则 D65 的 apply 直接拒）。 */
    private static WorkflowFailureCode axisFailureCode(Decision decision,
                                                       WorkflowFailureCode chainFailure) {
        if (chainFailure == WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE) {
            return WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE;
        }
        if (decision != null && decision.failureCode() != null) {
            return decision.failureCode();
        }
        return chainFailure;
    }

    /** 状态轴摘要（固定话术＋轴值，零原文；超长与敏感串由 D65 侧 512 截断＋脱敏兜底）。 */
    private static String summaryFor(WorkflowNode node, WorkflowRunState target) {
        return "主链推进至节点 " + node.code() + "，执行态 " + target.code();
    }

    /** 轮次终态（N8 收口；把前代 {@code chatLocked} 的收口账并入主链，差异登记 §16）。 */
    private void closeTurn(MainlineState state, WorkflowFailureCode businessFailure) {
        if (state.prepared() == null || state.prepared().turn() == null) {
            return;
        }
        RoleConversationService.PreparedConversation prepared = state.prepared();
        if (businessFailure == null) {
            deps.historyService().completeTurn(prepared.turn(),
                    state.answer() == null ? "" : state.answer(),
                    state.model() == null ? WorkflowStateRecorder.NO_FAILURE : state.model());
            state.nodeCall();
            state.turnCompleted();
            return;
        }
        deps.historyService().failTurn(prepared.turn(), businessFailure.code(), "主链收口为受控返回");
        state.nodeCall();
        state.turnFailed();
    }

    // ========================================================================
    // 辅助
    // ========================================================================

    private MainlineResult assemble(MainlineState state, List<MainlineStepRecord> steps,
                                    RunResult result) {
        Set<MainlinePhase> folded = new LinkedHashSet<>();
        for (MainlineStepRecord step : steps) {
            folded.add(step.phase());
        }
        List<MainlinePhase> phases = Collections.unmodifiableList(new ArrayList<>(folded));
        /* 结果轴必须以审计轴为上限：{@code WorkflowEngine.RunResult} 的 business* 三兄弟
           刻意排除 AUDIT 步（业务结论与收口结论分轴），直接照抄会把"账没落成"的链报成
           ANSWERED——那正是 R5 要防的事。故 AUDIT 一旦带失败码，结果轴改判
           AUDIT_UNAVAILABLE；业务码仍留在步骤台账行与状态行上可核对。 */
        WorkflowFailureCode auditCode = null;
        for (MainlineStepRecord step : steps) {
            if (step.node() == WorkflowNode.AUDIT && step.failureCode() != null) {
                auditCode = step.failureCode();
            }
        }
        return new MainlineResult(state.request().runId(), steps, phases,
                MainlineOutcome.of(result.businessStage(), result.businessVerdict(),
                        auditCode == null ? result.businessFailureCode() : auditCode),
                result.businessVerdict(), result.businessStage(), result.businessFailureCode(),
                result.audited(), state);
    }

    /** 富化请求：事实/缺失项/不确定说明按模板<b>声明过的</b>变量位注入（对齐前代 {@code enrichedRequest}）。 */
    private ChatRequest enrich(MainlineRequest request, PromptTemplateEntity template,
                               MainlineState state) {
        ChatRequest target = new ChatRequest();
        target.setMessage(request.latestMessage());
        target.setScene(request.scene());
        target.setSessionId(request.sessionId().isEmpty() ? null : request.sessionId());
        target.setThinkingEnabled(Boolean.FALSE);
        target.setShowReasoning(Boolean.FALSE);
        target.setRetrieveEnabled(Boolean.valueOf(request.retrieveEnabled()));

        Set<String> declared = template.getVariables() == null ? Set.of()
                : template.getVariables().stream().map(TemplateVariable::name)
                        .collect(Collectors.toSet());
        Map<String, Object> variables = new HashMap<>();
        EquipmentFacts facts = state.facts();
        EquipmentClarificationPolicy.Assessment assessment = state.clarification();
        if (facts != null && assessment != null) {
            putIfDeclared(declared, variables, "known_information",
                    WorkflowClarificationText.knownInformation(facts));
            putIfDeclared(declared, variables, "missing_information",
                    WorkflowClarificationText.missingInformation(assessment));
            putIfDeclared(declared, variables, "uncertainty_note", assessment.uncertaintyNote());
        }
        target.setVariables(variables);
        return target;
    }

    private static void putIfDeclared(Set<String> declared, Map<String, Object> target,
                                      String name, String value) {
        if (declared.contains(name)) {
            target.put(name, value);
        }
    }

    /** 是否有可分类信号：任一消息含字母或数字（纯标点/空白不构成意图，见 {@link #classify} 注释）。 */
    private static boolean hasClassifiableSignal(List<String> messages) {
        for (String message : messages) {
            if (message == null) {
                continue;
            }
            for (int i = 0; i < message.length(); i++) {
                if (Character.isLetterOrDigit(message.charAt(i))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 检索侧失败归类：超时落 {@code TIMEOUT/TOOL_TIMEOUT}，其余落 {@code RETRIEVAL_FAILED/TOOL_UPSTREAM_ERROR}。 */
    private Decision retrievalFailure(RuntimeException ex) {
        return isTimeout(ex)
                ? Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.TIMEOUT,
                        WorkflowFailureCode.TOOL_TIMEOUT)
                : Decision.failed(WorkflowVerdict.REFUSE, WorkflowStage.RETRIEVAL_FAILED,
                        WorkflowFailureCode.TOOL_UPSTREAM_ERROR);
    }

    /**
     * 超时判定复用在册 {@code ModelFailureClassifier}。
     *
     * <p>不自写 {@code instanceof SocketTimeoutException}：本仓已有权威分类器，其
     * {@code READ_TIMEOUT}/{@code DEADLINE_EXCEEDED} 就是"超时"的在册词面。自写判据等于
     * 造第二套超时口径，与本仓 {@code McpSurfaceNoSecondLogicTest} 的同一条纪律冲突。</p>
     */
    private boolean isTimeout(Throwable ex) {
        ModelFailure failure = deps.failureClassifier().classify(ex);
        return failure.category() == ModelFailureCategory.READ_TIMEOUT
                || failure.category() == ModelFailureCategory.DEADLINE_EXCEEDED;
    }

    private static WorkflowVerdict lastVerdict(List<Decision> decisions) {
        return decisions.isEmpty() ? null : decisions.get(decisions.size() - 1).verdict();
    }

    /** 链上业务失败码＝除 AUDIT 自身收口失败之外的最后一条失败决策码。 */
    private static WorkflowFailureCode lastBusinessFailure(List<Decision> decisions) {
        WorkflowFailureCode hit = null;
        for (Decision decision : decisions) {
            if (decision.failed() && decision.failureCode() != WorkflowFailureCode.APPROVAL_AUDIT_UNAVAILABLE) {
                hit = decision.failureCode();
            }
        }
        return hit;
    }

    /** 审计台账行（21 列全取在册事实；零凭据、零原文，{@code argsSha256} 哈希的是标识串）。 */
    private ToolCallLedgerEntry buildLedgerEntry(MainlineRequest request, MainlineState state,
                                                 WorkflowFailureCode businessFailure) {
        LocalDateTime now = deps.clock().now();
        AuthContext principal = state.principal();
        return new ToolCallLedgerEntry(
                now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                AUDIT_ACTION,
                deps.catalog().catalogVersion(),
                LEDGER_RISK_LEVEL,
                LEDGER_SIDE_EFFECT,
                userOf(request, state),
                tenantOf(request, state),
                principal == null ? AuthContext.ROLE_USER : principal.role(),
                AUDIT_ACTION,
                "run:" + request.runId(),
                request.runId(),
                request.traceId(),
                ToolCallLedger.sha256Hex(request.runId() + "|" + request.traceId()),
                3,
                "ALLOW",
                businessFailure == null ? "ANSWERED" : "REFUSED",
                businessFailure == null ? MybatisMainlineStepRepository.NO_FAILURE
                        : businessFailure.code(),
                state.citations().size(),
                0,
                (int) Math.min(Integer.MAX_VALUE, deps.config().getStepDeadlineMillis()),
                false);
    }

    /** 依赖清单视图（装配自检与交付物②的表体现算用，禁业务代码经此写状态）。 */
    public MainlineDependencies dependencies() {
        return deps;
    }

    /** 配置视图。 */
    public MainlineConfig config() {
        return deps.config();
    }

    /** 在册依赖位数（现算，禁写死）。 */
    public static int dependencySize() {
        return MainlineDependencies.size();
    }

    /** 契约登记数（现算，构造自检的同一口径）。 */
    public static int contractSize() {
        return WorkflowContracts.all().size();
    }

    /** 供入口侧取引用（禁本件之外的调用方改状态槽位）。 */
    static List<CitationDto> citationsOf(MainlineState state) {
        return state.citations();
    }
}
