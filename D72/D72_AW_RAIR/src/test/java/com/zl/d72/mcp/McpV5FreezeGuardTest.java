package com.zl.d72.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.zl.d72.tool.ToolCatalog;
import com.zl.d72.tool.ToolRiskLevel;
import com.zl.d72.tool.ToolSurfaceFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * V5-G 族｜MCP v5 冻结守卫（任务书 §3 五段冻结定义的可执行化）。
 *
 * <p><b>阶段验收代与前一代的实质区别就在本类</b>：前八代钉"新功能对不对"，本代钉
 * "已经稳定下来的东西有没有被悄悄改掉"。因此每条判据都必须是<b>清单式</b>的
 * （件名集合／枚数／键集／常量值），而不是行为式；行为式判据另有八族矩阵承担。</p>
 *
 * <p>清单缺失时本类判 FAIL 而非静默跳过：冻结基线没有指纹件等于没有基线。</p>
 */
@DisplayName("V5-G 族｜MCP v5 冻结基线守卫（清单复算＋常量对账）")
class McpV5FreezeGuardTest {

    private static final Path MODULE_ROOT = Paths.get(".");
    private static final Path MCP_DIR =
            Paths.get("src", "main", "java", "com", "zl", "d72", "mcp");
    private static final Path MANIFEST = Paths.get("..", "..", "docs", "evidence", "D72",
            "freeze", "freeze-manifest.json");

    /** 冻结集在册 15 件（F10 现扫口径，件名集合即判据，禁"数量对就行"）。 */
    private static final List<String> FROZEN_FILES = List.of(
            "CatalogMcpToolSpecFactory.java", "EquipmentStatusMcpTool.java", "LocalStatusTool.java",
            "McpAuthContextBridge.java", "McpClientBridgeConfiguration.java", "McpClientHealthProbe.java",
            "McpErrorBodySanitizingServlet.java", "McpPromptArgumentPolicy.java",
            "McpPromptRegistrationConfiguration.java", "McpResourceBoundary.java",
            "McpResourceRegistrationConfiguration.java", "McpServerTransportConfiguration.java",
            "McpStdioServerMain.java", "McpToolBundle.java", "McpToolResultMapper.java");

    /**
     * 工具面子集（"零第二套业务逻辑"判据的作用域）。
     *
     * <p>资源／prompt 注册三件（{@code McpResourceRegistrationConfiguration}／
     * {@code McpPromptRegistrationConfiguration}／{@code McpPromptArgumentPolicy}）
     * <b>不</b>在此列：D58 起它们按设计直接读知识语料与 prompt 模板，属"暴露面"而非
     * "工具执行面"。把两者混为一谈会把在册事实判成缺陷（Z 族同口径）。</p>
     */
    private static final List<String> TOOL_PATH_FILES = List.of(
            "CatalogMcpToolSpecFactory.java", "EquipmentStatusMcpTool.java", "LocalStatusTool.java",
            "McpAuthContextBridge.java", "McpToolResultMapper.java", "McpToolBundle.java",
            "McpServerTransportConfiguration.java", "McpErrorBodySanitizingServlet.java",
            "McpClientBridgeConfiguration.java", "McpClientHealthProbe.java", "McpStdioServerMain.java");

    private static final List<String> FORBIDDEN_IMPORT_PREFIXES = List.of(
            "import java.sql", "import javax.sql", "import org.springframework.jdbc",
            "import com.zl.d72.knowledge", "import com.zl.d72.tool.port",
            "import com.zl.d72.two", "import com.zl.d72.rag", "import com.zl.d72.equipment");

    // ==== G1｜指纹清单与源码逐件对账 ====

