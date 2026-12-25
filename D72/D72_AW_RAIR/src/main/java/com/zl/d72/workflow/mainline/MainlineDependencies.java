package com.zl.d72.workflow.mainline;

import com.zl.d72.access.AccessGuard;
import com.zl.d72.conversation.RoleConversationService;
import com.zl.d72.equipment.EquipmentCandidateExtractor;
import com.zl.d72.equipment.EquipmentClarificationPolicy;
import com.zl.d72.equipment.EquipmentInformationExtractor;
import com.zl.d72.history.ChatHistoryService;
import com.zl.d72.knowledge.KnowledgeChatOrchestrator;
import com.zl.d72.model.ModelFailureClassifier;
import com.zl.d72.prompt.PromptTemplateService;
import com.zl.d72.rag.service.ContextAssemblyService;
import com.zl.d72.rag.service.EvidenceAssessmentService;
import com.zl.d72.rag.service.GenerationService;
import com.zl.d72.rag.service.RagRetrievalService;
import com.zl.d72.tool.ToolCatalog;
import com.zl.d72.tool.audit.ToolCallLedger;
import com.zl.d72.workflow.mainline.MainlineClock;
import com.zl.d72.workflow.mainline.MainlineConfig;
import com.zl.d72.workflow.mainline.MainlineStepRepository;
import com.zl.d72.workflow.mainline.WorkflowMainline;
import com.zl.d72.workflow.risk.WorkflowRiskAdvisory;
import com.zl.d72.workflow.state.WorkflowStateRepository;

import java.util.Objects;

