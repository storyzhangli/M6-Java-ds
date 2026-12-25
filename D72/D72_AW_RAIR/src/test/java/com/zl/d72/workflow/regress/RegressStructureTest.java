package com.zl.d72.workflow.regress;

import com.zl.d72.workflow.model.WorkflowFailureCode;
import com.zl.d72.workflow.model.WorkflowNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RS 族｜结构闸（零库、零容器，纯源码与形制判据）。
 *
 * <p><b>本族钉的是「这一代的形制没跑偏」</b>：宽度对账、封闭集自证、
 * 本包零静默调度与零消息队列、自造码不外泄、库面兜底名在 DDL 中逐字存在。
 * 行为类判据在 FR 族，跨件对账在 RC／IK 族——分族是为了失败时能一眼看出
 * 是<b>形制</b>坏了还是<b>行为</b>坏了（项目规则要求 {@code FAIL} 必须给实际错误）。</p>
 */
@DisplayName("RS 族｜回归层结构闸")
class RegressStructureTest {

    /** DDL 目录（surefire 工作目录＝模块根，与在册结构闸同口径）。 */
    private static final Path DB_DIR = Paths.get("src", "main", "resources", "db");

    /** 主源码根。 */
    private static final Path MAIN_ROOT = Paths.get("src", "main", "java");

    /** 本包源码目录（结构闸的扫描范围）。 */
    private static final Path REGRESS_DIR =
            Paths.get("src", "main", "java", "com", "zl", "d72", "workflow", "regress");

    /** 库面唯一键名抽取式。 */
    private static final Pattern UK = Pattern.compile("uk_[A-Za-z0-9_]+");

    /** 禁用词汇：本代零调度、零队列、零后台线程的源码级证据。 */
    private static final List<String> FORBIDDEN_TOKENS = List.of(
            "@Scheduled", "@EnableScheduling", "@Async", "@KafkaListener", "@RabbitListener",
            "org.springframework.amqp", "org.springframework.kafka", "rabbitmq", "kafka",
            "new Thread(", "ExecutorService", "ScheduledExecutor", "CompletableFuture.runAsync");

    // ==================== RS-1 宽度与封闭集 ====================

    @Test
    @DisplayName("RS-1a 四枚封闭集自证全部不抛")
    void closedSetsSelfProve() {
        assertDoesNotThrow(RegressVerdict::assertClosedSet, "判定态封闭集自证");
        assertDoesNotThrow(RegressFaultKind::assertClosedSet, "故障轴封闭集自证");
        assertDoesNotThrow(ResumeTaskPolicyHolder::assertClosedSet,
                "在册恢复任务封闭集自证（引用在册件，非本包复刻）");
        assertDoesNotThrow(FailureSourceHolder::assertPartitioned,
                "在册失败源分区自证（引用在册件，非本包复刻）");
    }

    @Test
    @DisplayName("RS-1b 宽度现算：判定态／故障轴／键轴／节点／用例")
    void widthsMatchDeclaredValues() {
        assertEquals(4, RegressVerdict.WIDTH, "统计口径：判定态枚数（HELD／DRIFT／NOT_RUN／UNKNOWN）");
        assertEquals(RegressVerdict.values().length, RegressVerdict.WIDTH, "声明宽度须与枚数同值");
        assertEquals(RegressVerdict.CODES.size(), RegressVerdict.WIDTH, "码集宽度须与枚数同值");
        assertEquals(5, RegressFaultKind.WIDTH, "统计口径：故障轴枚数（brief 点名的五类故障）");
        assertEquals(RegressFaultKind.values().length, RegressFaultKind.WIDTH, "声明宽度须与枚数同值");
        assertEquals(8, IdempotencyKeyAxis.KeyAxis.WIDTH, "统计口径：键轴枚数（main 现扫八枚前缀）");
        assertEquals(IdempotencyKeyAxis.AXIS_WIDTH, 11, "统计口径：键轴表轴宽（渲染与断言共用）");
        assertEquals(RecoverableNodeEntry.AXIS_WIDTH, 11, "统计口径：节点表轴宽");
        assertEquals(WorkflowNode.values().length, RecoverableNodeCatalog.size(),
                "目录行数须等于节点枚数（AC-1：覆盖全 8 枚）");
        assertEquals(RegressScenario.CASE_COUNT, RegressScenario.all().size(),
                "用例清单条数须与声明同值（本代 24 例）");
    }

    // ==================== RS-2 清单自证 ====================

