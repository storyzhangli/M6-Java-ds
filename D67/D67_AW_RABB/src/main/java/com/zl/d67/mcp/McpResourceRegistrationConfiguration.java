package com.zl.d67.mcp;

import com.zl.d67.access.AccessGuard;
import com.zl.d67.knowledge.KnowledgeChunk;
import com.zl.d67.knowledge.KnowledgeCorpus;
import com.zl.d67.mcp.McpAuthContextBridge;
import com.zl.d67.mcp.McpResourceBoundary;
import com.zl.d67.tool.port.DocumentAttributionPort;
import com.zl.d67.tool.port.model.DocumentAttribution;
import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceSpecification;
import io.modelcontextprotocol.server.McpServerFeatures.SyncResourceTemplateSpecification;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.ReadResourceRequest;
import io.modelcontextprotocol.spec.McpSchema.ReadResourceResult;
import io.modelcontextprotocol.spec.McpSchema.Resource;
import io.modelcontextprotocol.spec.McpSchema.ResourceTemplate;
import io.modelcontextprotocol.spec.McpSchema.TextResourceContents;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * R01｜代次归属：本代新增主源码件（§6.3 件2，≤4 件约束内）。
 * 判据来源：§4 裁决一（三键闸：server enabled + exposure.enabled + exposure.resources）、
 * 裁决四（档② fixture：端口缺席=白名单命中即 PUBLIC_CLIPPING 放行；端口在位=三态权威）；
 * I7/I8（关态零注册、越权与不存在协议层同形 -32002）；sdk-probe P1/P4b/P5b 定稿形态。
 * 关联实物锚：McpResourceBoundary.java（本代件1，唯一解析入口）；KnowledgeCorpus.java:74
 * （allChunks 正文唯一源）；DocumentAttributionPort.java（resolve 恒非空三态）；
 * AccessGuard.java:43（requireDocumentVisible 行级判定唯一通道）；
 * McpAuthContextBridge.java:82（restoreFrom/clear 成对，裁决二）；
 * autoconfig mcpSyncServer 以 ObjectProvider&lt;List&lt;SyncResourceSpecification&gt;&gt; 收集（F07，
 * bean 必须声明恰为 List 型——本类遵此，禁改形参可见类型）。
 *
 * <p>资源面注册装配（净新增暴露面）：文档级 exact uri ×3 + 片段级 uriTemplate ×1。
 * handler 统一纪律：restore → parse/白名单（双保险，模板态为唯一实质防线）→ 归因补判 →
 * 语料取正文 → text contents；{@code McpError} 单独放行，其余 RuntimeException 一律收敛为
 * 零 message 的 -32603（P5b 实证裸 RTE 会把路径等原文带进帧——本代明令禁止）。</p>
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {
        "spring.ai.mcp.server.enabled",
        "app.mcp.exposure.enabled",
        "app.mcp.exposure.resources"
}, havingValue = "true")
public class McpResourceRegistrationConfiguration {

    /** 契约 mimeType（§6.1 表；BlobResourceContents 本代禁用）。 */
    static final String MIME_TYPE = "text/markdown;charset=utf-8";

    /** 片段级资源名（模板声明元数据，标识符英文；描述见下）。 */
    static final String CHUNK_RESOURCE_NAME = "equipment-fault-manual-chunk";

    /** 文档级显示名（§6.1 冻结表逐字三枚）。 */
    private static final String NAME_CNC = "设备故障手册·数控冷却系统（教学夹具）";
    private static final String NAME_SERVO = "设备故障手册·伺服电机排查（教学夹具）";
    private static final String NAME_WORKORDER = "设备故障手册·工单分级规范（教学夹具）";

    private static final String DOC_DESCRIPTION =
            "设备故障维修手册文档级资源；PUBLIC_CLIPPING 依据=classpath 教学夹具，"
                    + "非 knowledge_document 登记行；正文唯一源 KnowledgeCorpus。";

    private static final String CHUNK_DESCRIPTION =
            "设备故障维修手册片段级资源（uriTemplate 展开态）；白名单 pair 逐字命中方可读；"
                    + "正文唯一源 KnowledgeCorpus。";

