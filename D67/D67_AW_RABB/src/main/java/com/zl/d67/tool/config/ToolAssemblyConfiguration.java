package com.zl.d67.tool.config;

import com.zl.d67.access.AccessGuard;
import com.zl.d67.access.AccessPolicyService;
import com.zl.d67.equipment.EquipmentInformationExtractor;
import com.zl.d67.history.ChatHistoryService;
import com.zl.d67.knowledge.KnowledgeRetrievalService;
import com.zl.d67.knowledge.document.repository.KnowledgeDocumentRepository;
import com.zl.d67.rag.config.RagProperties;
import com.zl.d67.tool.ToolArgumentValidator;
import com.zl.d67.tool.ToolCallContext;
import com.zl.d67.tool.ToolCatalog;
import com.zl.d67.tool.ToolCatalogLoader;
import com.zl.d67.tool.ToolCatalogService;
import com.zl.d67.tool.ToolInvokeService;
import com.zl.d67.tool.draft.MybatisTicketDraftRepository;
import com.zl.d67.tool.draft.TicketDraftRepository;
import com.zl.d67.tool.adapter.CreateTicketDraftToolAdapter;
import com.zl.d67.tool.adapter.DisabledSparePartQueryAdapter;
import com.zl.d67.tool.adapter.KnowledgeManualSearchAdapter;
import com.zl.d67.tool.adapter.SessionDerivedEquipmentAdapter;
import com.zl.d67.tool.adapter.SessionDerivedTicketAdapter;
import com.zl.d67.tool.adapter.TableOrDocSourcedSparePartAdapter;
import com.zl.d67.tool.adapter.CatalogRiskAdvisoryAdapter;
import com.zl.d67.tool.adapter.CatalogMainlineQueryAdapter;
import com.zl.d67.tool.adapter.CatalogRouteDecisionAdapter;
import com.zl.d67.tool.port.model.RouteDecisionQueryArgs;
import com.zl.d67.workflow.route.RouteDecisionRepository;
import com.zl.d67.tool.port.model.MainlineQueryArgs;
import com.zl.d67.workflow.mainline.MainlineStepRepository;
import com.zl.d67.tool.port.model.RiskAssessArgs;
import com.zl.d67.workflow.risk.WorkflowRiskAdvisory;
import com.zl.d67.tool.audit.ToolCallLedger;
import com.zl.d67.tool.config.ToolProperties;
import com.zl.d67.tool.port.DocumentAttributionPort;
import com.zl.d67.tool.port.EquipmentQueryPort;
import com.zl.d67.tool.port.HistorySessionEquipmentFactReader;
import com.zl.d67.tool.port.KnowledgeDocumentAttributionReader;
import com.zl.d67.tool.port.FaultManualSearchPort;
import com.zl.d67.tool.port.SparePartQueryPort;
import com.zl.d67.tool.port.TicketQueryPort;
import com.zl.d67.tool.spare.TwoSparePartStockRepository;
import com.zl.d67.knowledge.table.TableRecordService;
import com.zl.d67.tool.port.model.EquipmentQueryArgs;
import com.zl.d67.tool.port.model.ManualSearchArgs;
import com.zl.d67.tool.port.model.SparePartQueryArgs;
import com.zl.d67.tool.port.model.SpareStockArgs;
import com.zl.d67.tool.port.model.TicketDetailArgs;
import com.zl.d67.tool.port.model.TicketQueryArgs;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * 工具面装配（app.tool.enabled=true 才生效；关闭态容器零新 Bean、主链路零行为差异——评审 Q9）。
 *
 * <p>不动 service/DeepSeekAiChatService（D6：真实模型轮挂载属 A1 授权项，本轮零 ChatClient
 * 接线）。端口→执行器映射为唯一新增挂载点。</p>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ToolProperties.class)
@ConditionalOnProperty(prefix = "app.tool", name = "enabled", havingValue = "true")
public class ToolAssemblyConfiguration {

