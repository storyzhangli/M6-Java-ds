package com.zl.d73.mcp;

import com.zl.d73.tool.ToolSurfaceFixture;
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

    /**
     * main 树内 D61 异代的在册白名单。
     *
     * <p><b>现扫口径（2026-12-17，DEC-04 甲 重锚）</b>：7 件／独立词 15 处＋键名前缀 1 处＝16 处。
     * 与 D63 在册的 9 件差在两枚退出，均为<b>本代授权改动</b>的结果而非遗漏：
     * ① {@code application.yml}——DEC-08 乙 已把 {@code D61_SYNC_}/{@code D61_FAULT_} 四枚 env 键
     *    与两处 {@code docs/temp_docs/D61/} 账本路径改指当代，改后该件 D61 命中 0（现扫复核，非引用旧数字）；
     * ② {@code McpErrorBodySanitizingServlet.java}——迁入本仓的骨架件本就 0 命中
     *    （mvn-01 基线即"在册 9 ≠ 实扫 8"红项的真实成因：白名单沿用了 D61 代的历史清单）。</p>
     *
     * <p>余下 7 件的残留是<b>未授权清理</b>的既有文案（历史 notes／证据锚点／静态页脚注），
     * 本代只登记不改动；件内命中逐件清单见
     * </p>
     */
    private static final List<String> D61_MAIN_WHITELIST = List.of(
            "CatalogMcpToolSpecFactory.java", "EquipmentStatusMcpTool.java",
            "index.html", "knowledge.html",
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
                "src/main/java/com/zl/d73/mcp/McpErrorBodySanitizingServlet.java",
                "src/main/java/com/zl/d73/mcp/McpServerTransportConfiguration.java",
                "src/main/java/com/zl/d73/mcp/EquipmentStatusMcpTool.java",
                "src/main/java/com/zl/d73/service/DeepSeekAiChatService.java",
                "src/main/java/com/zl/d73/access/AuthPrincipal.java",
                "src/main/java/com/zl/d73/access/AuthTokenHasher.java",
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
    @DisplayName("G5 账本与日志落点已随代次收口（tool profile 两键指 logback 指）")
    void runtimesLandOnCurrentGeneration() {
        String tool = ToolSurfaceFixture.readSource("src/test/resources/application-tool.yml");
        assertTrue(tool.contains("docs/temp_docs/D73/"),
                "tool profile 账本键必须指当代目录（DEC-05 乙），实=" + ledgerLines(tool));
        assertEquals(0, ToolSurfaceFixture.count(tool, "docs/temp_docs/D6[0-2]/"),
                "不得再指前代账本目录");
        String logback = ToolSurfaceFixture.readSource("src/main/resources/logback-spring.xml");
        assertTrue(logback.contains("logs/D73") || logback.contains("D73"),
                "logback 落点必须含当代代次名（DEC-04 乙）");
        assertFalse(logback.contains("logs/D61"), "logback 不得写前代日志目录");
    }

    @Test
    @DisplayName("G6 应用名已按 DEC-11 甲改为 D73_SpringAI（部署标识与文档同轴）")
    void applicationNameIsCurrentGeneration() {
        String yml = ToolSurfaceFixture.readSource("src/main/resources/application.yml");
        assertTrue(yml.contains("name: D73_SpringAI"), "spring.application.name 必须为在册值");
        assertEquals(0, ToolSurfaceFixture.count(yml, "D6[0-2]_SpringAI"), "不得残留前代应用名");
    }

    @Test
    @DisplayName("G7 帧留痕目录（若已生成）逐件 LF／无 BOM／可解析 JSON 或纯文本")
    void frameArtifactsAreCleanIfPresent() throws Exception {
        Path frames = Paths.get("..", "..", "docs", "evidence", "D73", "demo", "frames");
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

    /**
     * G8 拆两臂（DEC-05 甲）。
     *
     * <p><b>为什么要拆</b>：D63 代的 G8 断言"同仓前代目录仍在"，因为 D63 与 D62 同在
     * {@code M5-Java-ds}。本仓是 {@code M6-Java-ds}，骨架来自 {@code M5-Java-ds\D63} 的迁移，
     * 仓内<b>按设计不存在</b> D62/D63 模块目录——原断言在这里必然红，
     * 而红的是"路径不存在"这一环境事实，不是"前代被删"。硬改成 {@code assertTrue(false)}
     * 或删臂都不可接受，故：</p>
     * <ol>
     *   <li><b>正向臂（恒执行）</b>：本仓代际根与仓根<b>不得</b>出现前代代际目录副本——
     *       这条在本仓成立且有意义（防"整代夹带迁移"，与 D66 扫描件的 41 件真实差异清单同轴
     *       ＝1 件改名／30 件注释／10 件空白与 FQN 简写，零业务语义变更；该清单记的是 D65→D66
     *       一代的落件形制，作为历史事实保留，本代口径见下方 G8a 正文与 扫描件 v2）；</li>
     *   <li><b>零删除臂（跨仓才成立）</b>：以 {@link org.junit.jupiter.api.Assumptions} 显式
     *       记 NOT RUN，禁当通过。前代零删除的事实证据改由 git 侧承接：
     *       {@code verify/hygiene.md} 登记 M5 仓 D62/D63 目录的现扫件数
     *       与本窗口 git 只读（零 commit／零删除）两事实。</li>
     * </ol>
     */
    @Test
    @DisplayName("G8a 本仓无整代目录副本（正向断言，恒执行）")
    void currentRepoCarriesNoPreviousGenerationCopies() throws Exception {
        List<String> copies = new ArrayList<>();
        List<String> generations = new ArrayList<>();
        // 臂 1｜代际根（cwd/.. = D73）：凡 Dnn_* 模块目录且非本代 D73_*，即整代夹带副本。
        try (var s = Files.list(Paths.get(".."))) {
            for (Path p : s.toList()) {
                String n = p.getFileName().toString();
                if (Files.isDirectory(p) && java.util.regex.Pattern.matches("D\\d{2}_.*", n)
                        && !n.startsWith("D73_")) {
                    copies.add("../" + n);
                }
            }
        }
        // 臂 2｜仓根（cwd/../.. = M6-Java-ds）：枚举在册代际目录，判据是「恰为 D64＋D65＋D66＋D67＋D68＋D69＋D70＋D71＋D72＋D73」。
        // 在册事实纠偏（DEC-10，本代随在册代际更新；线级 §1.2 要求数字现算）：本仓根按设计存在九枚已 commit 的前代目录
        // ——D64「D64 项目迭代」／D65「D65 项目迭代 R1」／D66「D66 项目迭代 R1」
        // ／D67「D67 项目迭代 R2」／D68「D68 项目迭代 R1」／D69「D69 项目迭代 R1＋R2」
        // ／D70「D70 项目迭代 R1」／D71「D71 项目迭代」／D72「D72 项目迭代」（本代骨架的直接来源），D73 为本代。
        // 红项成因（现扫定性，非引用旧数字）：迁移脚本把本判据字面量里的上一代目录名 D72 一并替换成 D73，
        // 于是已 commit 且真实在册的 D72 从封闭集中丢失，D73 落仓即判红（基线四枚红项之一 R-1，
        // 见 logs/D73/D73-run-1-baseline-full.log 与 docs/temp_docs/D73/D73-scan-01-骨架基线与既有面.md §4）：
        // 红的是「判据未随在册代际更新」，不是「整代夹带」。判定仍是封闭集合——
        // D60~D63 一旦出现即红，禁止改成「包含即绿」，也禁止把枚数改少。
        try (var s = Files.list(Paths.get("..", ".."))) {
            for (Path p : s.toList()) {
                String n = p.getFileName().toString();
                if (Files.isDirectory(p) && java.util.regex.Pattern.matches("D\\d{2}", n)) {
                    generations.add(n);
                }
            }
        }
        java.util.Collections.sort(generations);
        assertEquals(List.of("D64", "D65", "D66", "D67", "D68", "D69", "D70", "D71", "D72", "D73"), generations,
                "本仓在册代际目录应恰为 [D64, D65, D66, D67, D68, D69, D70, D71, D72, D73]（D64～D72＝已 commit 的前代，"
                        + "D73＝本代；D60~D63 属跨仓迁移来源，按设计不得出现在 M6-Java-ds 内），实=" + generations);
        assertEquals(List.of(), copies,
                "代际根 D73 内不得出现非本代模块目录副本（本代迁移的落件面以 docs/temp_docs/D73/"
                        + "D73-scan-migration-diff-raw.txt 现算为准：src 树 D72＝735／D73＝735，路径归一后共有 734，"
                        + "独有各 1 件＝主类改名 D72SpringAiApplication→D73SpringAiApplication；内容归一后语义等价 686 件，"
                        + "仅 import 面 39 件，仅代际引用注释 2 件，其余 7 件已逐件定性（FQN 简写 2 件、"
                        + "用例号代际前缀剥离 D72-Rnn→Rnn 及校验正则同步 4 件、本代 DEC-10 授权修正 1 件），"
                        + "零业务语义新增），实=" + copies);
    }
    @Test
    @DisplayName("G8b 前代模块零删除自证（跨仓路径；本仓不存在则 NOT RUN，禁当通过）")
    void previousModuleIsUntouched() throws Exception {
        Path d62 = Paths.get("..", "..", "D62", "D62_MCP_NATIVE", "src", "test", "java");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(d62),
                "M6-Java-ds 内不存在 D62 模块（本仓骨架来自 M5-Java-ds\\D63 迁移）："
                        + "本臂 NOT RUN，前代零删除证据见 verify/hygiene.md");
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
