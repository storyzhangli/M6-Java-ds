package com.zl.d69.tool;

import com.zl.d69.access.AccessPolicyService;

import java.time.Instant;

/**
 * 服务端构造的工具调用上下文（任务书 §6.1；模型不可注入任何字段，KP1）。
 *
 * <p>{@code scopeSnapshot} 为 {@link AccessPolicyService.PermissionScope} 不可变快照
 * （Set.copyOf 构造，F06）；身份跨线程传递由 ToolInvokeService 负责
 * AuthContextHolder.snapshot()/restore()（F08），本对象只承载数据。</p>
 *
 * @param traceId       链路追踪 id（TraceIdFilter 同源）
 * @param actorUserId   服务端可信用户 id
 * @param tenantId      服务端可信租户（硬边界）
 * @param role          角色描述（ADMIN / USER）
 * @param scopeSnapshot 权限范围快照
 * @param requestId     请求 id（与 AdminAuditRow.requestId 对齐）
 * @param startedAt     上下文构建时刻
 */
public record ToolCallContext(
        String traceId,
        String actorUserId,
        String tenantId,
        String role,
        AccessPolicyService.PermissionScope scopeSnapshot,
        String requestId,
        Instant startedAt
) {
}