    @Bean
    public ToolCatalogLoader toolCatalogLoader() {
        return new ToolCatalogLoader();
    }

    /**
     * 目录 Bean（§7.2 M4b）：写入装配点后必须把「写面配置 + 是否 prod」交给目录，
     * 否则 {@code ToolCatalog.isWriteAdmitted} 恒 false，写工具注册成功但每次调用被 G2 拒。
     *
     * <p>profile 判定留在<b>本类</b>而不是 {@code ToolProperties}：properties 是纯数据件，
     * 看不到 {@code Environment}；把 prod 判定放进 requireValid 会造出第二个判定权威
     * （F24 同型缺陷根源）。此处单点判定后以布尔值下传，目录只消费结论。</p>
     */
    @Bean
    public ToolCatalog toolCatalog(ToolCatalogLoader loader, ToolProperties properties,
                                   Environment environment) {
        return new ToolCatalog(loader.load(), properties, isProdProfile(environment));
    }

    /** prod profile 判定（大小写不敏感、支持多 profile 逗号串）。 */
    private static boolean isProdProfile(Environment environment) {
        for (String active : environment.getActiveProfiles()) {
            if ("prod".equalsIgnoreCase(active) || "production".equalsIgnoreCase(active)) {
                return true;
            }
        }
        return false;
    }

    @Bean
    public ToolArgumentValidator toolArgumentValidator(ToolCatalog catalog) {
        return new ToolArgumentValidator(catalog);
    }

    @Bean
    public ToolCallLedger toolCallLedger(ToolProperties properties) {
        properties.requireValid();
        return new ToolCallLedger(Path.of(properties.getLedgerPath()));
    }

    @Bean
    public DocumentAttributionPort documentAttributionPort(
            KnowledgeDocumentRepository documentRepository) {
        // /D-05 + R02/D-47R2-01：必需注入（fail-fast），杜绝"仓储缺席→恒 empty"
        // 的 fail-open 误放行；@Repository 无条件注册，无新增启动负担
        return new KnowledgeDocumentAttributionReader(documentRepository);
    }

    @Bean
    public KnowledgeManualSearchAdapter knowledgeManualSearchAdapter(
            ObjectProvider<KnowledgeRetrievalService> retrievalProvider,
            ObjectProvider<AccessGuard> guardProvider,
            DocumentAttributionPort attributionPort,
            ObjectProvider<RagProperties> ragPropertiesProvider) {
        // D-05：F03 死分支复活——归因端口注入，命中级 requireDocumentVisible 真实执行
        // R02/D-47R2-05：方法名去大写开头（bean 名字符串零引用实测，改名安全）
        return new KnowledgeManualSearchAdapter(retrievalProvider, guardProvider,
                attributionPort, ragPropertiesProvider);
    }

    @Bean
    public EquipmentQueryPort equipmentQueryPort(ObjectProvider<ChatHistoryService> historyProvider,
                                                 EquipmentInformationExtractor extractor) {
        // D-02(A2)：空心 .empty() → 会话派生真数据源（extractor+history 复用，禁建表 H1）
        return new SessionDerivedEquipmentAdapter(new HistorySessionEquipmentFactReader(historyProvider),
                extractor);
    }

    /**
     * D-01(A2)：query_ticket 从恒 UNAVAILABLE（DisabledTicketQueryAdapter）升为
     * SESSION_DERIVED——复用 equipment 会话派生范式（reader+三段 extractor 真实链）。
     * 返回具体类型：executors 需要 adapter 的 ctx 重载面（TicketQueryPort 接口保持
     * 单参不动，零契约外改动）。DisabledTicketQueryAdapter 保留为类文件（历史证据
     * + git 可回溯），不再被装配引用。
     */
    @Bean
    public SessionDerivedTicketAdapter ticketQueryPort(
            ObjectProvider<ChatHistoryService> historyProvider,
            EquipmentInformationExtractor informationExtractor,
            com.zl.d67.equipment.EquipmentClarificationPolicy clarificationPolicy,
            com.zl.d67.equipment.EquipmentCandidateExtractor candidateExtractor) {
        return new SessionDerivedTicketAdapter(new HistorySessionEquipmentFactReader(historyProvider),
                historyProvider, informationExtractor, clarificationPolicy, candidateExtractor);
    }

