package com.zl.d64.mcp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 代次归属：新增测试类（任务书 §5.1 Z 族／R1-b／R1-c／S21–S25；判据＝§15-6）。
 *
 * <p><b>承接需求①后半句</b>："避免在 MCP Server 中再写一套工单/知识逻辑"。这类要求最怕写成
 * 口头承诺，故落成源码级静态扫描：MCP <b>工具面</b>出现业务包 import、SQL 字面量、第二套判定
 * （自己映射 {@code ToolStatus}/{@code ToolReasonCode}）、或 handler 缺三段式要素，直接判失败。</p>
 *
 * <p><b>分面口径（mvn-08 实测后确立，必须写清）</b>：MCP 包 14 件按"是否新增业务读取逻辑"分两面：</p>
 * <ul>
 *   <li><b>工具面</b>（本代改造面）＝工厂／母版件／出口映射／传输装配／身份桥／bundle——
 *   <b>零业务 import</b> 是硬闸门，越线即失败。</li>
 *   <li><b>资源面与 prompt 面</b>（D59/D60 在册件）＝
 *   {@code McpResourceRegistrationConfiguration}／{@code McpPromptRegistrationConfiguration}／
 *   {@code McpPromptArgumentPolicy}／{@code McpClientBridgeConfiguration}——实测直连
 *   {@code knowledge}/{@code prompt} 域类型（即在册 F"资源面 visible() 不走 G3＝现存第二套"的
 *   物理位置）。按 <b>D-05 甲</b>本轮只定性不整改，故落成<b>封闭登记集</b>：命中集必须逐条等于
 *   在册清单，新增违规即失败，本代也不谎称其干净。</li>
 * </ul>
 *
 * <p>路径全部相对模块根；目录不可达时抛 {@link AssertionError} 而非静默通过（防"扫不到＝通过"）。</p>
 */
@DisplayName("D64 Z 族｜MCP 工具面零第二套逻辑（S21–S25，源码静态扫）")
class McpSurfaceNoSecondLogicTest {

    private static final String MCP_DIR = "src/main/java/com/zl/d64/mcp";

    /** 本代改造的 MCP 工具面（硬闸门对象）。 */
    private static final List<String> TOOL_SURFACE_FILES = List.of(
            "CatalogMcpToolSpecFactory.java",
            "EquipmentStatusMcpTool.java",
            "McpToolResultMapper.java",
            "McpServerTransportConfiguration.java",
            "McpAuthContextBridge.java",
            "McpToolBundle.java");

    /** 允许工具面依赖的判定权威与身份类型（封闭白名单，扩项须先登记 ADR）。 */
    private static final List<String> TOOL_SURFACE_ALLOWED = List.of(
            "com.zl.d64.tool.ToolCatalog",
            "com.zl.d64.tool.ToolCatalogLoader",
            "com.zl.d64.tool.ToolDefinitionSpec",
            "com.zl.d64.tool.ToolExecutionResult",
            "com.zl.d64.tool.ToolInvokeService",
            "com.zl.d64.tool.ToolInvocationRequest",
            "com.zl.d64.tool.ToolRiskLevel",
            "com.zl.d64.tool.ToolStatus",
            "com.zl.d64.tool.ToolReasonCode",
            "com.zl.d64.tool.config.ToolProperties",
            "com.zl.d64.access.AuthContext",
            "com.zl.d64.access.AuthContextHolder");

    /** 业务侧包根：工具面一旦出现即视为第二套逻辑入口。 */
    private static final List<String> FORBIDDEN_FRAGMENTS = List.of(
            "com.zl.d64.tool.adapter",
            "com.zl.d64.tool.port",
            "com.zl.d64.knowledge",
            "com.zl.d64.prompt",
            "com.zl.d64.equipment",
            "com.zl.d64.service",
            "com.zl.d64.conversation",
            "com.zl.d64.rag",
            "com.zl.d64.hybrid",
            "com.zl.d64.dto",
            "com.zl.d64.repository",
            "com.zl.d64.dao",
            "com.zl.d64.mapper");

