package com.zl.d65.tool.port.model;

/**
 * 备件库存可用性（D-08 三分语义的枚举载体）。
 *
 * <p>命名理由（R2 更正口径，D-06/F23）：仓内写语义守卫是
 * {@code ToolCatalog} 对<b>入参字段名</b>的 {@code equals("status")} 等值判定，
 * {@code stockStatus} 作<b>出参</b>字段本不会被拒——不用该名的真实理由是
 * 语义混淆与词汇族一致性：{@code status} 在 matrix 属「写语义禁传」词族，
 * 借用会让模型/读者误读；{@code availability} 与既有 {@code dataAvailability}
 * 同族。禁再写「会撞守卫」这类不成立的技术断言。</p>
 *
 * <p>三值封闭（需求②「无库存」防虚假结论）：
 * {@code IN_STOCK}/{@code OUT_OF_STOCK} 只在库存数量真值在场时可派生；
 * 数据面不可达、字段缺失、数量为 null 一律 {@code UNKNOWN}——
 * 把「不知道」写成「无货」正是本轮负向用例要杀死的形态。</p>
 */
public enum StockAvailability {
    /** 数量真值 &gt; 0（仅档①可判）。 */
    IN_STOCK,
    /** 数量真值恰为 0（与 null 严格区分，四态分离）。 */
    OUT_OF_STOCK,
    /** 无源/面不可达/数量缺失——异常与无面禁升级成本枚举的肯定值。 */
    UNKNOWN
}