    /**
     * P1（D-01/D-07）：query_spare_part 由恒 Disabled 换装为三档探测适配器——
     * 返回具体类型（executors 需要 ctx 双参面；Disabled 类降为档③兜底组件保留）。
     * stale-after-days 走 @Value 带默认 30（A3：主 yml 不加 app.tool.spare 段，
     * 默认值即冻结口径；测试 yml 显式覆写）。
     */
    @Bean
    public TwoSparePartStockRepository twoSparePartStockRepository(JdbcTemplate jdbcTemplate) {
        return new TwoSparePartStockRepository(jdbcTemplate);
    }

    @Bean
    public TableOrDocSourcedSparePartAdapter sparePartQueryPort(
            TwoSparePartStockRepository stockRepository,
            ObjectProvider<AccessGuard> guardProvider,
            DocumentAttributionPort attributionPort,
            ObjectProvider<KnowledgeRetrievalService> retrievalProvider,
            ObjectProvider<TableRecordService> tableRecordProvider,
            @Value("${app.tool.spare.stale-after-days:30}") int staleAfterDays) {
        return new TableOrDocSourcedSparePartAdapter(stockRepository, guardProvider,
                attributionPort, retrievalProvider, tableRecordProvider,
                new DisabledSparePartQueryAdapter(), staleAfterDays);
    }

    @Bean
    public ToolCatalogService toolCatalogService(ToolCatalog catalog) {
        return new ToolCatalogService(catalog);
    }

    /**
     * 第 7 枚工具端口（§7.1 N8）：返回具体类型——executors 需要它的 ctx 双参面，
     * 与 {@code ticketQueryPort}/{@code sparePartQueryPort} 同范式（D-01(A2) 先例）。
     *
     * <p><b>仓储 Bean 的唯一来源是组件扫描</b>（{@code MybatisTicketDraftRepository} 标
     * {@code @Repository}），与本仓既有五枚 MyBatis 仓储同范式，故此处<b>不再</b>声明
     * {@code @Bean ticketDraftRepository}。原双重声明在 P5 真进程启动冒烟中实测炸为
     * {@code No qualifying bean of type 'TicketDraftRepository' ... found 2}（A06，
     * 只有容器启动才暴露——这正是「动了装配必须有启动证据」的判据。</p>
     *
     * <p>仓储面存在≠写路径放行：{@code @Repository} 无条件注册，放行判定只在
     * {@code ToolCatalog.isWriteAdmitted}，因此 {@code allow-write=false} 时本端口仍在位、
     * 调用必被拒（负向臂不改配置即可验证）。本端口 {@code @Bean} 随本类的
     * {@code app.tool.enabled} 条件生效，关闭工具链时整条写面缺席。</p>
     */
    @Bean
    public CreateTicketDraftToolAdapter ticketDraftPort(TicketDraftRepository draftRepository,
                                                        ToolProperties properties) {
        return new CreateTicketDraftToolAdapter(draftRepository, properties);
    }

    /**
     * 第 8 枚工具端口（DEC-09 乙）：契约风险声明查询 {@code assess_request_risk}。
     *
     * <p>返回具体类型 {@link CatalogRiskAdvisoryAdapter} 而非接口——与
     * {@code ticketQueryPort}/{@code sparePartQueryPort} 同范式：executors 需要
     * ctx 双参面，接口侧只有单参面。本端口<b>零数据面依赖</b>（只读 {@link ToolCatalog}
     * 装载结果），故 Bean 只需 catalog 一个入参，也不受 {@code allow-write} 闸影响。</p>
     *
     * <p>装配即生效、不判风险档：档位判定仍在 {@code ToolCatalog} 构造期与
     * {@code ToolInvokeService} 四道闸，本类不做二次裁决（BR-5）。</p>
     */
    @Bean
    public CatalogRiskAdvisoryAdapter requestRiskPort(ToolCatalog catalog) {
        return new CatalogRiskAdvisoryAdapter(new WorkflowRiskAdvisory(catalog));
    }

