package com.zl.d66.tool.port.model;

/**
 * 备件库存详情入参（净新增第 6 枚工具，§7.1）。
 *
 * <p>契约面只放开 {@code partRef}（catalog v6 allowedFields=[partRef]）；
 * {@code deviceModel}/{@code partKeyword} 为端口内部复用位（如从检索面结果
 * 续查），模型侧不可注入——G1 schema 白名单先于本记录生效（KP2）。</p>
 */
public record SpareStockArgs(String partRef, String deviceModel, String partKeyword) {

    /** 显式未知形态（schema pattern 二选一之一）：不知道备件号时的合法占位。 */
    public static final String UNKNOWN_REF = "SPARE-UNKNOWN";

    /** partRef 是否 TBL- 表格行派生形态（^TBL-[0-9]{1,12}#[0-9]{1,6}$）。 */
    public boolean isTableDerivedRef() {
        return partRef != null && partRef.startsWith("TBL-");
    }
}
