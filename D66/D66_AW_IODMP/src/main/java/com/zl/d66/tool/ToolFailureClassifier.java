package com.zl.d66.tool;

import com.zl.d66.tool.ToolFailureKind;
import com.zl.d66.tool.ToolSideEffect;
import com.zl.d66.tool.config.ToolRetryPolicy;
import com.zl.d66.tool.port.DataUnavailableException;

import java.util.concurrent.TimeoutException;

/**
 * 失败分类器与「允许重试」判定单点（ 任务书 §4 裁决二、§5.1）。
 *
 * <p><b>为什么必须独立成类</b>：重试授权的判据有两轴——失败<b>分类</b>（{@link ToolFailureKind}）
 * 与副作用<b>等级</b>（{@link ToolSideEffect}）。若把它散在 {@code ToolInvokeService} 的
 * catch 分支里，就会出现「同一个 catch 既判状态又判重试」的双职责热路径，
 * 任何新增分支都可能悄悄放宽写面（I1 是绝对红线）。本类是<b>无状态纯函数</b>，
 * 可脱离 Spring 与真实端口直接单测（T2/T3/T4 族）。</p>
 *
 * <p><b>语义是 allowlist，不是 denylist</b>（F21 原文「仅明确批准的失败可重试」）：
 * {@link #isRetryable} 对未明确列入矩阵的 (sideEffect, kind) 组合<b>一律返回 false</b>。
 * 因此 {@code DB_WRITE} 行、以及新增的第六种分类，天然落在"不重试"一侧——
 * 未来扩分类不会默认获得重试权（fail-closed）。</p>
 *
 * <p><b>本类不得做权限判定</b>：端口线程抛出的 {@code AUTH_*} 前缀异常由
 * {@code ToolInvokeService} 在调用本类<b>之前</b>拦下并走既有码表映射
 * （§13-8 / I7：非 {@code AUTH_} 前缀禁映射 DENIED，反之越权也绝不可当可重试故障）。
 * 本类只处理"确实要归因为技术故障"的异常。</p>
 */
public final class ToolFailureClassifier {

    /**
     * 离线/不可达标记（大小写不敏感，UTF-8 原文匹配）。
     *
     * <p><b>FIX-Q2a</b>：原表含裸词 {@code socket}，会把任何文案里出现 socket 的异常
     * （如 {@code websocket handshake failed}、{@code socketPath 配置缺失}）判成离线。
     * 现改为只认<b>异常类型名</b>（FQN 已进 {@code chainText}）与明确短语：
     * {@code java.net.SocketException} / {@code SocketClosed} / {@code socket closed}。</p>
     */
    private static final String[] OFFLINE_MARKERS = {
            "offline", "connection refused", "connect refused", "unknownhost",
            "no route to host", "unreachable", "不可达", "离线", "连接被拒绝",
            "socketexception", "socketclosed", "socket closed"};

    /**
     * 限流标记。
     *
     * <p><b>FIX-Q2b</b>：原表含裸数字 {@code 429} 的<b>子串</b>匹配——设备号 {@code DV53-4293}、
     * 故障码 {@code E4290}、字节数 {@code 42950} 都会被判限流，进而让一次<b>本不该重投</b>的
     * 上游错误获得重试权（allowlist 被词面误触即等于悄悄放宽矩阵，违反 F21 语义）。
     * 现规则：① 文本类标记照旧；② 数字状态码必须<b>前后非字母数字</b>（{@code 4293} 不匹配），
     * 且同一因果链内必须出现限流语境词（http/status/code/response/状态/响应/请求）。</p>
     */
    private static final String[] RATE_LIMIT_MARKERS = {
            "rate limit", "ratelimit", "too many requests", "toomanyrequests", "retry-after",
            "quota", "throttl", "限流", "配额"};

    /** 限流语境词（与 {@link #STATUS_CODE} 联合判定，禁单靠裸数字）。 */
    private static final String[] RATE_LIMIT_CONTEXT_MARKERS = {
            "http", "status", "code", "response", "状态", "响应", "请求"};

    /** 限流状态码（429 Too Many Requests；503 刻意不计——本仓把 503 归离线/上游，禁在此改判）。 */
    private static final java.util.regex.Pattern STATUS_CODE =
            java.util.regex.Pattern.compile("(?<![0-9a-z])429(?![0-9a-z])");

    /**
     * 重复响应标记。<b>刻意收窄</b>：不含裸词 {@code duplicate}——
     * 数据库唯一键冲突的官方文案即 {@code Duplicate entry ... for key ...}，
     * 那是 D51 幂等重放的<b>正常</b>信号（对外 {@code APPROVAL_IDEMPOTENT_REPLAY(201)}），
     * 把它分类成故障会让幂等面变成失败面（§13-9「夹具 DML 与真库状态混用」的同型陷阱）。
     */
    private static final String[] DUPLICATE_MARKERS = {
            "duplicate response", "duplicateresponse", "dup-response", "重复响应", "重复回执"};

    /** 超时标记。 */
    private static final String[] TIMEOUT_MARKERS = {
            "timeout", "timed out", "超时"};

    /** 异常因果链遍历上限（防自引用链死循环，也防深层包装把语义稀释）。 */
    private static final int MAX_CAUSE_DEPTH = 8;

    private ToolFailureClassifier() {
    }