    /**
     * 第 9 枚工具端口（DEC-13 乙）：主链步骤台账只读查询 {@code query_workflow_mainline}。
     *
     * <p>返回具体类型 {@link CatalogMainlineQueryAdapter} 而非接口——与 {@code requestRiskPort}
     * 同范式（executors 需要 ctx 双参面，接口侧只声明双参面，此处保留类型是为了让
     * {@code @Tool} 平铺面可被 {@code ToolRegistrationGuard} 注解扫命中）。
     * 仓储位 {@link MainlineStepRepository} 由组件扫描提供（{@code @Mapper} ＋ {@code @Repository}
     * 实现，本仓零 {@code @MapperScan}），故本 Bean <b>不再</b>声明仓储 Bean——
     * 双重声明在前代 P5 真进程启动冒烟中实测炸 {@code found 2}（在册教训，不复犯）。</p>
     *
     * <p>本端口有行侧数据（{@code two_mainline_step}），与 assess 的"零数据面"不同：
     * 因此它随本类 {@code app.tool.enabled} 条件生效，但仓储本身无条件注册——
     * 关工具链时端口缺席，读面不可用；表缺席时（未执行 DDL 的环境）由 service 既有映射
     * 落 {@code TOOL_DATA_UNAVAILABLE}，禁在适配器内降级为空账（会掩盖建表缺失）。</p>
     */
    @Bean
    public CatalogMainlineQueryAdapter mainlineQueryPort(MainlineStepRepository stepRepository) {
        return new CatalogMainlineQueryAdapter(stepRepository);
    }

