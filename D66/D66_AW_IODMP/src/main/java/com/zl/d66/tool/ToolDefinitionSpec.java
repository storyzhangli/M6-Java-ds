package com.zl.d66.tool;

import com.zl.d66.tool.ToolCatalogLoader;
import com.zl.d66.tool.ToolReasonCode;
import com.zl.d66.tool.ToolRiskLevel;
import com.zl.d66.tool.ToolSideEffect;

import java.util.List;

/**
 * 工具契约不可变根（任务书 §6.2，字段与顺序冻结，KP10）。
 *
 * <p>由 {@link ToolCatalogLoader} 从 classpath:tool-catalog/tool-catalog.json 解析构建；
 * 语义变更=catalogVersion 递增，禁就地改判。</p>
 *
 * @param toolName           snake_case 全仓唯一，与 @Tool(name=…) 逐字一致
 * @param title              中文标题
 * @param description        供模型选择：≤200 字，含"何时用/何时不该用"，与 schema description 逐字一致
 * @param catalogVersion     契约版本（v1）
 * @param riskLevel          风险等级
 * @param sideEffect         副作用分级
 * @param timeoutMillis      单工具超时（默认 3000，上界 10000）
 * @param maxResultItems     结果上限（默认 5，硬上界 20）
 * @param maxArgLength       单参数值长度上限（ 起 search 工具=200 对齐 schema maxLength；
 *                           其余工具沿用 128=AccessPolicyService.MAX_VALUE_LENGTH 口径，R02/D-47R2-03 修正陈旧注释）
 * @param requiredFields     schema required 数组
 * @param allowedFields      字段白名单（=schema properties 键集，G-3 双向断言）
 * @param schemaResource     classpath 资源路径（加载期校验存在性+SHA256）
 * @param backingPort        端口类简单名
 * @param dataAvailability   REAL / SESSION_SCOPED / UNAVAILABLE
 * @param possibleReasonCodes 允许结果码全集
 * @param permissionRule     权限判定描述（委托锚点）
 * @param auditAction        台账 action 名
 * @param evidenceAnchor     本仓实测锚点（类:行 或 F 编号）
 */
public record ToolDefinitionSpec(
        String toolName,
        String title,
        String description,
        String catalogVersion,
        ToolRiskLevel riskLevel,
        ToolSideEffect sideEffect,
        int timeoutMillis,
        int maxResultItems,
        int maxArgLength,
        List<String> requiredFields,
        List<String> allowedFields,
        String schemaResource,
        String backingPort,
        String dataAvailability,
        List<ToolReasonCode> possibleReasonCodes,
        String permissionRule,
        String auditAction,
        String evidenceAnchor
) {
}
