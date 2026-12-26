package com.zl.d73.workflow.regress;

import com.zl.d73.workflow.regress.RegressVerdict;

import java.util.Objects;

/**
 * 一条回归断言（本代「结论必须现算」的最小落点）。
 *
 * <p>判定态<b>不由调用方自报</b>：{@link #of} 拿期望值与实值比较后自己定
 * {@link RegressVerdict#HELD} 或 {@link RegressVerdict#DRIFT}。这样写测试时无法
 * 「只写 expected 不核 observed」蒙绿，也无法把失败悄悄记成通过——
 * 项目规则要求 {@code PASS} 必须附原始证据，本件就是把证据串与实值一起钉住的那一步。</p>
 *
 * @param name     断言名（机读，进交付物表格，禁空格）
 * @param verdict  判定态（由 {@link #of} 现算，或由 {@link #notRun}/{@link #unknown} 显式标注）
 * @param expected 期望串（在册事实的字符串投影）
 * @param observed 实值串（现算结果；未执行时写 {@code -}，禁伪造）
 * @param authority 判定权威 {@code ClassName#method}（无执行位可写空串，但须走 {@link #unknown}）
 */
public record RegressAssertion(String name, RegressVerdict verdict, String expected,
                               String observed, String authority) {

    /** 未执行断言的实值占位（禁伪造观测结果）。 */
    public static final String NO_OBSERVATION = "-";

    /** 空串转占位（交付物渲染共用，禁各处各写一份「空值怎么显示」）。 */
    public static String emptyToDash(String raw) {
        return raw == null || raw.isEmpty() ? NO_OBSERVATION : raw;
    }

    /** Markdown 表格安全串（竖线转义、反引号降级、空白压平，禁破表）。 */
    public static String escTable(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "—";
        }
        return raw.replace("|", "\\|").replace("`", "'").replaceAll("\\s+", " ");
    }

    /** 比较两串并定态（null 视为不相等，禁把「没取到值」当「值相同」）。 */
    public static RegressAssertion of(String name, String expected, String observed, String authority) {
        Objects.requireNonNull(name, "name 不可为 null");
        Objects.requireNonNull(authority, "authority 不可为 null");
        RegressVerdict v = Objects.equals(expected, observed) ? RegressVerdict.HELD : RegressVerdict.DRIFT;
        return new RegressAssertion(name, v, String.valueOf(expected), String.valueOf(observed), authority);
    }

    /** 布尔判定快捷口（true→HELD，false→DRIFT，实值仍逐字落表）。 */
    public static RegressAssertion of(String name, boolean holds, String expected, String observed,
                                      String authority) {
        RegressVerdict v = holds ? RegressVerdict.HELD : RegressVerdict.DRIFT;
        return new RegressAssertion(name, v, expected, observed, authority);
    }

    /** 抛型断言（在册闸必须抛且机读码命中前缀才算成立）。 */
    public static RegressAssertion throwsAs(String name, String expectedCodePrefix,
                                            RuntimeException caught, String authority) {
        String observed = caught == null ? "未抛异常" : caught.getMessage() == null
                ? caught.getClass().getSimpleName() : caught.getMessage();
        boolean holds = caught != null && observed.contains(expectedCodePrefix);
        return new RegressAssertion(name, holds ? RegressVerdict.HELD : RegressVerdict.DRIFT,
                "抛含 " + expectedCodePrefix, observed, authority);
    }

    /**
     * 拒型断言：实值是「被拒动作的异常原文」或字面 {@code 未抛异常}，
     * 只有原文命中期望机读码才判成立（把该抛没抛、抛错码都算失败）。
     */
    public static RegressAssertion gate(String name, String expectedCode, String observed,
                                       String authority) {
        boolean holds = observed != null && observed.contains(expectedCode);
        return new RegressAssertion(name, holds ? RegressVerdict.HELD : RegressVerdict.DRIFT,
                "抛含 " + expectedCode, observed, authority);
    }

    /** 未执行（门控关闭／依赖缺失），实值一律占位。 */
    public static RegressAssertion notRun(String name, String reason, String authority) {
        return new RegressAssertion(name, RegressVerdict.NOT_RUN, reason, NO_OBSERVATION, authority);
    }

    /** 依据缺失（取证位为空或不可归属），不计通过。 */
    public static RegressAssertion unknown(String name, String reason) {
        return new RegressAssertion(name, RegressVerdict.UNKNOWN, reason, NO_OBSERVATION, "");
    }

    /** 是否已执行（进分母）。 */
    public boolean executed() {
        return verdict.executed();
    }

    /** Markdown 行（交付物表格用；竖线转义防破表）。 */
    public String markdownRow() {
        return "| `" + name + "` | " + verdict.code() + " | " + esc(expected) + " | " + esc(observed)
                + " | " + esc(authority) + " |";
    }

    private static String esc(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "—";
        }
        String flat = raw.replace("|", "\\|").replace("`", "'").replaceAll("\\s+", " ");
        return flat.length() > 180 ? flat.substring(0, 177) + "…" : flat;
    }
}