    @Test
    @DisplayName("V5-G1 冻结清单逐件复算：件名集合、sha256、bytes、行数、CR、BOM 六轴全等")
    void manifestMatchesSources() throws Exception {
        assertTrue(Files.exists(MODULE_ROOT.resolve(MANIFEST)),
                "指纹清单件必须存在（无清单即无冻结基线），查找路径="
                        + MODULE_ROOT.resolve(MANIFEST).toAbsolutePath());
        JsonNode doc = ToolSurfaceFixture.JSON.readTree(
                Files.readString(MODULE_ROOT.resolve(MANIFEST), StandardCharsets.UTF_8));
        assertEquals("com.zl.d72.mcp", doc.get("package").asText());

        List<String> actual = new ArrayList<>();
        for (Path p : Files.list(MODULE_ROOT.resolve(MCP_DIR)).sorted().toList()) {
            if (p.toString().endsWith(".java")) {
                actual.add(p.getFileName().toString());
            }
        }
        assertEquals(FROZEN_FILES, actual, "冻结件名集合必须与在册清单逐字同序");
        assertEquals(FROZEN_FILES.size(), doc.get("fileCount").asInt(), "清单声明件数须与实扫同值");

        List<String> mismatched = new ArrayList<>();
        for (JsonNode entry : doc.get("files")) {
            String name = entry.get("file").asText();
            Path file = MODULE_ROOT.resolve(MCP_DIR).resolve(name);
            assertTrue(Files.exists(file), "清单在册但源码缺失：" + name);
            byte[] bytes = Files.readAllBytes(file);
            String text = new String(bytes, StandardCharsets.UTF_8);
            String sha = sha256(bytes);
            if (!sha.equals(entry.get("sha256").asText())) {
                mismatched.add(name + " sha256 漂移：清单=" + entry.get("sha256").asText() + " 现算=" + sha);
            }
            if (bytes.length != entry.get("bytes").asInt()) {
                mismatched.add(name + " 字节数漂移：清单=" + entry.get("bytes").asInt() + " 现算=" + bytes.length);
            }
            // 行数口径对齐 .NET ReadAllLines（清单生成侧）：Java 端用默认 split（丢弃行尾空段）
            if (text.split("\n").length != entry.get("lines").asInt() && !text.isEmpty()) {
                mismatched.add(name + " 行数漂移：清单=" + entry.get("lines").asInt()
                        + " 现算=" + text.split("\n").length);
            }
            if (entry.get("cr").asInt() != 0 || text.contains("\r")) {
                mismatched.add(name + " 出现 CR（行尾口径要求 LF）");
            }
            if (entry.get("bom").asBoolean()) {
                mismatched.add(name + " 出现 BOM（要求 UTF-8 无 BOM）");
            }
        }
        assertEquals(List.of(), mismatched, "指纹对账差异必须为空集");
    }

    // ==== G2｜六枚工具名三源一致 ====

    @Test
    @DisplayName("V5-G2 暴露集三源一致：工厂常量＝工厂产出＝目录只读集＝清单声明")
    void exposedToolNamesAreSingleSourced() throws Exception {
        ToolCatalog catalog = ToolSurfaceFixture.loadCatalog();
        List<String> fromFactory = new ArrayList<>(CatalogMcpToolSpecFactory.EXPOSED_TOOLS);
        java.util.Collections.sort(fromFactory);

        List<String> ordered = new ArrayList<>(
                new CatalogMcpToolSpecFactory(catalog, ToolSurfaceFixture.of(true).service(),
                        new io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper(
                                ToolSurfaceFixture.JSON))
                        .create().stream().map(s -> s.tool().name()).toList());
        java.util.Collections.sort(ordered);

        List<String> readOnly = new ArrayList<>();
        readOnly.addAll(catalog.byRisk(ToolRiskLevel.R1_READONLY_STATIC).stream()
                .map(s -> s.toolName()).toList());
        readOnly.addAll(catalog.byRisk(ToolRiskLevel.R2_READONLY_SCOPED).stream()
                .map(s -> s.toolName()).toList());
        java.util.Collections.sort(readOnly);

        assertEquals(fromFactory, ordered, "常量集与工厂产出集必须同集合（工厂不得自造名）");
        assertEquals(fromFactory, readOnly, "MCP 暴露面必须恰等于目录只读面（R1＋R2 全集）");
        assertFalse(fromFactory.contains("create_ticket_draft"),
                "R4 写面必须在 MCP 结构性不可达（写面名硬调在 S32 另臂取证）");

        JsonNode doc = ToolSurfaceFixture.JSON.readTree(
                Files.readString(MODULE_ROOT.resolve(MANIFEST), StandardCharsets.UTF_8));
        List<String> declared = new ArrayList<>();
        doc.get("exposedTools").forEach(t -> declared.add(t.asText()));
        java.util.Collections.sort(declared);
        assertEquals(fromFactory, declared, "清单声明的六枚必须与实码同集合");
    }

