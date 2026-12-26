package com.zl.d73.workflow.observ;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 一条安全审计用例（当日交付物③的最小单元）。
 *
 * <p><b>判据形制</b>：用例只登记「期望」与「实算」两侧的机读值，不登记自然语言结论——
 * 结论由 {@link Verdict#of(String, String)} 现算（两侧逐字相等即 HELD），
 * 杜绝「写了个通过」这类假绿（线级 §2.4）。</p>
 *
 * @param caseId      用例号，封闭形制 {@code A\d{2}}
 * @param title       用例名（人读）
 * @param axis        审计轴（封闭集见 {@link Axis}）
 * @param expectation 期望的机读值
 * @param actual      实算的机读值（由在册口现算，禁手填）
 * @param verdict     判定
 */
public record SecurityAuditCase(String caseId,
                                String title,
                                SecurityAuditCase.Axis axis,
                                String expectation,
                                String actual,
                                Verdict verdict) {

    /** 审计轴封闭集（对应主题四条验收项＋库面事实）。 */
    public enum Axis {
        /** 跨请求关联（TraceId 同轴与不串号）。 */
        CORRELATION("跨请求关联"),
        /** 日志脱敏（敏感值不落日志）。 */
        MASKING("日志脱敏"),
        /** 执行轮数（序号轴与重驱上界）。 */
        ROUNDS("执行轮数"),
        /** 数据权限（服务端可信身份与租户硬边界）。 */
        DATA_PERMISSION("数据权限"),
        /** 关联轴形制（哪些轨自带 trace、哪些须二跳）。 */
        TRACE_AXIS("关联轴形制"),
        /** 状态与耗时轴（轨迹闭合）。 */
        STATE_DURATION("状态与耗时轴");

        private final String cnLabel;

        Axis(String cnLabel) {
            this.cnLabel = cnLabel;
        }

        public String cnLabel() {
            return cnLabel;
        }
    }

    /** 判定封闭集。 */
    public enum Verdict {
        /** 已执行且期望＝实算。 */
        HELD("成立"),
        /** 已执行但期望≠实算。 */
        DRIFT("漂移"),
        /** 未执行（结构性排除，禁当通过）。 */
        NOT_RUN("未执行");

        private final String cnLabel;

        Verdict(String cnLabel) {
            this.cnLabel = cnLabel;
        }

        public String cnLabel() {
            return cnLabel;
        }

        /** 逐字比对出判定（空期望视为未执行，防「没写期望却判通过」）。 */
        public static Verdict of(String expectation, String actual) {
            if (expectation == null || expectation.isBlank() || actual == null || actual.isBlank()) {
                return NOT_RUN;
            }
            return expectation.equals(actual) ? HELD : DRIFT;
        }
    }

    /** 用例号封闭形制。 */
    public static final Pattern CASE_ID_PATTERN = Pattern.compile("^A\\d{2}$");

    public SecurityAuditCase {
        Objects.requireNonNull(axis, "WF_OBS_REJECT_CASE_AXIS: 审计轴不可为 null");
        Objects.requireNonNull(verdict, "WF_OBS_REJECT_CASE_VERDICT: 判定不可为 null");
        if (caseId == null || !CASE_ID_PATTERN.matcher(caseId).matches()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_CASE_ID: 用例号须为 A＋两位数字，实=" + caseId);
        }
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("WF_OBS_REJECT_CASE_TITLE: 用例名不可为空，编号=" + caseId);
        }
        expectation = expectation == null ? "" : expectation;
        actual = actual == null ? "" : actual;
        Verdict computed = Verdict.of(expectation, actual);
        if (computed != Verdict.NOT_RUN && computed != verdict) {
            throw new IllegalArgumentException("WF_OBS_REJECT_VERDICT_MISMATCH: 用例 " + caseId
                    + " 登记判定 " + verdict.name() + " 与逐字比对结果 " + computed.name() + " 不符");
        }
    }

    /** 由期望与实算直接建用例（判定现算，禁外部传入判定）。 */
    public static SecurityAuditCase of(String caseId, String title, Axis axis,
                                       String expectation, String actual) {
        return new SecurityAuditCase(caseId, title, axis, expectation, actual,
                Verdict.of(expectation, actual));
    }

    /**
     * 结构性排除用例（未执行须显式登记原因）。
     *
     * <p>实算侧必须留空：判定由 {@link Verdict#of} 现算，任一侧为空即 {@code NOT_RUN}。
     * 若把原因同时填进两侧，逐字相等会被现算成 {@code HELD}，与本代构造期守卫冲突而抛
     * {@code WF_OBS_REJECT_VERDICT_MISMATCH}——该形制错误由 {@code OA-04} 首次跑出并修正。</p>
     */
    public static SecurityAuditCase notRun(String caseId, String title, Axis axis, String reason) {
        return new SecurityAuditCase(caseId, title, axis, reason, "", Verdict.NOT_RUN);
    }

    /** 该用例是否含敏感原值（交付物落盘前的自检闸，禁把原值写进证据件）。 */
    public boolean carriesRawSecret(String secret) {
        return secret != null && (expectation.contains(secret) || actual.contains(secret));
    }

    /** 审计册表头。 */
    public static String headerRow() {
        return "| 用例 | 轴 | 名称 | 期望 | 实算 | 判定 |";
    }

    /** 审计册分隔行。 */
    public static String separatorRow() {
        return "| --- | --- | --- | --- | --- | --- |";
    }

    /** 渲染一行。 */
    public String toRow() {
        return "| " + caseId + " | " + axis.cnLabel() + " | " + title
                + " | `" + expectation + "` | `" + actual + "` | " + verdict.cnLabel() + " |";
    }
}