    /**
     * 第 10 枚工具端口（D67 DEC-10 乙）：路由分支判定台账只读查询 {@code query_route_decision}。
     *
     * <p>形制与第 9 枚逐条对齐：返回具体类型（让 {@code @Tool} 平铺面可被注解扫命中）、
     * <b>不</b>声明仓储 Bean（{@link RouteDecisionRepository} 由组件扫描的
     * {@code @Repository}＋{@code @Mapper} 提供，双重声明在前代真进程启动冒烟中实测炸
     * {@code found 2}）；表缺席时由 service 既有映射落 {@code TOOL_DATA_UNAVAILABLE}，
     * 禁在适配器内降级为空账（会掩盖建表缺失）。</p>
     *
     * <p>本枚读的是 {@code two_route_decision}——它与 {@code two_mainline_step} 的分工是
     * 「链前判定」对「链内步序」，靠 {@code trace_id} 同轴对齐。第 9 枚按 runId 查不到
     * 澄清轨与拒绝轨（它们不产生 run），本枚补的正是这段账面盲区。</p>
     */
    @Bean
    public CatalogRouteDecisionAdapter routeDecisionQueryPort(RouteDecisionRepository routeRepository) {
        return new CatalogRouteDecisionAdapter(routeRepository);
    }
    // FIX-B（整改 §11.2）：旧 @PreDestroy shutdownToolExecutor 为空壳（方法体仅注释，
    // service.shutdown()/shutdownNow 从不执行）。改为 destroyMethod 由容器关闭时
    // 真调用 ToolInvokeService.shutdown()（L370 shutdownNow 实现在位）。
    @Bean(destroyMethod = "shutdown")
    public ToolInvokeService toolInvokeService(ToolCatalog catalog,
                                               ToolArgumentValidator validator,
                                               ToolCallLedger ledger,
                                               KnowledgeManualSearchAdapter manualPort,
                                               EquipmentQueryPort equipmentPort,
                                               SessionDerivedTicketAdapter ticketPort,
                                               TableOrDocSourcedSparePartAdapter sparePort,
                                               CreateTicketDraftToolAdapter draftPort,
                                               CatalogRiskAdvisoryAdapter riskPort,
                                               CatalogMainlineQueryAdapter mainlinePort,
                                               CatalogRouteDecisionAdapter routePort,
                                               ObjectProvider<AccessGuard> guardProvider,
                                               ObjectProvider<AccessPolicyService> policyProvider) {
        // §7.2 M4b：本 Map.of 是 executors 的<b>唯一</b>字面量源（键非 Spring bean 名，
        // 任务书 M4 原述「键取自 bean 名」经 P0 §4 证伪）——新增第 7 枚必须在此追加键，
        // 否则 ToolRegistrationGuard 三方对账（catalog 名集 / executor 键集 / @Tool 注解集）
        // 必炸，且是启动期炸（不是运行期静默）。
        Map<String, ToolInvokeService.ToolPortExecutor> executors = Map.of(
                "search_fault_manual", args -> manualPort.searchManual(new ManualSearchArgs(
                        str(args, "query"), str(args, "documentId"), str(args, "section"),
                        intOrNull(args, "topK"))),
                "get_device_status", equipmentExecutor(equipmentPort),
                // 工单双面走 ctx 重载（身份只来自服务端 ctx，KP1；单参面仅 @Tool 兼容）
                "query_ticket", ticketQueryExecutor(ticketPort),
                "get_ticket_detail", ticketDetailExecutor(ticketPort),
                // P1：备件双面（检索面 ctx 归因前移；详情面 ctx 权限落点，D-04）
                "query_spare_part", spareQueryExecutor(sparePort),
                "get_spare_part_stock", spareStockExecutor(sparePort),
                // 第 7 枚（唯一写面）：走 ctx 双参面，身份轴只取服务端（KP1/I2）
                "create_ticket_draft", ticketDraftExecutor(draftPort),
                // 第 8 枚（DEC-09 乙）：只读契约面，双面同实现（ctx 不参与档位判定）
                "assess_request_risk", requestRiskExecutor(riskPort),
                // 第 9 枚（DEC-13 乙）：主链台账只读面，tenant 硬边界在适配器（同型先例工单详情面）
                "query_workflow_mainline", mainlineQueryExecutor(mainlinePort),
                // 第 10 枚（D67 DEC-10 乙）：路由判定台账只读面，tenant 硬边界在适配器（同型先例第 9 枚）
                "query_route_decision", routeDecisionExecutor(routePort));
        return new ToolInvokeService(catalog, validator, ledger, executors, guardProvider,
                policyProvider.getIfAvailable());
    }

    /** query_spare_part 执行器（双面；单参面保留 @Tool 直调兼容）。 */
    public static ToolInvokeService.ToolPortExecutor spareQueryExecutor(
            TableOrDocSourcedSparePartAdapter port) {
        return new ToolInvokeService.ToolPortExecutor() {
            @Override
            public List<?> execute(Map<String, Object> args) {
                return port.querySparePart(new SparePartQueryArgs(
                        str(args, "deviceModel"), str(args, "partKeyword"),
                        str(args, "documentId")));
            }

            @Override
            public List<?> execute(Map<String, Object> args, ToolCallContext ctx) {
                return port.querySparePart(new SparePartQueryArgs(
                        str(args, "deviceModel"), str(args, "partKeyword"),
                        str(args, "documentId")), ctx);
            }
        };
    }

    /** get_spare_part_stock 执行器（净新增第 6 枚；详情面必需 ctx，D-04）。 */
    public static ToolInvokeService.ToolPortExecutor spareStockExecutor(
            TableOrDocSourcedSparePartAdapter port) {
        return new ToolInvokeService.ToolPortExecutor() {
            @Override
            public List<?> execute(Map<String, Object> args) {
                return port.getSparePartStock(
                        new SpareStockArgs(str(args, "partRef"), null, null), null);
            }

            @Override
            public List<?> execute(Map<String, Object> args, ToolCallContext ctx) {
                return port.getSparePartStock(
                        new SpareStockArgs(str(args, "partRef"), null, null), ctx);
            }
        };
    }

