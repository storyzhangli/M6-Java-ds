package com.zl.d67.tool.adapter;

import com.zl.d67.tool.ToolCallContext;
import com.zl.d67.tool.port.RequestRiskPort;
import com.zl.d67.tool.port.model.RiskAssessArgs;
import com.zl.d67.tool.port.model.RiskAssessView;
import com.zl.d67.workflow.risk.WorkflowRiskAdvisory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;
import java.util.Objects;

/**
 * 契约风险声明适配器（第 8 枚工具 {@code assess_request_risk}，DEC-09 乙）。
 *
 * <p><b>零第二套逻辑的构造性说明</b>：本类方法体只有一行转调
 * {@link WorkflowRiskAdvisory#advise(String)}，而后者又只读
 * {@code ToolCatalog}／{@code ToolDefinitionSpec} 的在册字段。
 * 换言之，"MCP 面／原生面／工作流节点"三个入口看到的是<b>同一份数据源</b>，
 * 不存在为演示而写的平行实现（对照 {@code McpSurfaceNoSecondLogicTest} 与
 * V5-G8 的静态扫口径）。</p>
 *
 * <p><b>ctx 不参与判定</b>：{@link #assessRequestRisk} 完全忽略 {@code ctx} 的判定字段
 * （身份、scope），因为本端口读的是全局契约而非租户数据。这一点是<b>可核验的</b>——
 * 方法体内没有 {@code ctx.} 的读判定用法。若将来要按身份裁剪可见档位，
 * 权威必须是 {@code AccessPolicyService}，禁在本类自写条件。</p>
 *
 * <p><b>描述文本三处逐字</b>：{@code @Tool description} ＝ catalog 条目 {@code description}
 * ＝ schema {@code description}，由 {@code ToolCatalog} 的逐字校验与
 * {@code NativeToolCallingRegressionTest} 共同钉住（在册纪律，改一处必改三处）。</p>
 */
public class CatalogRiskAdvisoryAdapter implements RequestRiskPort {

    /** 三处逐字共用的描述串（单点常量，禁散落三份手抄）。 */
    public static final String DESCRIPTION = "读取在册工具的契约风险声明：回显风险档、副作用档、"
            + "写面是否已放行、单次超时与返回条数上限、入参白名单与权限规则原文。"
            + "何时用：调用前确认某工具是否在册、属哪一风险档。"
            + "何时不该用：本工具不执行任何业务读写，也不构成放行凭据——"
            + "真实调用仍须过工具链 G1 至 G4 四道闸；未在册名只回显 registered=false。";

    private final WorkflowRiskAdvisory advisory;

    public CatalogRiskAdvisoryAdapter(WorkflowRiskAdvisory advisory) {
        this.advisory = Objects.requireNonNull(advisory, "advisory 不可为 null");
    }

    @Override
    public List<RiskAssessView> assessRequestRisk(RiskAssessArgs args, ToolCallContext ctx) {
        // ctx 刻意不读：本端口是契约面只读投影，身份轴不参与档位判定
        return List.of(advisory.advise(args == null ? null : args.toolName()));
    }

    /**
     * @Tool 平铺面（与 {@code get_spare_part_stock}/{@code query_ticket} 同范式）。
     * 执行链路由 {@code ToolInvokeService} 走 executors，不经本方法；
     * 本方法供原生 Tool Calling 直调与注解发现（{@code ToolRegistrationGuard} 三方对账）。
     */
    @Tool(name = "assess_request_risk", description = DESCRIPTION)
    public List<RiskAssessView> assessRequestRiskTool(
            @ToolParam(description = "待查工具名（必填）。安全字符集 ^[a-z0-9_]{1,64}$，"
                    + "未在册名不报错，返回 registered=false。") String toolName,
            @ToolParam(required = false, description = "可选：所属工作流 run 标识，"
                    + "仅用于与节点轨迹对账，不参与任何判定。") String runId) {
        return assessRequestRisk(new RiskAssessArgs(toolName, runId), null);
    }
}
