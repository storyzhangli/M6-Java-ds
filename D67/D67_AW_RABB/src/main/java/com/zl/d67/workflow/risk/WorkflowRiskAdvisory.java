package com.zl.d67.workflow.risk;

import com.zl.d67.tool.ToolCatalog;
import com.zl.d67.tool.ToolDefinitionSpec;
import com.zl.d67.tool.port.model.RiskAssessView;
import com.zl.d67.workflow.model.WorkflowNode;
import com.zl.d67.workflow.contract.WorkflowContracts;

import java.util.Objects;

/**
 * 风险判断节点的契约声明读取件（N5 {@link WorkflowNode#RISK_GATE}）。
 *
 * <p><b>本件为什么可以安全暴露到 MCP 面</b>（DEC-09 乙 的选枚理由）：它只做一件事——
 * 把 {@link ToolCatalog} 里<b>已在册</b>的契约字段原样读出来，转成给模型／外部客户端看的
 * 视图。它<b>不含</b>任何判定分支：风险档、副作用档、写面放行、白名单字段、超时上限，
 * 全部来自 {@link ToolDefinitionSpec} 与 {@code ToolCatalog#isWriteAdmitted(String):177}
 * 这两个在册唯一权威。因此"第二套业务逻辑"在本枚上无从产生
 * （对照 {@code McpSurfaceNoSecondLogicTest} 的静态扫口径）。</p>
 *
 * <p><b>不构成放行凭据</b>：{@link RiskAssessView#advisoryOnly()} 由 record 构造器锁死为
 * {@code true}（试图构造 {@code false} 直接抛 {@code RISK_VIEW_ADVISORY_MUST_BE_TRUE}）。
 * 真实调用链仍须过 {@code ToolInvokeService#invoke:191} 的 G1 参数门／G2 风险门／
 * G3 权限门／G4 副作用与预算门。本件即便被模型误读为"已放行"，也拿不到任何 bypass。</p>
 *
 * <p><b>与 {@code WorkflowNode.RISK_GATE} 的关系</b>：本件是该节点<b>契约声明轴</b>的
 * 只读投影。节点的四要素定义在
 * {@link WorkflowContracts#RISK_GATE}；本件不改变拓扑、
 * 不参与跳转，故不属于引擎的一部分。</p>
 */
public final class WorkflowRiskAdvisory {

    /** 视图里回显的节点码（取枚举 {@code code()}，禁另写字面量造成两式）。 */
    private static final String NODE = WorkflowNode.RISK_GATE.code();

    private final ToolCatalog catalog;

    public WorkflowRiskAdvisory(ToolCatalog catalog) {
        this.catalog = Objects.requireNonNull(catalog, "catalog 不可为 null：N5 的唯一数据源");
    }

    /**
     * 读取某工具名的在册契约声明。
     *
     * <p>未注册名不抛异常、不臆造档位：返回 {@code registered=false} 的视图，
     * 并在 {@code permissionRule} 位注明真实调用将落 {@code TOOL_UNKNOWN}；
     * 这与"查询不到就返回空集"的假绿口径不同——本视图显式区分"未在册"与"在册但零结果"。</p>
     *
     * @param toolName 工具名（null／空白按未注册处理，禁 NPE 冒泡成 TOOL_UPSTREAM_ERROR）
     */
    public RiskAssessView advise(String toolName) {
        String version = catalog.catalogVersion();
        if (toolName == null || toolName.isBlank()) {
            return RiskAssessView.unregistered(toolName, version);
        }
        ToolDefinitionSpec spec = catalog.get(toolName);
        if (spec == null) {
            return RiskAssessView.unregistered(toolName, version);
        }
        return new RiskAssessView(
                spec.toolName(),
                spec.catalogVersion() == null ? version : spec.catalogVersion(),
                true,
                spec.riskLevel() == null ? null : spec.riskLevel().name(),
                spec.sideEffect() == null ? null : spec.sideEffect().name(),
                // 唯一权威转调：本件不写任何"配置读不到就默认放行"的分支
                catalog.isWriteAdmitted(spec.toolName()),
                spec.timeoutMillis(),
                spec.maxResultItems(),
                spec.maxArgLength(),
                spec.dataAvailability(),
                spec.permissionRule(),
                spec.allowedFields(),
                spec.requiredFields(),
                NODE,
                RiskAssessView.ENFORCE_AUTHORITY,
                true);
    }

    /** 在册工具名数（供文档与图对账；单源＝catalog，禁在测试里硬写枚数）。 */
    public int registeredCount() {
        return catalog.names().size();
    }
}
