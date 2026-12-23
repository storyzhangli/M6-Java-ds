package com.zl.d70.workflow.execution;

import com.zl.d70.workflow.resume.ResumeTaskPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EG 族｜执行记录件形与接线闸（ 代：执行记录与持久化状态）。
 *
 * <p><b>本族证明什么</b>：本包七件的<b>结构性质</b>——①零新表（件内不出现建表／改表／数据改写 SQL）；
 * ②零第二套正则（标识形态一律外调 state 包权威闸）；③读端口零写方法；④灰度键缺键即关；
 * ⑤陈旧阈值单源（复用在册常量，不新增第二套数值）；⑥本包零启动钩子。</p>
 *
 * <p><b>读文件而非反射取包名</b>：结构件按简单名声明，取 {@code getPackageName()} 恒空
 * （D67 已在册），本族一律按源文件路径与文本判定。</p>
 *
 * <p><b>统计口径</b>：包内件数＝源目录现扫 {@code .java} 枚数；方法数＝反射现算。</p>
 *
 * @author  项目迭代（执行记录与持久化状态）
 */
@DisplayName("EG 族｜零新表、零第二套、灰度缺键即关与阈值单源")
class ExecutionStructureTest {

    /** 本包七件的在册清单（新增件必须同步登记本表，禁静默扩包）。 */
    private static final Set<String> REGISTERED_FILES = new LinkedHashSet<>(List.of(
            "ExecutionVerdict.java",
            "ExecutionRecord.java",
            "ExecutionRecordRepository.java",
            "MybatisExecutionRecordRepository.java",
            "ExecutionScanOutcome.java",
            "ExecutionRecoveryService.java",
            "ExecutionRecoveryConfiguration.java"));

    private static final Path SRC_ROOT = Path.of("src", "main", "java", "com", "zl", "d70",
            "workflow", "execution");

    /**
     * 只留代码体：剥除块注释与行注释。
     *
     * <p>本族断言的是「件是否真的这么写」，而注释里大量出现「不用 {@code @ConditionalOnBean}」
     * 「不触 {@code advanceCas}」这类<b>反向声明</b>。若按原文匹配，四条例闸会全部误红，
     * 或反过来被注释里的自我声明糊过去——统一先剥注释，只判可执行文本。</p>
     */
    private static String codeOnly(String raw) {
        String noBlock = raw.replaceAll("(?s)/\\*.*?\\*/", " ");
        StringBuilder out = new StringBuilder();
        for (String line : noBlock.split("\n", -1)) {
            int idx = line.indexOf("//");
            out.append(idx < 0 ? line : line.substring(0, idx)).append('\n');
        }
        return out.toString();
    }

    /** 读件体（已剥注释）。 */
    private static String codeOf(String fileName) throws IOException {
        return codeOnly(Files.readString(SRC_ROOT.resolve(fileName), StandardCharsets.UTF_8));
    }

    // ==================== EG-1 包形 ====================

    @Test
    @DisplayName("EG-1a 包目录存在且件数与在册清单全等（禁未登记件混入）")
    void packageFilesMatchRegister() throws IOException {
        assertTrue(Files.isDirectory(SRC_ROOT), "本包目录不存在：" + SRC_ROOT.toAbsolutePath());
        Set<String> actual = new LinkedHashSet<>();
        try (var stream = Files.list(SRC_ROOT)) {
            stream.filter(p -> p.getFileName().toString().endsWith(".java"))
                    .forEach(p -> actual.add(p.getFileName().toString()));
        }
        assertEquals(REGISTERED_FILES, actual,
                "统计口径：包内 main 件数必须与在册清单全等（实=" + actual + "）");
        assertEquals(7, actual.size());
    }

    @Test
    @DisplayName("EG-1b 零新表：代码体不出现 DDL／DML，取数只触三轨在册 PO")
    void zeroNewTableAndOnlyRegisteredTables() throws IOException {
        List<String> writeSql = new ArrayList<>();
        List<String> tableLiterals = new ArrayList<>();
        Set<String> poRefs = new LinkedHashSet<>();
        Pattern tableRef = Pattern.compile("two_[a-z_]+");
        Pattern poRef = Pattern.compile("\\b([A-Z][A-Za-z0-9]*)PO\\b");
        for (String name : REGISTERED_FILES) {
            String code = codeOf(name);
            String upper = code.toUpperCase();
            for (String kw : List.of("CREATE TABLE", "ALTER TABLE", "DROP TABLE", "TRUNCATE",
                    "INSERT INTO", "DELETE FROM", "UPDATE TWO_")) {
                if (upper.contains(kw)) {
                    writeSql.add(name + " -> " + kw);
                }
            }
            // 本包刻意零裸表名：取数全部走在册 PO＋Mapper，出现表名字面即第二权威来源
            Matcher t = tableRef.matcher(code);
            while (t.find()) {
                tableLiterals.add(name + " -> " + t.group());
            }
            Matcher p = poRef.matcher(code);
            while (p.find()) {
                poRefs.add(p.group(1) + "PO");
            }
        }
        assertEquals(List.of(), writeSql, "零新表／零数据改写承诺被破，实=" + writeSql);
        assertEquals(List.of(), tableLiterals, "代码体出现裸表名（应只经由 PO 声明的表）：" + tableLiterals);
        assertEquals(Set.of("WorkflowStatePO", "MainlineStepPO", "TwoWorkflowRunPO"), poRefs,
                "统计口径：本包触达的行侧对象必须恰为三轨在册 PO，实=" + poRefs);
    }

