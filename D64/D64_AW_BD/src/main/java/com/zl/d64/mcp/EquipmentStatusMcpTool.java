package com.zl.d64.mcp;

import com.zl.d64.access.AuthContextHolder;
import com.zl.d64.mcp.McpAuthContextBridge;
import com.zl.d64.mcp.McpToolResultMapper;
import com.zl.d64.tool.ToolCatalog;
import com.zl.d64.tool.ToolCatalogLoader;
import com.zl.d64.tool.ToolDefinitionSpec;
import com.zl.d64.tool.ToolExecutionResult;
import com.zl.d64.tool.ToolInvokeService;
import com.zl.d64.tool.ToolInvocationRequest;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpSchema;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * R01｜代次归属：本代新增主源码件（I8；§6.2 件1，D-02 甲 ≤4 件之一）。
 * 判据来源：R1-a（唯一暴露 get_device_status）/ R1-b（委托不换脑）/ §6.1 契约冻结形态 /
 * §6.3 唯一合规调用序列 / §16-1、§16-2 记忆简语。
 * 关联实物锚：tool-catalog.json（v7，name/description/schemaResource 三权威）、
 * ToolInvokeService.java:191（invoke 唯一入口）、ToolInvokeService.java:265（G3 身份读点）、
 * CatalogBackedToolCallback.java:127-155（schema 原文+摘要对账手法同源）.
 *
 * <p>catalog v7 内设备状态工具在 MCP 面的唯一暴露件。三件套：<b>toolName / toolSpec /
 * handle</b>。name、description、inputSchema 全部取自 catalog（禁自造，§6.1）；
 * schema 走 classpath <b>原文字节</b>并当场对账 {@code catalog.schemaSha256}（禁重序列化
 * 产生第二份文本）。handler 零权限码、零业务判断、零参数复验——oneOf/pattern/白名单由
 * 委托链 G1（{@code ToolArgumentValidator}）单点负责；SDK 0.18 server 端不校验
 * inputSchema（死路 8），而本件的委托路径天然覆盖该校验，故 handler 不另立第二权威。</p>
 *
 * <p>身份（死路 20/I4）：arguments 里出现的任何身份键（userId/tenantId/deptId/role/
 * sessionId/admin）不在本件消费——它们要么被 G1 按未知字段拒绝（TOOL_ARGS_UNKNOWN_FIELD），
 * 要么根本不影响 G3 判定（身份唯一来源是 {@link McpAuthContextBridge} 搬运的服务端上下文）。
 * 本件对入参仅做结构性兜底：null → 空 Map（invoke 契约要求非 null map）。</p>
 */
public final class EquipmentStatusMcpTool {

    /** MCP 面暴露的唯一工具名（= catalog v7 条目名，R1-a 名集判据源）。 */
    public static final String TOOL_NAME = "get_device_status";

    /** 本代 MCP 服务面语义名（§7 server.name 动作 + D-10 甲；yml L48 与本常量双锁）。 */
    public static final String SERVER_NAME = "d64-equipment-status-server";
    public static final String SERVER_VERSION = "1.0.0";

    /**
     * 文案更正（§14 D-01 乙连带项，任务书 §4.1-1「三处"1"须同改」）。
     *
     * <p><b>接线实况（本代实测，禁照抄注释）</b>：本常量与 {@link #SERVER_NAME} 在主干
     * <b>无任何消费点</b>——运行期 serverInfo 名取自 {@code spring.ai.mcp.server.name}
     * （application.yml L48，由 autoconfig 消费），且主 yml <b>无 instructions 键</b>
     * （现扫 {@code Select-String 'instructions'} 命中 0）。故本常量属"声明未接线"死码，
     * 与 D61 在册 F24 式"声明与生效面脱节"同型
     * </p>
     */
    static final String SERVER_INSTRUCTIONS =
            "equipment-status MCP surface: read-only catalog tools only (D64 exposes six "
            + "R1/R2 tools via CatalogMcpToolSpecFactory; the write-capable "
            + "create_ticket_draft is refused at assembly time). Authorization is "
            + "established server-side by the HTTP auth filter; identity fields in tool "
            + "arguments are never consumed.";

    /** classpath 前缀，与 ToolCatalogLoader/模型侧桥接件同口径。 */
    private static final String CLASSPATH_PREFIX = "classpath:";

