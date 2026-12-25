package com.zl.d72.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.spec.McpSchema;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * R01｜代次归属：文件头注记（I8，类名不带代际前缀）。
 * 判据来源：任务书 §4 裁决五（D-05 甲案工具名 d72_local_status）/ §1 R1-b / §5 S3。
 * 关联 F 编号：F17（ToolAnnotations 组件名实测）/F18（敏感值禁入返回）。
 *
 * <p>MCP 侧独立只读状态查询工具：不进 tool-catalog.json（L1 零改动）、
 * 不做 {@code @Tool}、不进 write-allowed-tools。副作用表达走协议自带
 * ToolAnnotations(readOnlyHint=true, destructiveHint=false, idempotentHint=true)，
 * 与内环 ToolSideEffect.READ_ONLY 语义对照但不建立耦合（裁决五）。</p>
 *
 * <p>返回内容白名单（裁决五）：boot 时刻、catalog 版本、已注册工具计数、profile 名、JVM 版本。
 * 禁入 MySQL/PG/Redis 连接串、口令片段、真实工单号。</p>
 */
public final class LocalStatusTool {

    /** 工具名（D-05 甲案）：代次前缀使 tools/list 一眼区分内外环（S2 探针可读性）。 */
    public static final String TOOL_NAME = "d72_local_status";
    public static final String TOOL_TITLE = "D72 Local Status";
    public static final String SERVER_NAME = "d72-equipment-status-server"; // A10/D-10 甲：与主 yml L48 同步（三处双锁之 stdio 臂位）
    public static final String SERVER_VERSION = "1.0.0";
    public static final String SERVER_INSTRUCTIONS =
            "minimal local MCP server: read-only status tool only. "
            + "Inner-ring catalog tools are intentionally not exposed here (taskbook ruling-2).";

    /** JVM 启动基准（本进程装载此类即记）；视图态时间基准，非业务时间。 */
    private static final Instant BOOT_INSTANT = Instant.now();
    private static final long BOOT_EPOCH_MS = System.currentTimeMillis();

    /**
     * inputSchema：无必填（只读状态查询语义），additionalProperties=false——
     * 使 S5 的"多余键/类型错/显式 null"三臂可在协议层校验闭环（DefaultJsonSchemaValidator）。
     */
    private static final String INPUT_SCHEMA_JSON = """
            {"type":"object","additionalProperties":false,"properties":{"view":{"type":"string","enum":["summary","catalog"]},"includeCounters":{"type":"boolean"}},"required":[]}""";

    private LocalStatusTool() {
    }

    /** 工具声明（恰 1 枚，R1-b 硬判据）。 */
    public static McpSchema.Tool tool(McpJsonMapper mapper) {
        return McpSchema.Tool.builder()
                .name(TOOL_NAME)
                .title(TOOL_TITLE)
                .description("Read-only local runtime status of the minimal MCP server. "
                        + "No side effect; safe to call repeatedly.")
                .inputSchema(mapper, INPUT_SCHEMA_JSON)
                // 6 组件实测签名（§6/F17）：title, readOnlyHint, destructiveHint, idempotentHint, openWorldHint, returnDirect
                .annotations(new McpSchema.ToolAnnotations(
                        TOOL_TITLE, Boolean.TRUE, Boolean.FALSE, Boolean.TRUE, Boolean.FALSE, Boolean.FALSE))
                .build();
    }

