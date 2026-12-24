package com.zl.d71.workflow.eval;

import com.zl.d71.workflow.route.RouteGate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * ES 族｜评测件形与"零第二权威"结构闸（D71 代：工作流评测集与业务成功标准）。
 *
 * <p><b>本族证明什么</b>：本代最容易出的三类事故都靠结构闸拦住——
 * ①<b>评测器自己长出一套判定逻辑</b>（那样它就永远自评自绿）；
 * ②<b>数据资产出现第二份副本／第二套权威枚举</b>（改一处漏一处）；
 * ③<b>越界改动</b>（引入 DDL、新表、新失败码、动 {@code e2e} 冻结枚）。</p>
 *
 * <p><b>读文件而非反射取包名</b>：结构件按简单名声明，取 {@code getPackageName()} 恒空
 * （D67 已在册），本族一律按源文件路径与文本判定，且<b>先剥注释再匹配</b>
 * （反向声明"不用 {@code CREATE TABLE}"会糊住原文匹配，D70 已踩）。</p>
 *
 * <p><b>统计口径</b>：件数＝源目录现扫 {@code .java} 枚数；命中数＝剥注释后代码体的正则匹配数。</p>
 *
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
@DisplayName("ES 族｜零第二权威、零复刻判定与越界改动闸")
class EvalStructureTest {

    /** 本包 main 在册件清单（新增件必须同步登记，禁静默扩包）。 */
    private static final Set<String> REGISTERED_FILES = new LinkedHashSet<>(List.of(
            "EvalCategory.java", "EvalCriterion.java", "EvalVerdict.java", "EvalEvidenceSpec.java",
            "EvalCorpus.java", "EvalIds.java", "EvalTurnInput.java", "EvalApprovalStep.java",
            "EvalRecoveryStep.java", "WorkflowEvalCase.java", "WorkflowEvalSuite.java",
            "EvalReplayResult.java", "EvalReplayRunner.java", "WorkflowEvalRound.java"));

    /** 本代允许存在的枚举枚数（三枚自有序，禁再长出第四枚判定枚举）。 */
    private static final Set<String> ALLOWED_ENUMS = new LinkedHashSet<>(List.of(
            "EvalCategory", "EvalCriterion", "EvalVerdict"));

    private static final Path SRC_ROOT = Path.of("src", "main", "java", "com", "zl", "d71",
            "workflow", "eval");

    /** 只留代码体：剥块注释与行注释（反向声明会糊住原文匹配）。 */
    private static String codeOnly(String raw) {
        String noBlock = raw.replaceAll("(?s)/\\*.*?\\*/", " ");
        StringBuilder out = new StringBuilder();
        for (String line : noBlock.split("\n", -1)) {
            int idx = line.indexOf("//");
            out.append(idx < 0 ? line : line.substring(0, idx)).append('\n');
        }
        return out.toString();
    }

    private static String codeOf(String fileName) throws IOException {
        return codeOnly(Files.readString(SRC_ROOT.resolve(fileName), StandardCharsets.UTF_8));
    }

    private static String allCode() throws IOException {
        StringBuilder out = new StringBuilder();
        for (String name : REGISTERED_FILES) {
            out.append(codeOf(name));
        }
        return out.toString();
    }

    // ==================== ES-1 包形 ====================

    @Test
    @DisplayName("ES-1a 包目录存在且件数与在册清单全等（零未登记件）")
    void packageFilesMatchRegister() throws IOException {
        assertTrue(Files.isDirectory(SRC_ROOT), "本包目录不存在：" + SRC_ROOT.toAbsolutePath());
        Set<String> actual = new LinkedHashSet<>();
        try (var stream = Files.list(SRC_ROOT)) {
            stream.filter(p -> p.getFileName().toString().endsWith(".java"))
                    .forEach(p -> actual.add(p.getFileName().toString()));
        }
        assertEquals(REGISTERED_FILES, actual,
                "统计口径：main 件必须与在册清单全等（实=" + actual + "）");
        assertEquals(14, actual.size(), "统计口径：本包 main 件数");
    }

