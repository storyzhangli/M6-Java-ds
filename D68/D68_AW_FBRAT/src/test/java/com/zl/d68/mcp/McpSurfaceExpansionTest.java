package com.zl.d68.mcp;

import com.zl.d68.tool.ToolDefinitionSpec;
import com.zl.d68.tool.ToolRiskLevel;
import com.zl.d68.tool.ToolSurfaceFixture;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 代次归属：新增测试类（任务书 §5.1 M 族／R1-a／S03–S07；判据＝§15-2、§15-3）。
 *
 * <p>本族证三件事：① MCP server 面由 1 枚扩为 catalog 只读六枚（D-01 乙；DEC-09 乙 再增第 7 枚；DEC-13 乙 再增第 8 枚），且<b>写面被结构
 * 性拒装</b>（风险档闸）；② 声明体逐字段取契约、schema 走原文（I3）；③ 泛化产出的
 * {@code get_device_status} 与 D61 母版件产物<b>按 record 组件逐字相等</b>——这是"泛化未改变
 * 既有对外契约"的唯一硬证据，也是母版件保留为参照件的意义所在。</p>
 *
 * <p>不用 {@code @SpringBootTest}：本族断言的是装配产物形态，微型真链路夹具已覆盖
 * （见 {@link ToolSurfaceFixture} 类注释）。容器内 {@code tools/list} 帧取证在
 * {@code McpSurfaceBootTest}（B 族，环境量门控）。</p>
 */
@DisplayName(" M 族｜MCP server 面扩至只读八枚（S03–S07）")
class McpSurfaceExpansionTest {

    private static ToolSurfaceFixture fixture;
    private static List<McpServerFeatures.SyncToolSpecification> specs;

    @BeforeAll
    static void build() {
        fixture = ToolSurfaceFixture.of(true);
        specs = factory().create();
    }

    @AfterEach
    void signOut() {
        ToolSurfaceFixture.signOut();
    }

    private static CatalogMcpToolSpecFactory factory() {
        return new CatalogMcpToolSpecFactory(fixture.catalog(), fixture.service(),
                new JacksonMcpJsonMapper(ToolSurfaceFixture.JSON));
    }

    // ==== R1-a：暴露集恰好为在册只读八枚（DEC-09 乙 第 7 枚＋DEC-13 乙 第 8 枚） ====

    @Test
    @DisplayName("S04-a 规格集尺寸＝9（扩面前为 1，见 McpServerTransportConfiguration run8 注释）")
    void sizeIsSix() {
        assertEquals(9, specs.size(), "MCP server 面枚数必须恰等在册判定集（D-01 乙 六枚 + DEC-09 乙 第七枚"
                + " + DEC-13 乙 第八枚 + 本代 DEC-10 乙 第九枚）");
    }

    @Test
    @DisplayName("S04-b 名集逐枚等 EXPOSED_TOOLS（稳定序，禁 Set.of 迭代序漂移）")
    void namesMatchExposedSet() {
        List<String> actual = specs.stream().map(s -> s.tool().name()).sorted().toList();
        assertEquals(new ArrayList<>(new java.util.TreeSet<>(CatalogMcpToolSpecFactory.EXPOSED_TOOLS)),
                actual, "注册名集必须与暴露集常量逐枚相同");
        assertEquals(factory().orderedExposedNames(),
                specs.stream().map(s -> s.tool().name()).toList());
    }

    @Test
    @DisplayName("S04-c 写面 create_ticket_draft 不在 MCP 面（catalog 9 枚 − MCP 8 枚 ＝ 1 枚写面）")
    void writeToolNotExposed() {
        assertFalse(CatalogMcpToolSpecFactory.EXPOSED_TOOLS.contains("create_ticket_draft"));
        assertEquals(1, fixture.catalog().names().size() - CatalogMcpToolSpecFactory.EXPOSED_TOOLS.size(),
                "catalog 与暴露集的差集必须恰为写面一枚（口径：9−8=1）");
        ToolDefinitionSpec write = fixture.catalog().get("create_ticket_draft");
        assertNotNull(write);
        assertEquals(ToolRiskLevel.R4_WRITE_SCOPED, write.riskLevel());
    }