    /** handler：§6 实测 BiFunction<McpSyncServerExchange, Map, CallToolResult>。 */
    public static McpSchema.CallToolResult handle(McpJsonMapper mapper, Map<String, Object> arguments) {
        // 实测：SDK 0.18 server 端不对 inputSchema 做自动校验（additionalProperties=false 不生效，
        // 探针帧证：unknownKey 被透传进 handler）→ 参数防御由 handler 自证（S5 三臂落点）。
        String violation = validateArgs(arguments);
        if (violation != null) {
            return new McpSchema.CallToolResult(
                    List.of(new McpSchema.TextContent("{\"error\":\"" + violation + "\"}")), Boolean.TRUE);
        }
        Map<String, Object> snapshot = snapshot(mapper, arguments);
        String json;
        try {
            json = mapper.writeValueAsString(snapshot);
        } catch (Exception e) {
            return new McpSchema.CallToolResult(List.of(new McpSchema.TextContent("{\"error\":\"snapshot_failed\"}")), Boolean.TRUE);
        }
        return new McpSchema.CallToolResult(List.of(new McpSchema.TextContent(json)), Boolean.FALSE);
    }

    /** 快照构建（白名单字段；view=catalog 附 catalog 摘要，includeCounters=true 附计数对）。 */
    static LinkedHashMap<String, Object> snapshot(McpJsonMapper mapper, Map<String, Object> arguments) {
        LinkedHashMap<String, Object> m = new LinkedHashMap<>();
        m.put("generation", "R01");
        m.put("serverName", SERVER_NAME);
        m.put("bootIso", BOOT_INSTANT.toString());
        m.put("profile", System.getProperty("spring.profiles.active",
                System.getenv().getOrDefault("SPRING_PROFILES_ACTIVE", "none")));
        m.put("jvm", Runtime.version().toString());
        Map<String, Object> args = arguments == null ? Map.of() : arguments;
        Object counters = args.get("includeCounters");
        if (Boolean.TRUE.equals(counters)) {
            m.put("mcpToolCount", 1);
            m.put("innerRingToolsExposed", 0);
        }
        String view = args.getOrDefault("view", "summary").toString();
        if ("catalog".equals(view)) {
            CatalogDigest cd = readCatalogDigest(mapper);
            m.put("catalogVersion", cd.version());
            m.put("catalogToolCount", cd.count());
        }
        return m;
    }

    /**
     * 入参校验（S5 三臂判据源）：合法返回 null；违规返回稳定错误词（无堆栈/无路径，脱敏）。
     * 规则：键集 ⊆ {view, includeCounters}；view 出现须为 String ∈ {summary, catalog}（显式 null 拒）；
     * includeCounters 出现须为 Boolean（严格类型——SDK 0.18 实测不校验 schema，此处自证）。
     */
    public static String validateArgs(Map<String, Object> arguments) {
        if (arguments == null || arguments.isEmpty()) {
            return null;
        }
        for (Map.Entry<String, Object> e : arguments.entrySet()) {
            if (!"view".equals(e.getKey()) && !"includeCounters".equals(e.getKey())) {
                return "unknown_argument";
            }
        }
        Object v = arguments.get("view");
        if (v == null && arguments.containsKey("view")) {
            return "invalid_view";
        }
        if (v != null && !(v instanceof String s) ) {
            return "invalid_view";
        }
        if (v != null && !("summary".equals(v) || "catalog".equals(v))) {
            return "invalid_view";
        }
        Object c = arguments.get("includeCounters");
        if (c != null && !(c instanceof Boolean)) {
            return "invalid_include_counters";
        }
        return null;
    }

    /** 从 classpath 读 catalog 摘要（只读版本与计数两值，不含任何参数值/锚文本）。 */
    static CatalogDigest readCatalogDigest(McpJsonMapper mapper) {
        try (InputStream in = LocalStatusTool.class.getClassLoader()
                .getResourceAsStream("tool-catalog/tool-catalog.json")) {
            if (in == null) {
                return new CatalogDigest("absent", -1);
            }
            var root = new ObjectMapper().readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            String v = root.hasNonNull("catalogVersion") ? root.get("catalogVersion").asText() : "unknown";
            int n = root.has("tools") && root.get("tools").isArray() ? root.get("tools").size() : -1;
            return new CatalogDigest(v, n);
        } catch (Exception e) {
            return new CatalogDigest("unreadable", -1);
        }
    }

    /** catalog 摘要值件。 */
    record CatalogDigest(String version, int count) {
    }
}