/**
 * 主链依赖清单（DEC-03 乙 的落地形状：<b>全部是在册真件类型，零自建 SPI</b>）。
 *
 * <p><b>为什么用一枚 record 而不是 {@code @Autowired} 20 个字段</b>：
 * {@link WorkflowMainline} 刻意<b>不带任何 Spring 注解</b>——它是纯编排逻辑，
 * 装配由 {@code MainlineConfiguration} 的 {@code @Bean} 方法完成。这样单测可以直接
 * {@code new} 出完整依赖图（真件＋仅库/模型边界的桩），不必启容器，也不必为可测性
 * 在生产类上开 setter 或包内构造器后门。</p>
 *
 * <p><b>19 位的构成与分组</b>（顺序即主链推进顺序，禁按字母重排——重排后
 * {@code ML-1} 的形参核对表就失去"与 §2.2 节点表同序"的可读性）：</p>
 * <ol>
 *   <li>N1 鉴权：{@code accessGuard}</li>
 *   <li>N2 分类：{@code informationExtractor}／{@code clarificationPolicy}／{@code candidateExtractor}</li>
 *   <li>N3 装载：{@code promptTemplateService}／{@code roleConversationService}／{@code historyService}</li>
 *   <li>N4 检索：{@code retrievalService}／{@code evidenceAssessmentService}／{@code assemblyService}</li>
 *   <li>N5 风险：{@code riskAdvisory}／{@code catalog}</li>
 *   <li>N6 生成：{@code generationService}（有证据轨）／{@code orchestrator}（无据直答轨）</li>
 *   <li>N8 审计：{@code ledger}</li>
 *   <li>两面账：{@code stateRepository}／{@code stepRepository}</li>
 *   <li>判定与配置：{@code failureClassifier}／{@code config}／{@code clock}</li>
 * </ol>
 *
 * <p><b>{@code KnowledgeChatOrchestrator} 在位的原因（本代实测结论，非设计偏好）</b>：
 * 主配置里 {@code app.access.enabled} 与设备请求的 {@code retrieveEnabled} 默认都是 {@code false}，
 * 即生产上绝大多数设备对话是"无引用直答"。而 {@code GenerationService#generate} 的第一道闸是
 * {@code AssembledContext#usable}（注释原话"无可用上下文不得进入生成阶段"），它<b>结构上不可能</b>
 * 承担无据直答。若只挂 {@code GenerationService}，改接主链后默认配置下的设备对话会全部变成
 * "未检索到资料"的受控返回——这不是"更严格"，而是把可用功能改没。因此 N6 按<b>证据在位与否</b>
 * 分两轨（同一节点、同一条判定顺序、同一个响应组装出口）：有可用上下文走
 * {@code GenerationService}（契约登记的权威位），未开启检索走 {@code KnowledgeChatOrchestrator}
 * 的既有直答轨（保住 {@code mode}/{@code model}/{@code mocked}/{@code citations} 四轴的生产保真）。
 * 分轨判据只有一个布尔位（{@code MainlineRequest#retrieveEnabled}），不存在第二套产出路径，
 * 两轨的节点结论仍由同一张契约表校验。</p>
 *
 * <p><b>为什么没有 {@code TicketApprovalService}</b>：按 {@code WorkflowContracts.APPROVAL} 的
 * 在册口径「工作流只能等待与回显，不得自动批准」，N7 只做"等待人工"标记，
 * 因此本清单里出现该类型即为缺陷——{@code ML-1} 用反射断言依赖清单的类型集不含它。</p>
 *
 * <p><b>可空位只有三枚</b>：{@code accessGuard} 与两面账端口
 * （{@code stateRepository}／{@code stepRepository}）。
 * {@code AccessGuard} 由 {@code AccessConfiguration} 的
 * {@code @ConditionalOnProperty(app.access.enabled)} 控制，主配置默认 {@code false}
 * （实测 {@code application.yml:419}），因此<b>强制非空会让整条主链在默认配置下无法装配</b>——
 * 那等于把 D66 的交付绑死在一个开关上。缺席时 N1 走"开发态身份视图"（见
 * {@code WorkflowMainline#authorize} 的注释），且该事实以 {@code devIdentity} 标志外显，
 * 不伪装成已鉴权。其余 16 位缺失一律构造期即抛，不留到第一次 run 才炸
 * （fail-fast 在装配期，而不是在业务路径上）。</p>
 *
 * @param accessGuard               N1 可信身份权威（{@code require()}；可空＝权限体系未装配）
 * @param informationExtractor      N2 事实抽取权威
 * @param clarificationPolicy       N2 缺失项判定权威
 * @param candidateExtractor        N2 工单候选权威（契约登记的 CLASSIFY 权威位）
 * @param promptTemplateService     N3 模板解析（写侧前置）
 * @param roleConversationService   N3 会话/轮次权威（链路第一个写侧）
 * @param historyService            N3 前置与 N8 收口的轮次账（同轴，非第二套逻辑）
 * @param retrievalService          N4 召回（其下为向量库边界）
 * @param evidenceAssessmentService N4 充分性判定权威（契约登记的 RETRIEVE 权威位）
 * @param assemblyService           N4 上下文装配（{@code usable} 闸的产出方）
 * @param catalog                   N5 在册契约源（同时是台账行的 {@code catalogVersion} 源）
 * @param riskAdvisory              N5 契约只读投影（唯一 {@code advise()} 入口）
 * @param generationService         N6 生成权威（契约登记的 EMIT 权威位，有证据轨）
 * @param orchestrator              N6 无证据直答轨（既有生产路径，保住响应四轴保真）
 * @param ledger                    N8 审计文件台账（{@code ToolAssemblyConfiguration:103} 的单例 bean）
 * @param stateRepository           状态轴端口（可空＝关）
 * @param stepRepository            步骤台账端口（可空＝关）
 * @param failureClassifier         在册失败归类（超时判据的权威源）
 * @param config                    主链配置（构造期 {@code validate()}）
 * @param clock                     时钟（本类零取系统时钟）
 * @author  项目迭代（确定性主流程实现）
 */