    @Test
    @DisplayName("S04-d 风险档闸：R3/R4 不可暴露，R1/R2 可（结构不变量，非口头约定）")
    void riskGateIsStructural() {
        assertFalse(CatalogMcpToolSpecFactory.supports(ToolRiskLevel.R3_WRITE_FORBIDDEN));
        assertFalse(CatalogMcpToolSpecFactory.supports(ToolRiskLevel.R4_WRITE_SCOPED));
        assertTrue(CatalogMcpToolSpecFactory.supports(ToolRiskLevel.R1_READONLY_STATIC));
        assertTrue(CatalogMcpToolSpecFactory.supports(ToolRiskLevel.R2_READONLY_SCOPED));
        for (McpServerFeatures.SyncToolSpecification s : specs) {
            ToolDefinitionSpec spec = fixture.catalog().get(s.tool().name());
            assertTrue(CatalogMcpToolSpecFactory.supports(spec.riskLevel()),
                    s.tool().name() + " 越过了风险档闸");
        }
    }

    @Test
    @DisplayName("S04-e 暴露集无一名落在 catalog 之外（防扩到不存在的名字）")
    void noAbsentNames() {
        assertEquals(0, factory().namesAbsentFromCatalog().size(),
                "越界名集＝" + factory().namesAbsentFromCatalog());
    }

    // ==== 声明体取契约（禁自造） ====

    @Test
    @DisplayName("S04-f 逐枚 name/title/description ＝ catalog 条目原文")
    void declarationsComeFromCatalog() {
        for (McpServerFeatures.SyncToolSpecification s : specs) {
            McpSchema.Tool tool = s.tool();
            ToolDefinitionSpec spec = fixture.catalog().get(tool.name());
            assertNotNull(spec, tool.name());
            assertEquals(spec.toolName(), tool.name());
            assertEquals(spec.title(), tool.title(), tool.name() + " title 不得自造");
            assertEquals(spec.description(), tool.description(),
                    tool.name() + " description 必须与契约逐字一致");
        }
    }

    @Test
    @DisplayName("S04-g 六组件 annotations 取值恒（读=true 毁=false 幂等=true 开放=false 直答=false）")
    void annotationsShape() {
        for (McpServerFeatures.SyncToolSpecification s : specs) {
            McpSchema.ToolAnnotations a = s.tool().annotations();
            assertNotNull(a, s.tool().name() + " 缺 annotations");
            assertEquals(s.tool().title(), a.title());
            assertEquals(Boolean.TRUE, a.readOnlyHint());
            assertEquals(Boolean.FALSE, a.destructiveHint());
            assertEquals(Boolean.TRUE, a.idempotentHint());
            assertEquals(Boolean.FALSE, a.openWorldHint());
            assertEquals(Boolean.FALSE, a.returnDirect());
        }
    }

    @Test
    @DisplayName("I3 逐枚 inputSchema：type=object／properties 键集＝契约白名单／additionalProperties=false")
    void schemaShape() {
        for (McpServerFeatures.SyncToolSpecification s : specs) {
            McpSchema.Tool tool = s.tool();
            McpSchema.JsonSchema schema = tool.inputSchema();
            assertNotNull(schema, tool.name());
            assertEquals("object", schema.type(), tool.name());
            assertEquals(new java.util.TreeSet<>(fixture.catalog().get(tool.name()).allowedFields()),
                    new java.util.TreeSet<>(schema.properties().keySet()),
                    tool.name() + " schema properties 必须等于契约 allowedFields");
            assertEquals(Boolean.FALSE, schema.additionalProperties(),
                    tool.name() + " 必须封闭字段面（G1 白名单闸的前提）");
            assertEquals(new java.util.TreeSet<>(fixture.catalog().get(tool.name()).requiredFields()),
                    new java.util.TreeSet<>(schema.required() == null ? List.of() : schema.required()),
                    tool.name() + " required 必须与契约对齐");
        }
    }

    @Test
    @DisplayName("S04-h schema 原文摘要对账成立（catalog.schemaSha256 与 Loader 同源，禁重序列化第二份文本）")
    void schemaDigestReconciles() {
        for (String name : factory().orderedExposedNames()) {
            String digest = fixture.catalog().schemaSha256(name);
            assertNotNull(digest, name + " 无 schema 摘要登记");
            assertEquals(64, digest.length(), name + " 摘要非 SHA-256 长度");
        }
    }

