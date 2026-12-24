package com.zl.d71.workflow.eval;

/**
 * 单条样例的回放判定（封闭 4 值）。
 *
 * <p><b>为什么本包自建而不是复用 {@code e2e.E2eVerdict}</b>（D71 DEC-03 甲）：
 * 那枚枚举属 D64 世代的检索/工具端到端域，其语义与"待复跑计划"绑定在注释里，
 * 且 e2e 域整体处于"在册但工作流域未使用"状态。若本代跨域引用，
 * 未来 e2e 域调整四态语义就会连带改掉工作流评测结论的分母——
 * 这正是本线反复强调的"跨代/跨域数字禁互推"。两域枚值同名不同源，差异只有一处：
 * 本代的 {@link #NOT_RUN} 专指"该样例声明了本环境不具备的判定轴"，
 * 首轮结果里若出现即视为数据集设计缺陷，而不是环境欠账。</p>
 *
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public enum EvalVerdict {

    /** 已执行且该例全部判据通过。 */
    PASS("全部判据通过"),

    /** 已执行但至少一条判据不通过（进误分类清单）。 */
    FAIL("存在未通过判据"),

    /** 判定面本身抛错或环境不具备，结论不可用（必须给原因与复跑计划）。 */
    BLOCKED("判定面异常，结论不可用"),

    /** 该例声明的轴在本轮未执行（设计缺陷，首轮结果内应恒为 0）。 */
    NOT_RUN("该例未执行");

    /** 判定枚数（结构测试与交付物同源引用）。 */
    public static final int WIDTH = 4;

    private final String description;

    EvalVerdict(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }

    /** 是否计入"已执行"分母（首轮通过率的分母口径单源）。 */
    public boolean executed() {
        return this != NOT_RUN;
    }

    /** 自证：枚数与 {@link #WIDTH} 一致。 */
    public static void assertClosedSet() {
        if (values().length != WIDTH) {
            throw new IllegalStateException("WF_EVAL_VERDICT_DRIFT: 判定枚数=" + values().length
                    + "，应为 " + WIDTH);
        }
    }
}
