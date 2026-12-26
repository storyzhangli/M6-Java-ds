package com.zl.d73.workflow.regress;

import java.util.Set;

/**
 * D73 回归层自有判定态（本包唯一的四态枚举，DEC-04 甲）。
 *
 * <p><b>为什么不复用 D71 的评测判定枚，也不复用 {@code workflow.model.WorkflowVerdict}</b>：
 * 前者的四态是「样例对预期分支的命中度」，后者是「单节点对外结论」，二者语义都不覆盖
 * 「在册事实是否仍然成立」这一回归轴。跨代复用会把上一代的分桶口径带进本代，
 * 一旦上一代改桶，本代的报告数字会静默漂移。本包用自有封闭枚举，宽度由结构测试钉死。</p>
 *
 * <p><b>与项目三态汇报纪律的映射</b>：{@link #HELD} 与 {@link #DRIFT} 即
 * {@code PASS}/{@code FAIL}（已执行且通过／已执行但失败），{@link #NOT_RUN} 即
 * {@code NOT RUN}（未执行，绝不可写成通过），{@link #UNKNOWN} 是 {@code NOT RUN} 的
 * 细分——已尝试取证但证据位缺位（例如批次标识未落进证据件），同样不得计入通过。</p>
 *
 * <p>{@link #of(String)} 逐字解析，禁大小写宽容，禁把 {@code null} 静默兜成
 * {@link #HELD}（那会把「没取证」伪装成「已验证」）。</p>
 */
public enum RegressVerdict {

    /** 在册事实与现算断言全等：已执行且通过。 */
    HELD(1, "已验成立"),

    /** 在册事实与现算断言不符：已执行且失败，必须在报告里逐条给实值。 */
    DRIFT(2, "回归漂移"),

    /** 未执行（门控关闭、依赖缺失或本轮未排期），禁描述为通过。 */
    NOT_RUN(3, "未执行"),

    /** 已取证但取证位为空／批次不可归属，结论未知，须由人裁决。 */
    UNKNOWN(4, "依据缺失");

    /** 封闭集宽度（结构测试现算对账，禁引用旧数字）。 */
    public static final int WIDTH = 4;

    /** 全部判定码（报告与清单的固定呈现序）。 */
    public static final Set<String> CODES = Set.of(HELD.code(), DRIFT.code(), NOT_RUN.code(),
            UNKNOWN.code());

    private final int seq;
    private final String description;

    RegressVerdict(int seq, String description) {
        this.seq = seq;
        this.description = description;
    }

    /** 机读码＝枚举名逐字（进交付物表格与断言行，禁另立别名）。 */
    public String code() {
        return name();
    }

    /** 报告位序（1 起，与枚举声明序同值）。 */
    public int seq() {
        return seq;
    }

    /** 中文题名（仅文档与图使用，禁作机器码）。 */
    public String description() {
        return description;
    }

    /** 是否计入「已执行」分母（HELD／DRIFT 计入，NOT_RUN／UNKNOWN 不计入）。 */
    public boolean executed() {
        return this == HELD || this == DRIFT;
    }

    /** 是否构成失败面（只有 DRIFT 是失败；UNKNOWN 是待裁决，不当失败也不当通过）。 */
    public boolean failure() {
        return this == DRIFT;
    }

    /** 逐字解析（非法即拒，禁返回 null 让上层各自兜成第二口径）。 */
    public static RegressVerdict of(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("RG_VERDICT_REJECT_BLANK: 判定码不可为空");
        }
        for (RegressVerdict v : values()) {
            if (v.name().equals(raw)) {
                return v;
            }
        }
        throw new IllegalArgumentException("RG_VERDICT_UNKNOWN: 判定码须属 " + CODES + "，实=" + raw);
    }

    /** 封闭集自证：宽度、序位连续、码集与枚名同集（装配期即钉）。 */
    public static void assertClosedSet() {
        if (values().length != WIDTH) {
            throw new IllegalStateException("RG_DEF_VERDICT_WIDTH: 枚数应=" + WIDTH
                    + "，实=" + values().length);
        }
        for (int i = 0; i < values().length; i++) {
            if (values()[i].seq != i + 1) {
                throw new IllegalStateException("RG_DEF_VERDICT_SEQ_GAP: 位序不连续，位=" + i);
            }
        }
        if (CODES.size() != WIDTH) {
            throw new IllegalStateException("RG_DEF_VERDICT_CODE_GAP: 码集宽度与枚数不等");
        }
        int executed = 0;
        int failed = 0;
        for (RegressVerdict v : values()) {
            if (v.executed()) {
                executed++;
            }
            if (v.failure()) {
                failed++;
            }
        }
        if (executed != 2 || failed != 1) {
            throw new IllegalStateException("RG_DEF_VERDICT_PARTITION: 应恰为 2 枚已执行＋1 枚失败，实="
                    + executed + "/" + failed);
        }
    }
}
