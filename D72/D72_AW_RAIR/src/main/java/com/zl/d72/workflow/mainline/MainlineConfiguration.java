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
import com.zl.d72.workflow.mainline.MainlineDependencies;
import com.zl.d72.workflow.mainline.MainlineStepRepository;
import com.zl.d72.workflow.mainline.WorkflowMainline;
import com.zl.d72.workflow.risk.WorkflowRiskAdvisory;
import com.zl.d72.workflow.state.WorkflowStateRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 主链装配（DEC-03 乙 的容器侧落点；本代唯一新增的 {@code @Configuration}）。
 *
 * <p><b>为什么主链类自身不带 Spring 注解而在此集中装配</b>：
 * {@link WorkflowMainline} 与 {@link MainlineDependencies} 是纯 Java 件，
 * 单测可以直接 {@code new} 出完整依赖图（DEC-03 乙 的核心收益）。若把 {@code @Service}
 * 写在编排类上，20 位依赖就要靠字段注入或巨型构造器由容器解析，
 * 单测要么启容器（慢且会连带真库面，与 DEC-07 甲 冲突），要么反射塞字段（脆且失真）。
 * 本仓既有先例同构：{@code WorkflowEngine} 注释里的"本代不装配"、
 * {@code ToolAssemblyConfiguration} 对 {@code ToolCatalog}／{@code ToolCallLedger} 的显式
 * {@code @Bean} 装配，都是同一取向。</p>
 *
 * <p><b>六处「缺席即可」的注入</b>（全部经 {@link ObjectProvider}，绝不用 {@code required=false}
 * 的字段注入）：① {@code AccessGuard}——{@code app.access.enabled} 主配置默认 {@code false}；
 * ② {@code ToolCatalog}、③ 由其派生的 {@code WorkflowRiskAdvisory}、④ {@code ToolCallLedger}——
 * 三者同受 {@code app.tool.enabled} 条件装配，而该键在主配置默认即为 {@code false}
 * （{@code application.yml} L465 实测）；⑤ {@code WorkflowStateRepository}——状态轴端口按
 * {@code stateAxisEnabled} 开关生效；⑥ {@code MainlineStepRepository}——步骤台账按
 * {@code stepLedgerEnabled} 开关生效。⑤⑥ 的实现类都是 {@code @Repository}（无条件注册），
 * 因此实际不会缺席；用 provider 只为让「关掉某面」在装配层也是可表达的，而不是必须改代码。</p>
 *
 * <p><b>②③④ 缺席时的业务语义（不是「静默放行」）</b>：N5 因无契约可投影而判
 * 「风险档核验不适用」（不查目录、不记 lookup），N8 的文件台账位跳过但行侧账
 * （{@code two_mainline_step}）与状态轴照写，两条都打 WARN 留痕。之所以不 fail-closed：
 * 该配置下工具调用面本身不存在（{@code ToolInvokeService} 未注册），链路不会触达任何工具，
 * 把「未部署」当成「越权」会让默认配置的整台服务不可用。该处置由 boot 臂实测逼出
 * {@code NoSuchBeanDefinitionException: ToolCatalog}），并登记 §16 对外可见变化。</p>
 *
 * <p><b>{@code WorkflowRiskAdvisory} 在此新建实例的影响面（实测，已核）</b>：
 * 该类是 {@code final}、只持一个 {@code ToolCatalog} 字段、无状态、无注册副作用；
 * 仓内既有唯一实例化点是 {@code ToolAssemblyConfiguration:216}（内联在
 * {@code requestRiskPort} bean 里，未注册为 bean）。本件新建一枚同类型实例
 * <b>不产生第二套判定逻辑</b>——判定逻辑在 {@code ToolCatalog} 的在册契约值里，
 * 而 {@code ToolCatalog} 本身是单例 bean，两个 advisory 读的是同一张表。
 * 若改为把 {@code :216} 拆成 bean 再复用，就要改动 MCP 工具面装配（属 DEC-13 乙 的
 * 授权射程，不与本代主链装配混做），故此处按"新增无状态投影实例"处理并留痕。</p>
 *
 * @author  项目迭代（确定性主流程实现）
 */
@Configuration
@EnableConfigurationProperties(MainlineConfig.class)
public class MainlineConfiguration {

    /** 主链时钟（本代唯一实现是系统时钟；单测注入 {@code MainlineClock.fixed} 取确定性）。 */
    @Bean
    public MainlineClock mainlineClock() {
        return MainlineClock.system();
    }

    /**
     * 依赖清单装配。
     *
     * <p>位序与 {@link MainlineDependencies} 的声明序一致（N1→N8→两面账→判定与配置），
     * 这样装配方法与 {@code §2.2} 的节点表可以逐行对照；重排会让"装配即文档"失效。</p>
     */
    @Bean
    public MainlineDependencies mainlineDependencies(
            ObjectProvider<AccessGuard> accessGuardProvider,
            EquipmentInformationExtractor informationExtractor,
            EquipmentClarificationPolicy clarificationPolicy,
            EquipmentCandidateExtractor candidateExtractor,
            PromptTemplateService promptTemplateService,
            RoleConversationService roleConversationService,
            ChatHistoryService historyService,
            RagRetrievalService retrievalService,
            EvidenceAssessmentService evidenceAssessmentService,
            ContextAssemblyService assemblyService,
            ObjectProvider<ToolCatalog> catalogProvider,
            GenerationService generationService,
            KnowledgeChatOrchestrator orchestrator,
            ObjectProvider<ToolCallLedger> ledgerProvider,
            ObjectProvider<WorkflowStateRepository> stateRepositoryProvider,
            ObjectProvider<MainlineStepRepository> stepRepositoryProvider,
            ModelFailureClassifier failureClassifier,
            MainlineConfig config,
            MainlineClock clock) {
        ToolCatalog catalog = catalogProvider.getIfAvailable();
        ToolCallLedger ledger = ledgerProvider.getIfAvailable();
        // 工具域缺席（app.tool.enabled=false，主配置默认值）时不建投影：
        // WorkflowRiskAdvisory 的构造器要求 catalog 非空，而「无契约可投影」本身
        // 就是要向 N5 传递的事实，N5 据此判「风险档核验不适用」而非静默放行。
        WorkflowRiskAdvisory riskAdvisory = catalog == null ? null : new WorkflowRiskAdvisory(catalog);
        return new MainlineDependencies(accessGuardProvider.getIfAvailable(),
                informationExtractor, clarificationPolicy, candidateExtractor,
                promptTemplateService, roleConversationService, historyService,
                retrievalService, evidenceAssessmentService, assemblyService, catalog,
                riskAdvisory, generationService, orchestrator, ledger,
                stateRepositoryProvider.getIfAvailable(), stepRepositoryProvider.getIfAvailable(),
                failureClassifier, config, clock);
    }

    /**
     * 确定性主链本体。
     *
     * <p>构造期即跑两项自检（{@code MainlineConfig#validate} 与"契约登记数＝节点数"），
     * 因此装配失败会直接表现为启动失败，而不是第一条业务请求 500——
     * 这正是 DEC-03 乙 把适配与编排合一后额外拿到的收益。</p>
     */
    @Bean
    public WorkflowMainline workflowMainline(MainlineDependencies dependencies) {
        return new WorkflowMainline(dependencies);
    }
}
