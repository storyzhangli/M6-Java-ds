package com.zl.d69.mcp;

import com.zl.d69.access.AuthContext;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import org.mockito.Mockito;

import java.util.Map;

/**
 * 代次归属：新增测试支撑件（任务书 §5.1 M/X 族共用）。
 *
 * <p><b>本件存在的原因本身就是一条架构事实，必须写进对比表</b>：MCP 面的身份<b>不来自 handler
 * 调用线程的 ThreadLocal</b>，而来自 {@link McpSyncServerExchange#transportContext()} 里由
 * {@link McpAuthContextBridge#extract} 在 servlet 线程装进去的快照；handler 只做
 * {@code restoreFrom → invoke → finally clear}。原生面则直接读当前线程 ThreadLocal。</p>
 *
 * <p>因此测试侧想让 MCP handler 走"有身份"臂，<b>唯一合法路径是构造带键的 transport
 * context</b>；若在测试里先 {@code AuthContextHolder.restore(...)} 再传 {@code null} exchange，
 * 会被 {@link McpAuthContextBridge#restoreFrom} 按 fail-closed 语义<b>反向清空</b>
 * （实测于本代 mvn-05：两面同请求臂落 {@code TOOL_DENIED_CONTEXT}）。这条坑即本件的注释依据。</p>
 *
 * <p>用 Mockito 而非直接 {@code new McpSyncServerExchange(...)}：后者要求真
 * {@code McpAsyncServerExchange}（内含 server/会话状态），构造成本与耦合都远高于"只替一个
 * {@code transportContext()} 取值方法"。替身范围严格限定在该方法，不含任何判定逻辑。</p>
 */
public final class McpTestHarness {

    private McpTestHarness() {
    }

    /** 造带身份快照的 exchange；{@code ac == null} 复刻"无身份"生产臂（键缺失）。 */
    public static McpSyncServerExchange exchangeWith(AuthContext ac) {
        McpTransportContext ctx = ac == null
                ? McpTransportContext.EMPTY
                : McpTransportContext.create(Map.of(McpAuthContextBridge.CTX_KEY, ac));
        McpSyncServerExchange exchange = Mockito.mock(McpSyncServerExchange.class);
        Mockito.when(exchange.transportContext()).thenReturn(ctx);
        return exchange;
    }

    /** 只读取值面的最小实现（零 mock，验证 handler 对 {@code transportContext()} 的依赖形状）。 */
    public static McpTransportContext contextOf(AuthContext ac) {
        return ac == null ? McpTransportContext.EMPTY
                : McpTransportContext.create(Map.of(McpAuthContextBridge.CTX_KEY, ac));
    }
}
