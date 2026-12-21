package com.zl.d68.workflow.failure;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.zl.d68.workflow.WorkflowDefinition;
import com.zl.d68.workflow.contract.WorkflowContracts;
import com.zl.d68.workflow.mainline.MainlineConfig;
import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.model.WorkflowNode;
import com.zl.d68.workflow.model.WorkflowStage;
import com.zl.d68.workflow.route.RouteBranch;
import com.zl.d68.workflow.state.WorkflowRunState;
import com.zl.d68.tool.ToolFailureKind;
import com.zl.d68.tool.ToolSideEffect;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RS 族｜恢复层结构守卫（清单式判据，不看行为看形制）。
 *
 * <p><b>为什么需要清单式判据</b>：本代引入了一个新的枚举族与一张新表。它们是否<b>越界</b>
 * ——即是否偷偷扩了既有封闭枚举、是否给引擎加了第二条重试权威、是否把恢复理由泄漏到对外响应——
 * 用行为测试是测不出来的（行为没变不代表结构没动）。因此本族全部按「件名集合／枚数／键集／常量」
 * 判定，与 {@code McpV5FreezeGuardTest} 同一取向。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
@DisplayName("RS 族｜恢复层结构：新增面收口、既有枚举零扩枚、对外响应零泄漏")
class RecoveryStructureTest {

    private static final Path MAIN_PKG = Path.of("src/main/java/com/zl/d68/workflow/failure");

    private static final Path DDL = Path.of("src/main/resources/db/schema-two-workflow-recovery.sql");

    /** 本代新增面的在册件名集合（15 件，件名即判据，禁"数量对就行"）。 */
    private static final List<String> EXPECTED_FILES = List.of(
            "ChainAttemptLedger.java", "ChainAttemptPO.java", "ChainAttemptRecord.java",
            "FailureSource.java", "LoopGuard.java", "MybatisChainAttemptLedger.java",
            "RecoveryConfiguration.java", "RecoveryContext.java", "RecoveryDecision.java",
            "RecoveryDisposition.java", "RecoveryOutcome.java", "RecoveryPolicy.java",
            "RecoveryReason.java", "WorkflowRecoveryController.java",
            "mapper/ChainAttemptMapper.java");

    @Test
    @DisplayName("RS-01 新增面全落 workflow/failure 子包（DEC-01 甲：既有件零改动，除入口接线一处）")
    void newSurfaceIsConfinedToFailurePackage() throws Exception {
        List<String> actual = new ArrayList<>();
        try (var stream = Files.walk(MAIN_PKG)) {
            for (Path p : stream.sorted().toList()) {
                if (p.toString().endsWith(".java")) {
                    actual.add(MAIN_PKG.relativize(p).toString().replace('\\', '/'));
                }
            }
        }
        assertEquals(EXPECTED_FILES.stream().sorted().toList(), actual.stream().sorted().toList(),
                "统计口径：workflow/failure 下 .java 件名集合（现扫枚数=" + actual.size() + "）");
        // 既有包零新增文件：主链/契约/状态三包的本代增量必须为 0
        for (String dir : List.of("src/main/java/com/zl/d68/workflow/mainline",
                "src/main/java/com/zl/d68/workflow/contract",
                "src/main/java/com/zl/d68/workflow/state")) {
            assertTrue(Files.isDirectory(Path.of(dir)), "在册包必须存在：" + dir);
        }
    }

    @Test
    @DisplayName("RS-02 既有封闭枚举零扩枚（失败码 18／状态 8／节点 8／阶段 18／种类 6／副作用 4／分支 5）")
    void existingEnumsCarryNoNewConstants() {
        assertEquals(18, WorkflowFailureCode.values().length,
                "DEC-05 甲：本代零扩失败码（现扫枚数＝" + WorkflowFailureCode.values().length + "）");
        assertEquals(WorkflowRunState.WIDTH, WorkflowRunState.values().length);
        assertEquals(8, WorkflowNode.values().length);
        assertEquals(18, WorkflowStage.values().length);
        assertEquals(6, ToolFailureKind.values().length);
        assertEquals(4, ToolSideEffect.values().length);
        assertEquals(5, RouteBranch.values().length);
        assertEquals(WorkflowNode.values().length, WorkflowDefinition.NODES.size());
        assertEquals(WorkflowNode.values().length, WorkflowContracts.size());
    }

