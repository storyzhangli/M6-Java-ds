package com.zl.d72.tool.adapter;

import com.zl.d72.access.AccessGuard;
import com.zl.d72.knowledge.KnowledgeChunk;
import com.zl.d72.knowledge.KnowledgeRetrievalService;
import com.zl.d72.knowledge.retrieval.RetrievalException;
import com.zl.d72.rag.config.RagProperties;
import com.zl.d72.rag.support.CitationText;
import com.zl.d72.tool.port.DocumentAttributionPort;
import com.zl.d72.tool.port.FaultManualSearchPort;
import com.zl.d72.tool.port.model.AttributionStatus;
import com.zl.d72.tool.port.model.DocumentAttribution;
import com.zl.d72.tool.port.model.ManualHitView;
import com.zl.d72.tool.port.model.ManualSearchArgs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.ObjectProvider;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 手册检索适配器——本迭代唯一 REAL 数据面（F11/F12； 专项整改重写）。
 *
 * <p><b>整改一（权限前移）</b>：归因/guard/参数谓词合并为候选过滤器，经
 * {@link KnowledgeRetrievalService#search(String, Predicate)} 重载在<b>评分与
 * maxSources 截断之前</b>逐片段生效——不可见文档不进候选池、不占 Top-K 名额
 * （修复 §4.1 缺陷：旧流程截断先于过滤，排名靠后的合法命中"回不来"）。</p>
 *
 * <p><b>整改三（归因三态）</b>：{@link AttributionStatus} PUBLIC/ATTRIBUTED/
 * UNKNOWN——UNKNOWN（表无记录/登记失效）fail-closed 丢弃，
 * <b>不再等同公共放行</b>；PUBLIC 唯一依据=knowledge_document 无主登记行。
 * 判定按 documentId 粒度 memo（查询生命周期内每文档至多判定一次）。</p>
 *
 * <p><b>整改四（异常分类）</b>：guard 异常仅 {@code AUTH_FORBIDDEN} 计为越权
 * 丢弃（部分可见语义保留）；权限服务故障、空键等其余 RuntimeException
 * <b>一律上抛</b>→ service 分码 TOOL_UPSTREAM_ERROR，禁止伪装成"该命中越权"
 * 静默吞掉（PF-08/ATTR-05）。</p>
 *
 * <p>检索类型（整改二）：本工具=词面（LEXICAL）bigram 轨，零 Embedding 零网络；
 * pgvector/VectorStore 在 M3 链路真实存在但未接入本工具（见契约声明），
 * 禁止把词面结果描述为向量检索。</p>
 *
 * <p>引用片段（KP4/D-04）：{@code excerpt} 统一经 {@link CitationText#excerpt}
 * 截取；guard 缺席 fail-closed：ATTRIBUTED/UNKNOWN 全丢，仅 PUBLIC 可出。</p>
 */
public class KnowledgeManualSearchAdapter implements FaultManualSearchPort {

    private static final Logger LOG = LoggerFactory.getLogger(KnowledgeManualSearchAdapter.class);

    /** guard 既有拒绝码（AccessGuard L38/L48 实测）——唯一允许按"越权"归类的错误码。 */
    static final String AUTH_FORBIDDEN = "AUTH_FORBIDDEN";

    private final ObjectProvider<KnowledgeRetrievalService> retrievalProvider;
    private final ObjectProvider<AccessGuard> guardProvider;
    private final DocumentAttributionPort attributionPort;
    private final ObjectProvider<RagProperties> ragPropertiesProvider;

    public KnowledgeManualSearchAdapter(ObjectProvider<KnowledgeRetrievalService> retrievalProvider,
                                        ObjectProvider<AccessGuard> guardProvider,
                                        DocumentAttributionPort attributionPort,
                                        ObjectProvider<RagProperties> ragPropertiesProvider) {
        this.retrievalProvider = retrievalProvider;
        this.guardProvider = guardProvider;
        this.attributionPort = attributionPort;
        this.ragPropertiesProvider = ragPropertiesProvider;
    }

    /** 文档级可见性判定终态（memo 缓存单元）。 */
    private enum Verdict {
        /** PUBLIC 登记或 ATTRIBUTED 且 guard 放行。 */
        VISIBLE,
        /** AUTH_FORBIDDEN 明确拒绝。 */
        DENIED,
        /** 登记缺失/失效，或 guard 缺席下的带归因文档（fail-closed）。 */
        BLOCKED
    }

    /** 每次 searchManual 调用内的判定 memo：一文档至多一次 resolve + 一次 guard。 */
    private static final class DecisionMemo {
        final Map<String, Verdict> byDoc = new HashMap<>();
        final Map<String, DocumentAttribution> attributionByDoc = new HashMap<>();
        final Set<String> publicDocs = new HashSet<>();
        final Set<String> attributedDocs = new HashSet<>();
        final Set<String> unknownDocs = new HashSet<>();
    }

    @Override
    public List<ManualHitView> searchManual(ManualSearchArgs args) {
        KnowledgeRetrievalService service = retrievalProvider.getIfAvailable();
        if (service == null) {
            // 词面轨 @Service 缺席=装配异常（不是数据面缺失），显式上报
            throw new IllegalStateException("KnowledgeRetrievalService 未装配");
        }
        AccessGuard guard = guardProvider.getIfAvailable();
        int excerptMax = resolveExcerptMaxChars();
        DecisionMemo memo = new DecisionMemo();
        int[] counters = new int[2]; // {deniedChunks, unknownChunks}

        // 整改一：documentId/section 参数谓词与权限谓词合并，全部前移到评分/截断之前
        Predicate<KnowledgeChunk> candidateFilter = chunk -> {
            if (args.documentId() != null && !args.documentId().equals(chunk.documentId())) {
                return false;
            }
            if (args.section() != null
                    && (chunk.section() == null || !chunk.section().contains(args.section()))) {
                return false;
            }
            Verdict verdict = verdictOf(chunk.documentId(), guard, memo);
            if (verdict == Verdict.DENIED) {
                counters[0]++;
            } else if (verdict == Verdict.BLOCKED) {
                counters[1]++;
            }
            return verdict == Verdict.VISIBLE;
        };

        List<KnowledgeChunk> candidates = service.search(args.query(), candidateFilter);

        List<ManualHitView> out = new ArrayList<>();
        int rank = 0;
        int recheckDropped = 0;
        for (KnowledgeChunk chunk : candidates) {
            // 复核环（任务书§4.3-7）：当前同步单线程链路无中途漂移窗口，
            // memo 终态复核为对"带缓存/异步检索实现"的防御位，禁省略。
            if (memo.byDoc.get(chunk.documentId()) != Verdict.VISIBLE) {
                recheckDropped++;
                continue;
            }
            DocumentAttribution attribution = memo.attributionByDoc.get(chunk.documentId());
            rank++;
            out.add(new ManualHitView(chunk.documentId(),
                    attribution != null && attribution.documentVersion() != null
                            ? attribution.documentVersion() : chunk.documentVersion(),
                    chunk.chunkId(),
                    chunk.documentId() + "#" + chunk.chunkId(), // 整改五 sourceId
                    chunk.title(), chunk.section(), chunk.page(),
                    CitationText.excerpt(chunk.excerpt(), excerptMax), chunk.url(),
                    attribution != null ? attribution.tenantId() : null,
                    attribution != null ? attribution.deptId() : null,
                    attribution != null ? attribution.deviceId() : null, rank));
            if (args.topK() != null && out.size() >= args.topK()) {
                break;
            }
        }
        // §7.5 可观测单行：只打计数与 query 哈希前 8 位，禁打原文（防 PII/注入内容入日志）。
        // 字段口径（整改三/四）：denied=AUTH_FORBIDDEN 越权 chunk 数；blocked=fail-closed
        // 丢弃数（UNKNOWN 登记缺失/失效 + guard 缺席下的带归因命中），两者分列禁合并。
        LOG.info("tool=search_fault_manual mode=LEXICAL hits={} denied={} blocked={} visible={} "
                        + "docsPublic={} docsAttributed={} docsUnknown={} q#{}",
                rank + counters[0] + counters[1] + recheckDropped,
                counters[0], counters[1], out.size(),
                memo.publicDocs.size(), memo.attributedDocs.size(), memo.unknownDocs.size(),
                sha8(args.query()));
        return List.copyOf(out);
    }

    /**
     * 文档级判定（memo 化）。异常分类纪律（整改四）在此收口：
     * AUTH_FORBIDDEN→DENIED；其余异常原样上抛（service→TOOL_UPSTREAM_ERROR）。
     */
    private Verdict verdictOf(String documentId, AccessGuard guard, DecisionMemo memo) {
        Verdict cached = memo.byDoc.get(documentId);
        if (cached != null) {
            return cached;
        }
        Verdict verdict;
        DocumentAttribution attribution = attributionPort.resolve(documentId);
        if (attribution == null || attribution.status() == AttributionStatus.UNKNOWN) {
            // 整改三核心：UNKNOWN（无登记/登记失效）fail-closed，禁当公共放行
            verdict = Verdict.BLOCKED;
            memo.unknownDocs.add(documentId);
        } else if (attribution.status() == AttributionStatus.PUBLIC) {
            verdict = Verdict.VISIBLE;
            memo.publicDocs.add(documentId);
        } else {
            memo.attributedDocs.add(documentId);
            if (guard == null) {
                // fail-closed：带归因命中无判定权威可用（KP1；service 层 G3 已先
                // DENIED_CONTEXT，本分支仅护 @Tool 直调面）
                verdict = Verdict.BLOCKED;
            } else {
                try {
                    guard.requireDocumentVisible(attribution.tenantId(),
                            attribution.deptId(), attribution.deviceId());
                    verdict = Verdict.VISIBLE;
                } catch (RetrievalException e) {
                    if (AUTH_FORBIDDEN.equals(e.getErrorCode())) {
                        verdict = Verdict.DENIED; // 仅该文档被拒，部分可见语义保留
                    } else {
                        throw e; // 其他 AUTH_*（如上下文缺失）不是"该文档越权"
                    }
                }
                // 非 RetrievalException（权限服务 DB 故障/NPE）不 catch——上抛（PF-08）
            }
        }
        memo.attributionByDoc.put(documentId, attribution);
        memo.byDoc.put(documentId, verdict);
        return verdict;
    }

    /** 裁剪上限权威：RagProperties 在场取其配置值，缺席回退 CitationText 默认（D-04）。 */
    private int resolveExcerptMaxChars() {
        RagProperties rag = ragPropertiesProvider.getIfAvailable();
        return rag == null || rag.getCitation() == null
                ? CitationText.DEFAULT_EXCERPT_MAX_CHARS
                : rag.getCitation().getExcerptMaxChars();
    }

    private static String sha8(String query) {
        if (query == null) {
            return "00000000";
        }
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(query.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                sb.append(String.format("%02x", d[i]));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return "ffffffff";
        }
    }

    /** @Tool 平铺参数（描述与 catalog/schema 三处逐字一致，O-R2-3 闭合）。 */
    @Tool(name = "search_fault_manual",
            description = "检索设备故障维护手册知识库，返回按词面相关度排序的手册片段（章节/页码/摘要/引用）。何时用：回答设备故障排查、维护规程、告警含义等需要引用手册原文的问题。何时不该用：查询设备实时状态、工单进度或备件库存时（请用对应工具）。")
    public List<ManualHitView> searchManualTool(
            @ToolParam(description = "检索问题或关键词，2-200 字符，禁止控制字符。") String query,
            @ToolParam(required = false, description = "可选：限定手册文档编号（如 DOC-CNC-COOLING-001）。") String documentId,
            @ToolParam(required = false, description = "可选：限定章节关键字（中英文、数字、空格与 . _ -），最长 64。") String section,
            @ToolParam(required = false, description = "返回条数 1-5，默认 5；越界拒绝而非截断。") Integer topK) {
        return searchManual(new ManualSearchArgs(query, documentId, section, topK));
    }
}
