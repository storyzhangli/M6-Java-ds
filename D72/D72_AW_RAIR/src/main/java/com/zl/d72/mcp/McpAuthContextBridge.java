package com.zl.d72.mcp;

import com.zl.d72.access.AuthContext;
import com.zl.d72.access.AuthContextHolder;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.server.McpTransportContextExtractor;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * R01｜代次归属：本代新增主源码件（I8；§6.2 件3，D-02 甲 ≤4 件之一）。
 * 判据来源：§4 裁决二（contextExtractor 在 filter 线程抽取 + handler 内 restore/clear 成对）、
 * I4/KP1（身份绝不从 MCP arguments 取）、死路 20/21。
 * 关联实物锚：AuthContextHolder.java:20（set 包私有——本件零触碰）、
 * AuthContextFilter.java:87-88（toContext+set 唯一建立点）、
 * ToolInvokeService.java:415/423（restore/clear 成对同纪律）、
 * HttpServletStreamableServerTransportProvider$Builder#contextExtractor（F13 签名，A4 javap 复证）。
 *
 * <p>MCP 面身份桥：<b>只读搬运</b>，零判定。{@link #extract(HttpServletRequest)} 由 SDK 在
 * servlet 容器线程回调（先于/同请求于 filter 之后的分发链），此刻 ThreadLocal 即
 * {@code AuthContextFilter} 建立的可信上下文；本件将其装进 {@link McpTransportContext}
 * 随交换对象下传。handler 侧 {@link #restoreFrom} 在调用线程恢复、调用结束
 * {@code clear()}——若 handler 恰在 servlet 线程执行则 restore 为同值幂等，
 * 若被调度到其它线程则正是跨线程快照-恢复的正解（A8 实测项，线程名观测面在本件）。</p>
 *
 * <p>诊断观测面（非业务、只读）：extract/handler 两侧线程名与计数，供
 * {@code startup\thread-probe.txt} 取证与测试断言，禁参与任何判定分支。</p>
 */
public final class McpAuthContextBridge implements McpTransportContextExtractor<HttpServletRequest> {

    /** transportContext 装载键（本代自定义，全链路唯一）。 */
    public static final String CTX_KEY = "d72.mcp.auth.context";

    // ==== 诊断观测面（volatile 静态，最后写入值；测试与冒烟取证用，零业务耦合） ====
    public static volatile String lastExtractThreadName;
    public static volatile String lastHandlerThreadName;
    public static volatile boolean lastExtractHadContext;
    public static volatile boolean lastRestoreHitContext;
    public static final AtomicLong EXTRACT_COUNT = new AtomicLong();
    public static final AtomicLong CONTEXT_PRESENT_EXTRACTS = new AtomicLong();

    /** 装配期由 {@code McpServerTransportConfiguration} new 一次并交给 provider builder。 */
    public McpAuthContextBridge() {
    }

    /**
     * SDK 回调点：从 ThreadLocal <b>只读</b>搬运。null（无 filter 建立 / access 关闭态）
     * → {@link McpTransportContext#EMPTY}，后续 handler restore(null)=remove，
     * 委托链在 G3（ToolInvokeService.java:265）自然落 TOOL_DENIED_CONTEXT——
     * fail-closed 由既有权威表达，本件零发明拒绝语义。
     */
    @Override
    public McpTransportContext extract(HttpServletRequest request) {
        AuthContext ac = AuthContextHolder.get();
        EXTRACT_COUNT.incrementAndGet();
        lastExtractThreadName = Thread.currentThread().getName();
        lastExtractHadContext = ac != null;
        if (ac != null) {
            CONTEXT_PRESENT_EXTRACTS.incrementAndGet();
            return McpTransportContext.create(Map.of(CTX_KEY, ac));
        }
        return McpTransportContext.EMPTY;
    }

    /** handler 侧读取（不恢复）：exchange 空/键缺失/类型不符一律 null。 */
    public static AuthContext read(McpSyncServerExchange exchange) {
        if (exchange == null) {
            return null;
        }
        McpTransportContext ctx = exchange.transportContext();
        Object v = ctx == null ? null : ctx.get(CTX_KEY);
        return v instanceof AuthContext a ? a : null;
    }

    /**
     * handler 侧恢复：{@code AuthContextHolder.restore(read)} 后返回读到的对象。
     * 与调用方的 {@code finally AuthContextHolder.clear()} 必须成对（裁决二）。
     */
    public static AuthContext restoreFrom(McpSyncServerExchange exchange) {
        lastHandlerThreadName = Thread.currentThread().getName();
        AuthContext ac = read(exchange);
        lastRestoreHitContext = ac != null;
        AuthContextHolder.restore(ac); // null 语义=remove（AuthContextHolder.java:34-40）
        return ac;
    }
}
