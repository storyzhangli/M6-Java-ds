package com.zl.d64.tool.port.model;

import com.zl.d64.tool.port.model.AttributionStatus;

/**
 * 文档级归因判定结果（D-05 引入，整改三扩展为三态）。
 *
 * <p>语义纪律（KP1/H2）：本 record 只是数据搬运与状态标注，不做任何
 * "可见/不可见"结论——ATTRIBUTED 的可见性判定唯一权威仍是
 * {@code AccessGuard.requireDocumentVisible}；PUBLIC/UNKNOWN 的处置
 * （放行/丢弃）由检索适配器按 {@link AttributionStatus} 执行。</p>
 *
 * @param status          三态：PUBLIC / ATTRIBUTED / UNKNOWN
 * @param documentId      被判定的文档编号
 * @param tenantId        归因租户（PUBLIC/UNKNOWN 为 null）
 * @param deptId          归因部门（同上）
 * @param deviceId        归因设备（同上）
 * @param documentVersion knowledge_document.version 权威值（可 null=无登记）
 */
public record DocumentAttribution(
        AttributionStatus status,
        String documentId,
        String tenantId,
        String deptId,
        String deviceId,
        String documentVersion
) {

    public static DocumentAttribution unknown(String documentId) {
        return new DocumentAttribution(AttributionStatus.UNKNOWN, documentId,
                null, null, null, null);
    }

    public static DocumentAttribution publicOf(String documentId, String documentVersion) {
        return new DocumentAttribution(AttributionStatus.PUBLIC, documentId,
                null, null, null, documentVersion);
    }

    public static DocumentAttribution attributed(String documentId, String tenantId,
                                                 String deptId, String deviceId,
                                                 String documentVersion) {
        return new DocumentAttribution(AttributionStatus.ATTRIBUTED, documentId,
                tenantId, deptId, deviceId, documentVersion);
    }
}
