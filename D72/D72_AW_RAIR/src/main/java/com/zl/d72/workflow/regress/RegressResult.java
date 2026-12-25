package com.zl.d72.workflow.regress;

import java.util.List;
import java.util.Objects;

/**
 * 一条用例的执行结果（用例＋现算断言集＋折叠判定）。
 *
 * <p>折叠口径写死在这里，禁在报告侧再解释一遍：
 * 任一断言 {@link RegressVerdict#DRIFT} → 用例 {@code DRIFT}；
 * 否则存在 {@link RegressVerdict#UNKNOWN} → {@code UNKNOWN}；
 * 否则全部 {@link RegressVerdict#NOT_RUN} → {@code NOT_RUN}；
 * 否则 → {@code HELD}。混合了「已执行通过」与「未执行」的用例整体记为 {@code HELD}
 * 但 {@link #executedRatio()} 会外显分母，报告里必须同时给出两者——
 * 这是为了避免「一条没跑的用例把整条用例染成绿」。</p>
 *
 * @param scenario   用例
 * @param assertions 断言集（禁空集）
 */
public record RegressResult(RegressScenario scenario, List<RegressAssertion> assertions) {

    public RegressResult {
        Objects.requireNonNull(scenario, "scenario 不可为 null");
        assertions = List.copyOf(Objects.requireNonNull(assertions, "assertions 不可为 null"));
        if (assertions.isEmpty()) {
            throw new IllegalArgumentException("RG_RESULT_REJECT_EMPTY: 用例 " + scenario.caseId()
                    + " 没有任何断言，不允许以空集冒充通过");
        }
    }

    /** 折叠判定态。 */
    public RegressVerdict verdict() {
        boolean anyDrift = false;
        boolean anyUnknown = false;
        boolean allNotRun = true;
        for (RegressAssertion a : assertions) {
            switch (a.verdict()) {
                case DRIFT -> anyDrift = true;
                case UNKNOWN -> anyUnknown = true;
                case HELD -> allNotRun = false;
                case NOT_RUN -> {
                    // 不计入已执行，只影响 allNotRun
                }
            }
        }
        if (anyDrift) {
            return RegressVerdict.DRIFT;
        }
        if (anyUnknown) {
            return RegressVerdict.UNKNOWN;
        }
        return allNotRun ? RegressVerdict.NOT_RUN : RegressVerdict.HELD;
    }

    /**
     * 期望探针（{@code HIT}／{@code MISS}／{@code NA(自标记号)}）。
     *
     * <p>只有期望值是<b>在册机读码</b>时才可能探针命中——它证明用例声明的结论
     * 真的出现在现算实值里，而不是「断言名写了、实值却来自别处」。
     * 期望值以 {@link RegressScenario#OWN_CODE_PREFIX} 开头的是本代自标记号
     * （表结构等价这类没有对应的在册抛出码），此类返回 {@code NA}，
     * 判定完全由 {@link #verdict()} 的断言折叠承担，禁把 NA 记成通过。</p>
     */
    public String expectedProbe() {
        String e = scenario.expected();
        if (e.startsWith(RegressScenario.OWN_CODE_PREFIX)) {
            return "NA(自标记号)";
        }
        for (RegressAssertion a : assertions) {
            if (a.observed() != null && a.observed().contains(e)) {
                return "HIT";
            }
        }
        return "MISS";
    }

    /** 在册码型期望是否命中（自标记号型期望不计命中，禁混进分母）。 */
    public boolean inRegisterExpected() {
        return !scenario.expected().startsWith(RegressScenario.OWN_CODE_PREFIX);
    }

    /** 已执行断言数／总数（分母外显）。 */
    public String executedRatio() {
        int executed = 0;
        for (RegressAssertion a : assertions) {
            if (a.executed()) {
                executed++;
            }
        }
        return executed + "/" + assertions.size();
    }

    /** 计数（现算）。 */
    public int countOf(RegressVerdict verdict) {
        int n = 0;
        for (RegressAssertion a : assertions) {
            if (a.verdict() == Objects.requireNonNull(verdict, "verdict 不可为 null")) {
                n++;
            }
        }
        return n;
    }

    /** 首条断言的实值（交付物表格的「实值」列；无则占位）。 */
    public String observedHead() {
        for (RegressAssertion a : assertions) {
            if (!RegressAssertion.NO_OBSERVATION.equals(a.observed())) {
                return a.observed();
            }
        }
        return RegressAssertion.NO_OBSERVATION;
    }

    /** 断言明细行（交付物附录）。 */
    public List<String> assertionRows() {
        List<String> out = new java.util.ArrayList<>(assertions.size());
        for (RegressAssertion a : assertions) {
            out.add(scenario.caseId() + " · " + a.markdownRow());
        }
        return List.copyOf(out);
    }
}
