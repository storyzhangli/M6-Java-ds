package com.zl.d70.tool.config;

import com.zl.d70.tool.config.ToolProperties;
import com.zl.d70.tool.config.ToolRetryPolicy;

/**
 * 工具调用预算的<b>唯一取值源</b>（任务书 §1 需求②、§7.2-①A/②A、§5.3-②）。
 *
 * <p>存在理由：阈值此前散落在 yml 声明、catalog {@code policy} 段与代码常量三处，
 * 任一改动都会造成"声明与生效面漂移"（F17/D-06 的根因形态）。本类集中承载默认值与
 * 合法区间，{@link ToolProperties#requireValid()} 与 {@code ToolBudgetGuard} 都从这里取值，
 * 界外即启动失败（禁静默回落到默认）。</p>
 *
 * <p><b>默认值复算过程（②A 四条逐条给理由，非拍脑袋）</b>：</p>
 * <ol>
 * <li>{@code MAX_CONCURRENT_DEFAULT=8}——{@code max-concurrent-invocations} 建议区间 4–8。
 *     取上界 8 的理由：F24 实测 yml 无 Hikari 池配置 → 走 Spring Boot 默认
 *     {@code maximum-pool-size=10}；6 枚工具中 3 枚（manual/ticket/spare）可触库，
 *     闸值须 &lt; 池容量以免工具面把连接抽干、饿死主链 chat 路径；留 2 个连接给
 *     主链与审计面 → 8。</li>
 * <li>{@code MAX_INVOCATIONS_DEFAULT=16}——建议区间 16–48。取下界 16：一轮 ReAct 典型
 *     4–6 步、每步最多 2 次并行工具调用＝12 次，上浮 4 作突发余量；再高即失去
 *     "失控循环止损"意义（成本/耗时双杀，F18 每调用都走 DB/语料读面）。</li>
 * <li>{@code WINDOW_MILLIS_DEFAULT=60000}——F23 实测服务端<b>无 session 轴</b>
 *     （{@code AuthContext}=userId/tenantId/deptId/deviceScopes/role，无会话号），
 *     真"单轮"不可得 → 以 60 s 滚动窗口近似"一轮"（一次用户消息到模型停轮的 P95
 *     跨度），身份键＝{@code tenantId|actorUserId}。真解是 D49 N2 的
 *     {@code two_auth_principal}（须建表，L1 禁未授权 DDL）→ 本类只固化近似口径并
 *     在策略文档写明，禁把它当 session 轴宣传。</li>
 * <li>{@code ACQUIRE_WAIT_MILLIS_DEFAULT=250}——必须 {@code 0 < wait < timeoutMillis
 *     (3000)}，否则闸等待吃掉执行预算；250 ms 使"等位 + 单工具超时 = 3250 ms"
 *     仍远小于链预算 10000 ms（KP08）。取 0 即退化为不等位直接拒，对突发抖动过敏感。</li>
 * </ol>
 *
 * <p>区间即校验契约：越界＝配置错误，启动期抛
 * {@code TOOL_CONFIG_INVALID}（复用既有异常类型，不新增错误码——KP01）。</p>
 */
public final class ToolBudgetPolicy {

    /** 轴一：同时在途调用数上限（并发轴）。 */
    public static final int MAX_CONCURRENT_DEFAULT = 8;
    public static final int MAX_CONCURRENT_MIN = 1;
    public static final int MAX_CONCURRENT_MAX = 16;

    /** 轴二：同一身份窗口内累计调用次数上限（次数轴，含被本闸拒绝的那一次）。 */
    public static final int MAX_INVOCATIONS_DEFAULT = 16;
    public static final int MAX_INVOCATIONS_MIN = 1;
    public static final int MAX_INVOCATIONS_MAX = 256;

    /** 轴二的时间载体：滚动窗口毫秒（"一轮"的服务端近似，见类注释第 3 条）。 */
    public static final long WINDOW_MILLIS_DEFAULT = 60_000L;
    public static final long WINDOW_MILLIS_MIN = 1_000L;
    public static final long WINDOW_MILLIS_MAX = 600_000L;

    /** 并发许可等待上限毫秒（必须落在 (0, 单工具超时) 内）。 */
    public static final long ACQUIRE_WAIT_MILLIS_DEFAULT = 250L;
    public static final long ACQUIRE_WAIT_MILLIS_MIN = 0L;
    public static final long ACQUIRE_WAIT_MILLIS_MAX = 2_000L;

    /** 闸拒绝时的机器码语义名（12 码封闭集内唯一预算语义码，禁新码）。 */
    public static final String BUDGET_REASON_CODE = "TOOL_TIMEOUT";