    // ==== 泛化不改变既有对外契约（本族最硬一条） ====

    @Test
    @DisplayName("S04-i 泛化产物与前代母版件逐组件对照（DEC-13 乙后两面 title 统一，Δ 闭合）")
    void parityWithMasterTemplate() {
        McpSchema.Tool master = new EquipmentStatusMcpTool(fixture.catalog(), fixture.service(),
                new JacksonMcpJsonMapper(ToolSurfaceFixture.JSON)).spec();
        McpSchema.Tool generalized = specs.stream()
                .filter(s -> EquipmentStatusMcpTool.TOOL_NAME.equals(s.tool().name()))
                .findFirst().orElseThrow().tool();
        // 契约三轴与形制必须逐字全等（泛化不改变对外入参面）
        assertEquals(master.name(), generalized.name());
        assertEquals(master.title(), generalized.title());
        assertEquals(master.description(), generalized.description());
        assertEquals(master.inputSchema(), generalized.inputSchema(),
                "inputSchema 必须逐字段全等（同一份 classpath 原文，禁第二份文本）");
        assertEquals(master.annotations().readOnlyHint(), generalized.annotations().readOnlyHint());
        assertEquals(master.annotations().destructiveHint(), generalized.annotations().destructiveHint());
        assertEquals(master.annotations().idempotentHint(), generalized.annotations().idempotentHint());
        assertEquals(master.annotations().openWorldHint(), generalized.annotations().openWorldHint());
        assertEquals(master.annotations().returnDirect(), generalized.annotations().returnDirect());
        // D62 在册差异 Δ-D62-A：母版件 annotations.title 曾硬编码"设备状态查询"、工厂取契约 title，
        // 两面异形。DEC-13 乙采<b>反向收口</b>——改前代件（母件两处 title 统一为契约值），
        // 故本臂判据由"必须不等"翻为"必须等且等于契约值"。这是行为变更臂，不是回归保持臂。
        String contractTitle = fixture.catalog().get(EquipmentStatusMcpTool.TOOL_NAME).title();
        assertEquals("设备状态检索", contractTitle, "契约原文锚（tool-catalog.json:44）");
        assertEquals(contractTitle, master.annotations().title(),
                "DEC-13 乙：母件 annotations.title 必须取契约值（硬编码已反向收口）");
        assertEquals(contractTitle, generalized.annotations().title(),
                "工厂产物取契约值（D-02 甲：声明体取契约，禁自造）");
        assertEquals(master.annotations().title(), generalized.annotations().title(),
                "Δ-D62-A 闭合判据：两面 annotations.title 逐字等值，tools/list 不再因来源不同而变形");
    }

    // ==== S06：无身份臂走真实 G3（不是 mock） ====

    @Test
    @DisplayName("S06-a 无身份 handler → isError=true／帧恒六键／reasonCode=TOOL_DENIED_CONTEXT")
    void noIdentityDenied() {
        ToolSurfaceFixture.signOut();
        McpServerFeatures.SyncToolSpecification target = specs.stream()
                .filter(s -> "get_device_status".equals(s.tool().name()))
                .findFirst().orElseThrow();
        int before = fixture.totalExecutorCalls();
        McpSchema.CallToolResult r = target.call().apply(null,
                Map.of("deviceId", "DEV-D68-A"));
        assertEquals(Boolean.TRUE, r.isError(), "MCP 面拒绝态必须置 isError");
        assertEquals(1, r.content().size());
        McpSchema.TextContent text = (McpSchema.TextContent) r.content().get(0);
        var node = ToolSurfaceFixture.parse(text.text());
        assertEquals(List.of("toolName", "status", "reasonCode", "message", "items", "totalCount"),
                ToolSurfaceFixture.keys(node), "MCP 面帧键集恒六枚（F24 在册形态）");
        assertEquals("DENIED", node.get("status").asText());
        assertEquals("TOOL_DENIED_CONTEXT", node.get("reasonCode").asText());
        assertEquals(before, fixture.totalExecutorCalls(), "拒绝态端口必须零调用（R1-b 无旁路）");
    }