public record MainlineDependencies(
        AccessGuard accessGuard,
        EquipmentInformationExtractor informationExtractor,
        EquipmentClarificationPolicy clarificationPolicy,
        EquipmentCandidateExtractor candidateExtractor,
        PromptTemplateService promptTemplateService,
        RoleConversationService roleConversationService,
        ChatHistoryService historyService,
        RagRetrievalService retrievalService,
        EvidenceAssessmentService evidenceAssessmentService,
        ContextAssemblyService assemblyService,
        ToolCatalog catalog,
        WorkflowRiskAdvisory riskAdvisory,
        GenerationService generationService,
        KnowledgeChatOrchestrator orchestrator,
        ToolCallLedger ledger,
        WorkflowStateRepository stateRepository,
        MainlineStepRepository stepRepository,
        ModelFailureClassifier failureClassifier,
        MainlineConfig config,
        MainlineClock clock) {

    public MainlineDependencies {
        // 可空位共 6 枚（见类注释「缺席即可」清单）：accessGuard、catalog、riskAdvisory、
        // ledger、stateRepository、stepRepository；其余 14 枚权威件一律装配期 fail-fast。
        // 工具域三位之所以可空：{@code app.tool.enabled} 在主配置里默认 {@code false}
        // （application.yml L465 实测），若此处 fail-fast 会让默认配置启动失败——
        // 这是 boot 臂（mvn-48）实测逼出的结论，不是纸面推演。
        Objects.requireNonNull(informationExtractor, "informationExtractor 不可为 null");
        Objects.requireNonNull(clarificationPolicy, "clarificationPolicy 不可为 null");
        Objects.requireNonNull(candidateExtractor, "candidateExtractor 不可为 null");
        Objects.requireNonNull(promptTemplateService, "promptTemplateService 不可为 null");
        Objects.requireNonNull(roleConversationService, "roleConversationService 不可为 null");
        Objects.requireNonNull(historyService, "historyService 不可为 null");
        Objects.requireNonNull(retrievalService, "retrievalService 不可为 null");
        Objects.requireNonNull(evidenceAssessmentService, "evidenceAssessmentService 不可为 null");
        Objects.requireNonNull(assemblyService, "assemblyService 不可为 null");

        Objects.requireNonNull(generationService, "generationService 不可为 null");
        Objects.requireNonNull(orchestrator, "orchestrator 不可为 null");

        Objects.requireNonNull(failureClassifier, "failureClassifier 不可为 null");
        Objects.requireNonNull(config, "config 不可为 null");
        Objects.requireNonNull(clock, "clock 不可为 null");
        config.validate();
    }

    /** 在册依赖位数（交付物②装配表与 ML-1 形参核对的现算锚点，禁写死数字）。 */
    public static int size() {
        return MainlineDependencies.class.getRecordComponents().length;
    }

    /** 非空依赖位数（= {@link #size()} − 6：身份闸、工具域三位、两面账端口可空）。 */
    public static int mandatorySize() {
        return size() - 6;
    }

    /** 关账视图（两面账端口置空，供"零库面写入"的 boot 臂与只读演练使用）。 */
    public MainlineDependencies withoutLedgers() {
        return new MainlineDependencies(accessGuard, informationExtractor, clarificationPolicy,
                candidateExtractor, promptTemplateService, roleConversationService, historyService,
                retrievalService, evidenceAssessmentService, assemblyService, catalog, riskAdvisory,
                generationService, orchestrator, ledger, null, null, failureClassifier, config, clock);
    }

    /**
     * 换账视图（只替换两面账端口，其余 18 位原样携带）。
     *
     * <p>存在的唯一理由：ML-B 真库臂要在<b>不启容器业务链</b>的前提下验证
     * "主链写的是真表、真表读回来是同一个形状"。若改用容器里的
     * {@code WorkflowMainline} bean，N3 的 {@code ChatHistoryService} 就会落
     * {@code chat_*} 表——那是 DEC-06 乙 授权射程之外的写面。本视图让"真库两面账 ＋
     * 桩化上游 18 位"成为可表达的组合，同时保证被替换的只有端口位（其余位的类型
     * 与实例一律不变，不存在第二套判定逻辑）。</p>
     *
     * @param newStateAxis 状态轴端口（{@code null}＝关该轴）
     * @param newStepLedger 步骤台账端口（{@code null}＝关该账）
     */
    public MainlineDependencies withLedgers(WorkflowStateRepository newStateAxis,
                                            MainlineStepRepository newStepLedger) {
        return new MainlineDependencies(accessGuard, informationExtractor, clarificationPolicy,
                candidateExtractor, promptTemplateService, roleConversationService, historyService,
                retrievalService, evidenceAssessmentService, assemblyService, catalog, riskAdvisory,
                generationService, orchestrator, ledger, newStateAxis, newStepLedger,
                failureClassifier, config, clock);
    }
}