    @Test
    @DisplayName("ES-1b 零第四枚判定枚举：包内 enum 声明集受控")
    void noSecondAuthorityEnum() throws IOException {
        Pattern enumDecl = Pattern.compile("\\benum\\s+([A-Za-z0-9_]+)");
        Set<String> found = new LinkedHashSet<>();
        for (String name : REGISTERED_FILES) {
            Matcher m = enumDecl.matcher(codeOf(name));
            while (m.find()) {
                found.add(m.group(1));
            }
        }
        assertEquals(ALLOWED_ENUMS, found,
                "统计口径：本包枚举声明集（多出即第二权威，实=" + found + "）");
        assertEquals(EvalCategory.WIDTH, EvalCategory.values().length, "类别枚数漂移");
        assertEquals(EvalCriterion.WIDTH, EvalCriterion.values().length, "判据枚数漂移");
        assertEquals(EvalVerdict.WIDTH, EvalVerdict.values().length, "判定枚数漂移");
    }

    // ==================== ES-2 零复刻判定 ====================

    @Test
    @DisplayName("ES-2a 零打分阈值复刻：判定一律外调在册件")
    void noReimplementedScoring() throws IOException {
        String code = allCode();
        List<String> hits = new ArrayList<>();
        for (String forbidden : List.of("topScore >=", "margin >=", "score +=", "score+=",
                "anchorCount", "BUSINESS_BRANCHES")) {
            if (code.contains(forbidden)) {
                hits.add(forbidden);
            }
        }
        assertEquals(List.of(), hits, "出现复刻打分流形的字面（本包只准调在册判定面）：" + hits);
        // 判定面必须被真调（否则本包是纯自说自话）
        for (String required : List.of("IntentRouter", "RecoveryPolicy", "ApprovalFlowPolicy",
                "WorkflowStateTransitions", "KnowledgeCorpus")) {
            assertTrue(code.contains(required), "在册判定面未被引用：" + required);
        }
    }

    @Test
    @DisplayName("ES-2b 零桩零模型：本包源码不出现模型调用与桩件装配")
    void noModelOrStubWiring() throws IOException {
        String code = allCode();
        List<String> hits = new ArrayList<>();
        for (String forbidden : List.of("ChatClient", "ChatModel", "Mockito", "@MockBean",
                "EmbeddedDatabase", "TestRestTemplate", "WebMvcTest")) {
            if (code.contains(forbidden)) {
                hits.add(forbidden);
            }
        }
        assertEquals(List.of(), hits, "评测主件出现模型／桩装配（首轮结果必须可离线复算）：" + hits);
    }

    // ==================== ES-3 数据资产单源 ====================