    /**
     * {@code create_ticket_draft} 双面执行器（§7.1 N8 的挂载形态）。
     *
     * <p>双参面是<b>主面</b>：幂等键的两个身份轴只能来自 {@code ToolCallContext}
     * （服务端构造，KP1）。单参面存在只为 {@code @Tool} 直调兼容（模型面不经 service
     * 时的退化路径），适配器内部自行回落 {@code AuthContextHolder} 快照；
     * 两轴最终都取不到即抛 {@code RetrievalException(AUTH_*)}，由 service 既有映射
     * 落 {@code TOOL_DENIED_CONTEXT}——禁在适配器内自造拒绝码（H5 判定权威单点）。</p>
     */
    public static ToolInvokeService.ToolPortExecutor ticketDraftExecutor(
            CreateTicketDraftToolAdapter port) {
        return new ToolInvokeService.ToolPortExecutor() {
            @Override
            public List<?> execute(Map<String, Object> args) throws Exception {
                return port.createDraft(args, null);
            }

            @Override
            public List<?> execute(Map<String, Object> args, ToolCallContext ctx) throws Exception {
                return port.createDraft(args, ctx);
            }
        };
    }

    /** query_ticket 双面执行器（同 equipmentExecutor 范式，static 使件可被测试直接构造）。 */

    public static ToolInvokeService.ToolPortExecutor ticketQueryExecutor(
            SessionDerivedTicketAdapter port) {
        return new ToolInvokeService.ToolPortExecutor() {
            @Override
            public List<?> execute(Map<String, Object> args) {
                return port.queryTicket(new TicketQueryArgs(
                        str(args, "deviceIdentifier"), str(args, "faultCode"), str(args, "category")));
            }

            @Override
            public List<?> execute(Map<String, Object> args, ToolCallContext ctx) {
                return port.queryTicket(new TicketQueryArgs(
                        str(args, "deviceIdentifier"), str(args, "faultCode"), str(args, "category")), ctx);
            }
        };
    }

    /** get_ticket_detail 执行器（净新增第 5 枚，D-04 归属面依赖 ctx）。 */
    public static ToolInvokeService.ToolPortExecutor ticketDetailExecutor(
            SessionDerivedTicketAdapter port) {
        return new ToolInvokeService.ToolPortExecutor() {
            @Override
            public List<?> execute(Map<String, Object> args) {
                return port.getTicketDetail(new TicketDetailArgs(str(args, "ticketRef")),
                        SessionDerivedTicketAdapter.currentContext());
            }

            @Override
            public List<?> execute(Map<String, Object> args, ToolCallContext ctx) {
                return port.getTicketDetail(new TicketDetailArgs(str(args, "ticketRef")), ctx);
            }
        };
    }

    /**
     * assess_request_risk 执行器（第 8 枚，DEC-09 乙）。
     *
     * <p>双面同实现：本端口读全局契约面，{@code ctx} 仅为对齐既有端口形制而透传，
     * 适配器内不读其任何判定字段——这是「无数据轴」声明的可核验落点
     * （对照 matrix 第 8 row 的 scopeAxes 原文）。</p>
     */
    public static ToolInvokeService.ToolPortExecutor requestRiskExecutor(
            CatalogRiskAdvisoryAdapter port) {
        return new ToolInvokeService.ToolPortExecutor() {
            @Override
            public List<?> execute(Map<String, Object> args) {
                return port.assessRequestRisk(
                        new RiskAssessArgs(str(args, "toolName"), str(args, "runId")), null);
            }

            @Override
            public List<?> execute(Map<String, Object> args, ToolCallContext ctx) {
                return port.assessRequestRisk(
                        new RiskAssessArgs(str(args, "toolName"), str(args, "runId")), ctx);
            }
        };
    }