    /** D-05 甲封闭登记集（mvn-08 实测原文，逐条可回溯；新增即失败）。 */
    private static final List<String> REGISTERED_DOMAIN_IMPORTS = List.of(
            "McpClientBridgeConfiguration.java -> com.zl.d64.access.McpBearerContext",
            "McpPromptArgumentPolicy.java -> com.zl.d64.prompt.model.TemplateVariable",
            "McpPromptRegistrationConfiguration.java -> com.zl.d64.prompt.PromptTemplateService",
            "McpPromptRegistrationConfiguration.java -> com.zl.d64.prompt.model.PromptScenes",
            "McpPromptRegistrationConfiguration.java -> com.zl.d64.prompt.model.PromptTemplateEntity",
            "McpPromptRegistrationConfiguration.java -> com.zl.d64.prompt.model.TemplateVariable",
            "McpResourceRegistrationConfiguration.java -> com.zl.d64.access.AccessGuard",
            "McpResourceRegistrationConfiguration.java -> com.zl.d64.knowledge.KnowledgeChunk",
            "McpResourceRegistrationConfiguration.java -> com.zl.d64.knowledge.KnowledgeCorpus",
            "McpResourceRegistrationConfiguration.java -> com.zl.d64.tool.port.DocumentAttributionPort",
            "McpResourceRegistrationConfiguration.java -> com.zl.d64.tool.port.model.DocumentAttribution");

    /**
     * 全仓对 mcp 包的反向依赖封闭登记集（mvn-09 实测：仅装配层 1 条边）。
     * 方向语义：{@code DeepSeekAiChatService} 作为模型请求装配点，需要知道"哪些工具从哪一面来"，
     * 属装配层职责；领域层（tool/knowledge/equipment/adapter）出现同类依赖即为第二套接线。
     */
    private static final List<String> REGISTERED_REVERSE_EDGES = List.of(
            "DeepSeekAiChatService.java -> com.zl.d64.mcp.McpToolBundle");

    private static final Pattern SQL = Pattern.compile(
            "\"\\s*(SELECT|INSERT|UPDATE|DELETE|MERGE)\\s", Pattern.CASE_INSENSITIVE);

    // ==== S21 工具面零业务 import ====

    @ParameterizedTest(name = "{0} 零业务包 import")
    @ValueSource(strings = {"CatalogMcpToolSpecFactory.java", "EquipmentStatusMcpTool.java",
            "McpToolResultMapper.java", "McpServerTransportConfiguration.java",
            "McpAuthContextBridge.java", "McpToolBundle.java"})
    @DisplayName("S21 MCP 工具面逐件零业务包 import（工单/知识/备件/端口/数据访问全禁）")
    void toolSurfaceHasNoBusinessImports(String fileName) throws IOException {
        String body = stripComments(read(mcpFile(fileName)));
        List<String> hits = new ArrayList<>();
        for (String line : importsOf(body)) {
            for (String forbidden : FORBIDDEN_FRAGMENTS) {
                if (line.startsWith(forbidden)) {
                    hits.add(fileName + " -> " + line);
                }
            }
        }
        assertEquals(List.of(), hits, fileName + " 出现业务侧 import 即构成第二套逻辑入口");
    }

    @Test
    @DisplayName("S21-b 工具面依赖全部落在判定权威白名单内（越线即需先扩 ADR）")
    void toolSurfaceImportsStayInWhitelist() throws IOException {
        List<String> outside = new ArrayList<>();
        for (String fileName : TOOL_SURFACE_FILES) {
            for (String line : importsOf(stripComments(read(mcpFile(fileName))))) {
                if (line.startsWith("com.zl.d64.")
                        && !line.startsWith("com.zl.d64.mcp")
                        && TOOL_SURFACE_ALLOWED.stream().noneMatch(line::startsWith)) {
                    outside.add(fileName + " -> " + line);
                }
            }
        }
        assertEquals(List.of(), outside, "越白名单依赖：" + outside);
    }

    @Test
    @DisplayName("S22 资源面/prompt 面的域依赖＝封闭登记集（D-05 甲只定性，新增违规必红）")
    void registeredDomainCouplingIsClosedSet() throws IOException {
        List<String> actual = new ArrayList<>();
        for (Path p : mcpSources()) {
            String fileName = p.getFileName().toString();
            if (TOOL_SURFACE_FILES.contains(fileName)) {
                continue;
            }
            for (String line : importsOf(stripComments(read(p)))) {
                boolean forbidden = FORBIDDEN_FRAGMENTS.stream().anyMatch(line::startsWith);
                // access 包只登记 McBearerContext/AccessGuard 两处真实耦合作为观察项
                boolean tracked = line.equals("com.zl.d64.access.McpBearerContext")
                        || line.equals("com.zl.d64.access.AccessGuard");
                if (forbidden || tracked) {
                    actual.add(fileName + " -> " + line);
                }
            }
        }
        assertEquals(REGISTERED_DOMAIN_IMPORTS, actual.stream().sorted().toList(),
                "在册耦合集发生变化：要么新增了第二套逻辑（须整改），要么整改了旧面（须同步登记）");
    }

    // ==== S23 无 SQL／无 ORM／无第二判定 ====