    @Test
    @DisplayName("EG-1c 零第二套正则：代码体不声明 Pattern，标识形态校验外调 state 包")
    void noSecondPatternAuthority() throws IOException {
        for (String name : REGISTERED_FILES) {
            String code = codeOf(name);
            assertFalse(code.contains("Pattern "), name + " 不得自持 Pattern 声明");
            assertFalse(code.contains("Pattern.compile"), name + " 不得自持编译后的规则");
            assertFalse(code.contains("matches("), name + " 不得自持形态匹配");
        }
        assertTrue(codeOf("ExecutionRecord.java").contains("WorkflowStateEventPolicy.requireValid"),
                "标识轴必须外调在册权威闸");
    }

    @Test
    @DisplayName("EG-1d 阈值单源：陈旧阈值复用在册租约常量，代码体零第二套毫秒阈值")
    void staleThresholdIsSingleSourced() throws IOException {
        String cfg = codeOf("ExecutionRecoveryConfiguration.java");
        assertTrue(cfg.contains("ResumeTaskPolicy.CLAIM_LEASE_MILLIS"),
                "阈值必须复用在册 CLAIM_LEASE_MILLIS，不得新增第二套数值");
        assertEquals(900_000L, ResumeTaskPolicy.CLAIM_LEASE_MILLIS,
                "在册常量现值必须与本代声明同值（跨代禁互推，此为现扫）");
        Pattern millisLiteral = Pattern.compile("\\b\\d{1,3}(?:_\\d{3})+L\\b");
        List<String> offenders = new ArrayList<>();
        for (String name : REGISTERED_FILES) {
            Matcher m = millisLiteral.matcher(codeOf(name));
            while (m.find()) {
                if (!m.group().equals("900_000L")) {
                    offenders.add(name + " -> " + m.group());
                }
            }
        }
        assertEquals(List.of(), offenders, "代码体出现第二套毫秒阈值字面量：" + offenders);
    }

    // ==================== EG-2 端口与实现 ====================

    @Test
    @DisplayName("EG-2a 实现件公开方法集＝端口在册面，且零写语义")
    void implSurfaceEqualsPort() {
        Set<String> declared = new LinkedHashSet<>();
        for (var m : MybatisExecutionRecordRepository.class.getDeclaredMethods()) {
            if (Modifier.isPublic(m.getModifiers())) {
                declared.add(m.getName());
            }
        }
        assertEquals(ExecutionRecordRepository.METHOD_SURFACE, declared,
                "统计口径：实现件公开方法集必须与端口全等，实=" + declared);
        for (String name : declared) {
            assertFalse(name.startsWith("insert") || name.startsWith("update")
                            || name.startsWith("delete") || name.startsWith("save"),
                    "读实现出现写方法：" + name);
        }
    }

    @Test
    @DisplayName("EG-2b 实现件代码体不触任何写路径与裸 JDBC")
    void implNeverCallsWritePath() throws IOException {
        String code = codeOf("MybatisExecutionRecordRepository.java");
        for (String forbidden : List.of(".insert(", ".update(", ".delete(", "advanceCas",
                "updateById", "insertOrUpdate", "JdbcTemplate", "java.sql.Statement")) {
            assertFalse(code.contains(forbidden), "读实现不得触达写路径：" + forbidden);
        }
    }

    @Test
    @DisplayName("EG-2c 批量上界与在册 findDue 同值（1000），扫描走 LIMIT 单通道")
    void limitBoundsMatchRegisteredSurface() throws IOException {
        assertEquals(1_000, MybatisExecutionRecordRepository.SCAN_LIMIT_MAX);
        assertEquals(1_000, ExecutionRecoveryService.SCAN_LIMIT_MAX,
                "恢复件上界必须转引实现件常量，禁两套数值");
        String findDue = codeOnly(Files.readString(Path.of("src", "main", "java", "com", "zl", "d70",
                        "workflow", "resume", "MybatisResumeTaskRepository.java"),
                StandardCharsets.UTF_8));
        assertTrue(findDue.contains("limit > 1_000"), "在册 findDue 上界口径必须可对照");
        String code = codeOf("MybatisExecutionRecordRepository.java");
        assertTrue(code.contains("LIMIT"), "扫描必须走册内 .last(\"LIMIT \" + limit) 单通道");
    }

