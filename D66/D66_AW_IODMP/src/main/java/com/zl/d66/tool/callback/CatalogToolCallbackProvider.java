package com.zl.d66.tool.callback;

import com.zl.d66.tool.ToolCatalog;
import com.zl.d66.tool.ToolDefinitionSpec;
import com.zl.d66.tool.ToolInvokeService;
import com.zl.d66.tool.callback.CatalogBackedToolCallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * 挂载集唯一权威源：把 {@link ToolCatalog} 的 7 枚工具映射为
 * {@link CatalogBackedToolCallback}（ §4 裁决二/裁决三、§11 A5）。
 *
 * <p><b>权威集只从 catalog 取</b>（F13/F14）：本类不扫描 bean、不读
 * {@code @Tool} 注解、不调用 {@code org.springframework.ai.support.ToolCallbacks}。
 * 这是裁决三「重名 {@code @Tool} 声明必须显式排除」的结构性落地——
 * {@code DisabledTicketQueryAdapter} / {@code DisabledSparePartQueryAdapter}
 * 与现役适配器同名（F06/F07：10 处声明 / 7 个名），一旦走 bean 扫描式注册，
 * 挂载结果就依赖 bean 顺序，最坏形态是降级件抢注现役件、演示链「工具能调但恒返
 * UNAVAILABLE」——那种假故障比直接报错难查一个数量级。</p>
 *
 * <p><b>装配期即自证</b>：构造完成时挂载名集必须与 {@code catalog.names()} 相等，
 * 否则直接抛（fail-fast）。运行期另有
 * {@code ToolRegistrationGuard} 第六方对账与 I10「容器内 provider/callback bean
 * 有且仅为桥接件」双闸，两处独立成立（单点失效不同时失守）。</p>
 *
 * <p><b>链账（chainId）</b>：任务书要求「同一条模型请求的多次工具调用可串成一条链」。
 * 现契约下 {@code ToolInvokeService} 每次调用自造 {@code traceId/requestId}
 * （见 {@code CatalogBackedToolCallback} 类注释的口径更正），因此链轴由本件自持：
 * {@code DeepSeekAiChatService#buildModelOptions}（每次模型请求调一次）触发
 * {@link #beginChain()}，本请求内各跳回调登记 {@code chainId + 该跳 service traceId}。
 * 链账是<b>内存有界观测副本</b>（{@link #HOP_CAP} 跳，超出即淘汰最旧），
 * <b>不是</b>第二份权威账——权威仍是 21 列台账与执行记录账（I5/D-03 甲：不扩列）。
 * 落盘的 {@code chain-trace.jsonl} 由演示/测试侧从双账现读生成，生产码零新增落盘。</p>
 */
public final class CatalogToolCallbackProvider implements ToolCallbackProvider {

    private static final Logger LOG = LoggerFactory.getLogger(CatalogToolCallbackProvider.class);

    /** 链账跳数上限（内存有界，防长跑进程无界增长；超出淘汰最旧跳）。 */
    public static final int HOP_CAP = 512;

    private final ToolCatalog catalog;

    private final ToolInvokeService service;

    private final CatalogBackedToolCallback[] callbacks;

    private final Set<String> mountedNames;

    /** 本请求链轴（同线程内的多跳回调归入同一 chainId）。 */
    private final ThreadLocal<String> chainId = new ThreadLocal<>();

    private final Deque<Hop> hops = new ArrayDeque<>();

    private final Map<String, Integer> seqByChain = new HashMap<>();

    private volatile String lastChainId;

    /** 历史累计跳数（上限淘汰不回退，与 recentHops 的窗口口径分开）。 */
    private long hopTotalCount;

    public CatalogToolCallbackProvider(ToolCatalog catalog, ToolInvokeService service) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.service = Objects.requireNonNull(service, "service");
        List<ToolDefinitionSpec> specs = catalog.list();
        if (specs == null || specs.isEmpty()) {
            throw new IllegalStateException("TOOL_BRIDGE_INVALID: catalog 权威集为空，"
                    + "模型挂载面不得为空集合（会静默退化成「无工具」却自称已接通）");
        }
        Set<String> seen = new TreeSet<>();
        List<CatalogBackedToolCallback> built = new ArrayList<>(specs.size());
        for (ToolDefinitionSpec spec : specs) {
            if (!seen.add(spec.toolName())) {
                throw new IllegalStateException("TOOL_BRIDGE_INVALID: catalog 内工具名重复: "
                        + spec.toolName());
            }
            built.add(new CatalogBackedToolCallback(this, service, catalog, spec));
        }
        this.callbacks = built.toArray(new CatalogBackedToolCallback[0]);
        this.mountedNames = Set.copyOf(seen);
        if (!mountedNames.equals(catalog.names())) {
            throw new IllegalStateException("TOOL_BRIDGE_INVALID: 挂载名集与契约名集不等（挂载="
                    + mountedNames + "，契约=" + catalog.names() + "）");
        }
        LOG.info("tool_callback_provider_ready mounted={} catalogVersion={} chainHopCap={}",
                mountedNames, catalog.catalogVersion(), HOP_CAP);
    }

    @Override
    public ToolCallback[] getToolCallbacks() {
        return callbacks.clone();
    }

    /** 挂载名集（守卫与文档共用，禁由调用方修改）。 */
    public Set<String> mountedNames() {
        return mountedNames;
    }

    /** 按契约名取回调（未挂载返回 null，禁为此新建一枚）。 */
    public CatalogBackedToolCallback callbackOf(String toolName) {
        for (CatalogBackedToolCallback c : callbacks) {
            if (c.toolName().equals(toolName)) {
                return c;
            }
        }
        return null;
    }

    /** 权威 catalog 句柄（T-D 三处逐字一致断言用）。 */
    public ToolCatalog catalog() {
        return catalog;
    }

    /** 治理面 service 句柄（T-A 断言"必过 service"用）。 */
    public ToolInvokeService service() {
        return service;
    }

    /**
     * 开一条新链（每次模型请求一次，注入点在 {@code buildModelOptions}）。
     *
     * @return 新链标识
     */
    public String beginChain() {
        String id = "d66c" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        chainId.set(id);
        this.lastChainId = id;
        return id;
    }

    /** 当前链标识（无链＝null，回调仍会执行并登记为 {@code chainId=null} 跳，禁为此拒执）。 */
    public String currentChainId() {
        return chainId.get();
    }

    /** 最近一次开链标识（诊断用；与线程无关，跨线程演示取这一枚）。 */
    public String lastChainId() {
        return lastChainId;
    }

    /**
     * 登记一跳（包内可见，仅 {@link CatalogBackedToolCallback} 调用）。
     *
     * <p>刻意不加"必须已有链"的前置断言：回调在无链场景（如框架直接复用 options）
     * 仍应正常执行并记账，链缺失只是观测面降级，不得改变业务结果。</p>
     */
    void recordHop(String chain, String toolName, String status, String reasonCode,
                   String traceId, String requestId, long elapsedMillis) {
        synchronized (hops) {
            hopTotalCount++;
            int seq = 0;
            if (chain != null) {
                seq = seqByChain.merge(chain, 1, Integer::sum);
            }
            hops.addLast(new Hop(System.currentTimeMillis(), chain, seq, toolName, status,
                    reasonCode, traceId, requestId, elapsedMillis));
            while (hops.size() > HOP_CAP) {
                Hop evicted = hops.pollFirst();
                if (evicted != null && evicted.chainId() != null) {
                    seqByChain.remove(evicted.chainId());
                }
            }
        }
    }

    /** 指定链的全部跳（按登记序）。 */
    public List<Hop> hopsOf(String chain) {
        List<Hop> out = new ArrayList<>();
        synchronized (hops) {
            for (Hop h : hops) {
                if (chain == null ? h.chainId() == null : chain.equals(h.chainId())) {
                    out.add(h);
                }
            }
        }
        return out;
    }

    /** 当前线程链的跳（无链返回空表）。 */
    public List<Hop> hopsOfCurrentChain() {
        return hopsOf(chainId.get());
    }

    /** 最近 {@code limit} 跳的快照（演示脚本与 T-F 互校用）。 */
    public List<Hop> recentHops(int limit) {
        List<Hop> all;
        synchronized (hops) {
            all = new ArrayList<>(hops);
        }
        int from = Math.max(0, all.size() - Math.max(0, limit));
        return List.copyOf(all.subList(from, all.size()));
    }

    /** 累计跳数（含已淘汰＝历史计数，与 {@link #HOP_CAP} 环形淘汰无关，用于证"零遗漏登记"）。 */
    public long hopTotal() {
        return hopTotalCount;
    }

    /** 单跳观测记录（不可变，仅观测副本）。 */
    public record Hop(long ts, String chainId, int seq, String toolName, String status,
                      String reasonCode, String traceId, String requestId, long elapsedMillis) {

        /** 落盘友好视图（键序稳定，供 {@code chain-trace.jsonl} 现读生成）。 */
        public Map<String, Object> toOrderedMap() {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("ts", ts);
            m.put("chainId", chainId);
            m.put("seq", seq);
            m.put("toolName", toolName);
            m.put("status", status);
            m.put("reasonCode", reasonCode);
            m.put("traceId", traceId);
            m.put("requestId", requestId);
            m.put("elapsedMillis", elapsedMillis);
            return m;
        }
    }
}
