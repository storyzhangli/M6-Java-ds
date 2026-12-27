package com.zl.d74.workflow.observ;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 安全审计用例册（当日交付物③的生成件）。
 *
 * <p>册的职责是三件：编号唯一性守卫（重复即抛）、按轴汇总（六轴各自的
 * HELD／DRIFT／NOT_RUN 计数，零命中轴也必须出行）、以及交付物渲染。
 * 判定本身在 {@link SecurityAuditCase} 里现算，本册不重算、不改判。</p>
 */
public final class SecurityAuditCaseBook {

    private final List<SecurityAuditCase> cases = new ArrayList<>();
    private final Map<String, Integer> usedIds = new LinkedHashMap<>();

    public SecurityAuditCaseBook() {
    }

    /** 登记一条用例；编号重复即抛（防同编号两版本互抄）。 */
    public SecurityAuditCaseBook register(SecurityAuditCase c) {
        if (c == null) {
            throw new IllegalArgumentException("WF_OBS_REJECT_CASE_NULL: 用例不可为 null");
        }
        if (usedIds.merge(c.caseId(), 1, Integer::sum) > 1) {
            throw new IllegalStateException("WF_OBS_REJECT_CASE_DUP: 用例号 " + c.caseId() + " 重复登记");
        }
        cases.add(c);
        return this;
    }

    /** 按声明序登记。 */
    public SecurityAuditCaseBook registerAll(List<SecurityAuditCase> list) {
        for (SecurityAuditCase c : list) {
            register(c);
        }
        return this;
    }

    public List<SecurityAuditCase> cases() {
        return List.copyOf(cases);
    }

    public int size() {
        return cases.size();
    }

    /** 判定计数（三态必出行，零也写 0）。 */
    public Map<SecurityAuditCase.Verdict, Integer> verdictCounts() {
        Map<SecurityAuditCase.Verdict, Integer> m = new LinkedHashMap<>();
        for (SecurityAuditCase.Verdict v : SecurityAuditCase.Verdict.values()) {
            m.put(v, 0);
        }
        for (SecurityAuditCase c : cases) {
            m.merge(c.verdict(), 1, Integer::sum);
        }
        return m;
    }

    /** 轴计数：{@code 轴 → [HELD, DRIFT, NOT_RUN]}，六轴逐一出行。 */
    public Map<SecurityAuditCase.Axis, int[]> axisCounts() {
        Map<SecurityAuditCase.Axis, int[]> m = new LinkedHashMap<>();
        for (SecurityAuditCase.Axis a : SecurityAuditCase.Axis.values()) {
            m.put(a, new int[3]);
        }
        for (SecurityAuditCase c : cases) {
            int[] row = m.get(c.axis());
            switch (c.verdict()) {
                case HELD -> row[0]++;
                case DRIFT -> row[1]++;
                case NOT_RUN -> row[2]++;
            }
        }
        return m;
    }

    /** 漂移用例（非空即当日物不得判通过）。 */
    public List<SecurityAuditCase> drifted() {
        List<SecurityAuditCase> out = new ArrayList<>();
        for (SecurityAuditCase c : cases) {
            if (c.verdict() == SecurityAuditCase.Verdict.DRIFT) {
                out.add(c);
            }
        }
        return out;
    }

    /** 未执行用例（必须在结项汇报里逐条给原因）。 */
    public List<SecurityAuditCase> notRun() {
        List<SecurityAuditCase> out = new ArrayList<>();
        for (SecurityAuditCase c : cases) {
            if (c.verdict() == SecurityAuditCase.Verdict.NOT_RUN) {
                out.add(c);
            }
        }
        return out;
    }

    /** 册是否干净（零漂移且至少一条用例）。 */
    public boolean allHeld() {
        return !cases.isEmpty() && drifted().isEmpty();
    }

    /** 汇总行。 */
    public String summary() {
        Map<SecurityAuditCase.Verdict, Integer> v = verdictCounts();
        return "用例 " + cases.size() + " 条（成立 " + v.get(SecurityAuditCase.Verdict.HELD)
                + "、漂移 " + v.get(SecurityAuditCase.Verdict.DRIFT)
                + "、未执行 " + v.get(SecurityAuditCase.Verdict.NOT_RUN) + "）；轴覆盖 "
                + axisCounts().size() + "／" + SecurityAuditCase.Axis.values().length;
    }

    /** 渲染全表。 */
    public String renderTable() {
        StringBuilder sb = new StringBuilder();
        sb.append(SecurityAuditCase.headerRow()).append('\n')
                .append(SecurityAuditCase.separatorRow()).append('\n');
        for (SecurityAuditCase c : cases) {
            sb.append(c.toRow()).append('\n');
        }
        return sb.toString();
    }

    /** 渲染按轴汇总表（零命中轴也出行，防「只报有账的轴」）。 */
    public String renderAxisTable() {
        StringBuilder sb = new StringBuilder();
        sb.append("| 审计轴 | 成立 | 漂移 | 未执行 |\n| --- | --- | --- | --- |\n");
        for (Map.Entry<SecurityAuditCase.Axis, int[]> e : axisCounts().entrySet()) {
            int[] r = e.getValue();
            sb.append("| ").append(e.getKey().cnLabel()).append(" | ").append(r[0])
                    .append(" | ").append(r[1]).append(" | ").append(r[2]).append(" |\n");
        }
        return sb.toString();
    }
}
