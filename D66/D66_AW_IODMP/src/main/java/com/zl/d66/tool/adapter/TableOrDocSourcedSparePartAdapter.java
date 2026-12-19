package com.zl.d66.tool.adapter;

import com.zl.d66.access.AccessGuard;
import com.zl.d66.knowledge.KnowledgeChunk;
import com.zl.d66.knowledge.KnowledgeRetrievalService;
import com.zl.d66.knowledge.retrieval.RetrievalException;
import com.zl.d66.knowledge.table.TableRecordService;
import com.zl.d66.knowledge.table.UnitTyping;
import com.zl.d66.knowledge.table.dto.TableQueryHit;
import com.zl.d66.knowledge.table.model.TableCell;
import com.zl.d66.tool.ToolCallContext;
import com.zl.d66.tool.adapter.DisabledSparePartQueryAdapter;
import com.zl.d66.tool.port.DataUnavailableException;
import com.zl.d66.tool.port.DocumentAttributionPort;
import com.zl.d66.tool.port.SparePartQueryPort;
import com.zl.d66.tool.port.SparePartStockPort;
import com.zl.d66.tool.port.model.AttributionStatus;
import com.zl.d66.tool.port.model.DocumentAttribution;
import com.zl.d66.tool.port.model.SparePartQueryArgs;
import com.zl.d66.tool.port.model.SparePartStockView;
import com.zl.d66.tool.port.model.SparePartStockView.DataFreshness;
import com.zl.d66.tool.port.model.SparePartView;
import com.zl.d66.tool.port.model.SpareStockArgs;
import com.zl.d66.tool.port.model.StockAvailability;
import com.zl.d66.tool.spare.TwoSparePartStockRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.ObjectProvider;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 备件三档探测适配器（v6 核心执行体，D-01；两端口同实现）。
 *
 * <p>档位序（§7.2 唯一新边＝表格轨 + 归因前移）：
 * ①真值档——{@code two_spare_part_stock} 存在性探测为真即锁定本档
 * （表在有行→真值；表在行缺→空列表→TOOL_EMPTY，<b>不落档②</b>，
 * 防「表在却回落语料」的语义混叠）；历史表格轨 {@code d66_table_extract}
 * 仅在 documentId 在场且探测为真时走读（本轮实测不存在→NOT RUN 留日志）；
 * ②文档证据档——复用词面检索 + 归因三态谓词前移，出 sectionRef/partName，
 * 三要素恒 UNKNOWN/null；③全不可达——委托 {@link DisabledSparePartQueryAdapter}
 * 抛 {@link DataUnavailableException}（service 映射 UNSUPPORTED，禁 EMPTY）。</p>
 *
 * <p>权限纪律（D-04/D-14）：本类零权限码——档①行归因
 * {@code source_ref→documentId→DocumentAttributionPort} 三态，ATTRIBUTED
 * 越权抛既有 {@code RetrievalException(AUTH_FORBIDDEN)}（service default→
 * DENIED_SCOPE）；UNKNOWN fail-closed 丢弃（单列计数，禁当 PUBLIC）；非
 * AUTH_FORBIDDEN 异常一律上抛（PF-08 同型，禁伪装越权）。无归因锚且行三键
 * 全 NULL＝公共行放行（与 knowledge_document 无主登记行同口径，契约文案外显）。</p>
 *
 * <p>四态分离（KP2/D-08/D-15）：数量真值 0→OUT_OF_STOCK+OK；行缺失→EMPTY；
 * 面不可达→UNKNOWN+UNSUPPORTED；数量 NULL（未知）→UNKNOWN——四者永不互写。
 * {@code stockUpdatedAt} 只取 {@code data_as_of}，禁行 updated_at、禁 now()。</p>
 */
public class TableOrDocSourcedSparePartAdapter implements SparePartQueryPort, SparePartStockPort {

    private static final Logger LOG =
            LoggerFactory.getLogger(TableOrDocSourcedSparePartAdapter.class);

    /** 历史表格轨表名（仅探测/只读，禁新建禁改名，D-12/A5）。 */
    static final String LEGACY_TABLE = "d66_table_extract";

    /** 档①行读取硬顶（service 再按 maxResultItems=5 截断；10＝夹具/孤儿余量）。 */
    private static final int ROW_FETCH_LIMIT = 10;

