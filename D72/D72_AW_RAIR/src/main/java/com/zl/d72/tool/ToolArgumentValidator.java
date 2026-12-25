package com.zl.d72.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.zl.d72.tool.ToolCatalog;
import com.zl.d72.tool.ToolDefinitionSpec;
import com.zl.d72.tool.ToolReasonCode;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * G1 参数门禁：schema 驱动的白名单校验（唯一约束源=*.schema.json，KP10/G-3）。
 *
 * <p>校验序：未知字段（additionalProperties=false 语义）→ null 值 →
 * required → oneOf(XOR) → 类型/pattern/min·max/enum。topK 越界拒绝而非截断
 * （T-P08）；注入字符集白名单拦截（T-P07）。schema 由注入的 {@link ToolCatalog}
 * 提供（构造期已完成双向等集校验），无全局状态。</p>
 */
public final class ToolArgumentValidator {

    private final ToolCatalog catalog;
    private final Map<String, Pattern> patternCache = new ConcurrentHashMap<>();

    public ToolArgumentValidator(ToolCatalog catalog) {
        this.catalog = catalog;
    }

    /** 校验结果：code=null 即通过；message 恒以机器码为前缀（对齐 Rerank 断言范式）。 */
    public record ValidationResult(ToolReasonCode code, List<String> violations) {

        public boolean ok() {
            return code == null;
        }

        public String message() {
            return code == null ? ToolReasonCode.TOOL_OK.code()
                    : code.code() + ": " + String.join("; ", violations);
        }
    }

    public ValidationResult validate(String toolName, Map<String, Object> args) {
        ToolDefinitionSpec spec = catalog.get(toolName);
        JsonNode schema = catalog.schemaOf(toolName);
        if (spec == null || schema == null) {
            return new ValidationResult(ToolReasonCode.TOOL_UNKNOWN, List.of("未注册工具: " + toolName));
        }
        JsonNode properties = schema.path("properties");
        List<String> unknown = new ArrayList<>();
        for (String key : args.keySet()) {
            if (!properties.has(key)) {
                unknown.add(key);
            }
        }
        if (!unknown.isEmpty()) {
            return new ValidationResult(ToolReasonCode.TOOL_ARGS_UNKNOWN_FIELD,
                    List.of("白名单外字段: " + unknown));
        }
        List<String> violations = new ArrayList<>();

        for (Map.Entry<String, Object> e : args.entrySet()) {
            if (e.getValue() == null) {
                violations.add("字段值为 null: " + e.getKey());
            }
        }
        Set<String> present = new HashSet<>(args.keySet());
        for (JsonNode r : schema.path("required")) {
            if (!present.contains(r.asText())) {
                violations.add("必填缺失: " + r.asText());
            }
        }
        validateOneOf(schema, present, violations);

        for (Map.Entry<String, Object> e : args.entrySet()) {
            JsonNode prop = properties.path(e.getKey());
            if (e.getValue() != null && !prop.isMissingNode()) {
                validateValue(e.getKey(), e.getValue(), prop, spec, violations);
            }
        }
        return violations.isEmpty() ? new ValidationResult(null, List.of())
                : new ValidationResult(ToolReasonCode.TOOL_ARGS_INVALID, List.copyOf(violations));
    }

    /** oneOf 各分支为 {required:[x]}：XOR——恰一命中，0 或 ≥2 均拒（§6.2"二选一"）。 */
    private void validateOneOf(JsonNode schema, Set<String> present, List<String> violations) {
        JsonNode oneOf = schema.path("oneOf");
        if (!oneOf.isArray() || oneOf.isEmpty()) {
            return;
        }
        int matched = 0;
        for (JsonNode branch : oneOf) {
            boolean all = true;
            for (JsonNode req : branch.path("required")) {
                if (!present.contains(req.asText())) {
                    all = false;
                    break;
                }
            }
            if (all) {
                matched++;
            }
        }
        if (matched != 1) {
            violations.add("oneOf 约束不满足（二选一，命中数=" + matched + "）");
        }
    }