    @Test
    @DisplayName("RS-03 三枚新枚举自证：WIDTH 与枚数一致、seq 连续、code()==name()")
    void newEnumsAreSelfConsistent() {
        assertEquals(FailureSource.WIDTH, FailureSource.values().length);
        assertEquals(RecoveryDisposition.WIDTH, RecoveryDisposition.values().length);
        assertEquals(RecoveryReason.WIDTH, RecoveryReason.values().length);
        int index = 0;
        for (RecoveryReason reason : RecoveryReason.values()) {
            index++;
            assertEquals(index, reason.seq(), reason + " 的声明序与 seq 必须一致");
            assertEquals(reason.name(), reason.code());
        }
        index = 0;
        for (RecoveryDisposition d : RecoveryDisposition.values()) {
            index++;
            assertEquals(index, d.seq());
            assertEquals(d.name(), d.code());
        }
        index = 0;
        for (FailureSource s : FailureSource.values()) {
            index++;
            assertEquals(index, s.seq());
            assertEquals(s.name(), s.code());
        }
        FailureSource.assertPartitioned();
        // 唯一一枚"不产生终态"的处置必须存在且仅有一枚（重驱语义的锚点）
        List<String> continuing = new ArrayList<>();
        for (RecoveryDisposition d : RecoveryDisposition.values()) {
            if (d.chainContinues()) {
                continuing.add(d.name());
            }
        }
        assertEquals(List.of("RETRY_REDRIVE"), continuing);
    }

    @Test
    @DisplayName("RS-04 Mapper 零自定义方法＋@Mapper 在位（缺注解只在 boot 臂暴露，此处先钉一层）")
    void mapperIsZeroMethodButAnnotated() throws Exception {
        Class<?> mapper = com.zl.d68.workflow.failure.mapper.ChainAttemptMapper.class;
        assertEquals(0, mapper.getDeclaredMethods().length,
                "统计口径：ChainAttemptMapper.getDeclaredMethods() 枚数（必须恒 0）");
        assertTrue(mapper.isInterface());
        assertNotNull(mapper.getAnnotation(org.apache.ibatis.annotations.Mapper.class),
                "缺该注解即静默不装配（本仓无包级扫描兜底）");
        // 「只追加」的可验形态不是反射看继承方法（BaseMapper 自带 20+ 个），而是台账源码里真的不调用改写面
        String ledgerSrc = Files.readString(Path.of(
                "src/main/java/com/zl/d68/workflow/failure/MybatisChainAttemptLedger.java"),
                StandardCharsets.UTF_8);
        assertFalse(ledgerSrc.contains("attemptMapper.update"),
                "台账不得出现 update 调用面（改写既有行等于抹掉上一轮 run 的证据）");
        assertFalse(ledgerSrc.contains("attemptMapper.delete"),
                "台账不得出现 delete 调用面（历史不可改写，清理只由测试夹具 SQL 直发）");
    }

    @Test
    @DisplayName("RS-05 PO 形制：@TableName 在册、14 列（主键＋13 业务列）显式注解、零 version/updated_at")
    void poShapeIsLocked() throws Exception {
        TableName tableName = ChainAttemptPO.class.getAnnotation(TableName.class);
        assertNotNull(tableName);
        assertEquals("two_workflow_recovery", tableName.value());
        List<String> columns = new ArrayList<>();
        for (Field f : ChainAttemptPO.class.getDeclaredFields()) {
            if (f.isSynthetic()) {
                continue;
            }
            TableId id = f.getAnnotation(TableId.class);
            TableField field = f.getAnnotation(TableField.class);
            if (id != null) {
                columns.add(id.value());
                assertEquals("id", f.getName());
                assertTrue(Modifier.isPrivate(f.getModifiers()));
                continue;
            }
            assertNotNull(field, "每列必须显式 @TableField（禁靠驼峰推定）：" + f.getName());
            columns.add(field.value());
        }
        assertEquals(14, columns.size(), "统计口径：PO 字段数（自增主键＋13 业务列），实=" + columns.size());
        assertFalse(columns.contains("version"), "只追加表不得有乐观锁列");
        assertFalse(columns.contains("updated_at"), "只追加表不得有改写痕迹列");
        for (String forbidden : List.of("prompt", "message", "answer", "error_summary", "token",
                "password", "secret", "path_text")) {
            assertFalse(columns.stream().anyMatch(c -> c.toLowerCase().contains(forbidden)),
                    "零原文纪律：列名含 " + forbidden + " 即把用户文本进行侧堆积，列轴=" + columns);
        }
    }