    @Test
    @DisplayName("RS-2a 用例清单自证不抛，且分轴计数现算")
    void scenarioListSelfProves() {
        assertDoesNotThrow(RegressScenario::assertConsistent, "用例清单自证");
        RegressScenario.Counts c = RegressScenario.assertConsistent();
        assertEquals(RegressScenario.CASE_COUNT, c.total(), "统计口径：用例总数");
        for (RegressFaultKind k : RegressFaultKind.values()) {
            assertTrue(c.of(k) >= 2, "每枚故障轴至少两例，轴=" + k + " 实=" + c.of(k));
        }
        assertEquals(c.total(), RegressScenario.caseIds().stream().distinct().count(),
                "用例号必须唯一（去重数＝总数）");
    }

    @Test
    @DisplayName("RS-2b 目录与键轴册自证不抛，计数为现算正数")
    void ledgerAndCatalogSelfProve() {
        Map<String, Integer> catalog = RecoverableNodeCatalog.assertConsistent();
        Map<String, Integer> ledger = IdempotencyKeyLedger.assertConsistent();
        assertTrue(catalog.values().stream().allMatch(v -> v > 0),
                "目录计数须全为正（出现 0 即该集为空，不能自证）：" + catalog);
        assertTrue(ledger.values().stream().allMatch(v -> v > 0),
                "键轴册计数须全为正：" + ledger);
        assertEquals(RecoverableNodeCatalog.size(), catalog.get("rows"), "目录行数须与册现读同值");
        assertEquals(IdempotencyKeyLedger.size(), ledger.get("axes"), "键轴行数须与册现读同值");
        assertEquals(3, ledger.get("random").intValue(), "统计口径：随机号段轴枚数（RUN／WFC／RTD）");
        assertEquals(5, ledger.get("deterministic").intValue(), "统计口径：确定性轴枚数");
    }

    // ==================== RS-3 自造码不外泄 ====================

    @Test
    @DisplayName("RS-3a 本代自造码不外泄到在册失败码与响应面")
    void ownCodesDoNotLeakIntoRegisteredSurfaces() {
        String marker = RegressScenario.OWN_CODE_PREFIX;
        List<String> leaked = new ArrayList<>();
        for (WorkflowFailureCode code : WorkflowFailureCode.values()) {
            if (code.name().startsWith(marker)) {
                leaked.add(code.name());
            }
        }
        assertEquals(List.of(), leaked, "AC-10：零新失败码——RG_ 码不得进 WorkflowFailureCode 枚举");
        // 在册响应投影面（工具出参白名单件）里同样不得出现本代自造码
        String dtoDir = "com/zl/d72/tool";
        List<String> hits = grepInMain(dtoDir, "\"" + marker);
        List<String> inRegressPackage = new ArrayList<>();
        for (String h : hits) {
            if (!h.contains("/regress/")) {
                inRegressPackage.add(h);
            }
        }
        assertEquals(List.of(), inRegressPackage,
                "自造码只允许出现在 workflow/regress 包内（其余命中即外泄）");
    }

