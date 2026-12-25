package com.zl.d72.tool.port;

import com.zl.d72.knowledge.document.KnowledgeDocument;
import com.zl.d72.knowledge.document.KnowledgeDocumentStatus;
import com.zl.d72.knowledge.document.repository.KnowledgeDocumentRepository;
import com.zl.d72.tool.port.DocumentAttributionPort;
import com.zl.d72.tool.port.model.DocumentAttribution;

/**
 * knowledge_document 表驱动归因读取器（D-05 引入；整改三三态化）。
 *
 * <p>委托既有 {@code KnowledgeDocumentRepository.findByDocumentId(String)}
 * （F05：MybatisKnowledgeDocumentRepository 回填三列），零新 SQL、零新表、
 * 零硬编码 documentId。三态映射（DB 实测：表 18 行，语料 3 篇均登记为
 * COMPLETED/ACTIVE/三列 NULL——PUBLIC 的"明确数据依据"即登记行本身）：</p>
 * <ol>
 *   <li>表无记录 → UNKNOWN（"没登记"≠"公共"，调用侧 fail-closed 丢弃）；</li>
 *   <li>status≠COMPLETED 或 lifecycle_status=DELETED → UNKNOWN（登记失效，
 *   覆盖 ATTR-06 已删文档残留 chunk 场景）；</li>
 *   <li>有效 + 归因三列全 NULL → PUBLIC；</li>
 *   <li>有效 + 任一归因列非空 → ATTRIBUTED（guard 判定，version 透传）。</li>
 * </ol>
 *
 * <p><b>fail-fast 装配（R02/D-47R2-01 保留）</b>：仓储必需注入，缺席即抛。
 * 回读故障（DataAccessException）仍不 catch——上抛走 TOOL_UPSTREAM_ERROR
 * 通道（ATTR-05），禁吞成 UNKNOWN。</p>
 */
public class KnowledgeDocumentAttributionReader implements DocumentAttributionPort {

    private final KnowledgeDocumentRepository repository;

    public KnowledgeDocumentAttributionReader(KnowledgeDocumentRepository repository) {
        if (repository == null) {
            throw new IllegalStateException("KnowledgeDocumentRepository 未装配：归因判定不可用（KP3 禁 fail-open）");
        }
        this.repository = repository;
    }

    @Override
    public DocumentAttribution resolve(String documentId) {
        if (documentId == null || documentId.isBlank()) {
            return DocumentAttribution.unknown(documentId);
        }
        KnowledgeDocument doc = repository.findByDocumentId(documentId).orElse(null);
        if (doc == null) {
            return DocumentAttribution.unknown(documentId);
        }
        boolean effective = doc.getStatus() == KnowledgeDocumentStatus.COMPLETED
                && !"DELETED".equalsIgnoreCase(doc.getLifecycleStatus());
        if (!effective) {
            return DocumentAttribution.unknown(documentId);
        }
        if (doc.getTenantId() == null && doc.getDeptId() == null && doc.getDeviceId() == null) {
            return DocumentAttribution.publicOf(documentId, doc.getVersion());
        }
        return DocumentAttribution.attributed(documentId, doc.getTenantId(),
                doc.getDeptId(), doc.getDeviceId(), doc.getVersion());
    }
}