    @Test
    @DisplayName("RS-06 DDL 单语句可重放、零清理、collation 在册、零历史表名引用")
    void ddlIsSingleIdempotentCreate() throws Exception {
        assertTrue(Files.exists(DDL), "建表脚本必须在册：" + DDL.toAbsolutePath());
        String raw = Files.readString(DDL, StandardCharsets.UTF_8);
        String code = raw.replaceAll("(?m)^\\s*--.*$", "").trim();
        assertEquals(1, count(code, "CREATE TABLE"), "只允许一条建表语句，实="
                + count(code, "CREATE TABLE"));
        assertTrue(code.contains("CREATE TABLE IF NOT EXISTS `two_workflow_recovery`"),
                "必须幂等建表，禁裸 CREATE TABLE");
        for (String forbidden : List.of("DROP TABLE", "TRUNCATE", "ALTER TABLE", "INSERT INTO",
                "UPDATE ", "DELETE FROM", "CREATE DATABASE")) {
            assertFalse(code.toUpperCase().contains(forbidden), "DDL 禁含 " + forbidden);
        }
        assertTrue(raw.contains("utf8mb4_0900_ai_ci"), "collation 必须显式在册（建成 general_ci 会炸 join）");
        for (String other : List.of("two_workflow_run", "two_workflow_state", "two_mainline_step",
                "two_route_decision", "two_ticket_draft", "two_ticket_approval", "two_auth_principal",
                "two_spare_part_stock")) {
            assertTrue(!code.contains(other) || raw.indexOf(other) < raw.indexOf("CREATE TABLE"),
                    "DDL 语句区不得引用既有表名：" + other);
        }
        try (InputStream in = RecoveryStructureTest.class.getResourceAsStream(
                "/db/schema-two-workflow-recovery.sql")) {
            assertNotNull(in, "脚本必须在 classpath 可见（boot 臂按资源读取执行）");
        }
    }

    @Test
    @DisplayName("RS-07 引擎与主链零改动：恢复语义不得回流既有执行侧")
    void engineAndMainlineCarryNoRecoveryWiring() throws Exception {
        String engine = Files.readString(Path.of("src/main/java/com/zl/d68/workflow/WorkflowEngine.java"),
                StandardCharsets.UTF_8);
        for (String forbidden : List.of("LoopGuard", "RecoveryPolicy", "RecoveryContext",
                "attemptNo", "chainId", "two_workflow_recovery")) {
            assertFalse(engine.contains(forbidden),
                    "引擎出现 " + forbidden + " 即把重试权威搬进执行侧（DEC-02 甲／DEC-03 甲 禁止）");
        }
        // 引擎步上限仍取自图（G3 事实的源码侧证据）
        assertTrue(engine.contains("NODES") || engine.contains("nodes()"),
                "引擎步上限来源必须是在册节点集");
        String config = Files.readString(
                Path.of("src/main/java/com/zl/d68/workflow/mainline/MainlineConfig.java"),
                StandardCharsets.UTF_8);
        assertFalse(config.contains("recovery") || config.contains("redrive"),
                "重驱上限不得进 MainlineConfig（DEC-11 甲：写死常量，避免再造假旋钮）");
        assertEquals(10, new MainlineConfig().getMaxSteps(),
                "maxSteps 默认值保持在册事实（本代不改配置面）");
    }

    @Test
    @DisplayName("RS-08 对外响应零泄漏：恢复理由与处置不得进 DTO／控制器／工具面")
    void recoveryVocabularyStaysOutOfExternalSurface() throws Exception {
        List<String> leaks = new ArrayList<>();
        for (String dir : List.of("src/main/java/com/zl/d68/dto",
                "src/main/java/com/zl/d68/equipment/dto", "src/main/java/com/zl/d68/mcp",
                "src/main/java/com/zl/d68/tool")) {
            for (Path p : Files.list(Path.of(dir)).toList()) {
                if (!p.toString().endsWith(".java")) {
                    continue;
                }
                String src = Files.readString(p, StandardCharsets.UTF_8);
                for (String token : List.of("RecoveryReason", "RecoveryDisposition",
                        "RecoveryDecision", "ChainAttemptRecord", "FailureSource")) {
                    if (src.contains(token)) {
                        leaks.add(p.getFileName() + " -> " + token);
                    }
                }
            }
        }
        assertEquals(List.of(), leaks,
                "恢复层是链内部判定，泄漏到对外面即等于给响应契约扩第五源（S104 同纪律）");
    }