    /** 诊断观测面（只读计数，禁参与判定；boot 冒烟与测试取证用）。 */
    public static final AtomicLong RESOURCE_READ_DENIED_COUNT = new AtomicLong();
    public static final AtomicLong RESOURCE_READ_UNAVAILABLE_COUNT = new AtomicLong();

    @Bean
    List<SyncResourceSpecification> d67McpResourceSpecifications(
            KnowledgeCorpus corpus,
            ObjectProvider<DocumentAttributionPort> attributionProvider,
            ObjectProvider<AccessGuard> guardProvider) {
        List<String> ordered = new ArrayList<>(McpResourceBoundary.DOCUMENT_IDS);
        java.util.Collections.sort(ordered); // 注册序确定化（list 帧集合断言之外的稳定序）
        List<SyncResourceSpecification> specs = new ArrayList<>();
        for (String docId : ordered) {
            // 装配期 fail-fast：白名单与语料错配=契约破损，禁带病启动（D57 buildSpec 同纪律）
            if (documentExcerpts(corpus, docId).isEmpty()) {
                throw new IllegalStateException("d67 resource whitelist/corpus mismatch: " + docId);
            }
            specs.add(new SyncResourceSpecification(
                    Resource.builder()
                            .uri(McpResourceBoundary.documentUri(docId))
                            .name(displayName(docId))
                            .title(displayName(docId))
                            .description(DOC_DESCRIPTION)
                            .mimeType(MIME_TYPE)
                            .build(),
                    (exchange, request) -> readResource(exchange, request, corpus,
                            attributionProvider.getIfAvailable(), guardProvider.getIfAvailable())));
        }
        return List.copyOf(specs);
    }

    @Bean
    List<SyncResourceTemplateSpecification> d67McpChunkTemplateSpecifications(
            KnowledgeCorpus corpus,
            ObjectProvider<DocumentAttributionPort> attributionProvider,
            ObjectProvider<AccessGuard> guardProvider) {
        // 装配期 fail-fast：片段白名单八枚必须全部在语料可回读
        for (String chunkId : McpResourceBoundary.CHUNK_IDS) {
            if (chunkExcerpt(corpus, chunkId) == null) {
                throw new IllegalStateException("d67 chunk whitelist/corpus mismatch: " + chunkId);
            }
        }
        return List.of(new SyncResourceTemplateSpecification(
                ResourceTemplate.builder()
                        .uriTemplate(McpResourceBoundary.CHUNK_URI_TEMPLATE)
                        .name(CHUNK_RESOURCE_NAME)
                        .title("设备故障手册片段（教学夹具）")
                        .description(CHUNK_DESCRIPTION)
                        .mimeType(MIME_TYPE)
                        .build(),
                (exchange, request) -> readResource(exchange, request, corpus,
                        attributionProvider.getIfAvailable(), guardProvider.getIfAvailable())));
    }

    // ==== handler 主体（static 包可见：裸 SDK 测试基座直调同一代码路径，与生产同构） ====