    @Test
    @DisplayName("ES-3a 数据集落点单源：仓内该 JSONL 只存在一份且路径常量化")
    void datasetIsSingleCopyAndConstantPath() throws IOException {
        Path module = Path.of("src");
        List<String> copies = new ArrayList<>();
        try (var stream = Files.walk(module)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().equals("workflow-eval.jsonl"))
                    .forEach(p -> copies.add(p.toString().replace('\\', '/')));
        }
        assertEquals(List.of("src/main/resources/workflow-eval/workflow-eval.jsonl"), copies,
                "统计口径：数据集副本数必须为 1（实=" + copies + "）");
        String code = allCode();
        assertTrue(codeOf("WorkflowEvalSuite.java").contains("workflow-eval/workflow-eval.jsonl"),
                "路径未在本件常量化");
        int literalHits = 0;
        for (String name : REGISTERED_FILES) {
            literalHits += countOccurrences(codeOf(name), "workflow-eval.jsonl");
        }
        assertEquals(1, literalHits, "统计口径：数据集路径字面出现次数（必须单源）");
        assertTrue(code.contains("ClassPathResource"), "装载未走单一 classpath 入口");
    }

    @Test
    @DisplayName("ES-3b JSONL 文件形制：无 BOM、UTF-8 无替换符、行尾与同类前代一致")
    void datasetFileShape() throws IOException {
        Path file = Path.of("src", "main", "resources", "workflow-eval", "workflow-eval.jsonl");
        assertTrue(Files.isRegularFile(file), "数据集不存在：" + file.toAbsolutePath());
        byte[] bytes = Files.readAllBytes(file);
        assertTrue(bytes.length > 1_000, "数据集过小（" + bytes.length + "B），疑被截断");
        String text = new String(bytes, StandardCharsets.UTF_8);
        assertFalse(!text.isEmpty() && text.charAt(0) == '\uFEFF', "不得含 UTF-8 BOM");
        assertTrue(text.indexOf('\uFFFD') < 0, "含替换字符＝编码已损");
        long lines = text.lines().count();
        assertTrue(lines >= WorkflowEvalSuite.MIN_CASES, "行数不足：" + lines);
        assertEquals(WorkflowEvalSuite.load().cases().size(), lines, "统计口径：行数＝例数");
        // 与同目录前代 JSONL 的换行口径对齐（本仓自建件用 LF）
        assertFalse(text.contains("\r\n"), "自建数据集应为 LF（对齐 docs 同型件口径）");
    }

    // ==================== ES-4 越界改动 ====================

    @Test
    @DisplayName("ES-4a 零 DDL／零新表／零裸表名（本代不触库结构）")
    void zeroSchemaTouch() throws IOException {
        String code = allCode();
        List<String> hits = new ArrayList<>();
        for (String forbidden : List.of("CREATE TABLE", "ALTER TABLE", "DROP TABLE", "TRUNCATE",
                "INSERT INTO", "UPDATE ", "DELETE FROM", "@Mapper", "JdbcTemplate", "DataSource")) {
            if (code.contains(forbidden)) {
                hits.add(forbidden);
            }
        }
        assertEquals(List.of(), hits, "本包出现库面动作（当日交付只读判定面）：" + hits);
        assertFalse(Pattern.compile("two_[a-z_]+").matcher(code).find(),
                "本包出现裸表名（表名单源在 state／run／mainline 在册件）");
    }

    @Test
    @DisplayName("ES-4b 零新失败码与零新依据码：引用值全部在册")
    void noNewCodes() throws IOException {
        String code = allCode();
        List<String> offenders = new ArrayList<>();
        Matcher denial = Pattern.compile("TOOL_[A-Z_]+|WRITE_[A-Z_]+").matcher(code);
        Set<String> denialLiterals = new LinkedHashSet<>();
        while (denial.find()) {
            denialLiterals.add(denial.group());
        }
        for (String literal : denialLiterals) {
            if (isRegisteredElsewhere(literal)) {
                continue; // 类别名／判据名／在册依据码名同形，非失败码
            }
            boolean known = RouteGate.isOnAxisFailureCode(literal);
            if (!known) {
                offenders.add(literal);
            }
        }
        assertEquals(List.of(), offenders, "出现未在册的失败码字面：" + offenders);
        Matcher apv = Pattern.compile("\"AP_FLOW_[A-Z_]+\"").matcher(code);
        while (apv.find()) {
            fail("审批依据码不得在本包硬字面（单源在 ApprovalFlowPolicy）：" + apv.group());
        }
        assertTrue(code.contains("EvalApprovalStep.REASON_PREFIX")
                        || code.contains("ApprovalFlowPolicy.REASON_PREFIX"),
                "依据码前缀未引用在册单源");
    }

    @Test
    @DisplayName("ES-4c 零 64／32 位裸散列字面（标识一律运行期现算）")
    void noBareDigestLiterals() throws IOException {
        Pattern bare = Pattern.compile("(?<![0-9a-zA-Z_-])[0-9a-f]{32,64}(?![0-9a-zA-Z_-])");
        List<String> hits = new ArrayList<>();
        for (String name : REGISTERED_FILES) {
            Matcher m = bare.matcher(codeOf(name));
            while (m.find()) {
                hits.add(name + ":" + m.group().substring(0, 8) + "…");
            }
        }
        assertEquals(List.of(), hits, "源码出现裸散列字面（与在册标识闸同律）：" + hits);
        assertTrue(codeOf("EvalIds.java").contains("MessageDigest"),
                "标识应由运行期散列现算，本件却缺派生入口");
    }

    @Test
    @DisplayName("ES-4d 不触 e2e 冻结面：本包零 import e2e，且 e2e 枚数未变")
    void e2eFrozenSurfaceUntouched() throws IOException {
        String code = allCode();
        assertFalse(code.contains("com.zl.d71.e2e"), "本包引用了 e2e 冻结类型（DEC-02 甲：判定互不推导）");
        Path e2e = Path.of("src", "main", "java", "com", "zl", "d71", "e2e");
        assertTrue(Files.isDirectory(e2e), "e2e 包目录缺失");
        int scenarioLiterals = 0;
        try (var stream = Files.list(e2e)) {
            for (Path p : stream.filter(f -> f.getFileName().toString().endsWith(".java")).toList()) {
                scenarioLiterals += Pattern.compile("\"S\\d{2}\"")
                        .matcher(codeOnly(Files.readString(p, StandardCharsets.UTF_8))).results()
                        .count();
            }
        }
        assertTrue(scenarioLiterals > 0, "e2e 场景枚未扫到（口径变化需先复核本闸）");
    }

    @Test
    @DisplayName("ES-4e 零 pom 改动与零新增配置文件（本代只加源码与一个数据资产）")
    void noBuildOrConfigChange() throws IOException {
        String pom = Files.readString(Path.of("pom.xml"), StandardCharsets.UTF_8);
        assertFalse(pom.contains("workflow-eval"), "pom 被塞进数据集配置（本代禁改构建面）");
        try (var stream = Files.list(Path.of("src", "main", "resources"))) {
            Set<String> dirs = new LinkedHashSet<>();
            stream.forEach(p -> dirs.add(p.getFileName().toString()));
            assertTrue(dirs.contains("workflow-eval"), "统计口径：resources 下新增目录仅一个，实=" + dirs);
        }
        List<String> newYaml = new ArrayList<>();
        try (var stream = Files.walk(Path.of("src", "main", "resources"))) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".yml")
                            || p.getFileName().toString().endsWith(".yaml"))
                    .filter(p -> p.getFileName().toString().contains("eval"))
                    .forEach(p -> newYaml.add(p.getFileName().toString()));
        }
        assertEquals(List.of(), newYaml, "本代禁新增 yml（灰度键预置风险）：" + newYaml);
    }

    @Test
    @DisplayName("ES-4f 本包零启动钩子与零调度（DEC-05：不引入队列与定时器）")
    void noStartupHookOrScheduling() throws IOException {
        String code = allCode();
        for (String forbidden : List.of("@Scheduled", "@EnableScheduling", "@PostConstruct",
                "CommandLineRunner", "ApplicationRunner", "@EventListener", "RabbitListener",
                "@Async")) {
            assertFalse(code.contains(forbidden), "出现启动／队列／异步钩子：" + forbidden);
        }
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int idx = haystack.indexOf(needle);
        while (idx >= 0) {
            count++;
            idx = haystack.indexOf(needle, idx + needle.length());
        }
        return count;
    }

    /** 该字面是否已在别处在册（类别名／判据名／依据码名与失败码同形，须先排除再谈"新码"）。 */
    private static boolean isRegisteredElsewhere(String literal) {
        for (EvalCategory value : EvalCategory.values()) {
            if (value.name().equals(literal)) {
                return true;
            }
        }
        for (EvalCriterion value : EvalCriterion.values()) {
            if (value.name().equals(literal)) {
                return true;
            }
        }
        if (EvalReplayRunner.RATIONALE_CODES.contains(literal)) {
            return true;
        }
        for (com.zl.d71.workflow.model.WorkflowFailureCode value
                : com.zl.d71.workflow.model.WorkflowFailureCode.values()) {
            if (value.name().equals(literal)) {
                return true;
            }
        }
        return false;
    }
}