    private void validateValue(String field, Object value, JsonNode prop,
                               ToolDefinitionSpec spec, List<String> violations) {
        String type = prop.path("type").asText();
        switch (type) {
            case "string" -> {
                if (!(value instanceof String s)) {
                    violations.add(field + ": 期望 string，实际 " + value.getClass().getSimpleName());
                    return;
                }
                if (s.length() > spec.maxArgLength()) {
                    violations.add(field + ": 超过全局长度上限 " + spec.maxArgLength());
                }
                int min = prop.path("minLength").asInt(0);
                int max = prop.path("maxLength").asInt(Integer.MAX_VALUE);
                if (s.length() < min || s.length() > max) {
                    violations.add(field + ": 长度 " + s.length() + " 越界 [" + min + "," + max + "]");
                }
                if (prop.has("pattern") && !pattern(prop.get("pattern").asText()).matcher(s).matches()) {
                    violations.add(field + ": 字符集/格式不符 pattern");
                }
                // 新增（作用域扩张，P0 §11 申报）：pattern 只能度量字符形态，无法度量
                // 日历合法性（"2026-02-30T10:00:00" 完全匹配 ISO 形态 pattern）。幂等键的桶轴
                // 直接依赖该值可转 Instant，故把合法性判定收在 G1（参数门）而不是端口线程——
                // 端口内抛异常只能落 TOOL_ERROR/UPSTREAM，会把「参数非法」错报成「上游故障」。
                // 零只读面回归依据：现有 6 份 schema 的 "format" 命中数为 0（P0 §11-2 实测），
                // 本分支在本代只对 create_ticket_draft 生效。
                if (prop.has("format")) {
                    String format = prop.get("format").asText();
                    if ("date-time".equals(format)) {
                        if (!parseableInstant(s)) {
                            violations.add(field + ": 形态匹配但未通过日历校验"
                                    + "（format=date-time，如 2 月 30 日/闰年外的 2 月 29 日）");
                        }
                    } else {
                        // fail-closed：声明了本校验器不支持的 format 时禁静默放行
                        // （与 KP3「Schema 合法≠允许执行」同向：不确定即拒）。
                        violations.add(field + ": schema 声明了校验器不支持的 format=" + format
                                + "（fail-closed 拒绝，禁按无 format 处理）");
                    }
                }
            }
            case "integer" -> {
                if (!(value instanceof Integer || value instanceof Long)) {
                    violations.add(field + ": 期望 integer，实际 " + value.getClass().getSimpleName());
                    return;
                }
                long v = ((Number) value).longValue();
                if (prop.has("minimum") && v < prop.get("minimum").asLong()) {
                    violations.add(field + ": " + v + " < minimum " + prop.get("minimum").asLong());
                }
                if (prop.has("maximum") && v > prop.get("maximum").asLong()) {
                    violations.add(field + ": " + v + " > maximum " + prop.get("maximum").asLong()
                            + "（拒绝而非截断）");
                }
            }
            default -> { /* schema 已封闭，无其它类型 */ }
        }
        if (prop.has("enum")) {
            boolean hit = false;
            for (JsonNode option : prop.get("enum")) {
                if (option.asText().equals(String.valueOf(value))) {
                    hit = true;
                    break;
                }
            }
            if (!hit) {
                violations.add(field + ": 不在枚举取值域");
            }
        }
    }

    private Pattern pattern(String regex) {
        return patternCache.computeIfAbsent(regex, Pattern::compile);
    }

    /**
     * 日历合法性判定（新增，仅服务于 {@code format: "date-time"}）。
     *
     * <p>判定<b>委托</b> {@code TicketDraftIdempotencyPolicy#parseableInstant}，本类不另写一份
     * 解析逻辑：G1 放行标准与端口建键时的解析必须同源，否则会出现「G1 说合法、端口算不出桶」
     * 的状态码错位（D50 的 {@code chainBudgetMillis} 声明/生效面脱节即同族缺陷）。</p>
     */
    private static boolean parseableInstant(String value) {
        return com.zl.d72.tool.draft.TicketDraftIdempotencyPolicy.parseableInstant(value);
    }
}
