package com.zl.d64.tool.port.model;

import java.util.List;

/**
 * 风险声明视图（D64 DEC-09 乙；{@code assess_request_risk} 唯一出参）。
 *
 * <p><b>本视图是"契约回显"，不是"放行结论"</b>。所有字段直接取自
 * {@code ToolCatalog}／{@code ToolDefinitionSpec} 的在册值，本代不新增任何判据；
 * {@link #writeAdmitted()} 逐字转调 {@code ToolCatalog#isWriteAdmitted(String):177}
 * （项目在册唯一权威，注释 L175 原话"禁复制条件表达式"）。
 * 因此即便模型拿到 {@code writeAdmitted=true}，真实调用仍必须过
 * {@code ToolInvokeService#invoke:191} 的 G1–G4，本视图不产出任何 bypass 通道——
 * 这也是 {@link #advisoryOnly()} 恒为 {@code true} 并用 {@code final} 工厂锁死的原因。</p>
 *
 * @param toolName         被查工具名
 * @param catalogVersion   契约版本（取自 catalog 根，单源）
 * @param registered       该工具名是否在册（未注册＝真实码为 {@code TOOL_UNKNOWN}）
 * @param riskLevel        风险档名（{@code ToolRiskLevel} 值域；未注册时为 {@code null}）
 * @param sideEffect       副作用档名（{@code ToolSideEffect} 值域；未注册时为 {@code null}）
 * @param writeAdmitted    写面三闸是否已放行该工具名（仅对写档有意义）
 * @param timeoutMillis    在册单次超时
 * @param maxResultItems   在册返回条数上限
 * @param maxArgLength     在册入参长度上限
 * @param dataAvailability 数据可得性声明原文
 * @param permissionRule   权限规则原文（与 catalog 逐字同串，禁摘要改写）
 * @param allowedFields    入参白名单（与 schema properties 等集，在册不变量）
 * @param requiredFields   必填字段
 * @param workflowNode     该工具对应的节点契约码（本代固定为 {@code RISK_GATE}）
 * @param enforceAuthority 真实放行判定的权威位点（常量串，单点声明）
 * @param advisoryOnly     恒 {@code true}：本视图仅建议，不构成凭据
 */
public record RiskAssessView(
        String toolName,
        String catalogVersion,
        boolean registered,
        String riskLevel,
        String sideEffect,
        boolean writeAdmitted,
        int timeoutMillis,
        int maxResultItems,
        int maxArgLength,
        String dataAvailability,
        String permissionRule,
        List<String> allowedFields,
        List<String> requiredFields,
        String workflowNode,
        String enforceAuthority,
        boolean advisoryOnly) {

    /** 真实放行判定权威位点（单点常量，禁在别处再写一份该串）。 */
    public static final String ENFORCE_AUTHORITY = "ToolInvokeService#invoke";

    /** 本视图对应的节点契约码（与 {@code WorkflowNode.RISK_GATE} 同字，禁第二套词）。 */
    public static final String NODE_CODE = "RISK_GATE";

    public RiskAssessView {
        allowedFields = allowedFields == null ? List.of() : List.copyOf(allowedFields);
        requiredFields = requiredFields == null ? List.of() : List.copyOf(requiredFields);
        if (!advisoryOnly) {
            // 结构性封死：任何"本视图可当放行凭据"的构造都视为缺陷，装配期即抛
            throw new IllegalArgumentException("RISK_VIEW_ADVISORY_MUST_BE_TRUE");
        }
    }

    /** 未注册名的视图（registered=false，档位字段留空，禁臆造 R 档）。 */
    public static RiskAssessView unregistered(String toolName, String catalogVersion) {
        return new RiskAssessView(toolName, catalogVersion, false, null, null, false,
                0, 0, 0, "NOT_REGISTERED", "未在册：真实调用落 TOOL_UNKNOWN（模型请求写语义名则落"
                        + " TOOL_SIDE_EFFECT_FORBIDDEN），本视图不代替工具链闸口", List.of(), List.of(),
                NODE_CODE, ENFORCE_AUTHORITY, true);
    }
}
