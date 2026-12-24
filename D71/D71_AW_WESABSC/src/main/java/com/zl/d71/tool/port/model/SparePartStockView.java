package com.zl.d71.tool.port.model;

import com.zl.d71.tool.port.model.StockAvailability;

/**
 * 备件库存详情视图（需求③「状态/时间字段」的验收主体，§7.3 白名单 8 字段）。
 *
 * <p>出栈键集与白名单双向等集由 {@code SpareFieldWhitelistTest} 锁定；
 * 三要素任一为 null 时 {@code stockAvailability==UNKNOWN} 恒成立
 * （{@code SpareNoHallucinationTest} 互斥断言，D-08/D-11）。</p>
 *
 * <p>时间语义（D-15 铁律）：{@code stockUpdatedAt} 唯一来源＝档①
 * {@code two_spare_part_stock.data_as_of}（库存观测/盘点时点）；
 * 行写入时间 {@code updated_at} 仅审计、禁投影进本视图；缺失＝null
 * 且 {@code dataFreshness==UNKNOWN}，禁 {@code Instant.now()} 兜底。</p>
 *
 * @param partRef           回显入参引用（TBL-n#m 或 SPARE-UNKNOWN）
 * @param stockAvailability 可用性三分（无源＝UNKNOWN）
 * @param stockQuantity     数量原值（NULL≠0，四态分离）
 * @param stockUnit         单位原值（禁默认单位、禁换算；未识别＝null）
 * @param stockUpdatedAt    data_as_of 的 ISO-8601 串（无源＝null）
 * @param dataFreshness     新鲜度三态（STALE 时 stockNote 必含「截至」时点文案）
 * @param observedFrom      档位标识（表格档/历史表格轨/文档证据面/显式未知）
 * @param stockNote         人类可读诚实说明（非空恒出，KP2 文案层）
 */
public record SparePartStockView(
        String partRef,
        StockAvailability stockAvailability,
        Long stockQuantity,
        String stockUnit,
        String stockUpdatedAt,
        DataFreshness dataFreshness,
        String observedFrom,
        String stockNote
) {

    /**
     * 数据新鲜度（D-05：走视图字段，<b>不</b>新增 reasonCode——过期数据照常
     * 返回且 status 仍 OK，禁因过期降级 EMPTY/UNAVAILABLE）。
     *
     * <p>阈值 {@code app.tool.spare.stale-after-days}（默认 30 天）；
     * 判定基准＝{@code data_as_of}（非行 updated_at，D-15）；
     * 恰好等于阈值按 FRESH（边界用例 SpareStaleDataTest 双臂必测）。</p>
     */
    public enum DataFreshness {
        /** 观测时点存在且距现在 ≤ 阈值。 */
        FRESH,
        /** 观测时点存在但超阈值——照常返回，文案必含「截至 {date}」。 */
        STALE,
        /** 无观测时点（档②/③或建库未录时点）。 */
        UNKNOWN
    }
}
