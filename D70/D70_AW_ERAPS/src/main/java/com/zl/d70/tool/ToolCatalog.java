package com.zl.d70.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.zl.d70.tool.ToolCatalogLoader;
import com.zl.d70.tool.ToolDefinitionSpec;
import com.zl.d70.tool.ToolReasonCode;
import com.zl.d70.tool.ToolRiskLevel;
import com.zl.d70.tool.ToolSideEffect;

import java.util.*;

/**
 * 只读工具目录（构造期全量校验——KP7/Q8 注册期零写面的唯一结构保证）。
 *
 * <p>校验不通过=装载异常=服务不起（禁带病运行）：R3/DB_WRITE 条目拒载、
 * allowedFields↔schema properties 双向等集、required 对齐、超时/上限界内、
 * description 与 schema 逐字一致（G-3/KP10 防口径漂移）。</p>
 *
 * <p><b>口径变更（§7.2 M1，只动写面，只读面判定逐字不变）</b>：
 * 原标题所述「零写面」由「注册期一律拒 DB_WRITE」改为「<b>三闸合取</b>方可放行」——
 * 配置闸（{@code allow-write}）∧ Java 权威白名单（{@link #WRITE_ALLOWED_TOOLS}）
 * ∧ 目录声明闸（风险级 {@code R4_WRITE_SCOPED} + 副作用 {@code DB_WRITE} 成对）
 * ∧ 非 prod。缺任一闸，条目仍可装载（否则 {@code allow-write=false} 的正常部署会因
 * catalog v7 含写条目而起不来服务），但 {@link #isWriteAdmitted(String)} 恒 {@code false}，
 * 运行期由 {@code ToolInvokeService} G2 落 {@code TOOL_SIDE_EFFECT_FORBIDDEN}。</p>
 *
 * <p>{@code R3_WRITE_FORBIDDEN} 的拒载文案逐字保留（既有负向臂断言该串，KP01/④B-4
 * 配对零改动）。判定权威<b>只在本类</b>：{@code ToolInvokeService} 与装配点一律调用本法，
 * 禁在别处另立一套白名单（F24 式「声明与生效面脱节」的根因就是多源）。</p>
 */
public final class ToolCatalog {

    public static final int TIMEOUT_MAX_MILLIS = 10000;
    public static final int MAX_ITEMS_HARD_CAP = 20;
    public static final int DESCRIPTION_MAX_CHARS = 200;

    /**
     * Java 权威写面白名单（§6.4-5、§13-11）：配置只能在此集合内<b>收窄</b>，不能扩。
     *
     * <p>之所以必须是 Java 常量而不是纯配置：{@code application.yml} 可被部署侧改写，
     * 若放行面完全由配置决定，则一次误配（{@code allow-write=true}）即等于全量写面开放。
     * 本常量让「哪些工具具备被放行的资格」成为需要改代码+重新编译才能扩大的边界。</p>
     */
    public static final Set<String> WRITE_ALLOWED_TOOLS = Set.of("create_ticket_draft");

    /**
     * J1 审批动词集（任务书 §4.2，判据写死 Java 不入配置——配置可被部署侧改写，
     * 写死才能让「审批进目录」成为需要改代码+重编译才能犯的错）。
     *
     * <p>与 {@code ToolInvokeService.WRITE_VERBS}（13 词，运行期副作用闸）<b>独立成集、
     * 有意重叠仅 close 一词</b>：WRITE_VERBS 管「已注册工具别写」，本集管「审批语义别进
     * 目录」——两闸目标不同，合并会让一次 WRITE_VERBS 扩词意外改变装载面（P0 复扫实测
     * {@code approve/reject/review/cancel/decide/signoff} 均不在 13 词内，
     * 未注册名今日落 TOOL_UNKNOWN/SIDE_EFFECT_FORBIDDEN 属<b>运行期偶然</b>，
     * §4「偶然不算数」，装载期结构性拒载才是证明）。</p>
     */
    public static final Set<String> APPROVAL_VERB_TOKENS =
            Set.of("approve", "reject", "review", "cancel", "close", "decide", "signoff");

