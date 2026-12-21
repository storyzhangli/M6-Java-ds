package com.zl.d68.mcp;

import com.zl.d68.mcp.McpToolBundle;
import io.modelcontextprotocol.client.McpSyncClient;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * 代次归属：新增主源码件（任务书 §4 裁决一 甲案／§1 R1-b／D-01 甲，零 pom、零新端点）。
 * 关联实物锚：{@code McpToolBundle#connected()}——本件存在的全部理由。
 *
 * <p><b>要解决的问题（在册机制根因）</b>：{@code McpToolBundle.connected()} 的判据是
 * {@code ensureInitialized() + anyMatch(McpSyncClient::isInitialized)}，而
 * {@code isInitialized()} 是<b>客户端本地握手状态位</b>——它只回答「这个 client 有没有完成过
 * initialize 交换」，不回答「服务端现在还活着吗」。因此
 * <b>服务端重启／进程消失后该位仍为 true，{@code connected()} 继续报真</b>，
 * </p>
 *
 * <p><b>本件的判据</b>：在本地状态位之上加一次<b>有界探活</b>（{@link McpSyncClient#ping()}），
 * 把「连接状态」与「服务存活」分成两轴，输出三态：
 * <ul>
 *   <li>{@link State#NEVER_CONNECTED}——没有一个 client 完成过握手（从未连上，非「连不上」）；</li>
 *   <li>{@link State#HANDED_BUT_DEAD}——已握手但探活失败或越预算（服务端已死／半死）；</li>
 *   <li>{@link State#ALIVE}——已握手且探活在预算内返回（唯一可称为健康的状态）。</li>
 * </ul>
 * 三态各自独立可断言，禁把 {@code HANDED_BUT_DEAD} 洗成 {@code NEVER_CONNECTED}，
 * 也禁把探活失败降级为「健康但慢」。</p>
 *
 * <p><b>纪律</b>：本件<b>零判定权威</b>（不参与授权、不改白名单、不触碰
 * {@code ToolStatus}/{@code ToolReasonCode} 封闭集），<b>零副作用</b>（除一次协议层 ping 外
 * 不发任何业务请求），<b>不注册为任何 {@code ToolCallback}/{@code ToolCallbackProvider}
 * bean</b>（守卫收集面不受影响，与 {@link McpToolBundle} 同形制），
 * <b>不新增 HTTP 端点</b>（D-01 甲；观测口即本类的 {@link Snapshot} 返回值）。
 * 诊断字符串只含枚举名／异常类型简单名／布尔位，绝不含凭据、URL 查询串或响应体（I10）。</p>
 */
public final class McpClientHealthProbe {

    /** 健康三态（封闭枚举，禁扩第 4 值；扩值须先扩判据再扩码）。 */
    public enum State {
        /** 没有任何 client 完成过 initialize。 */
        NEVER_CONNECTED,
        /** 至少一个 client 已握手，但探活失败或越预算。 */
        HANDED_BUT_DEAD,
        /** 至少一个 client 已握手且探活在预算内成功。 */
        ALIVE,
        /** 本代压根没有 client bean（闸未开／未装配），与「从未连上」语义不同，单列。 */
        ABSENT
    }

    /**
     * 一次健康观测的完整快照。
     *
     * @param state             三态之一（或 {@link State#ABSENT}）
     * @param handed            已握手的 client 数（本地状态位轴）
     * @param probed            实际探活的 client 数（{@code handed==0} 时为 0，不发无谓帧）
     * @param alive             探活成功的 client 数
     * @param elapsedMillis     本次观测总耗时（含探活阻塞）
     * @param budgetMillis      生效的单 client 探活预算
     * @param lastFailureKind   最近一次探活失败的异常类型简单名（无失败为 {@code "none"}）
     */
    public record Snapshot(State state, int handed, int probed, int alive,
                           long elapsedMillis, long budgetMillis, String lastFailureKind) {

        /** 仅当三轴一致时才算健康（结构判据，不看措辞）。 */
        public boolean healthy() {
            return state == State.ALIVE && alive > 0 && handed > 0;
        }

        /** 与 {@code McpToolBundle.connected()} 的判据差集：本地位说真话、探活说不通。 */
        public boolean staleLocalFlag() {
            return state == State.HANDED_BUT_DEAD;
        }

        /** 诊断行（零凭据、零 URL、零响应体）；供日志与 evidence 件直写。 */
        public String describe() {
            return "state=" + state + " handed=" + handed + " probed=" + probed
                    + " alive=" + alive + " elapsedMillis=" + elapsedMillis
                    + " budgetMillis=" + budgetMillis + " lastFailure=" + lastFailureKind;
        }
    }

    /** 默认探活预算：与在册 request-timeout 缺省同值，避免探测本身比调用更慢。 */
    public static final Duration DEFAULT_BUDGET = Duration.ofMillis(3000);

    private McpClientHealthProbe() {
    }

    /** 用默认预算观测。 */
    public static Snapshot inspect(List<McpSyncClient> clients) {
        return inspect(clients, DEFAULT_BUDGET);
    }

    /**
     * 观测入口。<b>非 synchronized、无内部状态</b>——同一入参两次调用可返回不同耗时，
     * 这是设计意图（探活是实时行为，不是缓存字段）。
     *
     * @param clients 在册 client 列表（null 或空 → {@link State#ABSENT}）
     * @param budget  单 client 探活预算（null → {@link #DEFAULT_BUDGET}）
     */
    public static Snapshot inspect(List<McpSyncClient> clients, Duration budget) {
        long begin = System.nanoTime();
        long budgetMillis = (budget == null ? DEFAULT_BUDGET : budget).toMillis();
        if (budgetMillis <= 0) {
            throw new IllegalArgumentException("PROBE_BUDGET_INVALID: 探活预算必须为正");
        }
        // 用 ArrayList 而非 List.copyOf：后者对 null 元素直接抛 NPE，
        // 会使「列表含 null」这一非法入参臂在探针内异常终止，而不是留下 null_client 码（负向测试实测）。
        List<McpSyncClient> targets = clients == null ? List.of() : new java.util.ArrayList<>(clients);
        if (targets.isEmpty()) {
            return new Snapshot(State.ABSENT, 0, 0, 0, elapsed(begin), budgetMillis, "none");
        }

        int handed = 0;
        int probed = 0;
        int alive = 0;
        String lastFailure = "none";
        for (McpSyncClient client : targets) {
            if (client == null) {
                lastFailure = "null_client";
                continue;
            }
            if (!client.isInitialized()) {
                // 未握手：不发探活帧（探活对未初始化 client 必然叠一次 initialize 语义）。
                continue;
            }
            handed++;
            probed++;
            String failure = probeOnce(client, budgetMillis);
            if (failure == null) {
                alive++;
            } else {
                lastFailure = failure;
            }
        }

        State state;
        if (handed == 0) {
            state = State.NEVER_CONNECTED;
        } else {
            state = alive > 0 ? State.ALIVE : State.HANDED_BUT_DEAD;
        }
        return new Snapshot(state, handed, probed, alive, elapsed(begin), budgetMillis, lastFailure);
    }

    /**
     * 对单个 client 发一次探活。返回 {@code null} 表示成功，否则返回异常类型简单名。
     *
     * <p>超时手段：{@link McpSyncClient#ping()} 是阻塞调用，其内部时限由
     * {@code requestTimeout} 决定；本件额外用<b>守护线程 + join 预算</b>做外圈兜底，
     * 使「服务端挂着不回帧」也能在预算内出结论，而不是被构件内部时限牵着走。
     * 外圈线程为守护线程，不阻塞 JVM 退出（与 {@code McpStdioServerMain} 的
     * stdin 读线程保活模型互不干扰）。</p>
     */
    private static String probeOnce(McpSyncClient client, long budgetMillis) {
        final String[] outcome = new String[1];
        Thread worker = Thread.ofVirtual().name("d68-mcp-probe").start(() -> {
            try {
                Objects.requireNonNull(client.ping(), "ping 返回 null 视为探活无效");
                outcome[0] = null;
            } catch (Throwable t) {
                outcome[0] = t.getClass().getSimpleName();
            }
        });
        try {
            worker.join(budgetMillis);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            worker.interrupt();
            return "interrupted";
        }
        if (worker.isAlive()) {
            worker.interrupt();
            return "budget_exceeded";
        }
        // 越预算路径已在上方返回；此处只剩「成功」或「异常类型简单名」两种取值。
        return outcome[0];
    }

    private static long elapsed(long beginNanos) {
        return (System.nanoTime() - beginNanos) / 1_000_000L;
    }
}
