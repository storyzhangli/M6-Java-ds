package com.zl.d71.tool.port.model;

/**
 * 文档归因三态（整改三：UNKNOWN 不再等同 PUBLIC）。
 *
 * <p>口径（整改/§6，数据驱动，零 DDL、零硬编码 documentId）：</p>
 * <ul>
 *   <li>{@link #PUBLIC}——knowledge_document 显式登记且归因三列全 NULL
 *   （登记行本身即"公共资料"的明确数据依据）；</li>
 *   <li>{@link #ATTRIBUTED}——有效登记且任一归因列非空，必须交
 *   {@code AccessGuard.requireDocumentVisible} 判定（KP1）；</li>
 *   <li>{@link #UNKNOWN}——表无记录，或登记失效（status≠COMPLETED /
 *   lifecycle=DELETED）。{@code "表里没有"≠"公共"}：UNKNOWN 一律
 *   fail-closed 丢弃，禁当公共放行；回读故障不属于本态——上抛。</li>
 * </ul>
 */
public enum AttributionStatus {
    PUBLIC,
    ATTRIBUTED,
    UNKNOWN
}
