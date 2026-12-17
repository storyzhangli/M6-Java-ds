package com.zl.d64.mcp;

import com.zl.d64.tool.ToolSurfaceFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * V5-G/H 族｜代次卫生与行尾口径（阶段验收的"可交接性"面）。
 *
 * <p><b>为什么阶段验收代要专门钉卫生</b>：本仓 XX 骨架来自 XX-1 的机械改名，改名器只动
 * 标识符。本族把两类隐患都变成可机检事实：命中不清零可以（未授权），但<b>必须逐件在册</b>。</p>
 *
 * <p>DEC-12 乙新建的 {@code .gitattributes} 只声明分类型 eol，<b>刻意不写</b>
 * {@code * text=auto}——后者会让 git 在下次 checkout 时重规范化全部历史件，
 * 造成一次无法归因的巨量 diff。本族第四臂钉住这个取舍，防止后来者"顺手补全"。</p>
 */
@DisplayName("V5-G/H 族｜代次卫生与行尾口径")
class McpGenerationHygieneTest {

    /** main 树内 D61 异代的在册白名单（2026-12-16 现扫：20 处／9 件；未授权改动，仅登记）。 */
    private static final List<String> D61_MAIN_WHITELIST = List.of(
            "application.yml", "CatalogMcpToolSpecFactory.java", "EquipmentStatusMcpTool.java",
            "index.html", "knowledge.html", "McpErrorBodySanitizingServlet.java",
            "permission-side-effect-matrix.json", "templates.html", "tool-catalog.json");

    /** 本代已彻底清除的位点：这些件内 D61 命中必须为 0。 */
    private static final List<String> CLEANED = List.of(
            "src/main/resources/logback-spring.xml",
            "src/test/resources/application-tool.yml");

    @Test
    @DisplayName("G1 main 树 D61 残留必须逐件落在白名单内（异代扩散即红，命中数现算）")
    void mainTreeResidueIsWhitelisted() throws Exception {
        List<String> files = new ArrayList<>();
        int wordHits = 0;
        int totalHits = 0;
        try (var s = Files.walk(Paths.get("src", "main"))) {
            for (Path p : s.filter(Files::isRegularFile).toList()) {
                String n = p.toString().toLowerCase();
                if (!(n.endsWith(".java") || n.endsWith(".yml") || n.endsWith(".json")
                        || n.endsWith(".html") || n.endsWith(".xml") || n.endsWith(".sql"))) {
                    continue;
                }
                String text = Files.readString(p, StandardCharsets.UTF_8);
                // 两口径分列（同代测试件的教训：命中数必须给统计口径）
                int whole = ToolSurfaceFixture.count(text, "(?i)\\bd61\\b");
                int prefixed = ToolSurfaceFixture.count(text, "(?i)\\bd61(?=_)");
                wordHits += whole;
                totalHits += whole + prefixed;
                if (whole + prefixed > 0) {
                    files.add(p.getFileName().toString());
                }
            }
        }
        java.util.Set<String> actual = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        actual.addAll(files.stream().distinct().toList());
        java.util.Set<String> expected = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        expected.addAll(D61_MAIN_WHITELIST);
        assertEquals(expected, actual,
                "D61 残留件集合必须与在册白名单相等（现扫：独立词 " + wordHits + " 处，含键名前缀合计 "
                        + totalHits + " 处）");
        assertTrue(totalHits >= 1, "白名单非空则命中必须≥1（0 命中说明扫描根走错）");
        // 已清除位点哨兵：本代授权改掉的件绝不能再回退
        for (String rel : CLEANED) {
            String text = Files.readString(Paths.get(rel), StandardCharsets.UTF_8);
            assertEquals(0, ToolSurfaceFixture.count(text, "(?i)\\bd61\\b|(?i)\\bd61(?=_)"),
                    rel + " 的 D61 残留已随 DEC-04／DEC-05 清除，不得回退");
        }
    }

