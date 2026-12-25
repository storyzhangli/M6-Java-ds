package com.zl.d72.workflow.route.entry;

import com.zl.d72.access.AccessGuard;
import com.zl.d72.equipment.EquipmentInformationExtractor;
import com.zl.d72.tool.ToolCatalog;
import com.zl.d72.tool.ToolExecutionResult;
import com.zl.d72.tool.ToolInvocationRequest;
import com.zl.d72.tool.ToolInvokeService;
import com.zl.d72.workflow.route.IntentRouter;
import com.zl.d72.workflow.route.IntentScorer;
import com.zl.d72.workflow.route.RouteBranch;
import com.zl.d72.workflow.route.RouteCatalogBindings;
import com.zl.d72.workflow.route.RouteDecision;
import com.zl.d72.workflow.route.RouteDecisionJournal;
import com.zl.d72.workflow.route.RouteRequest;
import com.zl.d72.workflow.route.entry.RouteEntryDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 入口派发装配（R2：把路由结论接到<b>既有业务执行入口</b>上）。
 *
 * <p><b>派发目标的唯一来源是在册绑定表</b>：{@link RouteCatalogBindings#toolsOf(RouteBranch)}
 * 已把四枚业务分支各钉到目录在册工具名（知识问答→{@code search_fault_manual}、
 * 设备状态→{@code get_device_status}、工单查询→{@code query_ticket}／{@code get_ticket_detail}、
 * 工单草稿→{@code create_ticket_draft}）。本装配<b>不新建第二份分支→能力映射</b>，
 * 只取每支的首枚在册工具作为该分支的执行入口，执行一律转调
 * {@link ToolInvokeService#invoke(ToolInvocationRequest)}——即 R2 验收项里"已有业务执行入口"
 * 的在册单点（G1 参数门／G2 风险门／G3 权限门／G4 副作用与预算门全在其中）。</p>
 *
 * <p><b>为什么派发产物是"结果投影"而不是答案文本</b>：答案合成属主链与模型侧，
 * 本代只做接管与派发。投影行只含工具名、状态、原因码与条数四项事实，
 * 不外带命中行内容——与 R1 在敏感面上的处置一致（台账与投影都不携带用户原文与数据行）。</p>
 *
 * <p><b>入参装配纪律（禁造数据）</b>：仅 {@code search_fault_manual} 的在册必填项
 * {@code query} 由本轮原文直填（这是字面直传，不是推断）。其余工具的必填缺位
 * <b>一律不在入口补齐</b>——参数完备性由 G1 单点判定，入口若先拼一遍字段
 * 就造出了第二套判定（{@code WorkflowMainlineEntryTest} 的 ML-10-09 同源纪律）。
 * 因此草稿分支在缺参场景下的正确表现是"执行体被调用一次并返回 {@code TOOL_ARGS_INVALID}"，
 * 而不是入口自己判完就丢。</p>
 *
 * <p><b>可缺件</b>：{@link ToolInvokeService} 与 {@link ToolCatalog} 经
 * {@link ObjectProvider} 取（无工具装配形态下不炸容器），缺件时不登记执行体，
 * 判定结论退化为 {@link RouteEntryDispatcher.Outcome#EXECUTOR_ABSENT} 并回落调用方既有链路；
 * {@link RouteDecisionJournal} 同理（无库形态为 {@code null}）。</p>
 *
 * <p><b>时钟与枚数</b>：本件不声明任何新 {@code MainlineClock}／工具枚数 bean，
 * 只在 {@link RouteEntryDispatcher} 里消费在册 bean（沿用 {@code RouteConfiguration} 的
 * "同型 bean 恒为一枚"纪律）。</p>
 *
 * @author  项目迭代 R2（路由接管真实入口）
 */
@Configuration(proxyBeanMethods = false)
public class RouteEntryConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(RouteEntryConfiguration.class);

    /** 草稿分支在册工具名（写面单枚，权威白名单 {@code ToolCatalog.WRITE_ALLOWED_TOOLS} 同值）。 */
    private static final String DRAFT_TOOL = "create_ticket_draft";

    /** 执行结果投影的行前缀（排障与证据件按此前缀识别派发确实到达执行体）。 */
    public static final String PAYLOAD_PREFIX = "route-dispatch ";

    /**
     * 装配入口派发器并登记四枚分支的既有执行入口。
     *
     * @param routerProvider   在册路由器（{@code RouteConfiguration} 提供，零端口依赖恒可得）
     * @param scorerProvider   在册打分器（历史锚延续判据用）
     * @param journalProvider  判定台账（无库形态缺席）
     * @param invokeProvider   工具执行服务（缺件时不登记执行体）
     * @param catalogProvider  工具目录（写面结论与契约版本的可信来源）
     */
    @Bean
    public RouteEntryDispatcher routeEntryDispatcher(ObjectProvider<IntentRouter> routerProvider,
                                                    ObjectProvider<IntentScorer> scorerProvider,
                                                    ObjectProvider<RouteDecisionJournal> journalProvider,
                                                    ObjectProvider<ToolInvokeService> invokeProvider,
                                                    ObjectProvider<ToolCatalog> catalogProvider,
                                                    ObjectProvider<AccessGuard> accessGuardProvider,
                                                    ObjectProvider<EquipmentInformationExtractor> extractorProvider) {
        IntentRouter router = routerProvider.getIfAvailable(IntentRouter::new);
        IntentScorer scorer = scorerProvider.getIfAvailable(IntentScorer::new);
        ToolCatalog catalog = catalogProvider.getIfAvailable();
        /* 身份基线是否在册，判据取在册单点（AccessGuard bean 存在与否＝
           @ConditionalOnProperty(app.access.enabled=true) 的装配后果），
           本装配不自建第四个开关面、不读配置键。 */
        RouteEntryDispatcher dispatcher = new RouteEntryDispatcher(router, scorer,
                journalProvider.getIfAvailable(),
                () -> catalog != null && catalog.isWriteAdmitted(DRAFT_TOOL),
                () -> accessGuardProvider.getIfAvailable() != null);

        /* 事实投影：复用既有提取器（DEC-06 乙），入参形制与主链 N2 逐字同源
           （历史消息在前、本轮在后），本装配不实现第二套抽取逻辑。
           提取器 bean 缺席时不登记投影位——此时 UNSUPPORTED 出口整体不成立。 */
        EquipmentInformationExtractor extractor = extractorProvider.getIfAvailable();
        if (extractor != null) {
            dispatcher.withFactsProbe((message, previous) -> {
                List<String> messages = new java.util.ArrayList<>(previous.size() + 1);
                messages.addAll(previous);
                messages.add(message);
                return extractor.extract(messages);
            });
        } else {
            LOG.warn("设备事实提取器 bean 缺席，入口不登记事实投影位（UNSUPPORTED 出口整体关闭，判定与派发不受影响）");
        }

        ToolInvokeService invokeService = invokeProvider.getIfAvailable();
        if (invokeService == null) {
            LOG.warn("工具执行服务 bean 缺席，入口派发不登记执行体（判定与台账照常，"
                    + "跨分支结论退化为 EXECUTOR_ABSENT 回落调用方链路）");
            return dispatcher;
        }
        String catalogVersion = catalog == null ? null : catalog.catalogVersion();
        for (RouteBranch branch : RouteBranch.BUSINESS_BRANCHES) {
            List<String> bound = RouteCatalogBindings.toolsOf(branch);
            if (bound.isEmpty()) {
                continue;
            }
            String primaryTool = bound.get(0);
            dispatcher.register(branch, toolExecutor(invokeService, catalogVersion, primaryTool));
        }
        LOG.info("入口派发器装配完成，已登记执行入口的分支={}，catalogVersion={}，台账在否={}",
                dispatcher.registeredBranches(), catalogVersion, journalProvider.getIfAvailable() != null);
        return dispatcher;
    }

    /**
     * 生成"分支→既有工具执行入口"的执行体。
     *
     * @param invokeService 在册执行服务（G1–G4 单点）
     * @param catalogVersion 契约版本（缺目录时传 {@code null}＝不声明，由服务按在册版本一致性门自处）
     * @param toolName       该分支的首枚在册绑定工具名
     */
    static RouteEntryDispatcher.BranchExecutor toolExecutor(ToolInvokeService invokeService,
                                                            String catalogVersion,
                                                            String toolName) {
        return (RouteRequest request, RouteDecision decision) -> {
            Map<String, Object> args = new LinkedHashMap<>();
            if ("search_fault_manual".equals(toolName) && !request.message().isBlank()) {
                args.put("query", request.message());
            }
            ToolExecutionResult result = invokeService.invoke(
                    new ToolInvocationRequest(toolName, catalogVersion, args, false));
            return PAYLOAD_PREFIX + "tool=" + result.toolName()
                    + " status=" + result.status()
                    + " reason=" + result.reasonCode()
                    + " items=" + result.totalCount();
        };
    }
}
