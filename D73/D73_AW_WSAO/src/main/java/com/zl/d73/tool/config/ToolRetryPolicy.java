package com.zl.d73.tool.config;

import com.zl.d73.tool.ToolSideEffect;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 工具调用重试策略（ 任务书 §4 裁决二、§5.2）。
 *
 * <p><b>为什么不用 {@code org.springframework.retry}</b>（U2 实测结案）：本仓的 spring-retry
 * 是 {@code spring-ai-starter-model-deepseek → spring-ai-autoconfigure-retry → spring-ai-retry}
 * 带进来的<b>未声明传递依赖</b>（{@code org.springframework.retry:spring-retry:2.0.13}，
 * 但工具面若再复用，等于把一个"没有在本仓 pom 声明"的依赖扩到第二个子域——
 * 一旦上游 BOM 变更，工具面重试会无征兆失效。故本类为<b>纯 JDK 实现、零新依赖</b>，
 * 语义对齐模型层范式（{@code ModelAttemptRetryPolicy}/{@code ModelRetryBackOffPolicy}）
 * 而不复用其类型（F24/F28 裁决）。</p>
 *
 * <p><b>三值封闭</b>：{@code maxAttempts}（含首次）、{@code initialBackoffMillis}、
 * {@code maxBackoffMillis}。本代刻意<b>不</b>引入 jitter/倍数可配/分类别独立上界等旋钮——
 * 每多一个可调项就多一处"声明与生效面漂移"的可能（D51 的 {@code chainBudgetMillis}
 * 死配置教训），且 §4 裁决二只授权这三键。</p>
 *
 * <p><b>默认 {@code maxAttempts=1}（fail-closed）</b>，这是本代最关键的取值：
 * {@code permission-side-effect-matrix.json} 逐行在册文案为「不重试」（该文件内
 * {@code retryPolicy} <b>结构键 7 处</b>（L26/52/78/103/129/154/183；词面命中 8 处，
 * L5 属 {@code columnOrder} 数组元素而非键——Q1 扫描实测更正），L183 更是明写
 * 「禁调用方自动重放」），catalog 顶层 {@code policy.retryPolicy} 亦为 {@code "NONE"}
 * （{@code tool-catalog.json:15}）。矩阵属前代冻结件（§8/L1，本轮未获授权改动），
 * 因此<b>默认态必须与在册契约逐字一致</b>，重试能力只在显式配置（测试轨 / 部署侧）时生效。
 * 该口径由 {@code ToolContractConsistencyTest} C 族（契约零漂移）与
 * {@code ToolConfigValidationTest} V-1（默认态即不重试）钉住，而非仅写在注释里。</p>
 *
 * <p><b>退避序列</b>：第 k 次重试（k≥2）前等待
 * {@code min(initialBackoffMillis << (k-2), maxBackoffMillis)}，即 500 → 1000 → 2000(clamp)。
 * {@code initial=0} 表示无退避（快速重投，仅用于测试确定性）。</p>
 */
public record ToolRetryPolicy(int maxAttempts, long initialBackoffMillis, long maxBackoffMillis) {

    // ==== 取值源（唯一，禁在 yml/注释/测试里另立第二套字面量；I9 漂移断言即断这里）====

    /** 含首次在内的最大尝试数。默认 1＝不重试（与 matrix 在册文案一致）。 */
    public static final int MAX_ATTEMPTS_DEFAULT = 1;
    public static final int MAX_ATTEMPTS_MIN = 1;
    /** 上界 3，对齐模型层 {@code ModelCallProperties} 的 {@code @Min(1) @Max(3)}（F20）。 */
    public static final int MAX_ATTEMPTS_MAX = 3;

    /** 首次重试前的退避毫秒。 */
    public static final long INITIAL_BACKOFF_DEFAULT = 500L;
    public static final long INITIAL_BACKOFF_MIN = 0L;
    public static final long INITIAL_BACKOFF_MAX = 5000L;