    private final TwoSparePartStockRepository stockRepository;
    private final ObjectProvider<AccessGuard> guardProvider;
    private final DocumentAttributionPort attributionPort;
    private final ObjectProvider<KnowledgeRetrievalService> retrievalProvider;
    private final ObjectProvider<TableRecordService> tableRecordProvider;
    private final DisabledSparePartQueryAdapter unavailableFallback;
    private final int staleAfterDays;

    public TableOrDocSourcedSparePartAdapter(TwoSparePartStockRepository stockRepository,
                                             ObjectProvider<AccessGuard> guardProvider,
                                             DocumentAttributionPort attributionPort,
                                             ObjectProvider<KnowledgeRetrievalService> retrievalProvider,
                                             ObjectProvider<TableRecordService> tableRecordProvider,
                                             DisabledSparePartQueryAdapter unavailableFallback,
                                             int staleAfterDays) {
        this.stockRepository = stockRepository;
        this.guardProvider = guardProvider;
        this.attributionPort = attributionPort;
        this.retrievalProvider = retrievalProvider;
        this.tableRecordProvider = tableRecordProvider;
        this.unavailableFallback = unavailableFallback;
        this.staleAfterDays = staleAfterDays <= 0 ? 30 : staleAfterDays;
    }

    // ── SparePartQueryPort：检索面 ──────────────────────────────────────────

    /** 单参面＝@Tool 直调兼容：ctx 缺席（guard 判定同法走 ThreadLocal），fail-closed。 */
    @Override
    public List<SparePartView> querySparePart(SparePartQueryArgs args) {
        return querySparePart(args, null);
    }

    @Override
    public List<SparePartView> querySparePart(SparePartQueryArgs args, ToolCallContext ctx) {
        // 档①a：two_spare_part_stock（A2 已建表——探测为真即锁定本档）
        boolean stockTable = stockRepository.tableExists();
        if (stockTable) {
            List<Map<String, Object>> rows = stockRepository.queryByModelOrKeyword(
                    args.deviceModel(), args.partKeyword(), ROW_FETCH_LIMIT);
            List<SparePartView> out = visibleRows(rows, "two_spare_part_stock");
            LOG.info("tool=query_spare_part stage=1A stockTable=true rows={} visible={} "
                    + "deniedBlockedMemo=active（表在不落档②，D-08 行缺失=EMPTY）", rows.size(), out.size());
            return out;
        }

        // 档①b：历史表格轨（仅 documentId 在场可寻址；表不存在→跳过，禁触库）
        boolean legacyTable = stockRepository.probeTable(LEGACY_TABLE);
        TableRecordService tableService = tableRecordProvider.getIfAvailable();
        if (legacyTable && tableService != null && args.documentId() != null) {
            List<SparePartView> out = legacyTrackViews(tableService, args);
            LOG.info("tool=query_spare_part stage=1B legacyTable=true visible={}", out.size());
            return out;
        }

        // 档②：文档/语料证据（谓词前移 + 归因三态，同 search_fault_manual 范式）
        KnowledgeRetrievalService retrieval = retrievalProvider.getIfAvailable();
        if (retrieval != null) {
            String queryText = args.partKeyword() != null ? args.partKeyword()
                    : (args.deviceModel() != null ? args.deviceModel() + " 备件" : "备件");
            List<SparePartView> out = corpusTrackViews(retrieval, args, queryText);
            if (!out.isEmpty()) {
                LOG.info("tool=query_spare_part stage=2 hits={}（三要素恒 UNKNOWN/null）", out.size());
                return out;
            }
        }

        // 档③：全不可达——恒抛 DataUnavailable（UNSUPPORTED，禁 EMPTY/禁库存值）
        LOG.info("tool=query_spare_part stage=3 reason=stock/legacy/corpus 均不可达 → UNSUPPORTED");
        return unavailableFallback.querySparePart(args);
    }

    // ── SparePartStockPort：详情面 ─────────────────────────────────────────