    /**
     * 异常 → 分类。判定序即优先级（{@code DUPLICATE → RATE_LIMITED → TIMEOUT → OFFLINE}），
     * 依据：重复响应最特异；429 属明确的配额语义；{@code connection timeout} 同时命中
     * 超时与连接类词面时应归超时（超时才是"等待预算用尽"的本义）。
     */
    public static ToolFailureKind classify(Throwable error) {
        if (error == null) {
            return ToolFailureKind.UPSTREAM_ERROR;
        }
        if (error instanceof TimeoutException) {
            return ToolFailureKind.TIMEOUT;
        }
        if (error instanceof DataUnavailableException) {
            return ToolFailureKind.OFFLINE;
        }
        String text = chainText(error);
        if (containsAny(text, DUPLICATE_MARKERS)) {
            return ToolFailureKind.DUPLICATE;
        }
        if (containsAny(text, RATE_LIMIT_MARKERS) || isRateLimitStatusCode(text)) {
            return ToolFailureKind.RATE_LIMITED;
        }
        if (containsAny(text, TIMEOUT_MARKERS)) {
            return ToolFailureKind.TIMEOUT;
        }
        if (containsAny(text, OFFLINE_MARKERS)) {
            return ToolFailureKind.OFFLINE;
        }
        return ToolFailureKind.UPSTREAM_ERROR;
    }

    /**
     * 分级授权矩阵（§4 裁决二第 3 条，allowlist）。
     *
     * <ul>
     * <li>{@code DB_WRITE}：<b>恒 false</b>（I1 绝对红线——写可能已落库，重试即双写；
     * 恢复唯一手段是幂等重放，不是自动重试）。含 {@code DUPLICATE} 亦不放行。</li>
     * <li>{@code REMOTE_READ}：{@code TIMEOUT / OFFLINE / RATE_LIMITED} 放行，
     * 且 {@code TIMEOUT} 单列收紧为「至多 1 次重试」（{@link #maxAttemptsFor}）；
     * {@code UPSTREAM_ERROR / DUPLICATE} 不放行（远程读失败语义不明，异常上抛禁伪装）。</li>
     * <li>{@code NONE / AUDIT_ONLY}：{@code TIMEOUT / UPSTREAM_ERROR / OFFLINE /
     * RATE_LIMITED} 放行（本地纯读，重试至多重复一次读，无副作用）；
     * {@code DUPLICATE} 不放行。</li>
     * <li>{@code RETRY_EXHAUSTED}：永不放行（它本身就是"已用尽"的终态）。</li>
     * </ul>
     */
    public static boolean isRetryable(ToolSideEffect sideEffect, ToolFailureKind kind) {
        if (sideEffect == null || kind == null) {
            return false;
        }
        if (sideEffect == ToolSideEffect.DB_WRITE) {
            return false; // I1：硬禁，先于任何 kind 判定，禁被后续分支覆盖
        }
        return switch (kind) {
            case OFFLINE, RATE_LIMITED -> sideEffect == ToolSideEffect.REMOTE_READ
                    || sideEffect == ToolSideEffect.NONE
                    || sideEffect == ToolSideEffect.AUDIT_ONLY;
            case TIMEOUT -> sideEffect == ToolSideEffect.REMOTE_READ
                    || sideEffect == ToolSideEffect.NONE
                    || sideEffect == ToolSideEffect.AUDIT_ONLY;
            case UPSTREAM_ERROR -> sideEffect == ToolSideEffect.NONE
                    || sideEffect == ToolSideEffect.AUDIT_ONLY;
            case DUPLICATE, RETRY_EXHAUSTED -> false;
        };
    }

    /**
     * 分类别次数上界：{@code DB_WRITE} 恒 1（不可配置突破）；
     * {@code REMOTE_READ + TIMEOUT} 至多 2（即"允许 1 次重试"，§4 矩阵第 3 行）；
     * 不可重试的分类返回 1（等价于不重试）；可重试的分类返回 {@code min(configuredMax, 3)}。
     */
    public static int maxAttemptsFor(ToolSideEffect sideEffect, ToolFailureKind kind,
                                     int configuredMaxAttempts) {
        if (sideEffect == ToolSideEffect.DB_WRITE) {
            return 1;
        }
        if (!isRetryable(sideEffect, kind)) {
            return 1;
        }
        int cap = Math.max(1, Math.min(configuredMaxAttempts, ToolRetryPolicy.MAX_ATTEMPTS_MAX));
        if (sideEffect == ToolSideEffect.REMOTE_READ && kind == ToolFailureKind.TIMEOUT) {
            return Math.min(cap, 2);
        }
        return cap;
    }

    /** 因果链文本（含各层类名，小写归一，深度上限 {@value #MAX_CAUSE_DEPTH}）。 */
    private static String chainText(Throwable error) {
        StringBuilder sb = new StringBuilder();
        Throwable cur = error;
        for (int depth = 0; cur != null && depth < MAX_CAUSE_DEPTH; depth++) {
            sb.append(cur.getClass().getName()).append(' ')
                    .append(String.valueOf(cur.getMessage())).append(' ');
            if (cur.getCause() == cur) {
                break; // 自引用防环
            }
            cur = cur.getCause();
        }
        return sb.toString().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * 数字状态码判定（FIX-Q2b）：{@code 429} 必须<b>成词</b>（前后非字母数字）
     * 且因果链内含限流语境词，才算限流。
     *
     * <p>{@code chainText} 会把各层异常类名一起拼进来，故 {@code HTTP 429} 这类
     * 真限流响应必然带 {@code http}/{@code status}/{@code response} 之一；
     * 而 {@code device DV53-4293 not found} 既无边界成词（429 后紧跟 3），
     * 也无语境词，两次门都不过 → 落 UPSTREAM_ERROR。</p>
     */
    private static boolean isRateLimitStatusCode(String text) {
        if (!STATUS_CODE.matcher(text).find()) {
            return false;
        }
        return containsAny(text, RATE_LIMIT_CONTEXT_MARKERS);
    }

    private static boolean containsAny(String text, String[] markers) {
        for (String marker : markers) {
            if (text.contains(marker)) {
                return true;
            }
        }
        return false;
    }
}