    /** 三道闸名（进响应 {@code budgetGate} 与策略文档，禁自造第四闸名）。 */
    public static final String GATE_NONE = "NONE";
    public static final String GATE_CONCURRENCY = "CONCURRENCY";
    public static final String GATE_INVOCATION_WINDOW = "INVOCATION_WINDOW";
    public static final String GATE_CHAIN_BUDGET = "CHAIN_BUDGET";

    /**
     * 在册身份窗口条目上限（R2-01 内存护栏）。<b>刻意不作 yml 可调项</b>：它是资源边界
     * 而非业务阈值，可调会让"配额何时被驱逐"随配置漂移，产生第二套口径。
     * 取值依据：单条 {@code WindowState}（3 字段 + map 节点）量级约 64 B，4096 条约 256 KB；
     * 在册数上界＝窗口期内活跃身份数，本模块 6 工具/低并发场景远低于该量级，属纯余量。
     */
    public static final int MAX_TRACKED_IDENTITIES = 4096;

    /** 空闲驱逐倍率：条目连续 idle ≥ 本值 × windowMillis 才可被 sweep 移除（2 倍给跨窗口在途留裕度）。 */
    public static final long EVICT_IDLE_FACTOR = 2L;

    private ToolBudgetPolicy() {
    }

    /** 越界即抛（消息带实测值与合法区间，可直接抄进 state 件 §10）。 */
    public static void validate(int maxConcurrentInvocations, int maxInvocationsPerWindow,
                                long windowMillis, long acquireWaitMillis, int timeoutMillis) {
        if (maxConcurrentInvocations < MAX_CONCURRENT_MIN || maxConcurrentInvocations > MAX_CONCURRENT_MAX) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: max-concurrent-invocations 越界（实测="
                    + maxConcurrentInvocations + "，合法 " + MAX_CONCURRENT_MIN + ".." + MAX_CONCURRENT_MAX + "）");
        }
        if (maxInvocationsPerWindow < MAX_INVOCATIONS_MIN || maxInvocationsPerWindow > MAX_INVOCATIONS_MAX) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: max-invocations-per-window 越界（实测="
                    + maxInvocationsPerWindow + "，合法 " + MAX_INVOCATIONS_MIN + ".." + MAX_INVOCATIONS_MAX + "）");
        }
        if (windowMillis < WINDOW_MILLIS_MIN || windowMillis > WINDOW_MILLIS_MAX) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: invocation-window-millis 越界（实测="
                    + windowMillis + "，合法 " + WINDOW_MILLIS_MIN + ".." + WINDOW_MILLIS_MAX + "）");
        }
        if (acquireWaitMillis < ACQUIRE_WAIT_MILLIS_MIN || acquireWaitMillis > ACQUIRE_WAIT_MILLIS_MAX) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: acquire-wait-millis 越界（实测="
                    + acquireWaitMillis + "，合法 " + ACQUIRE_WAIT_MILLIS_MIN + ".." + ACQUIRE_WAIT_MILLIS_MAX + "）");
        }
        // ②A-4 的结构性约束：等待不得吃掉执行预算（KP08 推论）
        if (acquireWaitMillis >= timeoutMillis) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: acquire-wait-millis(" + acquireWaitMillis
                    + ") 必须 < timeoutMillis(" + timeoutMillis + ")，否则闸等待挤占单工具预算");
        }
    }

    /**
     *  重载（§4 裁决二第 4 条）：在三轴区间之上再钉<b>统一不等式</b>——
     *
     * <pre>acquireWaitMillis + n × timeoutMillis + Σ backoff ≤ chainBudgetMillis</pre>
     *
     * <p>为什么要并进本件而不是只在 {@code ToolProperties} 里另写一段：本类是阈值与
     * 不等式的<b>唯一取值源</b>（类注释既有纪律），不等式若散到配置类，就会出现
     * "装配期一套尺、单测另一套尺"的漂移（D51 的 {@code chainBudgetMillis} 死配置教训）。
     * 判定的实际算式在 {@link ToolRetryPolicy#validateBudgetInequality}（含退避序列上界），
     * 本方法只做串联，禁在此重复算式。</p>
     *
     * <p><b>旧 5 参重载保留且行为逐字不变</b>：前代移植的预算闸测试仍按 5 参调用，
     * 不等式仅在带重试参数的新入口生效（默认 {@code n=1} 时亦恒成立）。</p>
     */
    public static void validate(int maxConcurrentInvocations, int maxInvocationsPerWindow,
                                long windowMillis, long acquireWaitMillis, int timeoutMillis,
                                int maxAttempts, long initialBackoffMillis, long maxBackoffMillis,
                                long chainBudgetMillis) {
        validate(maxConcurrentInvocations, maxInvocationsPerWindow, windowMillis, acquireWaitMillis,
                timeoutMillis);
        ToolRetryPolicy.validateBudgetInequality(acquireWaitMillis, timeoutMillis, maxAttempts,
                initialBackoffMillis, maxBackoffMillis, chainBudgetMillis);
    }
}