    @Override
    public List<SparePartStockView> getSparePartStock(SpareStockArgs args, ToolCallContext ctx) {
        String ref = args.partRef();
        if (SpareStockArgs.UNKNOWN_REF.equals(ref)) {
            // 显式未知形（禁造备件号的合法占位）：单行全 UNKNOWN，OK 态外显（禁加码）
            return List.of(new SparePartStockView(SpareStockArgs.UNKNOWN_REF,
                    StockAvailability.UNKNOWN, null, null, null, DataFreshness.UNKNOWN,
                    "explicit_unknown",
                    "备件引用为显式未知占位（SPARE-UNKNOWN）：无行可寻址，库存三要素未知，"
                            + "不得据本结果判断有货/无货。"));
        }
        if (ref == null || !ref.startsWith("TBL-")) {
            // G1 pattern 已封闭（TBL-数字#数字），此分支为装配直调的防御位
            throw new IllegalArgumentException("非法备件引用形态: " + ref);
        }
        long tableId = parseTableId(ref);

        // 档①a 真值（表存在——行缺失=EMPTY 同型于无权限，D-08 禁写 OUT_OF_STOCK）
        if (stockRepository.tableExists()) {
            List<Map<String, Object>> rows = stockRepository.queryById(tableId);
            if (rows.isEmpty()) {
                LOG.info("tool=get_spare_part_stock stage=1A id={} 行缺失 → EMPTY（数据面可达，"
                        + "与越权同型，不泄露存在性）", tableId);
                return List.of();
            }
            List<SparePartStockView> out = new ArrayList<>();
            for (SparePartView v : visibleRows(rows, "two_spare_part_stock")) {
                out.add(toStockView(ref, v));
            }
            LOG.info("tool=get_spare_part_stock stage=1A id={} visible={}（STALE 走视图字段，"
                    + "status 仍 OK）", tableId, out.size());
            return out;
        }

        // 档①b 不可寻址（历史轨详情需 documentId 面，本入参无）→ 禁触语料冒充行
        // 档③：表格轨整体不可达 → UNSUPPORTED（TBL 形在语料层无法回读，禁 EMPTY）
        LOG.info("tool=get_spare_part_stock stage=3 ref={} 表格轨缺失 → UNSUPPORTED（禁 EMPTY）",
                ref);
        throw new DataUnavailableException(
                "备件库存数据面未建立：two_spare_part_stock 表缺失且 TBL 引用无法在文档证据档回读"
                        + "（D-08：面不可达=UNKNOWN，禁写成无货）");
    }

    private static long parseTableId(String ref) {
        String body = ref.substring(4);
        int hash = body.indexOf('#');
        String num = hash < 0 ? body : body.substring(0, hash);
        try {
            return Long.parseLong(num);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("TBL 引用数字段非法: " + ref);
        }
    }

    /**
     * @Tool 平铺面（三方 description 逐字锁对象，D-07/D-11；执行链路走
     * ToolInvokeService 不经此面）。ctx 传 null＝@Tool 直调兼容——本类身份权威
     * 在 guard（ThreadLocal，service G3 先 DENIED_CONTEXT），三键判定不读 ctx 字段。
     */
    @Tool(name = "get_spare_part_stock",
            description = "按备件引用查询库存详情：TBL-表行号#序号（档①检索面回读）或 "
                    + "SPARE-UNKNOWN（显式未知占位，禁造备件号）。出参含库存状态（IN_STOCK/"
                    + "OUT_OF_STOCK/UNKNOWN）、数量（未知≠0）、单位原值、观测时点 data_as_of "
                    + "与新鲜度 FRESH/STALE/UNKNOWN。三要素无源必 UNKNOWN，不得据此判断"
                    + "有货/无货。何时不该用：写操作（被结构性禁止）。")
    public List<SparePartStockView> getSparePartStockTool(
            @ToolParam(description = "备件引用（必填）：档①回读形 TBL-表行号#序号，或显式未知 "
                    + "SPARE-UNKNOWN；禁造备件号。") String partRef) {
        return getSparePartStock(new SpareStockArgs(partRef, null, null), null);
    }

    /** @Tool 平铺面（检索侧，description 与 catalog/schema 逐字，CT 断言对象）。 */
    @Tool(name = "query_spare_part",
            description = "查询设备备件信息（三档探测）：表格档存在时返回库存真值（数量/单位/观测时点）；"
                    + "表缺失时返回语料证据片段（三要素 UNKNOWN）；全不可达时 TOOL_DATA_UNAVAILABLE。"
                    + "不得据本结果判断有货/无货。何时用：用户询问备件型号、库存或观测时点。"
                    + "何时不该用：下单采购或修改备件台账（写面被结构性禁止）。")
    public List<SparePartView> querySparePartTool(
            @ToolParam(required = false, description = "设备型号（与 partKeyword 二选一必填）。"
                    + "允许字母数字、空格、点、下划线、连字符，最长 64。") String deviceModel,
            @ToolParam(required = false, description = "备件关键字（与 deviceModel 二选一必填），"
                    + "1-64 字符，可中文。") String partKeyword,
            @ToolParam(required = false, description = "可选：限定历史表格轨/语料所属文档编号。") String documentId) {
        return querySparePart(new SparePartQueryArgs(deviceModel, partKeyword, documentId));
    }

