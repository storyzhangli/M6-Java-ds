package com.zl.d64.tool.audit;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工具调用台账行（21 列，任务书 §6.6 逐列枚举为准——§6.1"19 字段"偏差登记 D9）。
 *
 * <p>命名对齐 {@code knowledge.sync.AdminAuditRow}（F19，评审 Q7 映射表）：
 * action→toolName 域、targetDocumentId→targetRef（摘要化资源引用）。
 * KP6/H10：参数只存 argsSha256+paramCount，资源只存 targetRef 摘要，禁原文。</p>
 */
public record ToolCallLedgerEntry(
        long ts,
        String toolName,
        String catalogVersion,
        String riskLevel,
        String sideEffect,
        String actorUserId,
        String tenantId,
        String role,
        String action,
        String targetRef,
        String requestId,
        String traceId,
        String argsSha256,
        int paramCount,
        String permissionDecision,
        String status,
        String reasonCode,
        int resultCount,
        long elapsedMillis,
        int timeoutMillis,
        boolean remoteCalled
) {

    /** 有序 map（JSONL 单行序列化，键序=§6.6 列序，对齐 toOrderedMap 范式 F13）。 */
    public Map<String, Object> toOrderedMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ts", ts);
        m.put("toolName", toolName);
        m.put("catalogVersion", catalogVersion);
        m.put("riskLevel", riskLevel);
        m.put("sideEffect", sideEffect);
        m.put("actorUserId", actorUserId);
        m.put("tenantId", tenantId);
        m.put("role", role);
        m.put("action", action);
        m.put("targetRef", targetRef);
        m.put("requestId", requestId);
        m.put("traceId", traceId);
        m.put("argsSha256", argsSha256);
        m.put("paramCount", paramCount);
        m.put("permissionDecision", permissionDecision);
        m.put("status", status);
        m.put("reasonCode", reasonCode);
        m.put("resultCount", resultCount);
        m.put("elapsedMillis", elapsedMillis);
        m.put("timeoutMillis", timeoutMillis);
        m.put("remoteCalled", remoteCalled);
        return m;
    }
}