    // ==================== EG-3 灰度与装配 ====================

    @Test
    @DisplayName("EG-3a 灰度键缺键即关：键名可机读且 matchIfMissing=false")
    void graySwitchDefaultsToOff() throws IOException {
        String code = codeOf("ExecutionRecoveryConfiguration.java");
        assertEquals("app.workflow.execution.enabled",
                ExecutionRecoveryConfiguration.GRAY_FULL_KEY, "灰度全键必须可机读");
        assertTrue(code.contains("matchIfMissing = false"), "缺键必须为关（不开新默认态）");
        assertTrue(code.contains("@ConditionalOnProperty"), "必须走条件装配");
        assertFalse(code.contains("@ConditionalOnBean"),
                "普通配置类上的 ConditionalOnBean 是在册已验证死路（RecoveryConfiguration L32-L36）");
    }

    @Test
    @DisplayName("EG-3b 本包代码体零启动钩子：不出现 PostConstruct／Runner／Scheduled")
    void noStartupHookAnywhereInPackage() throws IOException {
        for (String name : REGISTERED_FILES) {
            String code = codeOf(name);
            for (String forbidden : List.of("@PostConstruct", "ApplicationRunner",
                    "CommandLineRunner", "@Scheduled", "SmartLifecycle", "InitializingBean")) {
                assertFalse(code.contains(forbidden), name + " 不得引入启动期钩子：" + forbidden);
            }
        }
    }

    @Test
    @DisplayName("EG-3c 主配置不预置本代灰度键：缺键即关是交付承诺，开态只由测试属性源注入")
    void mainConfigLeavesSwitchAbsent() throws IOException {
        List<Path> ymls = new ArrayList<>();
        try (var stream = Files.walk(Path.of("src", "main", "resources"))) {
            stream.filter(p -> {
                String n = p.getFileName().toString();
                return n.endsWith(".yml") || n.endsWith(".yaml") || n.endsWith(".properties");
            }).forEach(ymls::add);
        }
        assertFalse(ymls.isEmpty(), "主资源目录应存在配置文件（现扫为 0 即口径异常）");
        List<String> offenders = new ArrayList<>();
        for (Path y : ymls) {
            for (String line : Files.readAllLines(y, StandardCharsets.UTF_8)) {
                String key = line.trim();
                if (key.startsWith("#")) {
                    continue;
                }
                if (key.equals("workflow:") || key.equals("execution:")
                        || key.startsWith(ExecutionRecoveryConfiguration.GRAY_FULL_KEY)) {
                    offenders.add(y + " -> " + key);
                }
            }
        }
        assertEquals(List.of(), offenders, "主配置预置了本代灰度键，缺键即关承诺被破：" + offenders);
    }

    // ==================== EG-4 结论件形 ====================

    @Test
    @DisplayName("EG-4a 结论件为 record 且快照与入参脱钩")
    void outcomeSnapshotIsDetached() {
        java.util.Map<ExecutionVerdict, Integer> src = new java.util.HashMap<>();
        src.put(ExecutionVerdict.IN_FLIGHT, 1);
        ExecutionScanOutcome outcome = new ExecutionScanOutcome("two-fixture-d70-exec",
                java.time.LocalDateTime.of(2026, 12, 23, 11, 0), 60_000L, 1, src,
                0, 0, 0, 0, List.of());
        src.put(ExecutionVerdict.IN_FLIGHT, 99);
        assertEquals(1, outcome.countOf(ExecutionVerdict.IN_FLIGHT), "快照必须与入参脱钩");
        assertEquals(1, outcome.scanned());
        assertThrows(UnsupportedOperationException.class,
                () -> outcome.counts().put(ExecutionVerdict.IN_FLIGHT, 123),
                "分桶面必须不可变");
        assertTrue(outcome.toString().contains("scanned=1"), "结论件 toString 必须含关键计数");
    }

    @Test
    @DisplayName("EG-4b 判定集封闭：六值、WIDTH 现算、释义齐备、可动作恰一枚")
    void verdictIsClosedSixValueSet() {
        assertEquals(6, ExecutionVerdict.WIDTH);
        assertEquals(ExecutionVerdict.values().length, ExecutionVerdict.WIDTH,
                "统计口径：WIDTH 必须由 values() 现算");
        List<ExecutionVerdict> actionable = new ArrayList<>();
        for (ExecutionVerdict v : ExecutionVerdict.values()) {
            assertFalse(v.description().isBlank(), v + " 缺释义");
            assertEquals(v.name(), v.code(), v + " 的 code 必须等于 name（机读码单源）");
            if (v.actionable()) {
                actionable.add(v);
            }
        }
        assertEquals(List.of(ExecutionVerdict.STALE_UNFINISHED), actionable,
                "统计口径：可动作判定恰一枚（DEC-04：只收口陈旧未完成）");
    }
}
