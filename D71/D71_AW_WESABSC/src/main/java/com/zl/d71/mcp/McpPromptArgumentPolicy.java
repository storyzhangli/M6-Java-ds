package com.zl.d71.mcp;

import com.zl.d71.prompt.model.TemplateVariable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * R01｜代次归属：本代新增主源码件（§6.3 件4，≤4 件约束内）。
 * 判据来源：§4 裁决三（未声明键 handler 前置拒绝，稳定词 PROMPT_ARGS_UNKNOWN_FIELD，
 * 只记键名零记值）；§6.2（禁造假必填——required 校验交既有权威，本件不重复发明）。
 * 关联实物锚：AccessPolicyService.java:30-31（值长度 128 与字符口径同族，原常量包私有
 * 无法跨包引用，本件同值声明并注释锚定，禁扩值域——超出即拒绝入 render）；
 * PromptTemplateService.java:176-190（render 自带未声明键 IAE 拒绝，为第二权威防线，
 * 本件是 handler 侧第一道前置过滤——两者语义一致，本件保证拒绝 message 可控）。
 *
 * <p>Prompt arguments 声明集过滤器（纯函数，零 Spring 零 IO）：入参 map 逐键核对
 * 模板声明集；未声明键与超长值一律剔除并记入 rejected（仅键名）。缺省键交由
 * render 的 required/defaultValue 兜底通道，本件绝不注入默认值。</p>
 */
public final class McpPromptArgumentPolicy {

    /** 值长度上限：与 AccessPolicyService.java:30 MAX_VALUE_LENGTH 同值同口径（注释锚定）。 */
    static final int MAX_VALUE_LENGTH = 128;

    /** 拒绝稳定词（S9 契约：零键值零堆栈，只可含键名）。 */
    public static final String REJECT_STABLE_WORD = "PROMPT_ARGS_UNKNOWN_FIELD";

    private McpPromptArgumentPolicy() {
    }

    /**
     * 过滤结果。
     *
     * @param allowed  仅含声明键且值合规的入参（交 render）
     * @param rejected 被拒键名（未声明/超长；顺序=声明序优先、其余按出现序；绝不含值）
     */
    public record Outcome(Map<String, Object> allowed, List<String> rejected) {
    }

    /** 声明集提取（null/空安全；重复名以首个为准）。 */
    public static Set<String> declaredNames(List<TemplateVariable> declared) {
        Set<String> names = new LinkedHashSet<>();
        if (declared != null) {
            for (TemplateVariable v : declared) {
                if (v != null && v.name() != null) {
                    names.add(v.name());
                }
            }
        }
        return Set.copyOf(names);
    }

    /**
     * 唯一过滤入口（R1-c）：null/空 arguments 全空结果合法（正臂走 defaultValue 兜底）。
     * null 键防御性丢弃（JSON 反序列化不会产生，零外显）；非 String 值仅做类型透传，
     * 长度核对只对 String 生效（render 内 String.valueOf 是既有权威口径）。
     */
    public static Outcome filterDeclared(List<TemplateVariable> declared, Map<String, Object> arguments) {
        if (arguments == null || arguments.isEmpty()) {
            return new Outcome(Map.of(), List.of());
        }
        Set<String> names = declaredNames(declared);
        Map<String, Object> allowed = new LinkedHashMap<>();
        List<String> rejected = new ArrayList<>();
        for (Map.Entry<String, Object> e : arguments.entrySet()) {
            String key = e.getKey();
            if (key == null) {
                continue;
            }
            Object value = e.getValue();
            if (!names.contains(key) || (value instanceof String s && s.length() > MAX_VALUE_LENGTH)) {
                rejected.add(key);
                continue;
            }
            allowed.put(key, value);
        }
        return new Outcome(Map.copyOf(allowed), List.copyOf(rejected));
    }
}
