package com.zl.d68.workflow.failure;

import com.zl.d68.workflow.failure.mapper.ChainAttemptMapper;
import com.zl.d68.workflow.mainline.MainlineConfig;
import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.model.WorkflowNode;
import com.zl.d68.workflow.state.WorkflowRunState;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RB 族｜{@code two_workflow_recovery} 真容器臂（DEC-07 甲 建表 ＋ DEC-08 甲 链轴 ＋ DEC-09 甲 接线）。
 *
 * <p><b>本族存在的理由——四件事在替身上永远为真</b>：
 * ① {@code ChainAttemptMapper} 真的被扫成 bean（本仓 {@code @MapperScan} 命中 0，缺 {@code @Mapper}
 * 时容器只会静默退化到内存臂，业务侧表现为「启动正常、台账不落库」）；
 * ② {@link RecoveryConfiguration} 装配出的台账确实是 <b>MyBatis 臂</b>而非内存臂
 * （由 {@link WorkflowRecoveryController#ledgerKind()} 现读，不靠推定）；
 * ③ 真表 14 列（自增主键＋13 业务列）的<b>列名与列宽</b>真容得下在册码值最长串（{@code VARCHAR(32)} 配 33 字符码值
 * 是运行期 1406，而不是编译错误）；
 * ④ {@code uk_two_workflow_recovery_attempt} 真在库面上生效——幂等返 0 这条判据必须来自真冲突。</p>
 *
 * <p><b>库面动作范围（严格限于已授权项）</b>：仅执行本代在册 DDL
 * （单条 {@code CREATE TABLE IF NOT EXISTS}，DEC-07 甲）；写入行一律
 * {@code tenant_id} 以 {@code two-fixture-} 打头，{@code @AfterAll} 显式
 * {@code DELETE ... WHERE tenant_id LIKE 'two-fixture-%'} 清理并留痕；
 * 对其余 {@code two_} 表只做 {@code COUNT(*)} 快照，零写入零改结构。</p>
 *
 * <p><b>门控</b>：{@code D68_BOOT_RUN=true} 缺位时整类跳过并记 {@code NOT RUN}，
 * 与 D66/D67 的 boot 臂同纪律。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
@EnabledIfEnvironmentVariable(named = "D68_BOOT_RUN", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "app.access.enabled=false",
        "logging.level.root=WARN",
        "app.tool.ledger-path=docs/temp_docs/D68/boot/tool-ledger.jsonl",
        "app.tool.exec-record-path=docs/temp_docs/D68/boot/tool-exec-record.jsonl",
        "app.workflow.recovery.enabled=true",
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(RecoveryBootTest.RbfBootTestFixture.class)
@DisplayName("RB 族｜two_workflow_recovery 真容器：装配、列轴对账、唯一键幂等与夹具清理")
class RecoveryBootTest {

    private static final String TABLE = "two_workflow_recovery";

    private static final String FIXTURE_TENANT = "two-fixture-d68-recovery";

    private static final Path EVIDENCE = Path.of("../../docs/evidence/D68/db/boot-workflow-recovery.md");

    private static final List<String> FRAMES = new ArrayList<>();

    private static final Map<String, String> ROW_BASELINE = new LinkedHashMap<>();

    /** 本族写入过的链标识（清理与对账共用，禁按表全清）。 */
    private static final List<String> WRITTEN_CHAINS = new ArrayList<>();

    private static final LocalDateTime DECIDED = LocalDateTime.of(2026, 12, 21, 11, 0, 0);

    private static String chainA;

    private static String chainB;

    private static String chainC;

    @Autowired
    void bindDataSource(DataSource injected) {
        dataSource = injected;
    }

    private static DataSource dataSource;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private ChainAttemptLedger ledger;

    @Autowired
    private WorkflowRecoveryController controller;

    @BeforeAll
    void applyRegisteredDdlAndSnapshot() throws Exception {
        Files.createDirectories(Path.of("docs/temp_docs/D68/boot"));
        chainA = LoopGuard.newChainId();
        chainB = LoopGuard.newChainId();
        chainC = LoopGuard.newChainId();
        String ddl = readRegisteredDdl();
        // 幂等自证：同一脚本连执行两次不得报错（DEC-07 甲 授权的就是这一条语句）
        for (int i = 0; i < 2; i++) {
            try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
                s.executeUpdate(ddl);
            }
        }
        frame("DDL 已执行两次（幂等自证）：" + TABLE);
        for (String table : twoTables()) {
            ROW_BASELINE.put(table, String.valueOf(countOf(table, "1=1")));
        }
        frame("前态全部 two_ 表行数基线 = " + ROW_BASELINE);
        // 「前态 0 行」只能对自己的夹具链断言：F8 接线后灰度默认在，
        // 其它 boot 用例经入口跑主链时会各落一行（一次 run 一行，正是本表语义），
        // 那些行属它们的租户，本族不代删（§16 已登记）。
        assertEquals(0L, countOf(TABLE, "tenant_id LIKE 'two-fixture-%'"),
                "统计口径：本族夹具租户残留行数（非 0＝上一轮清理没跑完）");
        frame("本表前态全表行数 = " + countOf(TABLE, "1=1") + "（含其它 boot 用例经入口落的真实行）");
        frame("台账实现类 = " + ledger.getClass().getName());
        frame("控制器 = " + controller.ledgerKind() + "，重驱上限=" + controller.redriveCap()
                + "，最坏链步数=" + controller.chainStepUpperBound()
                + "，链预算=" + controller.chainDeadlineMillis() + "ms");
    }

    // ==================== RB-1 容器装配 ====================

    @Test
    void rb01_container_wiring() {
        assertEquals(1, context.getBeanNamesForType(ChainAttemptMapper.class).length,
                "统计口径：ChainAttemptMapper 的 bean 枚数（必须恰 1）");
        assertEquals(1, context.getBeanNamesForType(ChainAttemptLedger.class).length,
                "统计口径：ChainAttemptLedger 同型 bean 枚数（两枚即按类型注入会打 NoUniqueBean）");
        assertEquals(1, context.getBeanNamesForType(WorkflowRecoveryController.class).length,
                "统计口径：恢复控制器 bean 枚数");
        assertTrue(MybatisChainAttemptLedger.class.isInstance(ledger),
                "boot 形态下台账必须是库臂；退化成内存臂说明 @Mapper 未生效，实="
                        + ledger.getClass().getName());
        assertEquals("MybatisChainAttemptLedger", controller.ledgerKind());
        assertEquals(1, controller.redriveCap(), "DEC-11 甲：常量 1");
        assertEquals(16, controller.chainStepUpperBound(), "8 节点×(1+1)＝16 步");
        // 同型时钟必须恰 1 枚（本装配不声明第二个 MainlineClock）
        assertEquals(1, context.getBeanNamesForType(
                com.zl.d68.workflow.mainline.MainlineClock.class).length,
                "统计口径：MainlineClock 同型 bean 枚数（D66 唯一提供）");
        String[] clocks = context.getBeanNamesForType(
                com.zl.d68.workflow.mainline.MainlineClock.class);
        frame("MainlineClock bean 名册 = " + Arrays.toString(clocks));
    }

    // ==================== RB-2 列轴三口径 ====================

    @Test
    void rb02_column_axis_three_calibers() throws Exception {
        List<String> columns = new ArrayList<>();
        Map<String, Integer> widths = new LinkedHashMap<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COLUMN_NAME, CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS"
                             + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? ORDER BY ORDINAL_POSITION")) {
            ps.setString(1, TABLE);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    columns.add(rs.getString(1));
                    int len = rs.getInt(2);
                    widths.put(rs.getString(1), rs.wasNull() ? -1 : len);
                }
            }
        }
        frame("库面列轴 = " + columns);
        frame("列宽轴 = " + widths);
        List<String> declared = declaredColumns();
        assertEquals(declared, columns, "统计口径：库面 14 列必须与 DDL／PO 声明序同名同序");
        // 口径① 表存在：information_schema 恰 1 命中（库面事实，不靠「能 SELECT」反推）
        // 注：countOf 会给表名加反引号，跨库限定名不能走它，这里单开口径。
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM information_schema.TABLES"
                        + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=?")) {
            ps.setString(1, TABLE);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(1L, rs.getLong(1), "统计口径：本库内该表名命中数（必须恰 1）");
            }
        } catch (java.sql.SQLException ex) {
            throw new IllegalStateException("RB-02 表存在口径查询失败：" + ex.getMessage(), ex);
        }
        // 口径②③ 必须挂在<b>本例自带的探针链</b>上：JUnit 方法序不保证 RB-02 先于 RB-03，
        // 拿全表行数当「有没有数据」的判据，等于把别的用例的写入当自己的证据（口径污染）。
        String probeChain = LoopGuard.newChainId();
        assertEquals(1, ledger.append(record(probeChain, "WFS-" + "e7".repeat(16), 1,
                FailureSource.MODEL_TIMEOUT, WorkflowFailureCode.MODEL_TIMEOUT,
                WorkflowNode.RETRIEVE, RecoveryDisposition.TERMINATE,
                RecoveryReason.BLOCKED_BY_CHAIN_BUDGET, WorkflowRunState.FAILED, 4, 0L)),
                "探针行入账必须影响 1 行");
        WRITTEN_CHAINS.add(probeChain);
        assertEquals(1L, countOf(TABLE, "chain_id='" + probeChain + "'"), "口径② 有数据＝真");
        assertEquals(0L, countOf(TABLE, "chain_id='" + probeChain + "' AND attempt_no=2"),
                "口径② 的负向半边：同链第二次尝试无行——空结果是「没写过」，不是失败，也不是表为空");
        // 口径③ 可查询：九列投影按探针链过滤真能取回，且轴值非空
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(
                "SELECT chain_id, run_id, tenant_id, attempt_no, source_code, failure_code,"
                        + " failed_node, disposition_code, reason_code FROM `" + TABLE
                        + "` WHERE chain_id=? ORDER BY id")) {
            ps.setString(1, probeChain);
            try (ResultSet rs = ps.executeQuery()) {
                assertEquals(9, rs.getMetaData().getColumnCount(), "口径③ 投影列数＝9");
                assertTrue(rs.next(), "口径③ 可查询＝探针行真能取回");
                assertEquals(probeChain, rs.getString(1));
                assertEquals(FIXTURE_TENANT, rs.getString(3));
                assertEquals(1, rs.getInt(4));
                assertEquals("MODEL_TIMEOUT", rs.getString(5));
                assertEquals("TERMINATE", rs.getString(8));
                assertEquals("BLOCKED_BY_CHAIN_BUDGET", rs.getString(9));
                assertFalse(rs.next(), "统计口径：探针链行数（必须恰 1，重复入账即唯一键失效）");
            }
        } catch (java.sql.SQLException ex) {
            throw new IllegalStateException("RB-02 九列投影失败：" + ex.getMessage(), ex);
        }
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            assertThrows(java.sql.SQLException.class,
                    () -> s.executeQuery("SELECT prompt_text FROM `" + TABLE + "`"),
                    "零原文纪律：本表不得存在 prompt_text 列");
        }
        // 列宽必须容得下在册最长码值（否则运行期 1406 而不是编译错误）
        int longestFailure = longestName(WorkflowFailureCode.values());
        int longestState = longestName(WorkflowRunState.values());
        assertTrue(widths.get("failure_code") >= longestFailure,
                "failure_code 列宽 " + widths.get("failure_code") + " < 在册最长码值 " + longestFailure);
        assertTrue(widths.get("closing_state") >= longestState);
        assertTrue(widths.get("chain_id") >= 36, "WFC-＋32hex＝36 字符");
        assertFalse(columns.contains("updated_at") || columns.contains("version"));
    }

    // ==================== RB-3 真库写两行并回读 ====================

    @Test
    void rb03_append_two_attempts_and_read_back() {
        String run1 = "WFS-" + "a1".repeat(16);
        String run2 = "WFS-" + "a2".repeat(16);
        assertEquals(1, ledger.append(record(chainA, run1, 1, FailureSource.TOOL_FAILURE,
                WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE,
                RecoveryDisposition.RETRY_REDRIVE, RecoveryReason.REDRIVE_ALLOWED,
                WorkflowRunState.RUNNING, 4, 12_000L)));
        assertEquals(1, ledger.append(record(chainA, run2, 2, FailureSource.TOOL_FAILURE,
                WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE,
                RecoveryDisposition.TERMINATE, RecoveryReason.BLOCKED_BY_ATTEMPT_CAP,
                WorkflowRunState.FAILED, 4, 9_000L)));
        WRITTEN_CHAINS.add(chainA);

        List<ChainAttemptRecord> held = ledger.findByChainId(chainA);
        assertEquals(2, held.size());
        ChainAttemptRecord first = held.get(0);
        assertEquals(run1, first.runId());
        assertEquals(RecoveryDisposition.RETRY_REDRIVE.name(), first.disposition());
        assertEquals(WorkflowRunState.RUNNING.code(), first.closingState());
        assertEquals(12_000L, first.budgetRemainedMs());
        assertEquals(FIXTURE_TENANT, first.tenantId());
        assertNotNull(first.decidedAt());
        assertEquals(2, ledger.attemptsOf(chainA));
        assertTrue(ledger.chainCount() >= 1,
                "统计口径：DISTINCT chain_id 现算至少 1 枚（本族写入链在册）");
    }

    // ==================== RB-4 唯一键幂等 ====================

    @Test
    void rb04_unique_key_replay_is_idempotent() {
        String run = "WFS-" + "b3".repeat(16);
        ChainAttemptRecord row = record(chainB, run, 1, FailureSource.EVIDENCE_EMPTY,
                WorkflowFailureCode.NO_EVIDENCE, WorkflowNode.RETRIEVE,
                RecoveryDisposition.CLOSE_WITH_ANSWER, RecoveryReason.FALLBACK_BY_EMPTY_EVIDENCE,
                WorkflowRunState.SUCCEEDED, 4, 8_000L);
        assertEquals(1, ledger.append(row));
        WRITTEN_CHAINS.add(chainB);
        ChainAttemptRecord replay = new ChainAttemptRecord(row.chainId(), row.runId(), row.tenantId(),
                row.attemptNo(), row.source(), row.failureCode(), row.failedNode(), row.disposition(),
                row.reason(), row.closingState(), row.executedNodes(), row.budgetRemainedMs(),
                DECIDED.plusMinutes(7));
        assertEquals(0, ledger.append(replay),
                "同 chain+attempt 且结论全等 → 库面唯一键冲突被处置为幂等（返 0 不落第二行）");
        assertEquals(1, ledger.attemptsOf(chainB));

        ChainAttemptRecord reroll = new ChainAttemptRecord(row.chainId(), row.runId(), row.tenantId(),
                row.attemptNo(), row.source(), row.failureCode(), row.failedNode(),
                RecoveryDisposition.TERMINATE.name(), row.reason(), WorkflowRunState.FAILED.code(),
                row.executedNodes(), row.budgetRemainedMs(), DECIDED.plusMinutes(9));
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> ledger.append(reroll));
        assertTrue(ex.getMessage().startsWith("WF_ATTEMPT_REJECT_REROLL"), "实=" + ex.getMessage());
        assertEquals(1, ledger.attemptsOf(chainB), "被拒的改写不得改动账面");
    }

    // ==================== RB-5 越上限行不落库 ====================

    @Test
    void rb05_over_cap_row_never_reaches_database() throws Exception {
        long before = countOf(TABLE, "1=1");
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> ledger.append(record(chainC, "WFS-" + "c4".repeat(16), 3,
                        FailureSource.TOOL_FAILURE, WorkflowFailureCode.TOOL_TIMEOUT,
                        WorkflowNode.RETRIEVE, RecoveryDisposition.TERMINATE,
                        RecoveryReason.BLOCKED_BY_ATTEMPT_CAP, WorkflowRunState.FAILED, 4, 0L)));
        assertTrue(ex.getMessage().startsWith("WF_LOOP_GUARD_TRIP"), "实=" + ex.getMessage());
        assertEquals(before, countOf(TABLE, "1=1"), "越限行必须在 Java 侧被拦下，库面计数不变");
        assertEquals(0, ledger.attemptsOf(chainC));
    }

    // ==================== RB-6 入口接线在真容器上成立 ====================

    /**
     * 入口是否真的拿到了恢复控制器，只能在真容器上验。
     *
     * <p>{@code EquipmentChatService} 有 4 枚构造器，其中带 {@code @Autowired} 的那枚经
     * {@code ObjectProvider} 取恢复件——纯单测里我手工传参，永远证不了「容器选的是这枚构造器、
     * 且取到的是同一个单例」。本例用反射读私字段，零库面写入：
     * 真跑一次主链会写 {@code two_mainline_step}／{@code two_workflow_state}，
     * 那与本族「其余表零漂移」的自证纪律直接冲突（DEC-07 授权范围只含本表）。</p>
     */
    @Test
    void rb06_entry_wiring_is_live_in_container() throws Exception {
        assertEquals(1, context.getBeanNamesForType(
                com.zl.d68.equipment.EquipmentChatService.class).length);
        Object entry = context.getBean(com.zl.d68.equipment.EquipmentChatService.class);
        java.lang.reflect.Field field = com.zl.d68.equipment.EquipmentChatService.class
                .getDeclaredField("recoveryController");
        field.setAccessible(true);
        Object injected = field.get(entry);
        assertNotNull(injected, "入口未拿到恢复控制器（灰度键或构造器选择失效，接线等于没做）");
        assertSame(controller, injected,
                "入口拿到的必须是同一个恢复控制器单例（第二实例会让上限各算各的）");
        frame("入口接线自证：EquipmentChatService.recoveryController == 容器单例");
        // 在册配置侧的护栏值（链预算必须由单 run 预算乘算，非新常量）
        MainlineConfig config = context.getBean(MainlineConfig.class);
        assertEquals(config.getStepDeadlineMillis() * 2L, controller.chainDeadlineMillis(),
                "统计口径：链预算＝step-deadline-millis×(重驱上限＋1)");
        assertEquals(16, controller.chainStepUpperBound());
    }

    // ==================== RB-7 夹具清理与零串表自证 ====================

    @AfterAll
    void cleanFixtureAndProveNoCollateral() throws Exception {
        List<String> notes = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "DELETE FROM `" + TABLE + "` WHERE tenant_id LIKE ?")) {
            ps.setString(1, "two-fixture-%");
            int deleted = ps.executeUpdate();
            notes.add("夹具清理 DELETE 影响行数 = " + deleted + "（口径：tenant_id LIKE 'two-fixture-%'）");
        }
        notes.add("清理后本表行数 = " + countOf(TABLE, "1=1"));
        List<String> drifted = new ArrayList<>();
        for (Map.Entry<String, String> e : ROW_BASELINE.entrySet()) {
            if (TABLE.equals(e.getKey())) {
                continue;
            }
            String now = String.valueOf(countOf(e.getKey(), "1=1"));
            if (!now.equals(e.getValue())) {
                drifted.add(e.getKey() + ":" + e.getValue() + "->" + now);
            }
        }
        notes.add("其余 two_ 表行数漂移集 = " + drifted + "（必须空集）");
        notes.add("本族写入过的链 = " + WRITTEN_CHAINS);
        writeEvidence(notes);
    }

    /**
     * 上下文撑位桩（与 {@code RouteDecisionBootTest.RtbBootTestFixture} 同一形制、同一理由）。
     *
     * <p>本机 {@code app.vectorstore.pgvector.enabled=false}（无 PG 实例）时，
     * {@code MainlineConfiguration#mainlineDependencies} 的第 8 个参数取不到
     * {@code SimilarityRetrievalService}，容器 refresh 直接 {@code NoSuchBeanDefinitionException}
     * ——这是<b>环境缺件</b>，不是本代缺陷（D67 已在册同条结论）。</p>
     *
     * <p><b>本族不调用这三枚桩的任何方法</b>：判据全落在真库回读与容器装配事实上
     * （RB-6 已刻意改为反射读私字段，不真跑主链，避免写前代表）。
     * 因此不存在「用 mock 制造假绿」——桩在这里的作用域仅是把上下文撑起来。</p>
     */
    @org.springframework.boot.test.context.TestConfiguration
    static class RbfBootTestFixture {

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d68.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d68.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d68.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d68.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d68.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d68.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }

    // ---------- 工具 ----------

    private static ChainAttemptRecord record(String chainId, String runId, int attemptNo,
                                             FailureSource source, WorkflowFailureCode code,
                                             WorkflowNode node, RecoveryDisposition disposition,
                                             RecoveryReason reason, WorkflowRunState state,
                                             int executedNodes, long budgetRemainedMs) {
        return new ChainAttemptRecord(chainId, runId, FIXTURE_TENANT, attemptNo, source.name(),
                code.name(), node.name(), disposition.name(), reason.name(), state.code(),
                executedNodes, budgetRemainedMs, DECIDED);
    }

    /** 在册 DDL 原文（资源件，与 {@code WorkflowMainlineLedgerTest} 同一读取口径）。 */
    private static String readRegisteredDdl() throws Exception {
        try (InputStream in = RecoveryBootTest.class.getResourceAsStream(
                "/db/schema-two-workflow-recovery.sql")) {
            assertNotNull(in, "DDL 资源件必须在册：/db/schema-two-workflow-recovery.sql");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** PO 声明列序（与 DDL 同序，反射现算而非手抄）。 */
    private static List<String> declaredColumns() throws Exception {
        List<String> out = new ArrayList<>();
        for (java.lang.reflect.Field f : ChainAttemptPO.class.getDeclaredFields()) {
            if (f.isSynthetic()) {
                continue;
            }
            com.baomidou.mybatisplus.annotation.TableId id =
                    f.getAnnotation(com.baomidou.mybatisplus.annotation.TableId.class);
            if (id != null) {
                out.add(id.value());
                continue;
            }
            com.baomidou.mybatisplus.annotation.TableField field =
                    f.getAnnotation(com.baomidou.mybatisplus.annotation.TableField.class);
            assertNotNull(field, "字段缺 @TableField：" + f.getName());
            out.add(field.value());
        }
        return out;
    }

    private static int longestName(Enum<?>[] values) {
        int max = 0;
        for (Enum<?> v : values) {
            max = Math.max(max, v.name().length());
        }
        return max;
    }

    private static List<String> twoTables() throws Exception {
        List<String> tables = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT TABLE_NAME FROM information_schema.TABLES"
                     + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME LIKE 'two\\_%'"
                     + " ORDER BY TABLE_NAME")) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        return tables;
    }

    private static long countOf(String table, String predicate) throws Exception {
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM `" + table + "` WHERE " + predicate)) {
            return rs.next() ? rs.getLong(1) : -1L;
        }
    }

    private static void frame(String note) {
        FRAMES.add(note);
    }

    private static void writeEvidence(List<String> notes) {
        try {
            Files.createDirectories(EVIDENCE.getParent());
            StringBuilder sb = new StringBuilder();
            sb.append("# D68 RB 族｜two_workflow_recovery 真容器臂证据\n\n");
            sb.append("- 生成方式：`RecoveryBootTest`（门控 `D68_BOOT_RUN=true`）\n");
            sb.append("- 表名：`").append(TABLE).append("`；夹具租户前缀：`two-fixture-`\n\n");
            sb.append("## 过程留痕\n\n");
            for (String f : FRAMES) {
                sb.append("- ").append(f).append("\n");
            }
            sb.append("\n## 收尾与清理\n\n");
            for (String n : notes) {
                sb.append("- ").append(n).append("\n");
            }
            String text = sb.toString().replace("\r\n", "\n");
            Files.writeString(EVIDENCE, text, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("RB 证据件写入失败：" + ex, ex);
        }
    }
}