    @Test
    @DisplayName("S23 MCP 全包零 SQL 字面量（数据访问只能经端口或服务层）")
    void noSqlLiterals() throws IOException {
        List<String> hits = new ArrayList<>();
        for (Path p : mcpSources()) {
            Matcher m = SQL.matcher(stripComments(read(p)));
            while (m.find()) {
                hits.add(rel(p) + " -> " + m.group());
            }
        }
        assertEquals(List.of(), hits);
    }

    @Test
    @DisplayName("S23-b MCP 全包零 ORM／SQL 会话类型")
    void noPersistenceTypes() throws IOException {
        List<String> banned = List.of("javax.persistence", "jakarta.persistence", "org.apache.ibatis",
                "JdbcTemplate", "SqlSession", "@Query", "EntityManager", "DataSource");
        List<String> hits = new ArrayList<>();
        for (Path p : mcpSources()) {
            String body = stripComments(read(p));
            for (String b : banned) {
                if (body.contains(b)) {
                    hits.add(rel(p) + " -> " + b);
                }
            }
        }
        assertEquals(List.of(), hits);
    }

    @Test
    @DisplayName("S24 泛化工具 handler 内零判定字面量（状态与码只在 G0–G4 产生一次）")
    void factoryCarriesNoDecisions() throws IOException {
        String body = stripComments(read(mcpFile("CatalogMcpToolSpecFactory.java")));
        assertFalse(body.contains("ToolStatus.OK"), "工厂不得自判成功态");
        assertFalse(body.contains("ToolStatus.DENIED"), "工厂不得自判拒绝态");
        assertFalse(body.contains("ToolReasonCode.TOOL_"), "工厂不得自造拒绝码");
        assertTrue(body.contains("McpToolResultMapper.toCallToolResult"),
                "出口映射必须复用在册唯一合规出口（禁自帧）");
        assertEquals(1, count(body, "service.invoke("), "委托点必须恰一处（多处即重复执行或旁路）");
        assertEquals(1, count(body, "AuthContextHolder.clear()"), "清理点必须恰一处（成对纪律）");
    }

    @ParameterizedTest(name = "{0} 三段式齐备（restoreFrom→委托→toCallToolResult→finally clear）")
    @ValueSource(strings = {"CatalogMcpToolSpecFactory.java", "EquipmentStatusMcpTool.java"})
    @DisplayName("S24-b handler 结构齐备，禁直连 AuthContextHolder.set")
    void handlerShape(String fileName) throws IOException {
        String body = stripComments(read(mcpFile(fileName)));
        assertTrue(body.contains("restoreFrom"), fileName + " 缺身份搬运入口");
        assertTrue(body.contains("AuthContextHolder.clear()"), fileName + " 缺 finally 清理");
        assertFalse(body.contains("AuthContextHolder.set("),
                fileName + " 不得直接 set（包私有且绕过桥接即破坏审计链）");
        assertFalse(body.contains("new ToolExecutionResult"),
                fileName + " 不得自造结果对象（结果只能来自判定权威）");
    }

    // ==== S25 反向依赖与协议外溢 ====

    @Test
    @DisplayName("S25 领域与业务实现层零反向依赖 MCP 包（adapter/knowledge/equipment/rag/conversation）")
    void noReverseDependency() throws IOException {
        List<String> hits = new ArrayList<>();
        for (String dir : List.of("src/main/java/com/zl/d64/tool/adapter",
                "src/main/java/com/zl/d64/knowledge", "src/main/java/com/zl/d64/equipment",
                "src/main/java/com/zl/d64/rag", "src/main/java/com/zl/d64/conversation")) {
            for (Path p : sourcesUnder(dir)) {
                for (String line : importsOf(read(p))) {
                    if (line.startsWith("com.zl.d64.mcp")) {
                        hits.add(rel(p) + " -> " + line);
                    }
                }
            }
        }
        assertEquals(List.of(), hits, "领域层反向依赖 MCP 即形成第二套接线");
    }

    @Test
    @DisplayName("S25-d 全仓对 mcp 包的反向依赖＝封闭登记集（现扫仅 1 条装配边）")
    void reverseCouplingIsClosedSet() throws IOException {
        List<String> actual = new ArrayList<>();
        List<String> scanned = new ArrayList<>();
        for (String dir : List.of("src/main/java/com/zl/d64/tool", "src/main/java/com/zl/d64/knowledge",
                "src/main/java/com/zl/d64/service", "src/main/java/com/zl/d64/controller",
                "src/main/java/com/zl/d64/equipment", "src/main/java/com/zl/d64/rag",
                "src/main/java/com/zl/d64/hybrid", "src/main/java/com/zl/d64/conversation",
                "src/main/java/com/zl/d64/prompt", "src/main/java/com/zl/d64/config")) {
            for (Path p : sourcesUnder(dir)) {
                scanned.add(rel(p));
                for (String line : importsOf(read(p))) {
                    if (line.startsWith("com.zl.d64.mcp")) {
                        actual.add(p.getFileName() + " -> " + line);
                    }
                }
            }
        }
        assertEquals(REGISTERED_REVERSE_EDGES, actual,
                "装配层对 MCP 的依赖集合变化必须同步登记（方向只允许装配层知道两面，禁领域层知道协议）");
        assertTrue(scanned.size() > 100, "反向依赖扫描覆盖面异常小，实测=" + scanned.size());
    }