    /** J2 schema 属性禁区（审批语义字段出现在任何工具入参面=通道泄漏，拒载；比较用 lowercase）。 */
    public static final Set<String> APPROVAL_SCHEMA_FIELD_TOKENS =
            Set.of("approvalid", "approveruserid", "decision", "approvecomment");

    private final String catalogVersion;
    private final String catalogSha256;
    private final JsonNode policy;
    private final JsonNode matrix;
    private final Map<String, ToolDefinitionSpec> specs;
    private final Map<String, JsonNode> schemas;
    private final Map<String, String> schemaSha256;

    /** 已通过三闸、允许真正执行的写工具名集（本代最多 1 个；只读部署恒空）。 */
    private final Set<String> admittedWriteTools;

    public ToolCatalog(ToolCatalogLoader.LoadedCatalog loaded) {
        // 单参版＝前代语义等价物：无写面授权（fail-closed），既有的
        // new ToolCatalog(loader.load()) 调用点与"未授权装载必拒"负向臂零改动。
        this(loaded, null, false);
    }

    /**
     * 写面感知构造（装配点专用）。
     *
     * @param loaded      装载件
     * @param writePolicy 写面配置；{@code null} 视为「未授权」（fail-closed）
     * @param prodProfile 是否生产 profile（判定权威在装配点的 {@code Environment}，
     *                    本类不读 profile——避免同一份配置在 prod 悄悄生效）
     */
    public ToolCatalog(ToolCatalogLoader.LoadedCatalog loaded,
                       com.zl.d70.tool.config.ToolProperties writePolicy,
                       boolean prodProfile) {
        this.catalogVersion = loaded.root().path("catalogVersion").asText();
        this.catalogSha256 = loaded.catalogSha256();
        this.policy = loaded.root().path("policy");
        this.matrix = loaded.matrix();
        this.schemas = Map.copyOf(loaded.schemas());
        this.schemaSha256 = Map.copyOf(loaded.schemaSha256());

        Map<String, ToolDefinitionSpec> parsed = new LinkedHashMap<>();
        Set<String> writeAdmitted = new HashSet<>();
        for (JsonNode node : loaded.root().path("tools")) {
            ToolDefinitionSpec spec = parse(node);
            // Q8 结构保证①（收窄为 R3）：R3 在注册期即拒，运行期不可达。
            // 文案逐字不动——既有负向臂按该串断言（KP01 配对零改动）。
            if (spec.riskLevel() == ToolRiskLevel.R3_WRITE_FORBIDDEN) {
                throw new IllegalStateException("TOOL_CATALOG_REJECTED: R3/DB_WRITE 工具禁止注册: "
                        + spec.toolName());
            }
            // 新闸：R4_WRITE_SCOPED 必与 DB_WRITE 成对（"标了写风险却声明无副作用"
            // 或"声称 DB_WRITE 却挂只读风险级"都是口径脱节，禁带病装载）。
            if ((spec.riskLevel() == ToolRiskLevel.R4_WRITE_SCOPED)
                    != (spec.sideEffect() == ToolSideEffect.DB_WRITE)) {
                throw new IllegalStateException("TOOL_CATALOG_REJECTED: 写风险级与副作用声明不成对: "
                        + spec.toolName() + " risk=" + spec.riskLevel() + " sideEffect="
                        + spec.sideEffect());
            }
            if (spec.sideEffect() == ToolSideEffect.DB_WRITE) {
                // Java 白名单是上界：目录里出现白名单外的写条目=配置/代码脱节，拒载
                if (!WRITE_ALLOWED_TOOLS.contains(spec.toolName())) {
                    throw new IllegalStateException("TOOL_CATALOG_REJECTED: 写工具不在 Java 权威白名单: "
                            + spec.toolName());
                }
                if (writePolicy != null && writePolicy.isAllowWrite() && !prodProfile) {
                    writeAdmitted.add(spec.toolName());
                }
            }
            if (parsed.putIfAbsent(spec.toolName(), spec) != null) {
                throw new IllegalStateException("TOOL_CATALOG_REJECTED: 工具名重复: " + spec.toolName());
            }
            validateAgainstSchema(spec, loaded);
            validateD70Invariants(spec, node, loaded);
        }
        if (parsed.isEmpty()) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: 目录为空");
        }
        reconcileWriteWhitelist(writePolicy, parsed, writeAdmitted, prodProfile);
        this.specs = Map.copyOf(parsed);
        this.admittedWriteTools = Set.copyOf(writeAdmitted);
    }

    /**
     * 配置面白名单与目录面写条目的<b>双向</b>对账（§7.2 M1；单向检查会漏 F24 同型缺陷）。
     *
     * <ul>
     * <li>配置⊆Java：配置声明了权威白名单外的工具名 → 拒（配置不得扩权）；</li>
     * <li>配置⊆目录：配置声明了目录里不存在的写工具 → 拒（"声明放行但无处可放"即脱节）；</li>
     * <li>允许写但白名单为空 → 拒（"开了闸却没指定放谁"是最危险的静默全关/全开歧义态）。</li>
     * </ul>
     */
    private static void reconcileWriteWhitelist(com.zl.d70.tool.config.ToolProperties writePolicy,
                                                Map<String, ToolDefinitionSpec> parsed,
                                                Set<String> writeAdmitted, boolean prodProfile) {
        if (writePolicy == null || !writePolicy.isAllowWrite() || prodProfile) {
            return;
        }
        List<String> configured = writePolicy.getWriteAllowedTools();
        if (configured == null || configured.isEmpty()) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: allow-write=true 但 write-allowed-tools"
                    + " 为空（放行面不得留空靠默认）");
        }
        for (String name : configured) {
            if (!WRITE_ALLOWED_TOOLS.contains(name)) {
                throw new IllegalStateException("TOOL_CATALOG_REJECTED: 配置白名单越出 Java 权威集: " + name);
            }
            ToolDefinitionSpec spec = parsed.get(name);
            if (spec == null || spec.sideEffect() != ToolSideEffect.DB_WRITE) {
                throw new IllegalStateException("TOOL_CATALOG_REJECTED: 配置白名单命中目录外/非写条目: " + name);
            }
        }
    }

    /**
     * 写面放行判定（唯一权威单点）：三闸全过才 {@code true}。
     *
     * <p>{@code ToolInvokeService} G2 与装配守卫一律读本法，禁复制条件表达式。</p>
     */
    public boolean isWriteAdmitted(String toolName) {
        return toolName != null && admittedWriteTools.contains(toolName);
    }

    /** 已放行写工具名集（只读视图，供装配守卫做三方对账与启动日志外显）。 */
    public Set<String> writeAdmittedTools() {
        return admittedWriteTools;
    }

    private ToolDefinitionSpec parse(JsonNode node) {
        List<String> required = readStrings(node.path("requiredFields"));
        List<String> allowed = readStrings(node.path("allowedFields"));
        List<ToolReasonCode> codes = new ArrayList<>();
        for (JsonNode c : node.path("possibleReasonCodes")) {
            codes.add(ToolReasonCode.valueOf(c.asText()));
        }
        return new ToolDefinitionSpec(
                node.path("toolName").asText(),
                node.path("title").asText(),
                node.path("description").asText(),
                node.path("catalogVersion").asText(catalogVersion),
                ToolRiskLevel.valueOf(node.path("riskLevel").asText()),
                ToolSideEffect.valueOf(node.path("sideEffect").asText()),
                node.path("timeoutMillis").asInt(),
                node.path("maxResultItems").asInt(),
                node.path("maxArgLength").asInt(),
                List.copyOf(required),
                List.copyOf(allowed),
                node.path("schemaRef").asText(),
                node.path("port").asText(),
                node.path("dataAvailability").asText(),
                List.copyOf(codes),
                node.path("permissionRule").asText(),
                node.path("auditAction").asText(),
                node.path("evidenceAnchor").asText());
    }

    private void validateAgainstSchema(ToolDefinitionSpec spec, ToolCatalogLoader.LoadedCatalog loaded) {
        String name = spec.toolName();
        if (name.isBlank()) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: toolName 为空");
        }
        // J1（任务书 §4.2）：工具名命中审批动词集 → 装载期拒载。子串口径覆盖
        // snake/camel/大写三型命名（T2 三型用例）；误伤面由 T2「7 枚合法名」臂兜底。
        String nameLower = name.toLowerCase(Locale.ROOT);
        for (String verb : APPROVAL_VERB_TOKENS) {
            if (nameLower.contains(verb)) {
                throw new IllegalStateException("TOOL_CATALOG_REJECTED: 审批动词工具禁止进入目录: "
                        + name + "（命中动词=" + verb + "；任务书 §4 路线丙：通道即身份）");
            }
        }
        if (!catalogVersion.equals(spec.catalogVersion())) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: catalogVersion 不一致: " + name);
        }
        if (spec.timeoutMillis() <= 0 || spec.timeoutMillis() > TIMEOUT_MAX_MILLIS) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: 超时越界(1..10000): " + name);
        }
        if (spec.maxResultItems() <= 0 || spec.maxResultItems() > MAX_ITEMS_HARD_CAP) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: 结果上限越界(1..20): " + name);
        }
        if (spec.maxArgLength() <= 0) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: maxArgLength 非正: " + name);
        }
        if (spec.description().length() > DESCRIPTION_MAX_CHARS) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: description 超 200 字: " + name);
        }
        if (spec.possibleReasonCodes().isEmpty()) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: 允许结果码为空: " + name);
        }
        JsonNode schema = loaded.schemas().get(name);
        if (schema == null) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: schema 资源缺失: " + name);
        }
        // G-3 第一道（加载期）：allowedFields ↔ schema properties 双向等集
        Set<String> properties = new HashSet<>();
        schema.path("properties").fieldNames().forEachRemaining(properties::add);
        Set<String> allowed = new HashSet<>(spec.allowedFields());
        if (!allowed.equals(properties)) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: allowedFields 与 schema 属性集不等: "
                    + name + " catalog=" + allowed + " schema=" + properties);
        }
        Set<String> requiredInSchema = new HashSet<>();
        schema.path("required").forEach(n -> requiredInSchema.add(n.asText()));
        if (!new HashSet<>(spec.requiredFields()).equals(requiredInSchema)) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: requiredFields 与 schema.required 不等: " + name);
        }
        // description 逐字一致（契约描述=模型可读描述）
        if (!spec.description().equals(schema.path("description").asText())) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: description 与 schema 不一致: " + name);
        }
        // 写语义字段防漏入（Q2）
        for (String field : allowed) {
            String lower = field.toLowerCase();
            // J2：schema 属性出现审批语义字段 → 拒载（审批参数只存在于 REST 审核 API）
            if (APPROVAL_SCHEMA_FIELD_TOKENS.contains(lower)) {
                throw new IllegalStateException("TOOL_CATALOG_REJECTED: schema 属性含审批字段: "
                        + name + "." + field + "（任务书 §4.2 J2）");
            }
            if (lower.equals("action") || lower.equals("status") || lower.equals("newvalue")
                    || lower.equals("command") || lower.contains("write")) {
                throw new IllegalStateException("TOOL_CATALOG_REJECTED: 写语义字段漏入白名单: "
                        + name + "." + field);
            }
        }
    }

    private static List<String> readStrings(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(n -> out.add(n.asText()));
        return out;
    }

    /**
     * 结构守卫（任务书 D-03/D-10：把"声明"升级为"构造期不变量"，杜绝同类事故
     * 第 5 次复发）。三条均针对既有"写了但不生效"面：
     *
     * <ol>
     * <li>{@code possibleReasonCodes} 去重后等长——O-D47-2 移交的重复码
     * （ticket n=6/uniq=5、spare n=5/uniq=4）自此结构封死；</li>
     * <li>matrix 同行 {@code forbiddenFields ∩ allowedFields == ∅}——身份字段
     * 补全后（D-03）防"白名单与禁传集自相矛盾"；</li>
     * <li>catalog {@code oneOfGroups} 与 {@code schema.oneOf} 等价——F08 证实
     * oneOfGroups 为惰性键（Loader 0 引用），真生效面在 schema.oneOf；声明与运行
     * 面一旦漂移必须拒载（H8 的结构化落实），无 oneOfGroups 的工具跳过。</li>
     * </ol>
     */
    private void validateD70Invariants(ToolDefinitionSpec spec, JsonNode toolNode,
                                       ToolCatalogLoader.LoadedCatalog loaded) {
        String name = spec.toolName();
        // ① 结果码枚举去重等长
        long distinct = spec.possibleReasonCodes().stream().distinct().count();
        if (distinct != spec.possibleReasonCodes().size()) {
            throw new IllegalStateException("TOOL_CATALOG_REJECTED: possibleReasonCodes 含重复码: "
                    + name + " n=" + spec.possibleReasonCodes().size() + " uniq=" + distinct);
        }
        // ② matrix forbiddenFields ∩ allowedFields == ∅（同名行存在才校验）
        for (JsonNode row : matrix.path("rows")) {
            if (!name.equals(row.path("toolName").asText())) {
                continue;
            }
            Set<String> forbidden = new HashSet<>();
            row.path("forbiddenFields").forEach(n -> forbidden.add(n.asText()));
            for (String allowedField : spec.allowedFields()) {
                if (forbidden.contains(allowedField)) {
                    throw new IllegalStateException(
                            "TOOL_CATALOG_REJECTED: allowedFields 与 matrix forbiddenFields 相交: "
                                    + name + "." + allowedField);
                }
            }
        }
        // ③ oneOfGroups ↔ schema.oneOf 等价（惰性键漂移熔断）
        JsonNode groups = toolNode.path("oneOfGroups");
        JsonNode schemaOneOf = loaded.schemas().get(name) == null
                ? null : loaded.schemas().get(name).path("oneOf");
        if (groups.isMissingNode() || groups.isEmpty()) {
            return; // 未声明 XOR：schema 是否有 oneOf 不强制（get_ticket_detail 面）
        }
        if (schemaOneOf == null || !schemaOneOf.isArray() || schemaOneOf.isEmpty()) {
            throw new IllegalStateException(
                    "TOOL_CATALOG_REJECTED: catalog 声明 oneOfGroups 但 schema 无 oneOf（惰性键漂移）: "
                            + name);
        }
        Set<String> declared = new HashSet<>();
        int declaredSymbols = 0;
        for (JsonNode group : groups) {
            group.forEach(n -> declared.add(n.asText()));
            declaredSymbols += group.size();
        }
        Set<String> enforced = new HashSet<>();
        int singletonCount = 0;
        for (JsonNode branch : schemaOneOf) {
            JsonNode req = branch.path("required");
            if (req.isArray() && req.size() == 1) {
                enforced.add(req.get(0).asText());
                singletonCount++;
            }
        }
        // 等价语义：每组 N 符号 → schema.oneOf N 个单例 required 分支；符号全集相等
        if (!declared.equals(enforced) || singletonCount != schemaOneOf.size()
                || declaredSymbols != schemaOneOf.size()) {
            throw new IllegalStateException(
                    "TOOL_CATALOG_REJECTED: oneOfGroups 与 schema.oneOf 不等价: " + name
                            + " catalog=" + declared + "(" + declaredSymbols + "符号) schema="
                            + enforced + "(" + schemaOneOf.size() + "分支)");
        }
    }

    public ToolDefinitionSpec get(String toolName) {
        return specs.get(toolName);
    }

    public List<ToolDefinitionSpec> list() {
        return specs.values().stream()
                .sorted((a, b) -> a.toolName().compareTo(b.toolName()))
                .toList();
    }

    public List<ToolDefinitionSpec> byRisk(ToolRiskLevel level) {
        return specs.values().stream().filter(s -> s.riskLevel() == level).toList();
    }

    public JsonNode schemaOf(String toolName) {
        return schemas.get(toolName);
    }

    public String schemaSha256(String toolName) {
        return schemaSha256.get(toolName);
    }

    public String catalogVersion() {
        return catalogVersion;
    }

    public String catalogSha256() {
        return catalogSha256;
    }

    public JsonNode policyNode() {
        return policy;
    }

    public JsonNode matrixNode() {
        return matrix;
    }

    public Set<String> names() {
        return specs.keySet();
    }
}