    /**
     * query_workflow_mainline 执行器（第 9 枚，DEC-13 乙）。
     *
     * <p>双面同实现且都透传 {@code ctx}：与 assess 不同，本枚的租户硬边界<b>必须</b>读 ctx，
     * 故单参面（@Tool 直调退化路径）由适配器自行从 {@code AuthContextHolder} 现取快照——
     * 两轴都取不到即按"无身份轴"处置（不核验、不改判），判定权威仍在 service G3（H5）。</p>
     */
    public static ToolInvokeService.ToolPortExecutor mainlineQueryExecutor(
            CatalogMainlineQueryAdapter port) {
        return new ToolInvokeService.ToolPortExecutor() {
            @Override
            public List<?> execute(Map<String, Object> args) {
                return port.queryMainline(new MainlineQueryArgs(str(args, "runId"),
                        str(args, "sessionId"), intOrNull(args, "limit")), null);
            }

            @Override
            public List<?> execute(Map<String, Object> args, ToolCallContext ctx) {
                return port.queryMainline(new MainlineQueryArgs(str(args, "runId"),
                        str(args, "sessionId"), intOrNull(args, "limit")), ctx);
            }
        };
    }
    /**
     * query_route_decision 执行器（第 10 枚，D67 DEC-10 乙）。
     *
     * <p>与第 9 枚同形制：双面同实现且都透传 {@code ctx}（租户硬边界必须读 ctx），
     * 单参面由适配器从 {@code AuthContextHolder} 现取快照；两轴都取不到即按
     * "无身份轴"处置（不核验、不改判），判定权威仍在 service G3（H5）。</p>
     */
    public static ToolInvokeService.ToolPortExecutor routeDecisionExecutor(
            CatalogRouteDecisionAdapter port) {
        return new ToolInvokeService.ToolPortExecutor() {
            @Override
            public List<?> execute(Map<String, Object> args) {
                return port.queryRouteDecision(new RouteDecisionQueryArgs(
                        str(args, "traceId"), str(args, "sessionId")), null);
            }

            @Override
            public List<?> execute(Map<String, Object> args, ToolCallContext ctx) {
                return port.queryRouteDecision(new RouteDecisionQueryArgs(
                        str(args, "traceId"), str(args, "sessionId")), ctx);
            }
        };
    }

    private static String str(Map<String, Object> args, String key) {
        Object v = args.get(key);
        return v == null ? null : String.valueOf(v);
    }

    /**
     * R02（D-04 接线闭合）：equipment 项以匿名类同时实现单/双参面——service 经
     * 双参面把 ToolCallContext 下传端口重载；单参面保留为兼容兜底（ThreadLocal 现取）。
     * 提取为 static 使件可被测试直接构造（ctx 独立通路断言，不依赖 Spring 容器）。
     */
    public static ToolInvokeService.ToolPortExecutor equipmentExecutor(EquipmentQueryPort port) {
        return new ToolInvokeService.ToolPortExecutor() {
            @Override
            public List<?> execute(Map<String, Object> args) {
                return port.lookupEquipmentStatus(toQueryArgs(args));
            }

            @Override
            public List<?> execute(Map<String, Object> args, ToolCallContext ctx) {
                return port.lookupEquipmentStatus(toQueryArgs(args), ctx);
            }
        };
    }

    private static EquipmentQueryArgs toQueryArgs(Map<String, Object> args) {
        return new EquipmentQueryArgs(str(args, "deviceId"), str(args, "deviceModel"),
                str(args, "faultCode"));
    }

    private static Integer intOrNull(Map<String, Object> args, String key) {
        Object v = args.get(key);
        return v instanceof Number n ? n.intValue() : null;
    }

    /** 未被 Bean 化但保留装配说明：5 端口清单（防误删构造依赖；备件项换装三档探测）。 */
    static List<Class<?>> registeredPorts() {
        return List.of(KnowledgeManualSearchAdapter.class, SessionDerivedEquipmentAdapter.class,
                SessionDerivedTicketAdapter.class, TableOrDocSourcedSparePartAdapter.class);
    }
}
