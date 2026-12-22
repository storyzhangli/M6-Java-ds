package com.zl.d69.tool.port.model;

import java.util.List;

/**
 * 工单详情视图（§7.3 详情面白名单，任务书 11 组件逐一定性的落地形状）。
 *
 * <p>字段全部可追溯到 {@code EquipmentTicketCandidate}（KP2：候选不是工单）。
 * 敏感面最小化：{@code observedSymptoms} 逐条经 CitationText.excerpt(…,200) 截断且
 * 条数 ≤5；{@code uncertaintyNote} 同样截断；{@code missingInformation} 降级为
 * 条数 + 受控类别短标签（{@code DEVICE_IDENTITY/SYMPTOM/SAFETY_STATE/FAULT_CODE}），
 * 原模板话术与用户原话均不回显。身份字段（userId/tenantId/deptId/role/sessionId）
 * 不在本视图（KP5：入参禁传、出栈禁含）。</p>
 *
 * @param ticketRef             CAND- 派生标识（非业务工单号）
 * @param symptomSummary        候选症状摘要（extractor 已归约）
 * @param ticketCategory        候选分类（TicketCategory 6 值受控字典）
 * @param candidateStatus       CANDIDATE / NEEDS_CLARIFICATION（原样枚举名，KP2 外显）
 * @param sourceType            USER_DESCRIPTION / CONVERSATION_SUMMARY
 * @param deviceModel           设备型号（可 null，禁补造）
 * @param deviceIdentifier      设备标识（可 null，禁补造）
 * @param faultCode             故障码（可 null，禁补造）
 * @param candidateOnly         恒 true 的诚实标记，禁丢弃（KP2）
 * @param observedSymptoms      截断后症状列表（≤5 条 × ≤200 字）
 * @param uncertaintyNote       截断后不确定语（≤201 字含省略号）
 * @param missingInformationCount 缺项条数（原话术不回显）
 * @param missingInformationCategories 缺项类别短标签（受控 4 值）
 * @param updatedAt             参与派生的最近用户消息真实时间（ISO，无则 null——
 *                              D-02 禁 Instant.now() 兜底）
 */
public record TicketDetailView(
        String ticketRef,
        String symptomSummary,
        String ticketCategory,
        String candidateStatus,
        String sourceType,
        String deviceModel,
        String deviceIdentifier,
        String faultCode,
        boolean candidateOnly,
        List<String> observedSymptoms,
        String uncertaintyNote,
        int missingInformationCount,
        List<String> missingInformationCategories,
        String updatedAt
) {
}
