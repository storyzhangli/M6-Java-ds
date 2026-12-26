package com.zl.d73.workflow.eval;

import com.zl.d73.workflow.eval.EvalCategory;
import com.zl.d73.workflow.eval.EvalCriterion;
import com.zl.d73.workflow.eval.EvalReplayResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 首轮回放汇总（当日交付物②"首轮结果"的数字单源）。
 *
 * <p><b>所有数字现算</b>：本件不接受任何外部传入的计数——输入只有
 * {@link EvalReplayResult} 列表，四态计数、分桶通过、判据失败频次、误分类清单
 * 全部在此现扫。这是本线第 1 条纪律（"汇总数用脚本或命令现算"）在 Java 侧的落点。</p>
 *
 * @param results         逐例结果（序＝数据集序）
 * @param verdictCounts   四态计数（{@code 态=数}，序＝{@link EvalVerdict} 声明序）
 * @param categoryStats   分类别统计（{@code 类别:总数/通过/未过/阻塞/未跑}，序＝{@link EvalCategory} 声明序）
 * @param criterionFails  判据失败频次（仅含至少失败一次的判据，按失败数降序、同数按声明序）
 * @param misclassifications 误分类清单（每行一条可读串）
 * @param failedCases     未通过样例标识
 * @param blockedCases    阻塞样例标识
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public record WorkflowEvalRound(List<EvalReplayResult> results,
                                List<String> verdictCounts,
                                List<String> categoryStats,
                                List<String> criterionFails,
                                List<String> misclassifications,
                                List<String> failedCases,
                                List<String> blockedCases) {

    /** 汇总件字段位数。 */
    public static final int AXIS_WIDTH = 7;

    public WorkflowEvalRound {
        results = List.copyOf(results);
        verdictCounts = List.copyOf(verdictCounts);
        categoryStats = List.copyOf(categoryStats);
        criterionFails = List.copyOf(criterionFails);
        misclassifications = List.copyOf(misclassifications);
        failedCases = List.copyOf(failedCases);
        blockedCases = List.copyOf(blockedCases);
        // record 紧凑构造器内字段尚未赋值，闭包恒等式一律读参数局部量。
        int passed = countIn(verdictCounts, EvalVerdict.PASS);
        int executed = countIn(verdictCounts, EvalVerdict.PASS)
                + countIn(verdictCounts, EvalVerdict.FAIL)
                + countIn(verdictCounts, EvalVerdict.BLOCKED);
        if (executed != passed + failedCases.size() + blockedCases.size()) {
            // 恒等式自证：分母漏算即立刻炸（首轮结果表最典型的失真就是计数不闭合）。
            throw new IllegalStateException("WF_EVAL_ROUND_INCOHERENT: 已执行=" + executed
                    + "，通过=" + passed + "，未过=" + failedCases.size()
                    + "，阻塞=" + blockedCases.size());
        }
        if (verdictCounts.size() != EvalVerdict.WIDTH) {
            throw new IllegalStateException("WF_EVAL_ROUND_VERDICT_AXIS: 四态计数应为 "
                    + EvalVerdict.WIDTH + " 项，实=" + verdictCounts.size());
        }
        if (categoryStats.size() != EvalCategory.WIDTH) {
            throw new IllegalStateException("WF_EVAL_ROUND_CATEGORY_AXIS: 分桶应为 "
                    + EvalCategory.WIDTH + " 项，实=" + categoryStats.size());
        }
    }

    /** 由逐例结果现算汇总。 */
    public static WorkflowEvalRound of(List<EvalReplayResult> results) {
        Objects.requireNonNull(results, "results");
        Map<EvalVerdict, Integer> verdicts = new LinkedHashMap<>();
        for (EvalVerdict v : EvalVerdict.values()) {
            verdicts.put(v, 0);
        }
        Map<EvalCategory, int[]> buckets = new LinkedHashMap<>();
        for (EvalCategory c : EvalCategory.ordered()) {
            buckets.put(c, new int[4]);
        }
        Map<EvalCriterion, Integer> criterionFailCounts = new LinkedHashMap<>();
        for (EvalCriterion c : EvalCriterion.ordered()) {
            criterionFailCounts.put(c, 0);
        }
        List<String> misclassifications = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        List<String> blocked = new ArrayList<>();
        for (EvalReplayResult r : results) {
            verdicts.merge(r.verdict(), 1, Integer::sum);
            int[] bucket = buckets.get(r.category());
            if (bucket == null) {
                throw new IllegalStateException("WF_EVAL_ROUND_CATEGORY_UNKNOWN: " + r.category());
            }
            switch (r.verdict()) {
                case PASS -> bucket[0]++;
                case FAIL -> {
                    bucket[1]++;
                    failed.add(r.caseId());
                }
                case BLOCKED -> {
                    bucket[2]++;
                    blocked.add(r.caseId());
                }
                case NOT_RUN -> bucket[3]++;
            }
            for (EvalReplayResult.Assertion a : r.failedAssertions()) {
                criterionFailCounts.merge(a.criterion(), 1, Integer::sum);
            }
            for (EvalReplayResult.Assertion a : r.failedAssertions()) {
                misclassifications.add(r.caseId() + "|" + r.category().name() + "|"
                        + a.criterion().name() + "|预期=" + a.expected() + "|观测=" + a.observed());
            }
        }
        List<String> verdictView = new ArrayList<>();
        for (Map.Entry<EvalVerdict, Integer> e : verdicts.entrySet()) {
            verdictView.add(e.getKey().name() + "=" + e.getValue());
        }
        List<String> bucketView = new ArrayList<>();
        for (Map.Entry<EvalCategory, int[]> e : buckets.entrySet()) {
            int[] v = e.getValue();
            bucketView.add(e.getKey().name() + ":" + (v[0] + v[1] + v[2] + v[3])
                    + "/" + v[0] + "/" + v[1] + "/" + v[2] + "/" + v[3]);
        }
        List<String> failView = new ArrayList<>();
        criterionFailCounts.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .forEach(e -> failView.add(e.getKey().name() + "=" + e.getValue()));
        return new WorkflowEvalRound(results, verdictView, bucketView, failView,
                misclassifications, failed, blocked);
    }

    /** 已执行例数（PASS＋FAIL＋BLOCKED；NOT_RUN 不入分母）。 */
    public int executedCount() {
        return count(EvalVerdict.PASS) + count(EvalVerdict.FAIL) + count(EvalVerdict.BLOCKED);
    }

    public int passedCount() {
        return count(EvalVerdict.PASS);
    }

    public int total() {
        return results.size();
    }

    /** 通过率（保留两位小数的百分比字符串；分母为已执行例数，0 例时给 {@code -}）。 */
    public String passRate() {
        int executed = executedCount();
        if (executed == 0) {
            return "-";
        }
        return String.format(java.util.Locale.ROOT, "%.2f%%", passedCount() * 100.0 / executed);
    }

    /** 断言总数（现扫）。 */
    public int assertionTotal() {
        int sum = 0;
        for (EvalReplayResult r : results) {
            sum += r.assertions().size();
        }
        return sum;
    }

    /** 未通过断言总数（现扫）。 */
    public int assertionFailed() {
        int sum = 0;
        for (EvalReplayResult r : results) {
            sum += r.failedCount();
        }
        return sum;
    }

    /** 观测终态集（首轮结果的状态覆盖度指标，来自在册权威分支而非数据集自述）。 */
    public Set<String> observedFinalStates() {
        Set<String> out = new LinkedHashSet<>();
        for (EvalReplayResult r : results) {
            String value = r.axis("observedFinalState");
            if (value != null && !value.isBlank() && !"-".equals(value)) {
                out.add(value);
            }
        }
        return Set.copyOf(out);
    }

    /** 数据集声明的预期终态集（与观测集对照即得"最终状态固定是否成立"）。 */
    public Set<String> expectedFinalStates() {
        Set<String> out = new LinkedHashSet<>();
        for (EvalReplayResult r : results) {
            String value = r.axis("expectedFinalState");
            if (value != null && !value.isBlank() && !"-".equals(value)) {
                out.add(value);
            }
        }
        return Set.copyOf(out);
    }

    /** 是否全绿（无未过、无阻塞、无未跑）。 */
    public boolean allPass() {
        return total() == passedCount();
    }

    private int count(EvalVerdict verdict) {
        for (String item : verdictCounts) {
            if (item.startsWith(verdict.name() + "=")) {
                return Integer.parseInt(item.substring(item.indexOf('=') + 1));
            }
        }
        throw new IllegalStateException("WF_EVAL_ROUND_VERDICT_MISSING: " + verdict);
    }

    private static int countIn(List<String> verdictCounts, EvalVerdict verdict) {
        String prefix = verdict.name() + "=";
        for (String item : verdictCounts) {
            if (item.startsWith(prefix)) {
                return Integer.parseInt(item.substring(prefix.length()));
            }
        }
        return 0;
    }

    /** 按样例标识取结果。 */
    public EvalReplayResult resultOf(String caseId) {
        for (EvalReplayResult r : results) {
            if (r.caseId().equals(caseId)) {
                return r;
            }
        }
        throw new IllegalArgumentException("WF_EVAL_ROUND_CASE_ABSENT: " + caseId);
    }
}
