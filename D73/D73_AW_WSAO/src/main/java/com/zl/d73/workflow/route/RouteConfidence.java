package com.zl.d73.workflow.route;

/**
 * 置信档封闭枚举（DEC-04 甲：<b>3 档＋整数判据，无浮点阈值</b>）。
 *
 * <p><b>为什么不用 0.62 这类连续分</b>：本代只有 20 余条在册样例（R5）。连续分加一个可调常量，
 * 意味着任何人为了让样例全对都能把阈值挪 0.01——误分类清单当场失真且不可复现。
 * 整数档位把判据变成「命中了几枚锚、领先次名几枚」两个可点数的事实，
 * 样例期望与实际之间若不符，只能改词面表或改样例，<b>改不动阈值</b>。</p>
 *
 * <p>档位边界（{@value #TOP_HIGH}／{@value #MARGIN_HIGH}／{@value #TOP_MEDIUM}／{@value #MARGIN_MEDIUM}）
 * 是 {@code public static final int} 常量，交付物①路由表与本档说明同源现算，禁在测试里重抄数字。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public enum RouteConfidence {

    /** 高置信：主名分数与领先幅度都达标，直接派发。 */
    HIGH,

    /** 中置信：够派发但余量不足，仍走业务分支（在册样例集不区分 HIGH／MEDIUM 的准入待遇）。 */
    MEDIUM,

    /** 低置信：<b>必须落澄清轨</b>，不得进入任何执行体（R3 的结构落点）。 */
    LOW;

    /** 主名最低分（含）——低于此值无论余量多大都是 {@link #LOW}。 */
    public static final int TOP_MEDIUM = 2;

    /** 主名最低分（含），配合 {@link #MARGIN_HIGH} 才升 {@link #HIGH}。 */
    public static final int TOP_HIGH = 4;

    /** 主名对次名的最低领先枚数。 */
    public static final int MARGIN_MEDIUM = 1;

    /** 升 {@link #HIGH} 所需的领先枚数。 */
    public static final int MARGIN_HIGH = 2;

    /**
     * 由两个整数现算档位（纯函数，零时钟零随机）。
     *
     * @param topScore    主名分支累计分
     * @param topMargin   主名分减次名分（并列时为 0）
     */
    public static RouteConfidence of(int topScore, int topMargin) {
        if (topScore >= TOP_HIGH && topMargin >= MARGIN_HIGH) {
            return HIGH;
        }
        if (topScore >= TOP_MEDIUM && topMargin >= MARGIN_MEDIUM) {
            return MEDIUM;
        }
        return LOW;
    }

    /** 低置信是否必须转澄清（本代恒 {@code this == LOW}；单点暴露供测试与文档同源引用）。 */
    public boolean mustClarify() {
        return this == LOW;
    }
}
