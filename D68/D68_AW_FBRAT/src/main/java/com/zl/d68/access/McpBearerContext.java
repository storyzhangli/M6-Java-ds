package com.zl.d68.access;

import com.zl.d68.access.AuthContext;
import com.zl.d68.access.AuthContextHolder;
import com.zl.d68.access.AuthPrincipal;

/**
 * R1-a｜请求态 Bearer 载体：把"当前这笔 HTTP 请求带来的出帧凭据"传给 MCP client 传输层。
 *
 * <p><b>为什么需要它</b>：改造前的 client 注头取自构造期静态位
 * {@code D68_MCP_CLIENT_TOKEN}，{@code httpRequestCustomizer} 的第 5 个形参
 * （{@code McpTransportContext}）被完全忽略——于是模型经 MCP 面调工具时，
 * <b>所有终端用户共用同一个服务账号身份</b>（confused deputy）。本件把 Bearer 的
 * 来源从"装配期常量"换成"请求态"，使 client 能以调用者身份出帧。</p>
 *
 * <p><b>为什么不能复用 {@link AuthContext}</b>：凭据表里只存
 * {@code token_sha256}（单向、不可逆），{@link AuthPrincipal} 的设计纪律是
 * "token 明文永不进入本对象"。因此服务端已解析出的 {@code AuthContext} 在数学上
 * <b>无法反推</b>回可出站使用的 Bearer 原文——身份与凭据是两份东西，必须各存一处。
 * 这也是本件存在的唯一理由，不是 {@code AuthContextHolder} 的重复实现。</p>
 *
 * <p><b>写入面纪律（KP1 同构）</b>：{@link #set(String)} 与 {@link #restore(String)}
 * 刻意<b>包私有</b>，全仓唯一写入点仍是 {@code AuthContextFilter} 的成功分支。
 * 若把 {@code restore} 开放为 public，等于给"模型可控输入 → 出站凭据"留出第二条路，
 * 本件要消除的正是这类旁路，不能自己再造一条。{@link #clear()} 与
 * {@link #snapshot()} 为 public：清空只会使 client 回落服务账号或不出 Authorization
 * 头（fail-closed 方向，见 {@code McpClientBridgeConfiguration}），不构成提权。</p>
 *
 * <p><b>传播纪律</b>：与 {@link AuthContextHolder} 一致——ThreadLocal 只在请求线程有效，
 * 异步/流式线程须"请求线程 {@link #snapshot()} → 任务起点 {@code restore} → 任务结束
 * {@link #clear()}"。跨线程是否真能取到值属<b>实测项</b>（A7），本类注释不宣称结论。</p>
 *
 * <p><b>日志卫生</b>：本类任何方法都不得把取值打印到日志（I9）。诊断只暴露
 * "有无"布尔位，见 {@code McpClientBridgeConfiguration} 的计数器。</p>
 */
public final class McpBearerContext {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private McpBearerContext() {
    }

    /**
     * 请求态写入：仅 {@code com.zl.d68.access} 包内（实际唯一调用方为
     * {@code AuthContextFilter} 身份校验成功分支）可用。
     *
     * @param bearer 已通过格式校验的 Bearer 原文（不含 "Bearer " 前缀），null 归一为空串
     */
    static void set(String bearer) {
        CURRENT.set(bearer == null ? "" : bearer);
    }

    /** 当前请求线程的出帧凭据；无身份返回空串（禁抛异常——由调用方决定回落策略）。 */
    public static String get() {
        String value = CURRENT.get();
        return value == null ? "" : value;
    }

    /** 是否处于"有用户态凭据"状态，供日志与断言使用（不回显内容）。 */
    public static boolean present() {
        return !get().isEmpty();
    }

    /** 请求线程调用，取得可交给下游任务的快照值（可能为空串）。 */
    public static String snapshot() {
        return get();
    }

    /**
     * 任务起点恢复：包私有，理由见类注释"写入面纪律"。
     * 空值等价于移除，避免线程池复用时的脏残留。
     */
    static void restore(String value) {
        if (value == null || value.isEmpty()) {
            CURRENT.remove();
        } else {
            CURRENT.set(value);
        }
    }

    /** 任务/请求结束清理（OncePerRequestFilter 的 finally 位）。 */
    public static void clear() {
        CURRENT.remove();
    }
}
