package com.zl.d72.tool.port.model;

import com.zl.d72.tool.port.model.StockAvailability;

/**
 * 备件检索面视图（v6：5 → 9 字段，向后兼容——只增不改序，§7.3）。
 *
 * <p>三要素纪律（需求①③）：{@code stockQuantity} 无源＝null（禁 0/禁 1，
 * D-08 三分）；{@code stockAvailability} 无源＝{@link StockAvailability#UNKNOWN}；
 * {@code stockUpdatedAt} 唯一合法载体＝档①表 {@code data_as_of}（观测时点，
 * D-15）——禁行 {@code updated_at}、禁 {@code Instant.now()} 兜底。
 * 档②（文档/语料证据面）三要素恒 null/UNKNOWN，{@code partCode} 恒
 * {@code "UNKNOWN"} 字面（语料无编码，F06 禁造码）。</p>
 */
public record SparePartView(
        String partCode,
        String deviceModel,
        String partName,
        String sectionRef,
        String stockNote,
        Long stockQuantity,
        StockAvailability stockAvailability,
        String stockUnit,
        String stockUpdatedAt
) {
}