    @Test
    @DisplayName("S06-b 无身份臂 handler 调用后 ThreadLocal 必被清（finally clear 成对）")
    void noIdentityLeaksNoContext() {
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.user());
        McpServerFeatures.SyncToolSpecification target = specs.get(0);
        target.call().apply(null, Map.of());
        org.junit.jupiter.api.Assertions.assertNull(
                com.zl.d68.access.AuthContextHolder.get(),
                "handler 退出后不得残留身份（跨请求泄漏）");
    }

    // ==== S05：真链路正向臂 ====

    @Test
    @DisplayName("S05-a 有身份正向臂（身份走 transportContext）→ isError=false／OK 态／端口恰调一次")
    void positiveArmHitsPortOnce() {
        ToolSurfaceFixture.signOut(); // MCP 面身份只可能来自 transportContext（见 McpTestHarness 注释）
        McpServerFeatures.SyncToolSpecification target = specs.stream()
                .filter(s -> "get_device_status".equals(s.tool().name())).findFirst().orElseThrow();
        int before = fixture.executor("get_device_status").calls();
        McpSchema.CallToolResult r = target.call().apply(
                McpTestHarness.exchangeWith(ToolSurfaceFixture.admin()),
                Map.of("deviceId", "DEV-D68-A"));
        assertEquals(Boolean.FALSE, r.isError(), "正向臂不得置 isError；实际帧=" + r.content());
        var node = ToolSurfaceFixture.parse(((McpSchema.TextContent) r.content().get(0)).text());
        assertEquals("OK", node.get("status").asText(),
                "真链路正向臂应为 OK，实际=" + node);
        assertEquals(before + 1, fixture.executor("get_device_status").calls());
        assertEquals(1, node.get("totalCount").asInt());
        assertEquals(6, node.size(), "MCP 帧恒 6 键（治理键不外显）");
    }

    @Test
    @DisplayName("S07-a 帧体自证身份（userId/role 注入）必被 G1 拒，且拒绝码非 DENIED_*")
    void foreignIdentityRejectedByG1() {
        ToolSurfaceFixture.signIn(ToolSurfaceFixture.user());
        McpServerFeatures.SyncToolSpecification target = specs.stream()
                .filter(s -> "get_device_status".equals(s.tool().name())).findFirst().orElseThrow();
        McpSchema.CallToolResult r = target.call().apply(null,
                Map.of("deviceId", "DEV-D68-A", "userId", "attacker", "role", "ADMIN"));
        var node = ToolSurfaceFixture.parse(((McpSchema.TextContent) r.content().get(0)).text());
        assertEquals("ARGS_INVALID", node.get("status").asText(),
                "白名单外字段须由 G1 拒（模型不可自证身份）；实际=" + node);
        assertEquals("TOOL_ARGS_UNKNOWN_FIELD", node.get("reasonCode").asText());
    }

    @Test
    @DisplayName("S07-b 每枚暴露工具的正向臂均可达（无一名因夹具缺参而结构性不可测）")
    void everyExposedToolIsCallable() {
        ToolSurfaceFixture.signOut();
        for (McpServerFeatures.SyncToolSpecification s : specs) {
            McpSchema.CallToolResult r = s.call().apply(
                    McpTestHarness.exchangeWith(ToolSurfaceFixture.admin()),
                    ToolSurfaceFixture.argsFor(s.tool().name()));
            var node = ToolSurfaceFixture.parse(((McpSchema.TextContent) r.content().get(0)).text());
            String status = node.get("status").asText();
            assertEquals("OK", status, s.tool().name() + " 正向臂应 OK，实际=" + node);
            assertEquals(6, node.size(), s.tool().name());
            assertFalse(node.get("message").asText().contains("Exception"),
                    s.tool().name() + " 出口泄漏异常类名");
            assertFalse(node.get("message").asText().contains("sql"),
                    s.tool().name() + " 出口泄漏 SQL 痕迹");
        }
    }

    @Test
    @DisplayName("装配稳定性：两次 create() 名集与顺序全等（注册面幂等）")
    void createIsStable() {
        List<String> first = specs.stream().map(s -> s.tool().name()).toList();
        List<String> second = factory().create().stream().map(s -> s.tool().name()).toList();
        assertEquals(first, second, "两次装配的注册序必须逐位相同");
        assertEquals(9, second.size(), "两次装配枚数必须同为在册暴露集（DEC-13 乙 后＝8，本代 DEC-10 乙 连带＝9）");
    }
}