    // ==== G3｜风险级放行闸闭集 ====

    @ParameterizedTest(name = "supports({0}) 判定")
    @EnumSource(ToolRiskLevel.class)
    @DisplayName("V5-G3 supports() 只放行 R1／R2，其余一律拒（四值穷举，禁第 5 值静默通过）")
    void riskGateIsClosedSet(ToolRiskLevel level) {
        boolean expected = level == ToolRiskLevel.R1_READONLY_STATIC
                || level == ToolRiskLevel.R2_READONLY_SCOPED;
        assertEquals(expected, CatalogMcpToolSpecFactory.supports(level),
                level + " 的放行判定必须与在册闸序一致");
    }

    @Test
    @DisplayName("V5-G4 风险枚举恰四值（封闭枚举扩值即破坏冻结，须先改判据）")
    void riskLevelEnumIsFrozenAtFourValues() {
        assertEquals(4, ToolRiskLevel.values().length,
                "实扫枚数＝4，枚举=" + java.util.Arrays.toString(ToolRiskLevel.values()));
    }

    // ==== G5｜错误体收敛层单点 ====

    @Test
    @DisplayName("V5-G5 稳定错误体单点定义，装配处注册唯一，泄漏标记集不为空")
    void errorBodySanitizerIsSingleSourced() {
        assertFalse(McpErrorBodySanitizingServlet.STABLE_ERROR_BODY.isBlank());
        assertTrue(McpErrorBodySanitizingServlet.STABLE_ERROR_BODY.contains("\"error\""),
                "稳定帧必须是 JSON-RPC error 形制，实=" + McpErrorBodySanitizingServlet.STABLE_ERROR_BODY);

        String servlet = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d72/mcp/McpErrorBodySanitizingServlet.java");
        assertEquals(1, ToolSurfaceFixture.count(servlet, "STABLE_ERROR_BODY\\s*="),
                "错误体必须一处定义（单点形制）");
        assertEquals(1, ToolSurfaceFixture.count(servlet, "LEAK_MARKERS\\s*="),
                "泄漏标记集必须一处定义");
        assertTrue(ToolSurfaceFixture.count(servlet, "STABLE_ERROR_BODY") >= 3,
                "稳定帧必须在定义之外被实际写出（否则收敛层形同虚设）");

        String cfg = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d72/mcp/McpServerTransportConfiguration.java");
        assertEquals(1, ToolSurfaceFixture.count(cfg, "new McpErrorBodySanitizingServlet\\("),
                "收敛 servlet 注册点必须唯一（禁第二处包裹）");
    }

    // ==== G6｜协议枚举与 stdio 张力 ====

    @Test
    @DisplayName("V5-G6 Spring AI ServerProtocol 枚举闭集为 SSE／STREAMABLE／STATELESS（无 STDIO）")
    void serverProtocolEnumHasNoStdio() {
        Class<?> enumClass;
        try {
            enumClass = Class.forName("org.springframework.ai.mcp.server.common.autoconfigure"
                    + ".properties.McpServerProperties$ServerProtocol");
        } catch (ClassNotFoundException e) {
            throw new AssertionError("ServerProtocol 类不在册（依赖漂移即冻结失效）", e);
        }
        List<String> names = new ArrayList<>();
        for (Object c : enumClass.getEnumConstants()) {
            names.add(((Enum<?>) c).name());
        }
        java.util.Collections.sort(names);
        assertEquals(List.of("SSE", "STATELESS", "STREAMABLE"), names,
                "协议枚举必须恰三值（javap 实测 mcp-server-common 1.1.8）");
        assertFalse(names.contains("STDIO"),
                "Spring AI 侧无 STDIO 协议值：stdio 臂只能走 SDK StdioServerTransportProvider"
                        + "（McpStdioServerMain 在册），该张力必须写进 ADR，不得当缺陷抹平");
    }

