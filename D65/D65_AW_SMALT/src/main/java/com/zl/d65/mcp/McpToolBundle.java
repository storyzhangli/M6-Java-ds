package com.zl.d65.mcp;

import io.modelcontextprotocol.client.McpSyncClient;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * R01｜MCP 工具桥接束（非 bean 工具数组的唯一载体）。
 *
 * <p>代际归属注记（I10）：本类为 新增，无代际前缀。判据来源：任务书 §4 裁决三——
 * MCP 工具一旦以 {@code ToolCallback}/{@code ToolCallbackProvider} 类型注册为 bean，
 * {@code ToolRegistrationGuard} 的 L236/L246 即红（第二权威旁路）。合规形态＝本 bundle
 * bean（自研类型，与两类型无继承关系）内部持一枚<b>非 bean</b> 的
 * {@link SyncMcpToolCallbackProvider}，对外只暴露数组视图，由
 * {@code DeepSeekAiChatService#buildModelOptions} 在唯一 options 出口以数组并入注入。</p>
 *
 * <p>只读裁剪（R1-c）：{@link #DEVICE_TOOL_WHITELIST} 恰设备工具 1 枚
 * （{@code get_device_status}，F20 在册名），写面 {@code create_ticket_draft}
 * 结构性不可达本集合——client 侧第二闸（server 侧白名单为第一闸，I9 双闸口径）。</p>
 *
 * <p>缓存语义：首用惰性拉取（{@link #callbacks()}），{@link #refresh()} 经
 * {@code invalidateCache()} 清 provider 内部缓存并失效本快照——工具列表变化臂
 * （S11/R2-e）的差集证据通道。</p>
 */
public final class McpToolBundle {

    /** 设备工具白名单（client 侧只读面唯一权威集，R1-c）。 */
    public static final Set<String> DEVICE_TOOL_WHITELIST = Set.of("get_device_status");

    private final List<McpSyncClient> clients;

    private final SyncMcpToolCallbackProvider provider;

    /** 惰性快照；null＝未初始化。refresh 后置 null 重取。 */
    private volatile List<ToolCallback> snapshot;

    /** 代际计数（仅诊断：每 refresh 自增，断言"确实重取过"）。 */
    private volatile int generation;

    public McpToolBundle(List<McpSyncClient> clients) {
        this.clients = List.copyOf(clients);
        this.provider = SyncMcpToolCallbackProvider.builder()
                .mcpClients(this.clients)
                .toolFilter(deviceFilter())
                .build();
    }

    /** 白名单谓词（R1-c 第二闸语义单测口；builder 引用同一实现，禁两处漂移）。 */
    public static org.springframework.ai.mcp.McpToolFilter deviceFilter() {
        return (connection, tool) -> tool != null && DEVICE_TOOL_WHITELIST.contains(tool.name());
    }

    /** 当前模型面可见回调（缓存态）。clients 为空或工具不在白名单时为空列表。 */
    public List<ToolCallback> callbacks() {
        ensureInitialized();
        List<ToolCallback> local = this.snapshot;
        if (local == null) {
            synchronized (this) {
                local = this.snapshot;
                if (local == null) {
                    local = List.of(this.provider.getToolCallbacks());
                    this.snapshot = local;
                }
            }
        }
        return local;
    }

    /**
     * S2 保险丝（run-06 修订同批）：握手延迟到首用，服务不可用时吞连接异常置未连接态，
     * 下次访问自动重试——主应用启动与对话主链对 MCP 面故障零耦合（优雅降级判据）。
     */
    private void ensureInitialized() {
        for (McpSyncClient c : this.clients) {
            if (!c.isInitialized()) {
                try {
                    c.initialize();
                } catch (Exception ignored) {
                    // 服务不可达：诚实保持未初始化，禁把连接失败升级为业务异常
                }
            }
        }
    }

    /** 清 SDK provider 缓存并失效本地快照，返回重取结果（S11 差集通道）。 */
    public List<ToolCallback> refresh() {
        synchronized (this) {
            this.provider.invalidateCache();
            this.snapshot = null;
            this.generation++;
        }
        return callbacks();
    }

    /** 诊断：refresh 代际计数。 */
    public int generation() {
        return this.generation;
    }

    /** 诊断：可见工具名集（模型面前置断言用，勿与 catalog 名集混用）。 */
    public Set<String> visibleToolNames() {
        return callbacks().stream()
                .map(c -> c.getToolDefinition().name())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** 诊断：至少一枚 client 已完成握手（首用前惰性补握手，S2 语义面）。 */
    public boolean connected() {
        ensureInitialized();
        return this.clients.stream().anyMatch(McpSyncClient::isInitialized);
    }

    /** 在册 client 数（S1/S2 装配断言读的是容器 bean，此值=0 即 bundle 空转）。 */
    public int clientCount() {
        return this.clients.size();
    }
}