    /** 文档级与片段级共用：uri 结构/白名单/归因三段核对后取语料正文。 */
    static ReadResourceResult readResource(McpSyncServerExchange exchange, ReadResourceRequest request,
                                           KnowledgeCorpus corpus, DocumentAttributionPort port,
                                           AccessGuard guard) {
        String uri = request == null ? null : request.uri();
        try {
            McpAuthContextBridge.restoreFrom(exchange); // 裁决二：恢复身份快照（null 合法=无身份）
            McpResourceBoundary.Ref ref = McpResourceBoundary.parse(uri)
                    .orElseThrow(() -> McpError.RESOURCE_NOT_FOUND.apply(uri)); // I8：与未注册同形
            String body;
            if (ref.chunkLevel()) {
                if (!visible(ref.documentId(), port, guard)) {
                    throw McpError.RESOURCE_NOT_FOUND.apply(uri);
                }
                String excerpt = chunkExcerpt(corpus, ref.chunkId());
                if (excerpt == null) {
                    throw McpError.RESOURCE_NOT_FOUND.apply(uri); // 白名单/语料漂移防御
                }
                body = excerpt;
            } else {
                if (!visible(ref.documentId(), port, guard)) {
                    throw McpError.RESOURCE_NOT_FOUND.apply(uri);
                }
                List<String> excerpts = documentExcerpts(corpus, ref.documentId());
                if (excerpts.isEmpty()) {
                    throw McpError.RESOURCE_NOT_FOUND.apply(uri);
                }
                body = String.join("\n\n", excerpts);
            }
            return new ReadResourceResult(List.of(
                    new TextResourceContents(uri, MIME_TYPE, body)));
        } catch (McpError expected) {
            throw expected; // P4b：McpError 原样透传（code/message 由本件掌控）
        } catch (RuntimeException unexpected) {
            // P5b 红线：裸 RTE 会把异常 message 原文带进 -32603——一律收敛为零信息稳定形态
            RESOURCE_READ_UNAVAILABLE_COUNT.incrementAndGet();
            throw McpError.builder(McpSchema.ErrorCodes.INTERNAL_ERROR)
                    .message("Resource read unavailable")
                    .build();
        } finally {
            com.zl.d67.access.AuthContextHolder.clear(); // 成对清除（ToolInvokeService.java:423 同纪律）
        }
    }

    /**
     * 归因可见性（裁决四）：端口缺席=档② fixture 模式（白名单命中即 PUBLIC_CLIPPING 放行，
     * 禁表述为行级授权）；端口在位=三态权威——UNKNOWN 拒、ATTRIBUTED 交 AccessGuard
     * （guard 缺席 fail-closed 拒；可见性拒绝转 I8 同形，禁外显 4002 语义与堆栈）。
     */
    static boolean visible(String documentId, DocumentAttributionPort port, AccessGuard guard) {
        if (port == null) {
            return true;
        }
        DocumentAttribution attribution = port.resolve(documentId);
        return switch (attribution.status()) {
            case PUBLIC -> true;
            case UNKNOWN -> {
                RESOURCE_READ_DENIED_COUNT.incrementAndGet();
                yield false;
            }
            case ATTRIBUTED -> {
                if (guard == null) { // fail-closed：判定通道不可用
                    RESOURCE_READ_DENIED_COUNT.incrementAndGet();
                    yield false;
                }
                try {
                    guard.requireDocumentVisible(attribution.tenantId(),
                            attribution.deptId(), attribution.deviceId());
                    yield true;
                } catch (RuntimeException denied) { // 越权=与不存在同形（I8），零外显
                    RESOURCE_READ_DENIED_COUNT.incrementAndGet();
                    yield false;
                }
            }
        };
    }

    /** 文档级正文：语料该 documentId 全部片段 excerpt 按语料原序拼接（禁重排）。 */
    static List<String> documentExcerpts(KnowledgeCorpus corpus, String documentId) {
        List<String> excerpts = new ArrayList<>();
        for (KnowledgeChunk chunk : corpus.allChunks()) {
            if (documentId.equals(chunk.documentId()) && chunk.excerpt() != null) {
                excerpts.add(chunk.excerpt());
            }
        }
        return List.copyOf(excerpts);
    }

    /** 片段级正文：chunkId 逐字命中单枚 excerpt；未命中 null（调用方同形拒绝）。 */
    static String chunkExcerpt(KnowledgeCorpus corpus, String chunkId) {
        for (KnowledgeChunk chunk : corpus.allChunks()) {
            if (chunkId.equals(chunk.chunkId())) {
                return chunk.excerpt();
            }
        }
        return null;
    }

    /** §6.1 显示名映射（唯一口径源，禁调用点手拼）。 */
    static String displayName(String documentId) {
        return switch (documentId) {
            case "DOC-CNC-COOLING-001" -> NAME_CNC;
            case "DOC-SERVO-TROUBLE-002" -> NAME_SERVO;
            case "DOC-WORKORDER-SPEC-003" -> NAME_WORKORDER;
            default -> throw new IllegalStateException("d67 unknown documentId: " + documentId);
        };
    }
}