    /** 退避上限（指数增长的 clamp）。 */
    public static final long MAX_BACKOFF_DEFAULT = 2000L;
    public static final long MAX_BACKOFF_MIN = 0L;
    public static final long MAX_BACKOFF_MAX = 10000L;

    /** 写面尝试数硬上界：无论配置为何值，{@code DB_WRITE} 都不得大于 1（I1）。 */
    public static final int DB_WRITE_ATTEMPTS_HARD_CAP = 1;

    /** 冻结默认实例＝不重试（matrix 在册态）。 */
    public static final ToolRetryPolicy DEFAULT =
            new ToolRetryPolicy(MAX_ATTEMPTS_DEFAULT, INITIAL_BACKOFF_DEFAULT, MAX_BACKOFF_DEFAULT);

    public ToolRetryPolicy {
        validate(maxAttempts, initialBackoffMillis, maxBackoffMillis);
    }

    /** 配置装载入口（越界即抛，消息带实测值与合法区间，与 {@code ToolBudgetPolicy#validate} 同纪律）。 */
    public static ToolRetryPolicy of(int maxAttempts, long initialBackoffMillis, long maxBackoffMillis) {
        return new ToolRetryPolicy(maxAttempts, initialBackoffMillis, maxBackoffMillis);
    }

    /**
     * 三键区间校验。独立成静态方法供 {@code ToolProperties#requireValid()} 复用
     * （装配期与运行期同一把尺，禁两处各写一套界）。
     */
    public static void validate(int maxAttempts, long initialBackoffMillis, long maxBackoffMillis) {
        if (maxAttempts < MAX_ATTEMPTS_MIN || maxAttempts > MAX_ATTEMPTS_MAX) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: max-attempts 越界（实测=" + maxAttempts
                    + "，合法 " + MAX_ATTEMPTS_MIN + ".." + MAX_ATTEMPTS_MAX + "，默认 "
                    + MAX_ATTEMPTS_DEFAULT + "）");
        }
        if (initialBackoffMillis < INITIAL_BACKOFF_MIN || initialBackoffMillis > INITIAL_BACKOFF_MAX) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: retry-initial-backoff-millis 越界（实测="
                    + initialBackoffMillis + "，合法 " + INITIAL_BACKOFF_MIN + ".." + INITIAL_BACKOFF_MAX + "）");
        }
        if (maxBackoffMillis < MAX_BACKOFF_MIN || maxBackoffMillis > MAX_BACKOFF_MAX) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: retry-max-backoff-millis 越界（实测="
                    + maxBackoffMillis + "，合法 " + MAX_BACKOFF_MIN + ".." + MAX_BACKOFF_MAX + "）");
        }
        if (maxBackoffMillis < initialBackoffMillis) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: retry-max-backoff-millis(" + maxBackoffMillis
                    + ") 必须 >= retry-initial-backoff-millis(" + initialBackoffMillis + ")，否则退避被反向裁剪");
        }
    }

    /**
     * 统一不等式（§4 裁决二第 4 条，<b>必须</b>启动期成立，I8）：
     *
     * <pre>acquireWaitMillis + n × timeoutMillis + Σ backoff(k, k=2..n) ≤ chainBudgetMillis</pre>
     *
     * <p>{@code Σ backoff} 取本类真实退避序列的<b>上界</b>（指数 + clamp），不用
     * {@code (n-1) × initial} 的线性估算——后者在 {@code maxBackoff} 大于
     * {@code initial} 时会低估最坏耗时，等于放行一个真实会超链预算的配置。
     * 任务书示例（{@code n=2: 250+2×3000+500=6750 ≤ 10000 ✓}；
     * {@code n=3: 250+3×3000+1500=10750 > 10000 ✗}）与本式判定一致。</p>
     *
     * <p>{@code chainBudgetMillis ≤ 0} 视为链时轴未启用，不等式不适用（与
     * {@code ToolBudgetGuard} 链时轴的 {@code > 0} 判据同口径）。</p>
     */
    public static void validateBudgetInequality(long acquireWaitMillis, int timeoutMillis,
                                                int maxAttempts, long initialBackoffMillis,
                                                long maxBackoffMillis, long chainBudgetMillis) {
        validate(maxAttempts, initialBackoffMillis, maxBackoffMillis);
        if (chainBudgetMillis <= 0) {
            return;
        }
        // FIX-Q3：算式的两个求和项必须用<b>同一个</b> n。原实现 timeout 项用裸 maxAttempts、
        // 退避项用 totalBackoffMillis 内部钳制后的 n——一旦有调用方绕过 validate() 直接
        // 传 n>3，就会"timeout 按 9 次算、退避按 3 次算"，得到一个既非真实也非保守的混合值。
        // 现统一钳制（validate 已保证 1..3，故此改动对合法入参逐字等价，仅堵越界路径）。
        final int n = clampAttempts(maxAttempts);
        final long backoffSum = totalBackoffMillis(n, initialBackoffMillis, maxBackoffMillis);
        long worst = acquireWaitMillis + (long) n * timeoutMillis + backoffSum;
        if (worst > chainBudgetMillis) {
            throw new IllegalStateException("TOOL_CONFIG_INVALID: 重试最坏耗时越出链预算（acquireWait="
                    + acquireWaitMillis + " + " + n + "×timeout=" + timeoutMillis
                    + " + Σbackoff=" + backoffSum
                    + " = " + worst + " ms > chainBudget=" + chainBudgetMillis
                    + " ms）。请降低 max-attempts / timeout，或提高 chain-budget-millis");
        }
    }

    /** 尝试数钳制（唯一口径，供不等式与退避求和共用；越界入参不会被静默放大）。 */
    public static int clampAttempts(int maxAttempts) {
        return Math.max(MAX_ATTEMPTS_MIN, Math.min(maxAttempts, MAX_ATTEMPTS_MAX));
    }

    /** 前 {@code maxAttempts-1} 次退避之和（序列上界，与 {@link #backoffMillisBefore} 同式）。 */
    public static long totalBackoffMillis(int maxAttempts, long initialBackoffMillis, long maxBackoffMillis) {
        long sum = 0L;
        for (int attempt = 2; attempt <= clampAttempts(maxAttempts); attempt++) {
            sum += backoffFor(attempt, initialBackoffMillis, maxBackoffMillis);
        }
        return sum;
    }

    /** 第 {@code attempt} 次（attempt≥2）执行前应等待的毫秒数；attempt≤1 返回 0。 */
    public static long backoffFor(int attempt, long initialBackoffMillis, long maxBackoffMillis) {
        if (attempt <= 1 || initialBackoffMillis <= 0) {
            return 0L;
        }
        int shift = Math.min(attempt - 2, 30); // 防移位溢出
        long raw = initialBackoffMillis << shift;
        if (raw < 0) { // 溢出兜底
            return Math.max(0L, maxBackoffMillis);
        }
        return Math.min(raw, Math.max(0L, maxBackoffMillis));
    }

    /** 第 attempt 次前应等待的毫秒数（实例面）。 */
    public long backoffMillisBefore(int attempt) {
        return backoffFor(attempt, initialBackoffMillis, maxBackoffMillis);
    }

    /**
     * 按副作用等级收敛尝试数：<b>写面硬顶 1</b>（{@link #DB_WRITE_ATTEMPTS_HARD_CAP}），
     * 不可被配置突破——这是 I1 在策略层的第二道锁（第一道是
     * {@code ToolFailureClassifier#isRetryable} 恒 false）。两道锁同时失效才会出现
     * 写面自动重试，故本代为其配双断言测试（T3 族）。
     */
    public int effectiveMaxAttempts(ToolSideEffect sideEffect) {
        if (sideEffect == ToolSideEffect.DB_WRITE) {
            return DB_WRITE_ATTEMPTS_HARD_CAP;
        }
        return Math.max(MAX_ATTEMPTS_MIN, Math.min(maxAttempts, MAX_ATTEMPTS_MAX));
    }

    /** 是否等价于"不重试"（默认态判定，供一致性断言与日志）。 */
    public boolean retryDisabled() {
        return effectiveMaxAttempts(ToolSideEffect.NONE) <= MAX_ATTEMPTS_MIN;
    }

    /**
     * 单工具最坏链时算式的输入（FIX-Q1）。
     *
     * <p><b>为什么必须逐工具判</b>：全局不等式（{@link #validateBudgetInequality}）只能用
     * 一个 {@code timeoutMillis} 代入，而<b>运行期真实等待值取的是契约面
     * {@code ToolDefinitionSpec#timeoutMillis}</b>（{@code ToolInvokeService:425/427} 经
     * {@code effectiveWaitMillis} 传入），不是 {@code ToolProperties#timeoutMillis}
     * （后者只是配置侧默认/覆盖上界，{@code ToolBudgetGuard:111} 才用它）。
     * 两轴现值巧合相等（都＝3000），所以本代没炸；一旦某工具在 catalog 里声明更大超时，
     * 启动期就会<b>低估</b>最坏耗时、放行一个运行期真会越出链预算的配置（I8 失守）。</p>
     */
    public record AttemptCeiling(ToolSideEffect sideEffect, int timeoutMillis) {
    }

    /**
     * 逐工具最坏链时越界清单（纯函数，可脱离 Spring 单测）。
     *
     * <p>对每个工具按<b>该工具实际可用的尝试上界</b>计算
     * {@code acquireWait + n_i × timeout_i + Σbackoff(n_i)}（写面 {@code n_i} 恒 1，
     * 其余取策略钳制值），返回越出 {@code chainBudgetMillis} 的工具描述串列表；
     * <b>空表＝全部通过</b>。{@code chainBudgetMillis ≤ 0} 视为链时轴未启用，返回空表
     * （与全局不等式同口径，禁自造第二套"预算关闭时怎么算"）。</p>
     */
    public static List<String> perToolWorstCaseViolations(long acquireWaitMillis,
                                                          Map<String, AttemptCeiling> tools,
                                                          int maxAttempts, long initialBackoffMillis,
                                                          long maxBackoffMillis, long chainBudgetMillis) {
        if (chainBudgetMillis <= 0 || tools == null || tools.isEmpty()) {
            return List.of();
        }
        List<String> bad = new ArrayList<>();
        for (Map.Entry<String, AttemptCeiling> e : tools.entrySet()) {
            AttemptCeiling c = e.getValue();
            if (c == null || c.sideEffect() == null) {
                continue; // 无副作用档位＝不在册，交由契约对账面判，本式不猜
            }
            int n = c.sideEffect() == ToolSideEffect.DB_WRITE
                    ? DB_WRITE_ATTEMPTS_HARD_CAP : clampAttempts(maxAttempts);
            long timeout = Math.max(0, c.timeoutMillis());
            long worst = acquireWaitMillis + (long) n * timeout
                    + totalBackoffMillis(n, initialBackoffMillis, maxBackoffMillis);
            if (worst > chainBudgetMillis) {
                bad.add(e.getKey() + "（sideEffect=" + c.sideEffect() + ", timeout=" + timeout
                        + ", n=" + n + ", worst=" + worst + " ms）");
            }
        }
        return bad;
    }

    /** 日志友好串。 */
    @Override
    public String toString() {
        return "ToolRetryPolicy[maxAttempts=" + maxAttempts + ", initialBackoffMillis="
                + initialBackoffMillis + ", maxBackoffMillis=" + maxBackoffMillis
                + ", retryDisabled=" + retryDisabled() + "]";
    }
}