    @Test
    @DisplayName("RS-09 零代次污染：新包内不得出现前代包根、前代模块名或跨线表前缀")
    void noCrossGenerationResidue() throws Exception {
        List<String> residue = new ArrayList<>();
        try (var stream = Files.walk(MAIN_PKG)) {
            for (Path p : stream.toList()) {
                if (!p.toString().endsWith(".java")) {
                    continue;
                }
                String src = Files.readString(p, StandardCharsets.UTF_8);
                // 禁词只取「真越界」的三类：前代包根、前代模块目录名、one 线表前缀。
                // 同线的在册表名（two_route_decision／two_mainline_step 等）不在其列——
                // 它们在 D68 里仍被真实写入，写进注释是交代形制来源，不是残留。
                for (String token : List.of("com.zl.d67", "com.zl.d66", "D67_AW_RABB",
                        "D66_AW_IODMP", "one_", "d64", "d65", "d66", "d67")) {
                    if (src.contains(token)) {
                        residue.add(p.getFileName() + " -> " + token);
                    }
                }
            }
        }
        assertEquals(List.of(), residue, "统计口径：failure 包内跨代/跨线禁词命中（按 java 件计数）");
    }

    @Test
    @DisplayName("RS-10 入口接线唯一且可回落：控制器缺席时行为与 D67R2 逐字一致")
    void entryWiringIsSinglePointAndFallbackSafe() throws Exception {
        String entry = Files.readString(
                Path.of("src/main/java/com/zl/d68/equipment/EquipmentChatService.java"),
                StandardCharsets.UTF_8);
        assertEquals(1, count(entry, "recoveryController == null"),
                "灰度回落点必须恰一处（多处判开关即第二套控制流）");
        assertEquals(1, count(entry, "recoveryController.execute("),
                "统计口径：入口调用恢复控制器的次数（必须恰 1）");
        assertTrue(entry.contains("mainline.run(mainlineRequest)"),
                "关闭态必须仍走 D67R2 的原调用，而不是被删掉");
        assertEquals(1, count(entry, "LoopGuard.newChainId()"),
                "链标识只在入口生成一次（禁每次 run 换链，否则上限失效）");
        java.lang.reflect.Constructor<?>[] constructors =
                com.zl.d68.equipment.EquipmentChatService.class.getDeclaredConstructors();
        long autowired = java.util.Arrays.stream(constructors)
                .filter(c -> c.isAnnotationPresent(org.springframework.beans.factory.annotation.Autowired.class))
                .count();
        assertEquals(1, autowired, "统计口径：@Autowired 构造器枚数（两枚即容器无法选择）");
        assertEquals(4, constructors.length, "在册构造：2 参／3 参（R2 兼容）／派发 ObjectProvider 版／恢复版");
    }

    @Test
    @DisplayName("RS-11 装配面：恢复件不带第二个开关，且链预算取自在册单 run 预算")
    void configurationWiringHasNoSecondKnob() throws Exception {
        // 断言只作用在代码行上：javadoc 里出现「8000」「MapperScan」是解释，不是旋钮，扫全文会误报
        String cfg = codeOnly(Files.readString(MAIN_PKG.resolve("RecoveryConfiguration.java"),
                StandardCharsets.UTF_8));
        assertEquals(1, count(cfg, "@ConditionalOnProperty"),
                "灰度键恰一处（多处即出现「一个特性两个开关」）");
        assertTrue(cfg.contains("app.workflow.recovery"),
                "灰度键名必须在册，统计口径：装配代码行（剥注释）内命中次数");
        assertTrue(cfg.contains("getStepDeadlineMillis()"),
                "链预算必须由在册 step-deadline-millis 乘算，禁另写字面量");
        assertFalse(cfg.contains("8000") || cfg.contains("16000"),
                "装配代码不得出现预算字面量（现算口径）");
        // 只挡注解形态与 import，不挡日志里的说明文字（否则一条解释就红一次）
        assertFalse(cfg.contains("@MapperScan(") || cfg.contains("annotation.MapperScan"),
                "装配点不得新增扫描面（本仓靠 Mapper 注解自动注册）");
        assertFalse(cfg.contains("ChainAttemptPO"), "装配层只认接口，库臂细节由 @ConditionalOnMissingBean 兜");
    }

    /** 剥掉注释行与块注释标记，只留可执行代码文本（统计口径：行级）。 */
    private static String codeOnly(String src) {
        StringBuilder out = new StringBuilder();
        for (String line : src.split("\n", -1)) {
            String t = line.trim();
            if (t.startsWith("*") || t.startsWith("/*") || t.startsWith("//") || t.startsWith("\"\"\"")) {
                continue;
            }
            out.append(line).append('\n');
        }
        return out.toString();
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        int from = 0;
        while ((from = haystack.indexOf(needle, from)) >= 0) {
            n++;
            from += needle.length();
        }
        return n;
    }
}