    // ==== G7｜结果映射面冻结 ====

    @Test
    @DisplayName("V5-G7 McpToolResultMapper 零 structuredContent／零 _meta（在册 Δ-D62-13 仍成立）")
    void mapperDoesNotEmitStructuredContent() {
        String src = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d72/mcp/McpToolResultMapper.java");
        assertEquals(0, ToolSurfaceFixture.count(src, "structuredContent"),
                "映射件不得出现 structuredContent（出现即改契约而未走授权）");
        assertEquals(0, ToolSurfaceFixture.count(src, "_meta"),
                "映射件不得出现 _meta 轴");
        assertTrue(src.contains("isError"), "isError 轴必须在册（错误语义唯一出口）");
    }

    // ==== G8｜工具面零第二套业务逻辑 ====

    @Test
    @DisplayName("V5-G8 工具面 11 件零数据访问／零业务包 import（资源与 prompt 面按设计豁免）")
    void toolPathHasNoSecondLogic() {
        List<String> violations = new ArrayList<>();
        for (String name : TOOL_PATH_FILES) {
            String src = ToolSurfaceFixture.readSource(
                    MCP_DIR.resolve(name).toString().replace('\\', '/'));
            for (String prefix : FORBIDDEN_IMPORT_PREFIXES) {
                if (src.contains(prefix)) {
                    violations.add(name + " -> " + prefix);
                }
            }
        }
        assertEquals(List.of(), violations, "工具面出现业务/数据访问 import 即为第二套逻辑的接线痕迹");
        assertEquals(11, TOOL_PATH_FILES.size(), "工具面子集枚数在册 11（与豁免 4 件合计＝冻结 15）");
    }

    // ==== G9｜装配 bean 名冻结 ====

    @Test
    @DisplayName("V5-G9 四个 bean 名逐字在册（改名即破坏交接与外部引用）")
    void beanNamesAreFrozen() {
        String serverCfg = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d72/mcp/McpServerTransportConfiguration.java");
        String clientCfg = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d72/mcp/McpClientBridgeConfiguration.java");
        assertTrue(serverCfg.contains("d72McpServletTransport"), "transport bean 名在册");
        assertTrue(serverCfg.contains("d72McpServletRegistration"), "registration bean 名在册");
        assertTrue(clientCfg.contains("d72McpSyncClient"), "client bean 名在册");
        assertTrue(clientCfg.contains("d72McpToolBundle"), "bundle bean 名在册");
        assertEquals(0, ToolSurfaceFixture.count(serverCfg + clientCfg, "d6[12]Mcp"),
                "装配处不得残留前代 bean 名（代次污染即冻结面破口）");
    }

    // ==== G10｜端点与身份键单源 ====

    @Test
    @DisplayName("V5-G10 端点常量与身份上下文键各自单源（三处双锁的源码侧一把）")
    void endpointAndAuthKeyAreSingleSourced() {
        assertEquals("/api/v1/mcp", McpServerTransportConfiguration.MCP_ENDPOINT);
        String serverCfg = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d72/mcp/McpServerTransportConfiguration.java");
        assertEquals(1, ToolSurfaceFixture.count(serverCfg, "\"/api/v1/mcp\""),
                "装配件内端点字面量必须恰一处");

        assertNotNull(McpAuthContextBridge.CTX_KEY, "传输上下文键必须在册");
        String filter = ToolSurfaceFixture.readSource(
                "src/main/java/com/zl/d72/access/AuthContextFilter.java");
        assertTrue(filter.contains("d72.auth.context"), "身份上下文 ThreadLocal 键名在册且带代次前缀");
        assertEquals(0, ToolSurfaceFixture.count(filter, "d6[12]\\.auth\\.context"),
                "身份键名不得残留前代代次");
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
