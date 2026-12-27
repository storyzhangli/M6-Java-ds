package com.zl.d74.workflow.acceptance;

import com.zl.d74.tool.ToolInvokeService;
import com.zl.d74.tool.approval.TicketApprovalService;
import com.zl.d74.tool.draft.TicketApprovalRepository;
import com.zl.d74.tool.draft.TicketDraftRepository;
import com.zl.d74.workflow.mainline.WorkflowMainline;
import com.zl.d74.workflow.state.WorkflowStateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 阶段验收装配（门控键 {@code app.workflow.acceptance.enabled}，默认关）。
 *
 * <p><b>为什么必须默认关＋门控</b>：本 bean 图要求主链（tool profile）与审批面
 * （tool/draft 表在册）同时在场，全量 boot 默认 profile 下这些依赖按既有纪律
 * 缺席（{@code app.tool.enabled=false}）。若无门控直装，默认 boot 会因依赖
 * 缺失启动失败——那等于把演示专用装配强加给全部生产路径（本仓门控先例：
 * {@code app.vector-index.fault-injection.enabled}、{@code d74.e2e.run}）。
 * 开闸形态只有两条：测试 profile 显式置 true，或 boot 臂命令行
 * {@code --app.workflow.acceptance.enabled=true}（{@code SpringApplicationBuilder
 * .properties()} 落 defaultProperties 会被 yml 压制，必须命令行/属性源高层注入）。</p>
 *
 * <p><b>ObjectProvider 而非直接注入</b>：依赖六件套任何一件缺席时，本 bean
 * <b>不装</b>并打一行申报日志（缺谁可观测），拒绝用 null 造一个"看起来在"的
 * 验收服务——静默半装配比拒绝装配危险（D59 装配位教训沿册）。</p>
 *
 * @author 项目迭代（Workflow 阶段验收）
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "app.workflow.acceptance", name = "enabled",
        havingValue = "true", matchIfMissing = false)
public class AcceptanceConfiguration {

    private static final Logger LOG = LoggerFactory.getLogger(AcceptanceConfiguration.class);

    @Bean
    @ConditionalOnMissingBean
    public WorkflowStageAcceptanceService workflowStageAcceptanceService(
            ObjectProvider<WorkflowMainline> mainline,
            ObjectProvider<ToolInvokeService> tools,
            ObjectProvider<TicketApprovalService> approval,
            ObjectProvider<TicketDraftRepository> drafts,
            ObjectProvider<TicketApprovalRepository> approvals,
            ObjectProvider<WorkflowStateRepository> states) {
        StringBuilder missing = new StringBuilder();
        require(mainline, "WorkflowMainline", missing);
        require(tools, "ToolInvokeService", missing);
        require(approval, "TicketApprovalService", missing);
        require(drafts, "TicketDraftRepository", missing);
        require(approvals, "TicketApprovalRepository", missing);
        require(states, "WorkflowStateRepository", missing);
        if (missing.length() > 0) {
            throw new IllegalStateException("D74ACC_ASSEMBLY_INCOMPLETE: 门控已开但依赖缺席 -> "
                    + missing + "（请核对 app.tool.enabled 与 tool/draft profile 装配面）");
        }
        LOG.info("D74ACC_ASSEMBLED: Workflow 阶段验收服务已装配（门控 app.workflow.acceptance.enabled=true）");
        return new WorkflowStageAcceptanceService(mainline.getObject(), tools.getObject(),
                approval.getObject(), drafts.getObject(), approvals.getObject(),
                states.getObject());
    }

    private static void require(ObjectProvider<?> provider, String name, StringBuilder missing) {
        if (provider.getIfAvailable() == null) {
            if (missing.length() > 0) {
                missing.append(", ");
            }
            missing.append(name);
        }
    }
}
