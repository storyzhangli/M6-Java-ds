package com.zl.d73.workflow.eval;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 一条样例的回放结果（观测值＋逐判据断言，与"定义"侧 {@link WorkflowEvalCase} 严格分离）。
 *
 * <p><b>为什么把观测轴存成有序串而不是 Map</b>：本件要直接进证据件（首轮结果表），
 * 而 {@code Map} 的迭代序会让同一份数据两次跑出的表行序不同，diff 噪声淹没真实变化。
 * 这里用 {@code 键=值} 的有序 {@link List}，键序由 {@link EvalReplayRunner} 固定。</p>
 *
 * @param caseId     样例标识
 * @param category   业务类别
 * @param verdict    判定
 * @param assertions 逐判据断言（序＝该例声明的判据序）
 * @param axes       观测轴快照（{@code 键=值} 串表，含未声明轴的现算值）
 * @param note       备注（{@code BLOCKED} 时为异常摘要，其余可为空串）
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public record EvalReplayResult(String caseId,
                               EvalCategory category,
                               EvalVerdict verdict,
                               List<Assertion> assertions,
                               List<String> axes,
                               String note) {

    /** 结果轴位数（结构测试与交付物同源引用）。 */
    public static final int AXIS_WIDTH = 6;

    public EvalReplayResult {
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(verdict, "verdict");
        assertions = List.copyOf(assertions);
        axes = List.copyOf(axes);
        note = note == null ? "" : note;
        if (verdict == EvalVerdict.BLOCKED && note.isBlank()) {
            // BLOCKED 不给原因＝把"没测成"洗成"测过了"，本线明令禁止。
            throw new IllegalArgumentException("WF_EVAL_RESULT_BLOCKED_NOTE_ABSENT: " + caseId
                    + " 判 BLOCKED 必须给原因与复跑计划");
        }
        if (verdict == EvalVerdict.PASS && countFailed(assertions) != 0) {
            // record 紧凑构造器内字段尚未赋值，一律读参数局部量（读 failedCount() 会编译不过）。
            throw new IllegalStateException("WF_EVAL_RESULT_INCOHERENT: " + caseId
                    + " 判 PASS 却存在未通过断言");
        }
        if (verdict == EvalVerdict.FAIL && countFailed(assertions) == 0) {
            throw new IllegalStateException("WF_EVAL_RESULT_INCOHERENT: " + caseId
                    + " 判 FAIL 却无未通过断言");
        }
    }

    /** 参数侧计数（构造期专用；与 {@link #failedAssertions()} 同判据）。 */
    private static int countFailed(List<Assertion> source) {
        int count = 0;
        for (Assertion a : source) {
            if (!a.ok()) {
                count++;
            }
        }
        return count;
    }

    /**
     * 单判据断言。
     *
     * @param criterion 判据
     * @param ok        是否通过
     * @param expected  预期串（可直接复核）
     * @param observed  观测串（可直接复核）
     */
    public record Assertion(EvalCriterion criterion, boolean ok, String expected, String observed) {

        /** 本件字段位数。 */
        public static final int AXIS_WIDTH = 4;

        public Assertion {
            Objects.requireNonNull(criterion, "criterion");
            expected = expected == null ? "-" : expected;
            observed = observed == null ? "-" : observed;
        }

        /** 交付物用的单行串（{@code 判据|预期|观测} 竖线分节，与在册审计串同形）。 */
        public String line() {
            return criterion.name() + (ok ? "|OK|" : "|NOT-OK|") + expected + "|/" + observed;
        }
    }

    /** 未通过断言（误分类清单的构成单元）。 */
    public List<Assertion> failedAssertions() {
        List<Assertion> out = new ArrayList<>();
        for (Assertion a : assertions) {
            if (!a.ok()) {
                out.add(a);
            }
        }
        return List.copyOf(out);
    }

    public int failedCount() {
        return failedAssertions().size();
    }

    public int passedCount() {
        return assertions.size() - failedCount();
    }

    /** 观测轴取值（缺失返回占位串，禁抛——回放结果一旦进表就必须可读）。 */
    public String axis(String key) {
        String prefix = key + "=";
        for (String item : axes) {
            if (item.startsWith(prefix)) {
                return item.substring(prefix.length());
            }
        }
        return "-";
    }

    /** 四态工厂（与 {@code e2e.ScenarioRecord} 的四工厂同形，但类型独立）。 */
    public static EvalReplayResult pass(String caseId, EvalCategory category, List<Assertion> assertions,
                                        List<String> axes) {
        return new EvalReplayResult(caseId, category, EvalVerdict.PASS, assertions, axes, "");
    }

    public static EvalReplayResult fail(String caseId, EvalCategory category, List<Assertion> assertions,
                                        List<String> axes) {
        return new EvalReplayResult(caseId, category, EvalVerdict.FAIL, assertions, axes, "");
    }

    public static EvalReplayResult blocked(String caseId, EvalCategory category, String reason) {
        return new EvalReplayResult(caseId, category, EvalVerdict.BLOCKED, List.of(),
                List.of("blockReason=" + reason), reason);
    }

    public static EvalReplayResult notRun(String caseId, EvalCategory category, String reason) {
        return new EvalReplayResult(caseId, category, EvalVerdict.NOT_RUN, List.of(),
                List.of("notRunReason=" + reason), reason);
    }
}