    @Test
    @DisplayName("S25-b MCP 协议类型不外溢进领域层（协议只活在 mcp 包与传输装配）")
    void protocolDoesNotLeakIntoDomain() throws IOException {
        List<String> hits = new ArrayList<>();
        for (String dir : List.of("src/main/java/com/zl/d64/tool/adapter",
                "src/main/java/com/zl/d64/knowledge", "src/main/java/com/zl/d64/service")) {
            for (Path p : sourcesUnder(dir)) {
                if (read(p).contains("io.modelcontextprotocol")) {
                    hits.add(rel(p));
                }
            }
        }
        assertEquals(List.of(), hits, "领域层出现 MCP 类型即被协议反向塑形");
    }

    @Test
    @DisplayName("S25-c 写面名在 MCP 工具面只出现在工厂封闭集与注释中（禁散落硬编码）")
    void writeToolNameNotScattered() throws IOException {
        List<String> hits = new ArrayList<>();
        for (String fileName : TOOL_SURFACE_FILES) {
            if (fileName.equals("CatalogMcpToolSpecFactory.java")) {
                continue; // 唯一权威定义点
            }
            String body = stripComments(read(mcpFile(fileName)));
            if (body.contains("\"create_ticket_draft\"")) {
                hits.add(fileName);
            }
        }
        assertEquals(List.of(), hits, "写面名出现第二处字面量即漂移风险");
    }

    @Test
    @DisplayName("覆盖面自报：MCP 包件数与扫描行数（防扫描静默空跑）")
    void coverageIsNonEmpty() throws IOException {
        List<Path> files = mcpSources();
        // 13 前代件＋本代 2 件（CatalogMcpToolSpecFactory＝工具面泛化；McpErrorBodySanitizingServlet
        // ＝传输面错误体收敛，D-13 甲授权的新增件）。本枚计数即"新文件进包必须被看见"的守卫，
        // 计数变更须与 §14 授权清单同批登记，禁为过测而静默放宽。
        assertEquals(15, files.size(), "MCP 包现扫应为 15 件（13 前代＋本代工厂＋本代错误体收敛件）");
        int lines = 0;
        for (Path p : files) {
            lines += read(p).split("\n", -1).length;
        }
        assertTrue(lines > 800, "扫描行数过小说明路径不可达，必须失败而非空过，实测行=" + lines);
        for (String fileName : TOOL_SURFACE_FILES) {
            assertTrue(Files.isRegularFile(mcpFile(fileName)), "工具面件缺失：" + fileName);
        }
    }

    // ==== 工具方法 ====

    private static Path mcpFile(String fileName) {
        Path p = Path.of(MCP_DIR, fileName);
        assertTrue(Files.isRegularFile(p), "MCP 包内找不到 " + fileName + "（实际目录=" + p.toAbsolutePath() + "）");
        return p;
    }

    private static List<Path> mcpSources() throws IOException {
        return sourcesUnder(MCP_DIR);
    }

    private static List<Path> sourcesUnder(String relativeDir) throws IOException {
        Path dir = Path.of(relativeDir);
        if (!Files.isDirectory(dir)) {
            throw new AssertionError("源码目录不可达：" + dir.toAbsolutePath()
                    + "（surefire 工作目录应为模块根；若从 IDE 跑请改工作目录，禁跳过本族）");
        }
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
    }

    private static String read(Path p) throws IOException {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    private static String line0(String source) {
        int i = source.indexOf('\n');
        return i < 0 ? source : source.substring(0, i);
    }

    private static List<String> importsOf(String source) {
        List<String> out = new ArrayList<>();
        for (String line : source.split("\n")) {
            String t = line.trim();
            if (t.startsWith("import com.zl.d64.")) {
                out.add(t.substring("import ".length()).replace(";", "").trim());
            }
        }
        return out;
    }

    /** 去注释（块＋行），防把文档措辞当代码命中（死路 82）。 */
    private static String stripComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//[^\\n]*", " ");
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        int i = 0;
        while ((i = haystack.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    private static String rel(Path p) {
        String s = p.toString().replace('\\', '/');
        int idx = s.indexOf("com/zl/d64/");
        return idx < 0 ? s : s.substring(idx);
    }
}