    // ── 行 → 视图（归因前移 + 四态派生） ──────────────────────────────────

    /** 归因判定 memo：一锚点至多一次 resolve + 一次 guard（G-1 判据同型）。 */
    private final class Visibility {
        private final Map<String, Boolean> byAnchor = new HashMap<>();
        private int unknownCount;
        private int deniedCount;
    }

    private List<SparePartView> visibleRows(List<Map<String, Object>> rows, String observedFrom) {
        AccessGuard guard = guardProvider.getIfAvailable();
        Visibility vis = new Visibility();
        List<SparePartView> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            if (!rowVisible(row, guard, vis)) {
                continue;
            }
            out.add(stockRowToView(row, observedFrom));
        }
        if (vis.unknownCount > 0 || vis.deniedCount > 0) {
            LOG.info("tool=spare rows={} unknown={} denied={}（unknown 单列禁当公共；"
                    + "denied 仅 AUTH_FORBIDDEN 计入）", rows.size(), vis.unknownCount,
                    vis.deniedCount);
        }
        return List.copyOf(out);
    }

    /**
     * 档①行可见性：source_ref 带文档锚（docId#…）→ resolve 三态；无锚行→自身
     * 三键（全 NULL＝公共行；带值＝requireDocumentVisible 判定）。guard 缺席时
     * 带归因一律 fail-closed（KP1，@Tool 直调面）。
     */
    private boolean rowVisible(Map<String, Object> row, AccessGuard guard, Visibility vis) {
        String sourceRef = str(row.get("source_ref"));
        String docAnchor = sourceRef != null && sourceRef.contains("#")
                ? sourceRef.substring(0, sourceRef.indexOf('#')) : null;
        if (docAnchor == null) {
            String t = str(row.get("tenant_id"));
            String d = str(row.get("dept_id"));
            String v = str(row.get("device_id"));
            if (t == null && d == null && v == null) {
                return true; // 无主行＝公共（登记行本身即数据依据，与知识文档同口径）
            }
            Boolean cached = vis.byAnchor.get("#row");
            if (cached != null) {
                return cached;
            }
            boolean ok = attributedVisible(guard, t, d, v, vis);
            vis.byAnchor.put("#row", ok);
            return ok;
        }
        DocumentAttribution attribution = attributionPort.resolve(docAnchor);
        if (attribution == null || attribution.status() == AttributionStatus.UNKNOWN) {
            vis.unknownCount++; // fail-closed：没登记≠公共（整改三口径）
            return false;
        }
        if (attribution.status() == AttributionStatus.PUBLIC) {
            return true;
        }
        String anchor = "doc:" + docAnchor;
        Boolean cached = vis.byAnchor.get(anchor);
        if (cached != null) {
            return cached;
        }
        boolean ok = attributedVisible(guard, attribution.tenantId(), attribution.deptId(),
                attribution.deviceId(), vis);
        vis.byAnchor.put(anchor, ok);
        return ok;
    }

    private boolean attributedVisible(AccessGuard guard, String tenant, String dept,
                                      String device, Visibility vis) {
        if (guard == null) {
            vis.deniedCount++;
            return false; // fail-closed：带归因无判定权威
        }
        try {
            guard.requireDocumentVisible(tenant, dept, device);
            return true;
        } catch (RetrievalException e) {
            if ("AUTH_FORBIDDEN".equals(e.getErrorCode())) {
                vis.deniedCount++;
                return false; // 仅该锚被拒；其余行保留（部分可见语义）
            }
            throw e; // 非越权异常上抛→TOOL_UPSTREAM_ERROR（禁伪装）
        }
        // 非 RetrievalException（权限服务 DB 故障）不 catch——上抛（PF-08 同型）
    }

    /** 档①行 → 检索面 9 字段视图（数量/单位原值直投；availability 由数量派生）。 */
    private SparePartView stockRowToView(Map<String, Object> row, String observedFrom) {
        Long qty = row.get("stock_quantity") instanceof Number n ? n.longValue() : null;
        StockAvailability availability = availabilityOf(qty);
        String unit = str(row.get("stock_unit"));
        LocalDateTime asOf = toLocalDateTime(row.get("data_as_of"));
        String asOfIso = asOf == null ? null : asOf.toString();
        DataFreshness freshness = freshnessOf(asOf);
        StringBuilder note = new StringBuilder();
        note.append("库存真值（表格档 ").append(observedFrom).append("）：");
        if (qty == null) {
            note.append("数量未录入＝未知（区别于 0 无货），不得据本结果判断有货/无货；");
        } else if (qty < 0) {
            note.append("数量为负不在可信域，按 UNKNOWN 处理；");
        } else {
            // 文案纪律（D-11/T-P24）：数字与量词单位以顿号分隔，禁「12 件」相邻形态
            // ——序列化 token 扫描必须把无源档全零命中，真值档也不得给模型可搬运短语
            note.append("数量 ").append(qty).append(unit == null ? "、单位未录入"
                    : ("、单位 " + unit)).append('；');
        }
        if (asOf == null) {
            note.append("观测时点缺失（freshness=UNKNOWN）；");
        } else if (freshness == DataFreshness.STALE) {
            note.append("截至 ").append(asOfIso).append("（已超 ")
                    .append(staleAfterDays).append(" 天阈值，STALE 照常返回不降级）；");
        } else {
            note.append("截至 ").append(asOfIso).append("；");
        }
        String partCode = str(row.get("part_code"));
        return new SparePartView(partCode == null ? "UNKNOWN" : partCode,
                str(row.get("device_model")), str(row.get("part_name")),
                str(row.get("source_ref")) != null ? str(row.get("source_ref"))
                        : "TBL-" + str(row.get("id")) + "#1",
                note.toString(), qty, availability, unit, asOfIso);
    }

    /** 检索面视图 → 详情面 8 字段（同源派生，禁二次取库；时间已锁 data_as_of）。 */
    private SparePartStockView toStockView(String partRef, SparePartView v) {
        DataFreshness freshness = v.stockUpdatedAt() == null ? DataFreshness.UNKNOWN
                : freshnessOf(LocalDateTime.parse(v.stockUpdatedAt()));
        return new SparePartStockView(partRef, v.stockAvailability(), v.stockQuantity(),
                v.stockUnit(), v.stockUpdatedAt(), freshness, "two_spare_part_stock",
                v.stockNote());
    }

    private static StockAvailability availabilityOf(Long qty) {
        if (qty == null || qty < 0) {
            return StockAvailability.UNKNOWN; // NULL≠0（D-08 三分铁律）
        }
        return qty == 0 ? StockAvailability.OUT_OF_STOCK : StockAvailability.IN_STOCK;
    }

    /** 新鲜度基准时钟仅用于「距今」比较——禁流入 stockUpdatedAt（D-15 边界）。 */
    private DataFreshness freshnessOf(LocalDateTime asOf) {
        if (asOf == null) {
            return DataFreshness.UNKNOWN;
        }
        return Duration.between(asOf, LocalDateTime.now()).toDays() > staleAfterDays
                ? DataFreshness.STALE : DataFreshness.FRESH; // 恰等阈值＝FRESH（§8.2 边界）
    }

    // ── 档①b / 档② 证据轨 ────────────────────────────────────────────────

    /** 历史表格轨（本轮 NOT RUN——表缺失即跳过；实存在时按 P0-1 修复后的非空 documentId 归因）。 */
    private List<SparePartView> legacyTrackViews(TableRecordService tableService,
                                                 SparePartQueryArgs args) {
        String keyword = args.partKeyword() != null ? args.partKeyword() : args.deviceModel();
        List<SparePartView> out = new ArrayList<>();
        for (String header : List.of("备件编号", "备件名称", "名称")) {
            List<TableQueryHit> hits;
            try {
                hits = tableService.queryByColumnValue(args.documentId(), header, keyword);
            } catch (RuntimeException e) {
                LOG.info("tool=query_spare_part stage=1B header={} 读取失败（上抛，禁吞成空）", header);
                throw e;
            }
            for (TableQueryHit hit : hits) {
                String docId = hit.documentId(); // P0-1 修复后非空（TableDocumentIdRegressionTest 锁）
                DocumentAttribution attribution = docId == null || docId.isBlank()
                        ? DocumentAttribution.unknown(docId) : attributionPort.resolve(docId);
                if (attribution == null || attribution.status() == AttributionStatus.UNKNOWN) {
                    continue; // fail-closed
                }
                if (attribution.status() == AttributionStatus.ATTRIBUTED) {
                    AccessGuard guard = guardProvider.getIfAvailable();
                    if (guard == null || !guardPass(guard, attribution)) {
                        continue;
                    }
                }
                out.add(legacyHitToView(hit, args, docId));
            }
            if (!out.isEmpty()) {
                break; // 首个命中的表头列语义即锁定（禁跨头拼接造行）
            }
        }
        return out;
    }

    private boolean guardPass(AccessGuard guard, DocumentAttribution a) {
        try {
            guard.requireDocumentVisible(a.tenantId(), a.deptId(), a.deviceId());
            return true;
        } catch (RetrievalException e) {
            if ("AUTH_FORBIDDEN".equals(e.getErrorCode())) {
                return false;
            }
            throw e;
        }
    }

    private SparePartView legacyHitToView(TableQueryHit hit, SparePartQueryArgs args, String docId) {
        String partCode = cell(hit, "备件编号", "备件号");
        String partName = cell(hit, "备件名称", "名称");
        String qtyRaw = cell(hit, "库存数量", "数量");
        String unit = cell(hit, "单位", "计量单位");
        Long qty = qtyRaw != null && UnitTyping.isPlainNumber(qtyRaw)
                ? Long.parseLong(qtyRaw.trim()) : null; // 尺寸记法/范围值禁当库存数（D-06）
        return new SparePartView(partCode == null ? "UNKNOWN" : partCode,
                args.deviceModel(), partName,
                docId + "#" + hit.tableId() + "#" + hit.rowIndex(),
                "历史表格轨证据（d66_table_*）：数量列非纯数值时按未知处理（禁猜），"
                        + (qty == null ? "不得据本结果判断有货/无货" : "以单元格真值为准"),
                qty, availabilityOf(qty), unit, null); // 历史轨无 data_as_of 载体→null+UNKNOWN
    }

    private static String cell(TableQueryHit hit, String headerA, String headerB) {
        for (TableCell c : hit.cells()) {
            if (headerA.equals(c.header()) || headerB.equals(c.header())) {
                return c.value();
            }
        }
        return null;
    }

    /** 档②：语料片段 → 证据视图（三要素恒 UNKNOWN/null；谓词前移于评分/截断）。 */
    private List<SparePartView> corpusTrackViews(KnowledgeRetrievalService retrieval,
                                                 SparePartQueryArgs args, String queryText) {
        AccessGuard guard = guardProvider.getIfAvailable();
        Map<String, DocumentAttribution> memo = new HashMap<>();
        int[] counters = new int[2]; // {denied, unknown}
        Predicate<KnowledgeChunk> candidateFilter = chunk -> {
            if (args.documentId() != null && !args.documentId().equals(chunk.documentId())) {
                return false;
            }
            DocumentAttribution a = memo.computeIfAbsent(chunk.documentId(),
                    attributionPort::resolve);
            if (a == null || a.status() == AttributionStatus.UNKNOWN) {
                counters[1]++;
                return false;
            }
            if (a.status() == AttributionStatus.PUBLIC) {
                return true;
            }
            if (guard == null) {
                counters[1]++;
                return false;
            }
            try {
                guard.requireDocumentVisible(a.tenantId(), a.deptId(), a.deviceId());
                return true;
            } catch (RetrievalException e) {
                if ("AUTH_FORBIDDEN".equals(e.getErrorCode())) {
                    counters[0]++;
                    return false;
                }
                throw e;
            }
        };
        List<SparePartView> out = new ArrayList<>();
        for (KnowledgeChunk chunk : retrieval.search(queryText, candidateFilter)) {
            out.add(new SparePartView("UNKNOWN", args.deviceModel(),
                    chunk.section() != null ? chunk.section() : chunk.title(),
                    chunk.documentId() + "#" + chunk.chunkId(),
                    "文档证据档：库存数据面未建立（语料无库存数值记载，实测佐证），"
                            + "无法判断有货/无货；引用见 sectionRef",
                    null, StockAvailability.UNKNOWN, null, null));
            if (out.size() >= ROW_FETCH_LIMIT) {
                break;
            }
        }
        LOG.info("tool=query_spare_part stage=2 corpusVisible={} denied={} unknown={}",
                out.size(), counters[0], counters[1]);
        return out;
    }

    // ── 小工具 ────────────────────────────────────────────────────────────

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private static LocalDateTime toLocalDateTime(Object v) {
        if (v instanceof Timestamp ts) {
            return ts.toLocalDateTime();
        }
        return v instanceof LocalDateTime ldt ? ldt : null;
    }
}