    @Test
    @DisplayName("G2 测试树不得跨代耦合代码位（前代包名／日志键／bean 名）")
    void previousGenerationCodeReferencesAreAbsent() throws Exception {
        List<String> violations = new ArrayList<>();
        int narrative = 0;
        try (var s = Files.walk(Paths.get("src", "test"))) {
            for (Path p : s.filter(Files::isRegularFile).toList()) {
                if (!p.toString().endsWith(".java")) {
                    continue;
                }
                // 元扫描自斥：本文件内含"com.zl.d62"等模式字面量，若不排除则判据自证失败
                // （mvn-15 首轮即命中自身 L101）。排除仅限本件自身，不放宽任何其它件。
                if ("McpGenerationHygieneTest.java".equals(p.getFileName().toString())) {
                    continue;
                }
                int lineNo = 0;
                for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                    lineNo++;
                    // 真危险＝跨代代码耦合：包名引用（跨模块编译死路）、前代日志键 d62_、
                    // 前代 bean／类名（d62Xxx）。前代目录名字面量（D62_MCP_NATIVE 等）属只读
                    // 对账路径，不构成代码耦合，故不在禁列（G8 臂自身即需要它）。
                    if (line.contains("com.zl.d62") || line.contains("d62_")
                            || java.util.regex.Pattern.compile("\\bd62[A-Z]").matcher(line).find()) {
                        violations.add(p.getFileName() + ":" + lineNo + " " + line.trim());
                    }
                    if (line.contains("D62") || line.contains("d62")) {
                        narrative++;
                    }
                }
            }
        }
        assertEquals(List.of(), violations,
                "测试树出现前代代码引用（跨模块编译／跨代日志键），叙述性提及不在此列");
        assertTrue(narrative >= 1,
                "测试树必须含前代编号叙述（Δ／DEF 溯源），0 命中说明本族判据失去参照");
    }

    @Test
    @DisplayName("G3 本代新建与改动件一律 LF＋UTF-8 无 BOM（行尾口径同仓同类前代件）")
    void touchedFilesAreCleanText() throws Exception {
        List<String> touched = List.of(
                "src/main/java/com/zl/d64/mcp/McpErrorBodySanitizingServlet.java",
                "src/main/java/com/zl/d64/mcp/McpServerTransportConfiguration.java",
                "src/main/java/com/zl/d64/mcp/EquipmentStatusMcpTool.java",
                "src/main/java/com/zl/d64/service/DeepSeekAiChatService.java",
                "src/main/java/com/zl/d64/access/AuthPrincipal.java",
                "src/main/java/com/zl/d64/access/AuthTokenHasher.java",
                "src/main/resources/application.yml",
                "src/main/resources/logback-spring.xml",
                "src/test/resources/application-tool.yml",
                "src/test/resources/application-mcpclient.yml",
                "src/test/resources/application-e2e.yml");
        List<String> bad = new ArrayList<>();
        for (String rel : touched) {
            byte[] b = Files.readAllBytes(Paths.get(rel));
            String t = new String(b, StandardCharsets.UTF_8);
            if (b.length >= 3 && b[0] == (byte) 0xEF && b[1] == (byte) 0xBB && b[2] == (byte) 0xBF) {
                bad.add(rel + " 有 BOM");
            }
            if (t.indexOf('\r') >= 0) {
                bad.add(rel + " 有 CR");
            }
        }
        assertEquals(List.of(), bad, "改动件行尾／编码不合规（11 件全量核）");
        // 测试树自证：本代新写与移植的测试件同口径
        List<String> testBad = new ArrayList<>();
        try (var s = Files.walk(Paths.get("src", "test", "java"))) {
            for (Path p : s.filter(f -> f.toString().endsWith(".java")).toList()) {
                byte[] b = Files.readAllBytes(p);
                if (b.length >= 3 && b[0] == (byte) 0xEF) {
                    testBad.add(p.getFileName() + " BOM");
                }
                if (new String(b, StandardCharsets.UTF_8).indexOf('\r') >= 0) {
                    testBad.add(p.getFileName() + " CR");
                }
            }
        }
        assertEquals(List.of(), testBad, "测试件行尾／编码不合规");
    }

    @Test
    @DisplayName("G4 .gitattributes 采分类型声明且不写 * text=auto（DEC-12 乙的取舍必须留痕）")
    void gitAttributesIsTypeScoped() throws Exception {
        Path ga = Paths.get("..", "..", ".gitattributes");
        assertTrue(Files.exists(ga), "DEC-12 乙授权新增的 .gitattributes 必须在仓根");
        List<String> lines = Files.readAllLines(ga, StandardCharsets.UTF_8);
        // 判据只看生效行：本文件第 3–4 行的纪律注释里就写着 "＊ text=auto" 的字样，
        // 连注释一起判会自证失败（mvn-13 首轮即为此假信号）。
        StringBuilder rules = new StringBuilder();
        for (String line : lines) {
            String t = line.trim();
            if (t.startsWith("#") || t.isEmpty()) {
                continue;
            }
            rules.append(t).append('\n');
        }
        String joined = rules.toString();
        assertFalse(joined.contains("* text=auto"),
                "禁写 * text=auto：会让 git 在下次 checkout 全量重规范化历史件（不可归因巨量 diff）");
        assertTrue(joined.contains("eol=lf"), "必须显式声明文本类 eol=lf");
        assertTrue(joined.contains(".cmd") && joined.contains("eol=crlf"),
                ".cmd 必须保 CRLF（Windows 批处理对 LF 敏感）");
        assertTrue(joined.contains("binary"), "二进制类必须显式声明，禁被文本转换破坏");
        assertFalse(String.join("\n", lines).contains("\r"), ".gitattributes 本体也必须 LF");
    }

    @Test
    @DisplayName("G5 账本与日志落点已随代次收口（tool profile 两键指 D64，logback 指 D64）")
    void runtimesLandOnCurrentGeneration() {
        String tool = ToolSurfaceFixture.readSource("src/test/resources/application-tool.yml");
        assertTrue(tool.contains("docs/temp_docs/D64/"),
                "tool profile 账本键必须指当代目录（DEC-05 乙），实=" + ledgerLines(tool));
        assertEquals(0, ToolSurfaceFixture.count(tool, "docs/temp_docs/D6[0-2]/"),
                "不得再指前代账本目录");
        String logback = ToolSurfaceFixture.readSource("src/main/resources/logback-spring.xml");
        assertTrue(logback.contains("logs/D64") || logback.contains("D64"),
                "logback 落点必须含当代代次名（DEC-04 乙）");
        assertFalse(logback.contains("logs/D61"), "logback 不得写前代日志目录");
    }

    @Test
    @DisplayName("G6 应用名已按 DEC-11 甲改为 D64_SpringAI（部署标识与文档同轴）")
    void applicationNameIsCurrentGeneration() {
        String yml = ToolSurfaceFixture.readSource("src/main/resources/application.yml");
        assertTrue(yml.contains("name: D64_SpringAI"), "spring.application.name 必须为在册值");
        assertEquals(0, ToolSurfaceFixture.count(yml, "D6[0-2]_SpringAI"), "不得残留前代应用名");
    }

    @Test
    @DisplayName("G7 帧留痕目录（若已生成）逐件 LF／无 BOM／可解析 JSON 或纯文本")
    void frameArtifactsAreCleanIfPresent() throws Exception {
        Path frames = Paths.get("..", "..", "docs", "evidence", "D64", "demo", "frames");
        // 非 boot 轨不产帧：用 assumption 记为 skip（＝报告里的 NOT RUN），不得静默当通过
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(frames),
                "帧目录未生成（boot 轨未跑），本臂按 NOT RUN 处理");
        List<String> bad = new ArrayList<>();
        for (Path p : Files.list(frames).filter(Files::isRegularFile).toList()) {
            byte[] b = Files.readAllBytes(p);
            String t = new String(b, StandardCharsets.UTF_8);
            if (b.length >= 3 && b[0] == (byte) 0xEF) {
                bad.add(p.getFileName() + " BOM");
            }
            if (t.indexOf('\r') >= 0) {
                bad.add(p.getFileName() + " CR");
            }
            if (p.toString().endsWith(".json") && b.length > 0) {
                try {
                    ToolSurfaceFixture.JSON.readTree(t);
                } catch (Exception e) {
                    bad.add(p.getFileName() + " 非合法 JSON");
                }
            }
            assertFalse(t.contains("MYSQL_PASSWORD") || t.contains("api-key: sk-"),
                    p.getFileName() + " 帧内不得出现口令变量名或模型 Key 形态");
            assertFalse(t.matches("(?s).*Bearer [0-9a-fA-F]{32,}.*"),
                    p.getFileName() + " 帧内不得回显真实凭据摘要");
        }
        assertEquals(List.of(), bad, "帧留痕件卫生不合规");
    }

    @Test
    @DisplayName("G8 前代模块零删除自证：D62 测试树 8 件仍在（本代只追加，未动前代）")
    void previousModuleIsUntouched() throws Exception {
        Path d62 = Paths.get("..", "..", "D62", "D62_MCP_NATIVE", "src", "test", "java");
        assertTrue(Files.isDirectory(d62), "前代测试树目录必须存在（阶段验收代禁删前代资产）");
        long count;
        try (var s = Files.walk(d62)) {
            count = s.filter(f -> f.toString().endsWith(".java")).count();
        }
        assertEquals(8, count, "D62 交付的测试件枚数在册 8（现扫对账，非引用旧数字）");
    }

    private static List<String> ledgerLines(String tool) {
        List<String> out = new ArrayList<>();
        for (String line : tool.split("\n")) {
            if (line.contains("ledger") || line.contains("record-path")) {
                out.add(line.trim());
            }
        }
        return out;
    }
}