    @Test
    @DisplayName("RS-3b 本包零静默调度、零消息队列、零手工线程")
    void noSilentSchedulerOrQueueInThisGeneration() throws IOException {
        List<String> hits = new ArrayList<>();
        try (Stream<Path> s = Files.walk(REGRESS_DIR)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".java")).toList()) {
                // 先剥注释与字符串字面量：本包 javadoc 里大量出现「@Scheduled」「队列」等词，
                // 直接扫原文会把「解释为什么不用」误判成「用了」（D71 已记的同型死路）
                String code = stripCommentsAndLiterals(Files.readString(p, StandardCharsets.UTF_8));
                for (String token : FORBIDDEN_TOKENS) {
                    if (code.contains(token)) {
                        hits.add(p.getFileName() + " 命中 " + token);
                    }
                }
            }
        }
        assertEquals(List.of(), hits,
                "AC-3／DEC-06：本代零新增调度器与队列（在册显式入口已覆盖，加即假绿）");
    }

    // ==================== RS-4 库面兜底名对 DDL ====================

    @Test
    @DisplayName("RS-4a 目录与键轴册登记的 uk 名在 DDL 中逐字存在")
    void declaredUniqueKeysExistInDdl() throws IOException {
        Set<String> ddl = ddlUkNames();
        List<String> missing = new ArrayList<>();
        for (String uk : RecoverableNodeCatalog.dbGuards()) {
            if (!ddl.contains(uk)) {
                missing.add("目录:" + uk);
            }
        }
        for (String uk : IdempotencyKeyLedger.dbUkNames()) {
            if (!ddl.contains(uk)) {
                missing.add("轴册:" + uk);
            }
        }
        assertEquals(List.of(), missing,
                "登记的库面兜底必须在 DDL 现扫集中（DDL 现扫枚数=" + ddl.size() + "）");
    }

    @Test
    @DisplayName("RS-4b 本代零 DDL：db 目录文件枚数与表名集不含本代新表")
    void zeroNewTablesThisGeneration() throws IOException {
        List<String> sqlFiles = new ArrayList<>();
        try (Stream<Path> s = Files.list(DB_DIR)) {
            s.forEach(p -> sqlFiles.add(p.getFileName().toString()));
        }
        assertTrue(sqlFiles.size() >= 15, "统计口径：db 目录 sql 文件枚数（现扫）＝" + sqlFiles.size());
        String joined = String.join(" ", sqlFiles);
        assertFalse(joined.contains("d72"), "本代零新增 sql（文件名不得带 d72 代际标记）");
        Set<String> ddl = ddlUkNames();
        assertTrue(ddl.stream().noneMatch(n -> n.contains("d72_regress")),
                "本代零新表：不得出现 regress 专用 uk（命中集＝"
                        + ddl.stream().filter(n -> n.contains("d72_regress")).toList() + "）");
    }

    // ==================== 工具 ====================

    /** DDL 现扫的唯一键名集合。 */
    private static Set<String> ddlUkNames() throws IOException {
        List<String> out = new ArrayList<>();
        try (Stream<Path> s = Files.walk(DB_DIR)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".sql")).toList()) {
                Matcher m = UK.matcher(Files.readString(p, StandardCharsets.UTF_8));
                while (m.find()) {
                    out.add(m.group());
                }
            }
        }
        return Set.copyOf(out);
    }

    /**
     * 剥除块注释、行注释与字符串字面量（结构闸只判真代码）。
     *
     * <p>不用正则：本包 javadoc 里成对出现 {@code /*}{@code *} 与引号的情况很多，
     * 正则一步跨行极易误吞；这里用单趟字符扫描，状态机只有「代码／块注释／行注释／字符串／
     * 字符常量」五态，转义按在册纪律整体跳过。D71 记过的同型死路是「直接扫原文」
     * ——"解释为什么不用某注解"会被判成"用了该注解"。</p>
     */
    private static String stripCommentsAndLiterals(String src) {
        StringBuilder out = new StringBuilder(src.length());
        int i = 0;
        int n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            if (c == '/' && i + 1 < n && src.charAt(i + 1) == '*') {
                int end = src.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
                out.append(' ');
            } else if (c == '/' && i + 1 < n && src.charAt(i + 1) == '/') {
                int end = src.indexOf('\n', i + 2);
                i = end < 0 ? n : end;
                out.append(' ');
            } else if (c == '"' || c == '\'') {
                char quote = c;
                i++;
                while (i < n && src.charAt(i) != quote) {
                    if (src.charAt(i) == '\\') {
                        i++;
                    }
                    i++;
                }
                i = i < n ? i + 1 : n;
                out.append(quote).append(quote);
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** 在主源码某目录下逐字检索，返回「文件:行」命中集。 */
    private static List<String> grepInMain(String relativeDir, String needle) {
        List<String> hits = new ArrayList<>();
        Path root = MAIN_ROOT.resolve(relativeDir);
        if (!Files.isDirectory(root)) {
            return List.of("目录不存在:" + root);
        }
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".java")).toList()) {
                int line = 0;
                for (String l : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                    line++;
                    if (l.contains(needle)) {
                        hits.add(p.toString().replace('\\', '/') + ":" + line);
                    }
                }
            }
        } catch (IOException e) {
            hits.add("读取失败:" + e.getMessage());
        }
        return hits;
    }

    /** 引用在册封闭集自证（不在本包复刻判据，只调用）。 */
    private static final class ResumeTaskPolicyHolder {

        private ResumeTaskPolicyHolder() {
        }

        static void assertClosedSet() {
            com.zl.d72.workflow.resume.ResumeTaskStatus.assertClosedSet();
            com.zl.d72.workflow.resume.ResumeTaskPolicy.assertClosedSet();
        }
    }

    /** 引用在册失败源分区自证。 */
    private static final class FailureSourceHolder {

        private FailureSourceHolder() {
        }

        static void assertPartitioned() {
            com.zl.d72.workflow.failure.FailureSource.assertPartitioned();
        }
    }
}