    private final ToolCatalog catalog;
    private final ToolInvokeService service;
    private final McpJsonMapper mapper;
    private final McpSchema.Tool toolSpec;

    public EquipmentStatusMcpTool(ToolCatalog catalog, ToolInvokeService service,
                                  McpJsonMapper mapper) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.service = Objects.requireNonNull(service, "service");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.toolSpec = buildSpec(); // 装配期 fail-fast：契约缺件=启动炸，禁运行期才暴露
    }

    /** 声明体（注册用）。annotations 6 组件取值见方法内注记（§6.1 实测回填）。 */
    public McpSchema.Tool spec() {
        return toolSpec;
    }

    private McpSchema.Tool buildSpec() {
        ToolDefinitionSpec s = catalog.get(TOOL_NAME);
        if (s == null) {
            throw new IllegalStateException("D64_MCP_CONTRACT_ABSENT: catalog 无 "
                    + TOOL_NAME + " 条目（版本=" + catalog.catalogVersion() + "），MCP 面拒装");
        }
        String schemaJson = readSchemaOriginal(s);
        return McpSchema.Tool.builder()
                .name(TOOL_NAME)
                // DEC-13 乙（Δ-D62-A 收口）：回落值与 annotations.title 一律取契约值
                // "设备状态检索"（tool-catalog.json L44 的 title），不再保留前代硬编码
                // "设备状态查询"——原生 HTTP 面直接读契约 title，母件硬编码另一值即两面异形。
                .title(s.title() == null ? "设备状态检索" : s.title())
                .description(s.description())
                .inputSchema(mapper, schemaJson)
                // 6 组件（title, readOnlyHint, destructiveHint, idempotentHint,
                // openWorldHint, returnDirect）：R2_READONLY_SCOPED → 读=true/毁=false/
                // 幂等=true；openWorldHint=false（服务端内环，不出开放网络）；
                // returnDirect=false——MCP server 侧该位仅为协议文本，无框架消费点（实测
                // 登记于契约件；模型直答语义属 model-facing 面，本代禁动 I6）。
                .annotations(new McpSchema.ToolAnnotations(
                        s.title() == null ? "设备状态检索" : s.title(),
                        Boolean.TRUE, Boolean.FALSE, Boolean.TRUE,
                        Boolean.FALSE, Boolean.FALSE))
                .build();
    }

    /**
     * 唯一 handler（BiFunction 目标）。序列 = 裁决二/三 + §6.3 冻结形态：
     * restore → invoke（catalogVersion 实读）→ 映射 → finally clear。
     */
    public McpSchema.CallToolResult handle(McpSyncServerExchange exchange,
                                           Map<String, Object> arguments) {
        McpAuthContextBridge.restoreFrom(exchange);
        try {
            Map<String, Object> args = arguments == null
                    ? Map.of() : new LinkedHashMap<>(arguments);
            ToolExecutionResult r = service.invoke(new ToolInvocationRequest(
                    TOOL_NAME, catalog.catalogVersion(), args, false));
            return McpToolResultMapper.toCallToolResult(r);
        } finally {
            AuthContextHolder.clear();
        }
    }

    /** schema 原文读取+摘要对账（同 CatalogBackedToolCallback.java:127-155 手法）。 */
    private String readSchemaOriginal(ToolDefinitionSpec s) {
        String ref = s.schemaResource();
        if (ref == null || ref.isBlank()) {
            throw new IllegalStateException("D64_MCP_CONTRACT_INVALID: spec 无 schemaResource");
        }
        String path = ref.startsWith(CLASSPATH_PREFIX) ? ref.substring(CLASSPATH_PREFIX.length())
                : ref;
        byte[] bytes;
        try (InputStream in = EquipmentStatusMcpTool.class.getClassLoader()
                .getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("D64_MCP_CONTRACT_INVALID: classpath 缺 schema "
                        + path);
            }
            bytes = in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("D64_MCP_CONTRACT_INVALID: schema 读取失败 " + path, e);
        }
        String actual = ToolCatalogLoader.sha256Hex(bytes);
        String expected = catalog.schemaSha256(TOOL_NAME);
        if (expected != null && !expected.equals(actual)) {
            throw new IllegalStateException("D64_MCP_CONTRACT_INVALID: schema 摘要与契约不符（契约="
                    + expected + " 磁盘=" + actual + "），拒装");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
