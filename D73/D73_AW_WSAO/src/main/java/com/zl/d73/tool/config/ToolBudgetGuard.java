package com.zl.d73.tool.config;

import com.zl.d73.access.AuthContext;
import com.zl.d73.access.AuthContextHolder;
import com.zl.d73.tool.config.ToolBudgetDecision;
import com.zl.d73.tool.config.ToolBudgetPolicy;
import com.zl.d73.tool.config.ToolProperties;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * 工具调用预算闸（任务书 §1 需求②、§7.2-②，落点在 {@code ToolInvokeService} 执行器调用之前）。
 *
 * <p><b>三轴判定顺序</b>（顺序即语义，写死在 {@link #acquire()} 内并在策略文档复述）：</p>
 * <ol>
 * <li>链时轴：本身份本窗口已累计执行毫秒 ≥ 链预算 → 拒 {@code CHAIN_BUDGET}；</li>
 * <li>次数轴：本身份本窗口第 N+1 次 &gt; 上限 → 拒 {@code INVOCATION_WINDOW}（先计后判，
 *     被拒的那一次同样计入——"第 3 次被拒"必须能从 perTurn 读出 3）；</li>
 * <li>并发轴：{@code tryAcquire(acquire-wait)} 带超时取许可，取不到即拒
 *     {@code CONCURRENCY}——<b>禁阻塞 acquire</b>（②A-4：排队不吃执行预算）。</li>
 * </ol>
 *
 * <p>先判便宜且语义明确的两个轴、最后才占许可，避免"取了许可又被次数轴退回"的抖动。
 * 计数顺序选"先计后判"而非"成功才计"：后者会让失控循环每轮都从 1 重新数，
 * 上限形同虚设（§7.3 陷阱原文）。</p>
 *
 * <p><b>身份轴口径（KP1 同源）</b>：计数键只取服务端 {@link AuthContextHolder} 的
 * {@code tenantId|userId}，<b>禁读请求体声明的任何身份字段</b>（F23 铁律）。无可信身份
 * （未登录）时次数轴与链时轴不参与（{@code perTurn=0}），仅并发轴生效——随后 G3 权限门
 * 会把该调用拒成 {@code TOOL_DENIED_CONTEXT}，故未登录路径既不产生计次也不产生计频
 * 记录（②B-4）。</p>
 *
 * <p><b>条目生命周期（R2-01）</b>：{@code windows} 若只原地滚动，在册身份数会随身份基数
 * 单调上升（无界驻留）。现每次 {@code acquire} 走一次摊销驱逐（每窗口周期至多全表扫一次，
 * idle ≥ 2×windowMillis 才移除，两参 remove 防误删新窗口）；被驱逐身份必然已过期，
 * 回来时从 1 重新计次，与滚动归零同义，故不产生配额复活或漏放。</p>
 *
 * <p><b>拒绝语义（禁互洗）</b>：本闸只出布尔判定 + 闸名 + 用量/阈值，不写台账、
 * 不碰权限判定；放行/拒绝一律沿用既有三分码族，预算拒绝复用 {@code TOOL_TIMEOUT}
 * （既有 12 码内唯一预算语义码，禁新码）。释放由调用方在 {@code finally} 兜底
 * （dry-run、超时、异常、空结果四路径同样计数计时）。</p>
 */
public final class ToolBudgetGuard {

    /** 许可凭据：service 侧唯一的释放凭据（permitHeld 决定是否真的归还）。 */
    public record Lease(ToolBudgetDecision decision, String identityKey, boolean permitHeld,
                        WindowState window, long startedAtMillis) {

        public boolean admitted() {
            return decision != null && decision.admitted();
        }

        public ToolBudgetDecision decision() {
            return decision == null ? ToolBudgetDecision.NOT_EVALUATED : decision;
        }
    }

    /** 单身份窗口态（先计后判；窗口过期即整体归零重来）。 */
    public static final class WindowState {
        private long windowStartMillis;
        private int issuedInvocations;
        private long usedMillis;

        WindowState(long windowStartMillis) {
            this.windowStartMillis = windowStartMillis;
        }

        /** 只读快照：测试与诊断用，禁外部改。 */
        public synchronized int issued() {
            return issuedInvocations;
        }

        public synchronized long usedMillis() {
            return usedMillis;
        }
    }

    private final int maxConcurrentInvocations;
    private final int maxInvocationsPerWindow;
    private final long windowMillis;
    private final long acquireWaitMillis;
    private final int chainBudgetMillis;
    private final int timeoutMillis;
    private final LongSupplier clock;

    private final Semaphore permits;
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicLong admittedTotal = new AtomicLong();
    private final AtomicLong rejectedTotal = new AtomicLong();
    private final ConcurrentHashMap<String, WindowState> windows = new ConcurrentHashMap<>();
    /** 上次全表驱逐时戳（R2-01）：每窗口周期至多扫一次，避免每次 acquire 走 O(n)。 */
    private final AtomicLong lastSweepMillis = new AtomicLong(Long.MIN_VALUE);

    public ToolBudgetGuard(ToolProperties properties) {
        this(properties, System::currentTimeMillis);
    }

    /** 时钟可注入：窗口滚动与链时累加必须可确定性测试（禁 sleep 等真实 60 s）。 */
    public ToolBudgetGuard(ToolProperties properties, LongSupplier clock) {
        this.maxConcurrentInvocations = properties.getMaxConcurrentInvocations();
        this.maxInvocationsPerWindow = properties.getMaxInvocationsPerWindow();
        this.windowMillis = properties.getInvocationWindowMillis();
        this.acquireWaitMillis = properties.getInvocationAcquireWaitMillis();
        this.chainBudgetMillis = properties.getChainBudgetMillis();
        this.timeoutMillis = properties.getTimeoutMillis();
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.permits = new Semaphore(this.maxConcurrentInvocations, true);
    }

    /**
     * 取预算许可。<b>必须在 G2 之后、G3 之前调用</b>（任务书 §7.2-② 许可获取点钉死），
     * 且调用方必须把 {@code release} 放进覆盖全部分支的 {@code finally}。
     */
    public Lease acquire() {
        return acquire(currentIdentityKey());
    }

    /** 身份键显式入参重载：单测免依赖 ThreadLocal 即可断言三轴语义（非生产通路）。 */
    public Lease acquire(String identityKey) {
        long now = clock.getAsLong();
        WindowState window = identityKey == null ? null : windowFor(identityKey, now);

        int perTurn = 0;
        long chainUsed = 0L;
        if (window != null) {
            synchronized (window) {
                chainUsed = window.usedMillis;
                // ① 链时轴：先判，用尽即拒（不占次数、不占许可）
                if (chainBudgetMillis > 0 && chainUsed >= chainBudgetMillis) {
                    rejectedTotal.incrementAndGet();
                    return new Lease(ToolBudgetDecision.rejected(ToolBudgetPolicy.GATE_CHAIN_BUDGET,
                            (int) Math.min(chainUsed, Integer.MAX_VALUE), chainBudgetMillis,
                            window.issuedInvocations, active.get(), maxConcurrentInvocations,
                            chainUsed, chainBudgetMillis, true), identityKey, false, window, now);
                }
                // ② 次数轴：先计后判（被拒的那一次同样计入）
                perTurn = ++window.issuedInvocations;
                if (perTurn > maxInvocationsPerWindow) {
                    rejectedTotal.incrementAndGet();
                    return new Lease(ToolBudgetDecision.rejected(
                            ToolBudgetPolicy.GATE_INVOCATION_WINDOW, perTurn,
                            maxInvocationsPerWindow, perTurn, active.get(),
                            maxConcurrentInvocations, chainUsed, chainBudgetMillis, true),
                            identityKey, false, window, now);
                }
            }
        }

        // ③ 并发轴：带超时试取许可，取不到即拒（禁排队吃预算）
        boolean got;
        try {
            got = permits.tryAcquire(acquireWaitMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            got = false;
        }
        int activeNow = got ? active.incrementAndGet() : active.get();
        if (!got) {
            int perTurnKept = rollbackCount(window) ? perTurn - 1 : perTurn; // 未执行的尝试不占配额
            rejectedTotal.incrementAndGet();
            return new Lease(ToolBudgetDecision.rejected(ToolBudgetPolicy.GATE_CONCURRENCY,
                    activeNow, maxConcurrentInvocations, perTurnKept, activeNow,
                    maxConcurrentInvocations, chainUsed, chainBudgetMillis, window != null),
                    identityKey, false, window, now);
        }

        admittedTotal.incrementAndGet();
        return new Lease(ToolBudgetDecision.admitted(activeNow, maxConcurrentInvocations, perTurn,
                activeNow, maxConcurrentInvocations, chainUsed, chainBudgetMillis, window != null),
                identityKey, true, window, now);
    }

    /**
     * 归还许可并把本次实际耗时累进链时轴。幂等：未占许可的 Lease（含 null）直接返回。
     */
    public void release(Lease lease) {
        if (lease == null || !lease.permitHeld()) {
            return;
        }
        permits.release();
        int now = active.decrementAndGet();
        if (now < 0) {
            active.set(0); // 释放多于获取＝调用方分支漏配对，纠偏并留痕（禁负数污染断言）
        }
        WindowState window = lease.window();
        if (window != null) {
            long elapsed = Math.max(0L, clock.getAsLong() - lease.startedAtMillis());
            synchronized (window) {
                window.usedMillis += elapsed;
            }
        }
    }

    /** 链预算毫秒（service.chainBudget() 的唯一取值源，接线点②）。 */
    public long chainBudgetMillis() {
        return chainBudgetMillis;
    }

    public int activeInvocations() {
        return active.get();
    }

    public int maxConcurrentInvocations() {
        return maxConcurrentInvocations;
    }

    public int maxInvocationsPerWindow() {
        return maxInvocationsPerWindow;
    }

    public long windowMillis() {
        return windowMillis;
    }

    public long acquireWaitMillis() {
        return acquireWaitMillis;
    }

    public int timeoutMillis() {
        return timeoutMillis;
    }

    public long admittedTotal() {
        return admittedTotal.get();
    }

    public long rejectedTotal() {
        return rejectedTotal.get();
    }

    /** 在册身份数（条目生命周期断言用：清理＝{@link #sweepIdle} 惰性驱逐，无后台线程）。 */
    public int trackedIdentities() {
        return windows.size();
    }

    /** 回滚一次未执行的尝试；返回是否真的回滚（供上报口径与窗口态一致）。 */
    private boolean rollbackCount(WindowState window) {
        if (window == null) {
            return false;
        }
        synchronized (window) {
            if (window.issuedInvocations > 0) {
                window.issuedInvocations--; // 未执行的尝试不占次数配额
                return true;
            }
            return false;
        }
    }

    /** 取（或建）身份窗口，并顺带做一次摊销驱逐。 */
    private WindowState windowFor(String identityKey, long now) {
        WindowState created = new WindowState(now);
        WindowState window = windows.putIfAbsent(identityKey, created);
        window = window == null ? created : window;
        synchronized (window) {
            if (now - window.windowStartMillis >= windowMillis) {
                window.windowStartMillis = now;  // 滚动：整体归零（②B-5 断言点）
                window.issuedInvocations = 0;
                window.usedMillis = 0L;
            }
        }
        sweepIdle(now);
        return window;
    }

    /**
     * 摊销式驱逐（R2-01）：每个窗口周期至多全表扫一次；仅移除连续 idle ≥
     * {@link ToolBudgetPolicy#EVICT_IDLE_FACTOR} × windowMillis 的条目。
     *
     * <p><b>语义无损论证</b>：可被驱逐的条目必然已过期，而同身份下次访问本就要滚动归零、
     * 从 1 重新计次（②B-5），因此"删除过期条目"与"原地重置过期条目"的可观测行为完全一致——
     * 既不复活旧配额，也不放宽任何上限。在用身份（idle &lt; 2×window）永不被触碰。
     * 两参 {@code remove(key, value)} 防误删并发线程刚放入的同键新窗口。
     * 在册数越上限即刻强制扫一次（此时若仍超限，说明全是活跃身份，属真实负载而非泄漏）。
     */
    private void sweepIdle(long now) {
        long last = lastSweepMillis.get();
        boolean overCap = windows.size() > ToolBudgetPolicy.MAX_TRACKED_IDENTITIES;
        if (!overCap && last != Long.MIN_VALUE && now - last < windowMillis) {
            return;
        }
        if (!lastSweepMillis.compareAndSet(last, now)) {
            return; // 已有线程在扫，本次让路（驱逐不追求即时性）
        }
        long idleLimit = ToolBudgetPolicy.EVICT_IDLE_FACTOR * windowMillis;
        for (Map.Entry<String, WindowState> e : windows.entrySet()) {
            WindowState w = e.getValue();
            boolean idle;
            synchronized (w) {
                idle = now - w.windowStartMillis >= idleLimit;
            }
            if (idle) {
                windows.remove(e.getKey(), w);
            }
        }
    }

    /** 身份键只来自服务端 ThreadLocal（KP1）；无可信身份返回 null＝不参与次数/链时轴。 */
    private static String currentIdentityKey() {
        AuthContext auth = AuthContextHolder.get();
        if (auth == null || auth.userId() == null || auth.userId().isBlank()) {
            return null;
        }
        return auth.tenantId() + "|" + auth.userId();
    }
}
