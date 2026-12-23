package com.zl.d70.tool.port.model;

/**
 * 手册命中视图（KnowledgeChunk 白名单裁剪 + 归因三列，F11；整改五扩展）。
 *
 * <p>归因语义（ 整改三）：tenantId/deptId/deviceId 仅在
 * {@code ATTRIBUTED} 命中上携带值（且已通过 guard 判定）；
 * {@code PUBLIC}（knowledge_document 登记的无主公共资料）恒为 null；
 * {@code UNKNOWN} 命中已被 fail-closed 丢弃，不会出现在本视图。</p>
 *
 * <p>sourceId（整改五）：{@code documentId + "#" + chunkId}——稳定、可反解
 * （按首个 # 分割定位 document/chunk）、跨文档不碰撞（documentId 字符集
 * {@code [A-Za-z0-9._:-]} 不含 #，schema 实测）。</p>
 *
 * @param documentId      文档编号
 * @param documentVersion 文档版本（ATTRIBUTED/PUBLIC 时取 knowledge_document.version 权威值）
 * @param chunkId         片段 id
 * @param sourceId        统一追溯 id（documentId#chunkId，整改五）
 * @param title           篇标题
 * @param section         章节
 * @param page            页码（可空）
 * @param excerpt         片段原文（引用面）
 * @param url             溯源 url（可空）
 * @param tenantId        归因租户（null=公共登记语料）
 * @param deptId          归因部门
 * @param deviceId        归因设备
 * @param relevance       词面相关分
 */
public record ManualHitView(
        String documentId,
        String documentVersion,
        String chunkId,
        String sourceId,
        String title,
        String section,
        Integer page,
        String excerpt,
        String url,
        String tenantId,
        String deptId,
        String deviceId,
        int relevance
) {
}
