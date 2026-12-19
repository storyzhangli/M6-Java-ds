package com.zl.d66.workflow.mainline;

import com.zl.d66.workflow.model.WorkflowNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ML-7 族｜主链源码面卫生闸（任务书 §4 行 ML-7，配额 7 例，非 boot）。
 *
 * <p>本族不测行为，测<b>形状</b>：主题一旦跑偏，最先烂掉的是"主链只给 decider、拓扑单源"
 * 这条纪律（§8 风险 1）。因此判据全部落在源码文本与反射面上，零容器零库，
 * 任何一次有人偷偷在主链包里另画一张图、或偷偷回写 D64 冻结件，本族当场红。</p>
 *
 * <p>统计口径：件数、码名枚数一律现扫 {@code src/main}＋{@code src/test} 目录，
 * 禁引用历史数字；扫描前一律去注释（{@link #codeOnly(String)}），
 * 因为本仓注释里大量出现 {@code mainline}/{@code D66}/表名等字样，不去注释会造成假红或假绿。</p>
 *
 * @author D66 项目迭代（确定性主流程实现）
 */
@DisplayName("ML-7 族｜零第二套拓扑、零反向耦合、码名封闭、形制与敏感面")
class WorkflowMainlineHygieneTest {

    private static final Path MAIN_DIR = Path.of("src/main/java/com/zl/d66/workflow/mainline");

    private static final Path TEST_DIR = Path.of("src/test/java/com/zl/d66/workflow/mainline");

    private static final Path DDL = Path.of("src/main/resources/db/schema-two-mainline-step.sql");

    /** 主链包内禁止出现的"后继表"构造痕迹（出现即等于第二套拓扑）。 */
    private static final List<String> TOPOLOGY_MARKERS = List.of(
            "EnumMap<WorkflowNode", "Map<WorkflowNode, Set", "Map.of(WorkflowNode",
            "EnumSet.of(WorkflowNode");
    // 实测纠偏：曾用 "put(WorkflowNode." 作标记，命中 MainlinePhase 的 8 行节点→阶段映射
    // （m.put(WorkflowNode.AUTHZ, INPUT_VALIDATE) 等）。那是**单值折叠表**，不是后继集，
    // 属本代在册设计（§2.1），列入禁标记会造成假红；后继表的判据形态是 node → Set<node>。

    /** D64 冻结件（拓扑与引擎宿主）不得被本代回写。 */
    private static final List<Path> FROZEN_HOSTS = List.of(
            Path.of("src/main/java/com/zl/d66/workflow/WorkflowDefinition.java"),
            Path.of("src/main/java/com/zl/d66/workflow/WorkflowEngine.java"));

    /**
     * 防御性失败码在册清单（有码无独立用例的分支，24 枚；逐枚列名而非"包含即绿"）。
     *
     * <p>为什么允许无独立用例：这 24 枚是构造期/装配期不变量闸（如 {@code ML_DEF_PHASE_MAPPING_*}
     * 由枚举静态块与 ML-1 的映射表对账间接覆盖，{@code ML_LEDGER_BEST_EFFORT} 是"写账异常只记日志"
     * 的吞异常分支，需要破坏文件系统权限才能触发）。它们必须<b>存在且被登记</b>，
     * 但不值得为吞异常分支造夹具；登记在此处即等于交付物②的码表列可核对。</p>
     */
    private static final Set<String> DEFENSIVE_CODES = Set.of(
            "ML_AUTH_AUTHORITY_ABSENT",
            "ML_DEF_CONFIG_DEADLINE", "ML_DEF_CONFIG_GATE_TOOL", "ML_DEF_CONFIG_STEPS",
            "ML_DEF_CONFIG_TOPK", "ML_DEF_CONTRACT_SIZE",
            "ML_DEF_PHASE_MAPPING_COUNT", "ML_DEF_PHASE_MAPPING_EMPTY", "ML_DEF_PHASE_MAPPING_HOLE",
            "ML_DEF_PHASE_MAPPING_INCOMPLETE", "ML_DEF_PHASE_MAPPING_NODE_UNREGISTERED",
            "ML_DEF_PHASE_MAPPING_NOT_MUTEX", "ML_DEF_PHASE_MAPPING_WIDTH",
            "ML_DEF_REQUEST_BLANK", "ML_DEF_REQUEST_NULL",
            "ML_DEF_RESULT_BLANK", "ML_DEF_RESULT_EMPTY",
            "ML_LEDGER_APPEND_UNEXPECTED", "ML_LEDGER_BEST_EFFORT", "ML_LEDGER_REJECT_NULL",
            "ML_STATE_AXIS_BEST_EFFORT", "ML_STATE_AXIS_CAS_LOST", "ML_STATE_AXIS_SKIP",
            "ML_TURN_CLOSE_BEST_EFFORT");

    @Test
    @DisplayName("ML-7-1 零第二套拓扑：主链包内无后继表构造，必须 import 并调用 WorkflowEngine/Definition")
    void mainlineDoesNotOwnItsOwnGraph() throws IOException {
        StringBuilder all = new StringBuilder();
        for (String src : mainSources()) {
            all.append(codeOnly(src)).append('\n');
        }
        for (String marker : TOPOLOGY_MARKERS) {
            assertFalse(all.toString().contains(marker),
                    "主链包出现后继表构造痕迹 " + marker + "（拓扑必须单源＝WorkflowDefinition）");
        }
        String entry = codeOnly(read(MAIN_DIR.resolve("WorkflowMainline.java")));
        assertTrue(entry.contains("import com.zl.d66.workflow.WorkflowDefinition;"),
                "主链必须显式 import 在册拓扑");
        assertTrue(entry.contains("import com.zl.d66.workflow.WorkflowEngine;"),
                "主链必须显式 import 在册引擎宿主");
        assertTrue(entry.contains("WorkflowEngine.run("),
                "主链必须由 WorkflowEngine.run 驱动（自建循环即第二套推进器）");
        assertTrue(entry.contains("WorkflowDefinition.next(") || entry.contains("WorkflowDefinition.NODES"),
                "主链的后继/节点集合必须取自 WorkflowDefinition，不得自算");
        // 步上限与节点数同轴（引擎侧硬编码 8，主链不得另设一个"链长上限"参与判定）
        assertEquals(8, WorkflowNode.values().length, "在册节点枚数＝8，本例口径失效需同步");
    }

    @Test
    @DisplayName("ML-7-2 零反向耦合：D64 冻结件内零 mainline 引用（主链单向依赖宿主）")
    void frozenHostsKnowNothingAboutMainline() throws IOException {
        for (Path host : FROZEN_HOSTS) {
            assertTrue(Files.exists(host), "冻结宿主件缺失：" + host);
            String body = codeOnly(read(host));
            assertFalse(body.contains("mainline") || body.contains("Mainline"),
                    host.getFileName() + " 的语句面出现 mainline 引用（宿主反向依赖主链＝耦合方向被写反）");
            assertFalse(body.contains("two_mainline_step"),
                    host.getFileName() + " 不得引用本代新表");
        }
    }

    @Test
    @DisplayName("ML-7-3 码名封闭：main 侧 ML_ 码＝在册断言集＋已登记防御集，零未登记孤儿码")
    void failureCodeNamesAreClosedAndRegistered() throws IOException {
        // main 侧码集范围随 DEC-13 乙 扩面：第 9 枚工具的视图自证码在 tool/port/model，
        // 端口闸码在 tool/adapter——它们同样是"本代 ML_ 族"，漏扫会造成反向闸假红（实测）。
        Set<String> mainCodes = new LinkedHashSet<>();
        mainCodes.addAll(collect(Path.of("src/main/java/com/zl/d66/workflow/mainline"), true));
        mainCodes.addAll(collect(Path.of("src/main/java/com/zl/d66/tool/port/model"), true));
        mainCodes.addAll(collect(Path.of("src/main/java/com/zl/d66/tool/adapter"), true));
        Set<String> testCodes = collect(Path.of("src/test/java/com/zl/d66/workflow/mainline"), false);

        List<String> unregistered = new ArrayList<>();
        for (String code : mainCodes) {
            if (!testCodes.contains(code) && !DEFENSIVE_CODES.contains(code)) {
                unregistered.add(code);
            }
        }
        assertTrue(unregistered.isEmpty(),
                "出现既无测试引用又未登记的 ML_ 码（等于没人知道它何时会抛）：" + unregistered);

        // 反向：测试引用的码名必须在册；本仓允许一种例外＝注释里的家族前缀写法（无末段，如 ML_DEF_CONFIG_*）
        List<String> stale = new ArrayList<>();
        for (String code : testCodes) {
            // 豁免形态＝家族前缀（如注释与文案里的 ML_DEF_CONFIG／ML_DEF_PHASE_MAPPING_，
            // 指代一族码而非某一枚）。判定标准是"它确实是某枚在册码的前缀"，不是"看着像"；
            // 拼错的完整码名不会成为任何在册码的前缀，因此仍会被本闸拦下。
            boolean familyPrefix = false;
            for (String known : mainCodes) {
                if (known.startsWith(code)) {
                    familyPrefix = true;
                    break;
                }
            }
            if (!mainCodes.contains(code) && !familyPrefix) {
                stale.add(code);
            }
        }
        assertTrue(stale.isEmpty(), "测试引用了 main 侧不存在的 ML_ 码（口径过期）：" + stale);

        // 统计口径现算：main 侧码名唯一数与防御登记数之和必须自洽
        assertEquals(mainCodes.size(),
                intersect(mainCodes, testCodes).size() + difference(mainCodes, testCodes).size(),
                "码集拆分不闭合（计数口径出错）");
        assertTrue(mainCodes.containsAll(DEFENSIVE_CODES),
                "防御码登记项在 main 侧已不存在（须同步删除登记）："
                        + difference(DEFENSIVE_CODES, mainCodes));
    }

    @Test
    @DisplayName("ML-7-4 形制：本代 16 件 main＋7 件 test＋DDL 全为 UTF-8 无 BOM、零 CRLF")
    void allNewArtifactsUseLfAndNoBom() throws IOException {
        List<Path> files = new ArrayList<>();
        files.addAll(javaFiles(MAIN_DIR));
        files.addAll(javaFiles(TEST_DIR));
        files.add(DDL);
        int mainJava = javaFiles(MAIN_DIR).size();
        int testJava = javaFiles(TEST_DIR).size();
        assertEquals(16, mainJava,
                "统计口径：main 侧本代件数（含 mapper 子包）在册 16，实=" + mainJava);
        assertTrue(testJava >= 7, "test 侧 ML 族件数不得少于 7（ML-1/2/链/账/入口/确定性/结果/卫生）");

        for (Path f : files) {
            byte[] raw = Files.readAllBytes(f);
            assertTrue(raw.length > 0, "空文件：" + f);
            assertFalse(raw.length >= 3 && (raw[0] & 0xFF) == 0xEF && (raw[1] & 0xFF) == 0xBB
                    && (raw[2] & 0xFF) == 0xBF, "含 UTF-8 BOM：" + f);
            String text = new String(raw, StandardCharsets.UTF_8);
            assertFalse(text.contains("\r"), "含 CR（换行必须 LF，对齐同代前代件）：" + f);
            if (f.toString().endsWith(".java")) {
                assertTrue(text.contains("package com.zl.d66.workflow.mainline"),
                        "包声明漂移：" + f);
            }
        }
    }

    @Test
    @DisplayName("ML-7-5 敏感面（R6）：包内零凭据字面，DDL 列名零 Prompt／凭据槽位")
    void noCredentialOrPromptSurface() throws IOException {
        List<String> denyLiterals = List.of("Bearer ", "password", "passwd", "apikey", "api_key",
                "access_key", "secret", "credential", "Authorization:", "sk-");
        for (String src : concat(mainSources(), sourceOf(DDL))) {
            String low = src.toLowerCase(Locale.ROOT);
            for (String deny : denyLiterals) {
                assertFalse(low.contains(deny.toLowerCase(Locale.ROOT)),
                        "出现凭据字面 " + deny + "（密钥只允许经环境变量注入）");
            }
        }
        // 列面：台账表禁存 Prompt／答案原文（只存长度与机器码）
        List<String> columns = parseColumns(codeOnly(read(DDL)));
        List<String> denyColumns = List.of("prompt", "question", "answer", "content", "token",
                "secret", "password", "credential", "authorization");
        for (String c : columns) {
            String low = c.toLowerCase(Locale.ROOT);
            for (String deny : denyColumns) {
                assertFalse(low.contains(deny), "列名含被禁片段 " + deny + "（列＝" + c + "）");
            }
        }
        assertTrue(columns.contains("input_chars"),
                "输入必须以长度列承载（input_chars），不得存原文——R6 的正证");
    }

    @Test
    @DisplayName("ML-7-6 依赖面收敛：record 20 组件，零工单审批与草稿服务依赖")
    void dependencySurfaceIsBounded() throws Exception {
        var components = MainlineDependencies.class.getRecordComponents();
        assertEquals(20, components.length,
                "统计口径：主链依赖组件数在册 20（现算），实=" + components.length);
        List<String> names = new ArrayList<>();
        for (var c : components) {
            names.add(c.getName());
        }
        // 三枚证据面写侧位必须在册（DEC-06 乙／DEC-14 乙／D64 台账）
        assertTrue(names.containsAll(List.of("stateRepository", "stepRepository", "ledger")),
                "证据写侧依赖被摘除会导致双轨静默失效：" + names);
        // 工单审批与草稿写入属另一条链（§2.5 混用禁令）
        for (String banned : List.of("approvalService", "ticketApprovalService", "draftService")) {
            assertFalse(names.contains(banned), "主链不得持有 " + banned);
        }
        for (String src : mainSources()) {
            String body = codeOnly(src);
            assertFalse(body.contains("com.zl.d66.tool.draft"), "主链包 import 了草稿写入面");
            assertFalse(body.contains("TicketApprovalService"), "主链包引用了工单审批服务");
        }
    }

    @Test
    @DisplayName("ML-7-7 交付物锚点：链长常量与 §2.3 六臂表同值，配置默认值与说明同值")
    void deliverableAnchorsMatchSource() throws Exception {
        assertEquals(7, intConstant("CHAIN_HAPPY"), "正向链长");
        assertEquals(2, intConstant("CHAIN_DENIED"), "越权臂链长（AUTHZ→AUDIT）");
        assertEquals(3, intConstant("CHAIN_CLASSIFY_FAILED"), "分类失败臂链长");
        assertEquals(5, intConstant("CHAIN_CLARIFY"), "需澄清臂链长");
        assertEquals(6, intConstant("CHAIN_NO_EVIDENCE"), "空检索臂链长");
        assertEquals(8, intConstant("CHAIN_DRAFT"), "工单轨链长（全节点）");
        assertEquals("workflow_mainline_run", stringConstant("AUDIT_ACTION"));
        assertEquals("rag", stringConstant("MODE_RAG"));
        assertEquals("rules", stringConstant("MODE_RULES"));
        assertEquals("UNATTRIBUTED", stringConstant("UNATTRIBUTED"));

        MainlineConfig config = new MainlineConfig();
        config.validate();
        assertEquals(10, config.getMaxSteps(), "引擎步上限默认值漂移（8 节点＋2 余量）");
        assertEquals(8000L, config.getStepDeadlineMillis());
        assertEquals(3, config.getEvidenceTopK());
        assertEquals("assess_request_risk", config.getGateToolName(),
                "RISK_GATE 只读工具名必须与 catalog 在册名逐字一致（第 8 枚扩面不影响本枚）");
        assertTrue(config.isStateAxisEnabled(), "DEC-14 乙：状态轴联动默认开");
        assertTrue(config.isStepLedgerEnabled(), "DEC-06 乙：步骤台账默认开");
        assertTrue(config.isDraftTrackEnabled());
    }

    // ==== 支撑 ====

    private static List<String> mainSources() throws IOException {
        return sourcesIn(MAIN_DIR);
    }

    private static List<String> sourcesIn(Path dir) throws IOException {
        List<String> out = new ArrayList<>();
        for (Path f : javaFiles(dir)) {
            out.add(read(f));
        }
        return out;
    }

    private static List<Path> javaFiles(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
    }

    private static String read(Path p) throws IOException {
        assertTrue(Files.exists(p), "文件不存在：" + p);
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    private static String sourceOf(Path p) throws IOException {
        return read(p);
    }

    private static List<String> concat(List<String> a, String b) {
        List<String> out = new ArrayList<>(a);
        out.add(b);
        return out;
    }

    /** 去块注释、去行注释、去字符串字面（字面里的表名/凭据样例会污染形状判定）。 */
    private static String codeOnly(String src) {
        String noBlock = src.replaceAll("(?s)/\\*.*?\\*/", " ");
        List<String> kept = new ArrayList<>();
        for (String line : noBlock.split("\n", -1)) {
            int idx = line.indexOf("//");
            kept.add(idx >= 0 ? line.substring(0, idx) : line);
        }
        return String.join("\n", kept);
    }

    private static Set<String> collect(Path dir, boolean literalOnly) throws IOException {
        Pattern p = literalOnly ? Pattern.compile("\"(ML_[A-Z0-9_]+)") : Pattern.compile("(ML_[A-Z0-9_]+)");
        Set<String> out = new LinkedHashSet<>();
        for (Path f : javaFiles(dir)) {
            Matcher m = p.matcher(read(f));
            while (m.find()) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    private static Set<String> intersect(Set<String> a, Set<String> b) {
        Set<String> out = new LinkedHashSet<>(a);
        out.retainAll(b);
        return out;
    }

    private static Set<String> difference(Set<String> a, Set<String> b) {
        Set<String> out = new LinkedHashSet<>(a);
        out.removeAll(b);
        return out;
    }

    private static List<String> parseColumns(String ddlBody) {
        int start = ddlBody.indexOf('(');
        int end = ddlBody.lastIndexOf(')');
        List<String> out = new ArrayList<>();
        if (start < 0 || end <= start) {
            return out;
        }
        for (String raw : ddlBody.substring(start + 1, end).split(",")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("--")) {
                continue;
            }
            if (line.toUpperCase(Locale.ROOT).startsWith("PRIMARY KEY")
                    || line.toUpperCase(Locale.ROOT).startsWith("KEY ")
                    || line.toUpperCase(Locale.ROOT).startsWith("INDEX ")
                    || line.toUpperCase(Locale.ROOT).startsWith("UNIQUE KEY")
                    || line.toUpperCase(Locale.ROOT).startsWith("CONSTRAINT")) {
                continue;
            }
            String first = line.split("\\s+")[0].replace("`", "");
            if (first.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                out.add(first);
            }
        }
        return out;
    }

    /** 反射读 WorkflowMainline 的包内 int 常量（交付物数字与源码同源的证明位点）。 */
    private static int intConstant(String field) throws Exception {
        return Integer.parseInt(stringConstant(field));
    }

    private static String stringConstant(String field) throws Exception {
        Field f = WorkflowMainline.class.getDeclaredField(field);
        f.setAccessible(true);
        return String.valueOf(f.get(null));
    }
}
