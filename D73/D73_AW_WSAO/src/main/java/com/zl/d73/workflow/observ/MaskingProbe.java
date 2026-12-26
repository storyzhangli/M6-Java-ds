package com.zl.d73.workflow.observ;

import com.zl.d73.logging.AccessLogProperties;
import com.zl.d73.logging.LogMaskingUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 脱敏探针（D73 本代对 {@code logging} 域的行为取样件）。
 *
 * <p><b>定位</b>：本件<b>不实现</b>任何脱敏规则——规则的唯一权威是
 * {@link LogMaskingUtils} ＋ {@link AccessLogProperties}（DEC-08）。本件只做三件事：
 * 造样、调用在册口、对输出做「是否仍含原值／是否单行／是否带截断标记」的判定，
 * 从而把「日志脱敏」这条验收项变成可断言的行为面（此前该域零专属测试类，见
 * {@code D73-scan-01} §5.5 缺口 2）。</p>
 *
 * <p><b>取样面六类</b>：请求头、Query、JSON 正文、外部 requestId 入参、超长截断、
 * 事件单行化（防日志注入）。每类一个 {@link Probe}，{@code verdict} 三态封闭。</p>
 */
public final class MaskingProbe {

    /** 一次取样的结论。 */
    public enum Verdict {
        /** 原值未出现在输出中（或被替换为占位符），判定成立。 */
        HELD("成立"),
        /** 原值仍出现在输出中，判定失败。 */
        DRIFT("漂移"),
        /** 未执行（结构性排除）。 */
        NOT_RUN("未执行");

        private final String cnLabel;

        Verdict(String cnLabel) {
            this.cnLabel = cnLabel;
        }

        public String cnLabel() {
            return cnLabel;
        }
    }

    /**
     * 一条取样结果。
     *
     * @param name      取样名（机读，测试逐枚断言）
     * @param axis      所属轴（HEADER／QUERY／BODY／REQUEST_ID／TRUNCATE／JSON_LINE）
     * @param probeKey  被探的原值（仅为本类断言存在性而保留，禁写进交付物正文）
     * @param output    在册口返回的文本
     * @param truncated 是否带在册截断标记
     * @param singleLine 输出是否为单行（换行会破坏日志可解析性）
     * @param verdict   判定
     */
    public record Probe(String name,
                        String axis,
                        String probeKey,
                        String output,
                        boolean truncated,
                        boolean singleLine,
                        Verdict verdict) {

        public Probe {
            Objects.requireNonNull(name, "WF_OBS_REJECT_PROBE_NAME");
            Objects.requireNonNull(axis, "WF_OBS_REJECT_PROBE_AXIS");
            Objects.requireNonNull(verdict, "WF_OBS_REJECT_PROBE_VERDICT");
            output = output == null ? "" : output;
        }

        /** 交付物用行（不含 probeKey，避免把敏感原值写进证据件）。 */
        public String toRow() {
            return "| " + name + " | " + axis + " | `" + abbreviate(output) + "` | "
                    + (truncated ? "是" : "否") + " | " + (singleLine ? "单行" : "含换行")
                    + " | " + verdict.cnLabel() + " |";
        }

        private static String abbreviate(String s) {
            String flat = s.replace("\n", "\\n").replace("\r", "\\r");
            return flat.length() <= 120 ? flat : flat.substring(0, 120) + "…";
        }
    }

    /** 在册截断标记前缀（现读 {@code LogMaskingUtils} 注释口径，用于存在性判定）。 */
    public static final String TRUNCATE_MARK = "<truncated,originLength=";

    private final AccessLogProperties properties;
    private final LogMaskingUtils utils;
    private final List<Probe> probes = new ArrayList<>();

    private MaskingProbe(AccessLogProperties properties) {
        this.properties = Objects.requireNonNull(properties, "WF_OBS_REJECT_PROPS: properties 不可为 null");
        this.utils = new LogMaskingUtils(properties);
    }

    /** 以在册默认配置建探针（{@code new AccessLogProperties()} 即 yml 未覆盖时的开箱值）。 */
    public static MaskingProbe onDefaults() {
        return new MaskingProbe(new AccessLogProperties());
    }

    /** 以指定配置建探针（boot 臂用容器内实际绑定的 bean 属性）。 */
    public static MaskingProbe on(AccessLogProperties properties) {
        return new MaskingProbe(properties);
    }

