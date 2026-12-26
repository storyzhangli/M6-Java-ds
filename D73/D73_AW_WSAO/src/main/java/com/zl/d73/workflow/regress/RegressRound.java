package com.zl.d73.workflow.regress;

import com.zl.d73.workflow.regress.RegressReplayRunner;
import com.zl.d73.workflow.regress.RegressResult;
import com.zl.d73.workflow.regress.RegressVerdict;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 一轮回放（交付物①②③的统计单元）。
 *
 * <p><b>为什么要有「轮」这个概念</b>：本代的核心命题是<b>重启后结论不变</b>。
 * 单轮回放只能证明「这次算出来是这样」，证不了重启等价——等价性必须由
 * <b>同一份源码的两次独立进程运行</b>产出两轮结果再逐字比对。因此轮是强制形制：
 * 报告里的每个「恢复测试／幂等回归」数字都必须说明它来自第几轮，
 * 两轮差异（除批次标识外）即回归漂移，直接判 {@link RegressVerdict#DRIFT}。</p>
 *
 * <p><b>批次标识不参与等价比对</b>：{@link #batchId()} 是取证轴（哪一轮、什么时候跑的），
 * 由调用方注入，禁在本件内自取系统时间（同 {@code ResumeTaskPolicy#requireTime} 纪律）。
 * 比对口径见 {@link #comparableDigest()}——它剔除批次标识后把逐用例判定串起来。</p>
 *
 * @param batchId    批次标识（形如 {@code D73-F5-final-r1}，取证轴，不进等价比对）
 * @param results    逐用例结果（在册序，禁空集）
 */
public record RegressRound(String batchId, List<RegressResult> results) {

    /** 两轮比对时剔除的字段名前缀（批次标识是唯一允许差异的轴）。 */
    public static final String BATCH_AXIS = "batchId=";

    /**
     * 本代子模块名——写进交付物抬头，使三件当日物可自证出身。
     *
     * <p>在册纪律：交付物必须能被单独阅读者判定「属于哪一代」，否则跨代比对时无法溯源。
     * 常量而非取环境变量：模块名是编译期事实，运行期可变值不承担身份信息。</p>
     */
    public static final String MODULE = "D73_AW_RAIR";

    public RegressRound {
        if (batchId == null || batchId.isBlank()) {
            throw new IllegalArgumentException("RG_ROUND_REJECT_BATCH: 批次标识不可为空（无批次即不可归属）");
        }
        results = List.copyOf(Objects.requireNonNull(results, "results 不可为 null"));
        if (results.isEmpty()) {
            throw new IllegalStateException("RG_ROUND_REJECT_EMPTY: 空轮不得入账（禁以零用例冒充全绿）");
        }
        for (RegressResult r : results) {
            if (r == null) {
                throw new IllegalStateException("RG_ROUND_REJECT_NULL: 轮内存在空结果");
            }
        }
    }

    /** 以当前用例清单跑一轮（用例序即在册序）。 */
    public static RegressRound run(String batchId) {
        return new RegressRound(batchId, RegressReplayRunner.replayAll());
    }

    /** 用例总数（现算）。 */
    public int caseCount() {
        return results.size();
    }

    /** 断言总数（现算，禁引用声明值）。 */
    public int assertionCount() {
        int n = 0;
        for (RegressResult r : results) {
            n += r.assertions().size();
        }
        return n;
    }

    /** 判定态计数（用例级折叠，现算）。 */
    public Map<RegressVerdict, Integer> verdictCounts() {
        Map<RegressVerdict, Integer> m = new EnumMap<>(RegressVerdict.class);
        for (RegressVerdict v : RegressVerdict.values()) {
            m.put(v, 0);
        }
        for (RegressResult r : results) {
            m.merge(r.verdict(), 1, Integer::sum);
        }
        return Map.copyOf(m);
    }

    /** 断言级判定计数（现算）。 */
    public Map<RegressVerdict, Integer> assertionCounts() {
        Map<RegressVerdict, Integer> m = new EnumMap<>(RegressVerdict.class);
        for (RegressVerdict v : RegressVerdict.values()) {
            m.put(v, 0);
        }
        for (RegressResult r : results) {
            for (RegressAssertion a : r.assertions()) {
                m.merge(a.verdict(), 1, Integer::sum);
            }
        }
        return Map.copyOf(m);
    }

    /** 指定故障轴的用例计数（现算）。 */
    public Map<RegressFaultKind, Integer> faultCounts() {
        Map<RegressFaultKind, Integer> m = new EnumMap<>(RegressFaultKind.class);
        for (RegressFaultKind k : RegressFaultKind.values()) {
            m.put(k, 0);
        }
        for (RegressResult r : results) {
            m.merge(r.scenario().fault(), 1, Integer::sum);
        }
        return Map.copyOf(m);
    }

    /** 漂移用例号（清单，空集＝本轮零漂移；禁把 UNKNOWN 混进来当零）。 */
    public List<String> driftCaseIds() {
        List<String> out = new ArrayList<>();
        for (RegressResult r : results) {
            if (r.verdict() == RegressVerdict.DRIFT) {
                out.add(r.scenario().caseId());
            }
        }
        return List.copyOf(out);
    }

    /** 依据缺失用例号（待人工裁决位）。 */
    public List<String> unknownCaseIds() {
        List<String> out = new ArrayList<>();
        for (RegressResult r : results) {
            if (r.verdict() == RegressVerdict.UNKNOWN) {
                out.add(r.scenario().caseId());
            }
        }
        return List.copyOf(out);
    }

    /** 在册码型期望的命中数（自标记号型不计入，分母见 {@link #inRegisterExpectedCount()}）。 */
    public int expectedHitCount() {
        int hit = 0;
        for (RegressResult r : results) {
            if (r.inRegisterExpected() && "HIT".equals(r.expectedProbe())) {
                hit++;
            }
        }
        return hit;
    }

    /** 在册码型期望的落空数（{@code >0} 即「用例声明了在册码但实值串里找不到」，须查判据）。 */
    public int expectedMissCount() {
        return inRegisterExpectedCount() - expectedHitCount();
    }

    /** 在册码型期望的用例枚数（分母）。 */
    public int inRegisterExpectedCount() {
        int n = 0;
        for (RegressResult r : results) {
            if (r.inRegisterExpected()) {
                n++;
            }
        }
        return n;
    }

    /**
     * 两轮比对摘要（剔除批次轴）。
     *
     * <p>串形制：{@code 用例号=判定=断言枚数}，以 {@code /} 连接，顺序即在册序。
     * 本代「重启后恢复未完成流程」的取证判据就是这个串在两次独立进程里逐字相同——
     * 若不同，说明回放路径上存在进程私有可变态，属回归漂移而非「环境差异」。</p>
     */
    public String comparableDigest() {
        StringBuilder sb = new StringBuilder(results.size() * 24);
        for (RegressResult r : results) {
            sb.append(r.scenario().caseId()).append('=')
                    .append(r.verdict().code()).append('=')
                    .append(r.assertions().size()).append('/');
        }
        return sb.toString();
    }

    /** 轮头串（写证据件用，含批次轴，禁用于等价比对）。 */
    public String header() {
        Map<RegressVerdict, Integer> vc = verdictCounts();
        return "本代模块=" + MODULE + " 批次=" + batchId
                + " 用例=" + caseCount() + " 断言=" + assertionCount()
                + " HELD=" + vc.get(RegressVerdict.HELD) + " DRIFT=" + vc.get(RegressVerdict.DRIFT)
                + " NOT_RUN=" + vc.get(RegressVerdict.NOT_RUN) + " UNKNOWN=" + vc.get(RegressVerdict.UNKNOWN);
    }

    /** 逐用例表行（交付物①表格）。 */
    public List<String> markdownRows() {
        List<String> out = new ArrayList<>(results.size());
        for (RegressResult r : results) {
            out.add(r.scenario().markdownRow(r.verdict().code(),
                    r.observedHead() + "　[" + r.executedRatio() + " 已执行｜期望=" + r.expectedProbe() + "]"));
        }
        return List.copyOf(out);
    }

    /** 逐断言明细行（交付物附录，全量不抽样）。 */
    public List<String> markdownAssertionRows() {
        List<String> out = new ArrayList<>(assertionCount());
        for (RegressResult r : results) {
            out.addAll(r.assertionRows());
        }
        return List.copyOf(out);
    }
}
