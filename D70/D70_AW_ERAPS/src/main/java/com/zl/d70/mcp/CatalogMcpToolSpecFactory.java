package com.zl.d70.mcp;

import com.zl.d70.access.AuthContextHolder;
import com.zl.d70.mcp.McpAuthContextBridge;
import com.zl.d70.mcp.McpServerTransportConfiguration;
import com.zl.d70.mcp.McpToolResultMapper;
import com.zl.d70.tool.ToolCatalog;
import com.zl.d70.tool.ToolCatalogLoader;
import com.zl.d70.tool.ToolDefinitionSpec;
import com.zl.d70.tool.ToolExecutionResult;
import com.zl.d70.tool.ToolInvokeService;
import com.zl.d70.tool.ToolInvocationRequest;
import com.zl.d70.tool.ToolRiskLevel;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * R01｜新增主源码件（任务书 §4.2 件1、D-02 甲、§14 用户裁决「全部走推荐」）。
 *
 * <p>判据来源：需求③「将 MCP 接入主业务工具集；避免在 MCP Server 中再写一套工单/知识逻辑」
 * ＝任务书 R1-a／R1-b；形制母版＝{@code mcp\EquipmentStatusMcpTool.java}（D61 交付件，
 * 其 L105-117 handler 三段式与 L120-145 schema 原文对账为本件唯一合法形制来源）。</p>
 *
 * <p><b>本件的存在理由</b>：MCP server 面此前只有 1 枚硬编码工具（
 * {@code McpServerTransportConfiguration:104 List.of(单枚)}），而 catalog v8 有 8 枚受控工具
 * ＝「7 vs 1」缺口。若按"每枚工具复制一个类"的方式补齐，即在 MCP 面复制出 6 份门面代码，
 * 正中需求③所禁。本件把「声明体 ＋ handler」升为<b>catalog 驱动的单一产地</b>：
 * 新增一枚工具＝在 {@link #EXPOSED_TOOLS} 加一个名字，零新类、零业务分支。</p>
 *
 * <p><b>零第二套的三条结构保证</b>（对应 §15-3 判据）：
 * ① 声明体 name/title/description/inputSchema 逐项取 {@link ToolDefinitionSpec} 与
 *    classpath schema <b>原文字节</b>，禁自造、禁重序列化（I3）；
 * ② handler 只做 {@code restoreFrom → service.invoke → toCallToolResult → finally clear}
 *    三句，<b>零</b>权限码、<b>零</b>业务判断、<b>零</b>参数复验（I2：判定权威唯一在
 *    {@code ToolInvokeService} G1–G4）；本文件内不出现任何 {@code ToolStatus}/
 *    {@code ToolReasonCode} 字面量，也不 import 任何 {@code two}/{@code knowledge} 业务包；
 * ③ 风险档白名单闸门 {@link #supports(ToolRiskLevel)} <b>只放行 R1/R2 只读两档</b>——
 *    写面（R3/R4）进入暴露集即在装配期抛异常，使「写工具不经 MCP 暴露」成为
 *    需要改代码＋重编译才能违反的结构不变量，而非口头约定（D-01 乙／D-07 甲）。</p>
 *
 * <p><b>与母版件的算法同源声明（死路 69）</b>：schema 原文读取＋摘要对账在
 * {@link #readSchemaOriginal} 单点实现，与母版件私有实现为同源算法。母版件
 * {@code EquipmentStatusMcpTool} 自本代起<b>不再参与注册</b>，保留为形制参照件，
 * 由 {@code McpSurfaceExpansionTest} 的 spec 逐字段对账臂钉住两者一致性，防止两处分叉。</p>
 */
public final class CatalogMcpToolSpecFactory {

    private static final Logger LOG = LoggerFactory.getLogger(CatalogMcpToolSpecFactory.class);

    /** classpath 前缀，与 {@code ToolCatalogLoader}／母版件同口径。 */
    private static final String CLASSPATH_PREFIX = "classpath:";

    /**
     * MCP server 面暴露集（在册只读九枚：catalog v10 十枚去掉写面 create_ticket_draft；
     * DEC-09 乙 追加 assess_request_risk，DEC-13 乙 追加 query_workflow_mainline，
     * DEC-10 乙 追加 query_route_decision）。
     * 刻意排除 {@code create_ticket_draft}（R4_WRITE_SCOPED／DB_WRITE）——理由与后果登记于
     * MCP 路径不经 {@code CatalogToolCallbackProvider.beginChain()}，
     * 无 chainId 链轴，写面审计链在该门面断裂。
     */
    public static final Set<String> EXPOSED_TOOLS = Set.of(
            "search_fault_manual",
            "get_device_status",
            "query_ticket",
            "get_ticket_detail",
            "query_spare_part",
            "get_spare_part_stock",
            // DEC-09 乙：工作流 N5 风险判断节点的只读契约投影（第 7 枚）
            "assess_request_risk",
            // DEC-13 乙：工作流 N8 收口节点的只读台账投影（第 8 枚，本代主链 two_mainline_step）
            "query_workflow_mainline",
            "query_route_decision");

    /** 风险档准入闸（结构不变量）：只读两档可上 MCP 面；写档一律拒装。 */
    public static boolean supports(ToolRiskLevel level) {
        return level == ToolRiskLevel.R1_READONLY_STATIC
                || level == ToolRiskLevel.R2_READONLY_SCOPED;
    }

    private final ToolCatalog catalog;
    private final ToolInvokeService service;
    private final McpJsonMapper mapper;

    public CatalogMcpToolSpecFactory(ToolCatalog catalog, ToolInvokeService service,
                                     McpJsonMapper mapper) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.service = Objects.requireNonNull(service, "service");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    /**
     * 产出注册用规格集。装配期 fail-fast：契约缺件、风险档越界、schema 摘要不符
     * 一律抛异常（禁运行期才暴露），与母版件同族语义码。
     *
     * @return 顺序稳定的 {@link McpServerFeatures.SyncToolSpecification} 列表，
     *         尺寸恒等 {@link #EXPOSED_TOOLS}；autoconfig 收集口要求声明类型恰为
     *         {@code List<SyncToolSpecification>}（run8 实证，单枚 record bean 不被取到）
     */
    public List<McpServerFeatures.SyncToolSpecification> create() {
        List<McpServerFeatures.SyncToolSpecification> specs = new ArrayList<>();
        for (String toolName : orderedExposedNames()) {
            ToolDefinitionSpec s = catalog.get(toolName);
            if (s == null) {
                throw new IllegalStateException("D70_MCP_CONTRACT_ABSENT: catalog 无 "
                        + toolName + " 条目（版本=" + catalog.catalogVersion()
                        + "），MCP 面拒装");
            }
            if (!supports(s.riskLevel())) {
                throw new IllegalStateException("D70_MCP_RISK_NOT_EXPOSABLE: " + toolName
                        + " 风险档=" + s.riskLevel() + " 禁入 MCP server 面（写面审计链无链轴）");
            }
            McpSchema.Tool tool = buildSpec(s);
            specs.add(new McpServerFeatures.SyncToolSpecification(tool,
                    (exchange, arguments) -> handle(toolName, exchange, arguments)));
        }
        LOG.info("d70_mcp_tool_specs_built endpoint={} count={} names={} catalogVersion={}",
                McpServerTransportConfiguration.MCP_ENDPOINT, specs.size(),
                orderedExposedNames(), catalog.catalogVersion());
        return List.copyOf(specs);
    }

    /** 稳定序（{@link Set#of()} 迭代序不可依赖，注册与断言一律走本法）。 */
    public List<String> orderedExposedNames() {
        List<String> names = new ArrayList<>(EXPOSED_TOOLS);
        names.sort(java.util.Comparator.naturalOrder());
        return List.copyOf(names);
    }

    /** 声明体：逐字段取契约，禁自造（I3）。 */
    private McpSchema.Tool buildSpec(ToolDefinitionSpec s) {
        String schemaJson = readSchemaOriginal(s);
        String displayName = s.title() == null || s.title().isBlank() ? s.toolName() : s.title();
        return McpSchema.Tool.builder()
                .name(s.toolName())
                .title(displayName)
                .description(s.description())
                .inputSchema(mapper, schemaJson)
                // 6 组件（title, readOnlyHint, destructiveHint, idempotentHint,
                // openWorldHint, returnDirect）：本集恒为只读档（supports 已闸）→
                // 读=true／毁=false／幂等=true；openWorldHint=false（服务端内环，
                // 不出开放网络）；returnDirect=false（server 侧该位仅协议文本，无框架消费点）。
                .annotations(new McpSchema.ToolAnnotations(
                        displayName, Boolean.TRUE, Boolean.FALSE, Boolean.TRUE,
                        Boolean.FALSE, Boolean.FALSE))
                .build();
    }

    /**
     * 唯一 handler 形制（三段式，与母版件 {@code EquipmentStatusMcpTool.handle} 同序）。
     *
     * <p>身份（I5／死路 20）：arguments 内任何身份键不在本件消费——要么被 G1 按未知字段拒
     * （{@code TOOL_ARGS_UNKNOWN_FIELD}），要么不影响 G3；身份唯一来源是
     * {@link McpAuthContextBridge} 从传输层搬运的服务端上下文。本件对入参只做结构兜底：
     * null → 空 Map（{@code ToolInvocationRequest} 契约要求非 null map）。</p>
     */
    private McpSchema.CallToolResult handle(String toolName, McpSyncServerExchange exchange,
                                           Map<String, Object> arguments) {
        McpAuthContextBridge.restoreFrom(exchange);
        try {
            Map<String, Object> args = arguments == null
                    ? Map.of() : new LinkedHashMap<>(arguments);
            ToolExecutionResult r = service.invoke(new ToolInvocationRequest(
                    toolName, catalog.catalogVersion(), args, false));
            return McpToolResultMapper.toCallToolResult(r);
        } finally {
            AuthContextHolder.clear();
        }
    }

    /** schema 原文读取＋摘要对账（本代单点实现，见类注释「算法同源声明」段）。 */
    private String readSchemaOriginal(ToolDefinitionSpec s) {
        String ref = s.schemaResource();
        if (ref == null || ref.isBlank()) {
            throw new IllegalStateException("D70_MCP_CONTRACT_INVALID: spec 无 schemaResource（"
                    + s.toolName() + "）");
        }
        String path = ref.startsWith(CLASSPATH_PREFIX) ? ref.substring(CLASSPATH_PREFIX.length())
                : ref;
        byte[] bytes;
        try (InputStream in = CatalogMcpToolSpecFactory.class.getClassLoader()
                .getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("D70_MCP_CONTRACT_INVALID: classpath 缺 schema "
                        + path);
            }
            bytes = in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("D70_MCP_CONTRACT_INVALID: schema 读取失败 " + path, e);
        }
        String actual = ToolCatalogLoader.sha256Hex(bytes);
        String expected = catalog.schemaSha256(s.toolName());
        if (expected != null && !expected.equals(actual)) {
            throw new IllegalStateException("D70_MCP_CONTRACT_INVALID: " + s.toolName()
                    + " schema 摘要与契约不符（契约=" + expected + " 磁盘=" + actual + "），拒装");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /** 仅供测试：断言暴露集与 catalog 名集的差集（防"扩到不存在的名字"）。 */
    public Set<String> namesAbsentFromCatalog() {
        Set<String> absent = new HashSet<>(EXPOSED_TOOLS);
        absent.removeAll(catalog.names());
        return Set.copyOf(absent);
    }
}