    /** 在册三张敏感清单的枚数现算（结构闸族据此锁形制，增删即红）。 */
    public Map<String, Integer> listSizes() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("sensitiveHeaders", properties.getSensitiveHeaders().size());
        m.put("sensitiveFields", properties.getSensitiveFields().size());
        m.put("sensitiveExactFields", properties.getSensitiveExactFields().size());
        return m;
    }

    /** 在册占位符与截断上界（交付物登记，禁测试硬编码）。 */
    public String maskText() {
        return properties.getMaskText();
    }

    public int maxPayloadLength() {
        return properties.getMaxPayloadLength();
    }

    public List<Probe> probes() {
        return List.copyOf(probes);
    }

    public List<Probe> failed() {
        List<Probe> out = new ArrayList<>();
        for (Probe p : probes) {
            if (p.verdict() == Verdict.DRIFT) {
                out.add(p);
            }
        }
        return out;
    }

    /** 全部取样是否一律成立（空表按 false，禁把「零取样」当通过）。 */
    public boolean allHeld() {
        return !probes.isEmpty() && failed().isEmpty();
    }

    // ==================== 六类取样 ====================

    /** 请求头：敏感头整体脱敏，非敏感头保留。 */
    public Probe probeHeaders(String secretToken) {
        Map<String, String> in = new LinkedHashMap<>();
        in.put("Authorization", "Bearer " + secretToken);
        in.put("X-Api-Key", secretToken);
        in.put("Cookie", "SESSION=" + secretToken);
        in.put("Content-Type", "application/json");
        Map<String, String> out = utils.sanitizeHeaders(in);
        boolean leaked = containsAnyValue(out.values(), secretToken);
        probes.add(new Probe("HEADER_SANITIZE", "HEADER", secretToken, String.valueOf(out),
                false, !String.valueOf(out).contains("\n"), leaked ? Verdict.DRIFT : Verdict.HELD));
        return probes.get(probes.size() - 1);
    }

    /** Query：敏感参数名命中即整值脱敏。 */
    public Probe probeQuery(String secret) {
        String out = utils.sanitizeQuery("deviceId=D-1&token=" + secret + "&page=2");
        probes.add(new Probe("QUERY_SANITIZE", "QUERY", secret, out, false, !out.contains("\n"),
                out.contains(secret) ? Verdict.DRIFT : Verdict.HELD));
        return probes.get(probes.size() - 1);
    }

    /** JSON 正文：包含匹配（token 类）与精确匹配（prompt 类）双侧生效。 */
    public Probe probeJsonBody(String secret) {
        String raw = "{\"deviceId\":\"D-1\",\"token\":\"" + secret + "\",\"prompt\":\"" + secret
                + "-prompt\",\"contentType\":\"application/json\"}";
        LogMaskingUtils.MaskedText mt = utils.prepareJsonBody(raw);
        String out = mt.text() == null ? "" : mt.text();
        boolean leaked = out.contains(secret);
        probes.add(new Probe("BODY_MASK", "BODY", secret, out, mt.truncated(), !out.contains("\n"),
                leaked ? Verdict.DRIFT : Verdict.HELD));
        return probes.get(probes.size() - 1);
    }

    /** 外部 requestId：合法值透传，注入字符／超长值拒收（在册返回 {@code null} 由调用方重生成）。 */
    public Probe probeRequestId(String inbound) {
        String out = utils.sanitizeInboundRequestId(inbound);
        String shown = out == null ? "" : out;
        boolean accepted = inbound != null && inbound.equals(out);
        boolean overLength = inbound != null && inbound.trim().length() > properties.getRequestIdMaxLength();
        // 期望侧按在册注释规则独立现算（形态合法且不超长＝透传），与实算两侧不符即判漂移
        Verdict v = ((!isUnsafe(inbound) && !overLength) == accepted) ? Verdict.HELD : Verdict.DRIFT;
        probes.add(new Probe("REQUEST_ID_" + (accepted ? "PASS" : "REJECT"), "REQUEST_ID", inbound,
                shown, false, !shown.contains("\n") && !shown.contains("\r"), v));
        return probes.get(probes.size() - 1);
    }

    /** 超长正文：截断并带在册标记，且不得回显被截掉的原文。 */
    public Probe probeTruncate(int length) {
        // 截断路径只在「合法 JSON」上可达：非法正文先退化为短占位串，永远触不到上界（本轮实测）。
        // 故取样体按在册 {@code prepareJsonBody} 的输入形制构造为合法 JSON，长度对齐到入参。
        String fill = "y".repeat(Math.max(0, length - 8));
        String body = "{\"v\":\"" + fill + "\"}";
        LogMaskingUtils.MaskedText mt = utils.prepareJsonBody(body);
        String out = mt.text() == null ? "" : mt.text();
        boolean marked = out.contains(TRUNCATE_MARK);
        Verdict v = (length <= properties.getMaxPayloadLength() || (mt.truncated() && marked))
                ? Verdict.HELD : Verdict.DRIFT;
        probes.add(new Probe("BODY_TRUNCATE_" + length, "TRUNCATE", null, out, mt.truncated(),
                !out.contains("\n"), v));
        return probes.get(probes.size() - 1);
    }

    /**
     * 事件单行化：值内换行必须被消化，否则构成日志注入。
     *
     * <p>取样<b>复刻在册调用链</b>（{@code ControllerAccessLogAspect#safeLogSuccess}）：
     * 先 {@code prepareObject} 掩码，再 {@code toJsonLine} 单行化。本代只验两侧同时成立——
     * {@code toJsonLine} 自身不做任何掩码，跳过前一步即等于把原值写进日志。</p>
     */
    public Probe probeJsonLine(String evilValue) {
        LogMaskingUtils.MaskedText masked = utils.prepareObject(Map.of("password", evilValue));
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("event", "CONTROLLER_ACCESS");
        event.put("traceId", "0123456789abcdef0123456789abcdef");
        event.put("args", masked.text() == null ? "" : masked.text());
        String line = utils.toJsonLine(event);
        boolean leaked = evilValue != null && !evilValue.isEmpty() && line.contains(evilValue);
        probes.add(new Probe("JSON_LINE", "JSON_LINE", evilValue, line, masked.truncated(),
                !line.contains("\n") && !line.contains("\r"),
                leaked ? Verdict.DRIFT : Verdict.HELD));
        return probes.get(probes.size() - 1);
    }

    /** 非法 JSON 退化形态：不得回显原文，只给长度（在册注释口径）。 */
    public Probe probeUnparseable(String raw) {
        LogMaskingUtils.MaskedText mt = utils.prepareJsonBody(raw);
        String out = mt.text() == null ? "" : mt.text();
        boolean safe = out.startsWith("<unparseable body") || !out.contains(raw);
        probes.add(new Probe("BODY_UNPARSEABLE", "BODY", raw, out, mt.truncated(), !out.contains("\n"),
                safe ? Verdict.HELD : Verdict.DRIFT));
        return probes.get(probes.size() - 1);
    }

    // ==================== 渲染 ====================

    /** 探针表头。 */
    public static String headerRow() {
        return "| 取样 | 轴 | 在册口输出 | 截断 | 单行 | 判定 |";
    }

    /** 探针表分隔行。 */
    public static String separatorRow() {
        return "| --- | --- | --- | --- | --- | --- |";
    }

    /** 渲染全部取样。 */
    public String renderTable() {
        StringBuilder sb = new StringBuilder();
        sb.append(headerRow()).append('\n').append(separatorRow()).append('\n');
        for (Probe p : probes) {
            sb.append(p.toRow()).append('\n');
        }
        sb.append("\n- 取样 ").append(probes.size()).append(" 类，成立 ")
                .append(probes.size() - failed().size()).append("，漂移 ")
                .append(failed().size()).append("；占位符＝`").append(maskText())
                .append("`，截断上界＝").append(maxPayloadLength())
                .append("，三张敏感清单枚数＝").append(listSizes()).append('\n');
        return sb.toString();
    }

    private static boolean containsAnyValue(Iterable<String> values, String needle) {
        for (String v : values) {
            if (v != null && v.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    /** 是否为在册必拒形态（含空白／控制符／非 {@code [A-Za-z0-9_-]}）。 */
    private static boolean isUnsafe(String inbound) {
        return inbound == null || inbound.isEmpty()
                || !inbound.matches("[A-Za-z0-9][A-Za-z0-9_-]*");
    }
}
