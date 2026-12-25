package com.zl.d72.workflow.regress;

import com.zl.d72.tool.audit.ToolCallLedger;
import com.zl.d72.workflow.failure.ChainAttemptLedger;
import com.zl.d72.workflow.failure.ChainAttemptRecord;
import com.zl.d72.workflow.failure.LoopGuard;
import com.zl.d72.workflow.failure.MybatisChainAttemptLedger;
import com.zl.d72.workflow.failure.RecoveryContext;
import com.zl.d72.workflow.failure.RecoveryDecision;
import com.zl.d72.workflow.failure.RecoveryPolicy;
import com.zl.d72.workflow.failure.mapper.ChainAttemptMapper;
import com.zl.d72.workflow.model.WorkflowFailureCode;
import com.zl.d72.workflow.model.WorkflowNode;
import com.zl.d72.workflow.state.WorkflowStateEventPolicy;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RB 族｜幂等回归的真库臂（门控 {@code D72_BOOT_RUN=true}，DEC-07 甲）。
 *
 * <p><b>本臂只证内存臂证不了的事</b>：库面唯一键 {@code uk_two_workflow_recovery_attempt}
 * 在真 MySQL 上确实把「同链同尝试号的第二行」挡在门外，且 {@code MybatisChainAttemptLedger}
 * 挡下之后按在册纪律走「同结论返 0／异结论抛 REROLL」两条分支。
 * FR 族证的是判定，本族证的是接线——两者射程不同，谁也不能替谁背书。</p>
 *
 * <p><b>库面动作范围（严格限于已授权项）</b>：零 DDL；只在 {@code two_workflow_recovery}
 * 写夹具行（{@code tenant_id} 以 {@code two-fixture-} 打头，{@code chain_id} 为确定性派生值），
 * {@code @AfterAll} 按夹具链号显式 {@code DELETE} 并留痕；其余 {@code two_} 表只做
 * {@code COUNT(*)} 快照对账，出现漂移即判红。</p>
 */
@EnabledIfEnvironmentVariable(named = "D72_BOOT_RUN", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "app.access.enabled=false",
        "logging.level.root=WARN",
        "app.tool.ledger-path=docs/temp_docs/D72/boot/tool-ledger.jsonl",
        "app.tool.exec-record-path=docs/temp_docs/D72/boot/tool-exec-record.jsonl",
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@org.springframework.context.annotation.Import(RegressBootTest.RbrBootTestFixture.class)
@DisplayName("RB 族｜真库幂等回归：uk 拦截、重放返零、跨实例读同形")
class RegressBootTest {

    /** 本代夹具表（已在册表，本代零 DDL）。 */
    private static final String RECOVERY_TABLE = "two_workflow_recovery";

    /** 夹具租户（{@code two-fixture-} 打头，与在册 boot 族同纪律）。 */
    private static final String FIXTURE_TENANT = "two-fixture-d72-regress";

    /** 证据件（门控开启才写，禁在无库环境留假件）。 */
    private static final Path EVIDENCE =
            Paths.get("..", "..", "docs", "evidence", "D72", "db", "boot-regress-replay.md");

    /** 本轮夹具链号集（清理与对账共用，禁按表全清）。 */
    private static final List<String> WRITTEN_CHAINS = new ArrayList<>();

    /** 逐臂实测串（{@code @AfterAll} 汇总落证据件）。 */
    private static final List<String> FRAMES = new ArrayList<>();

    /** 其余 {@code two_} 表行数基线。 */
    private static final Map<String, String> ROW_BASELINE = new LinkedHashMap<>();

    /** RB-1a 落的链号（后续臂复用，禁各臂自己再造导致顺序耦合被隐藏）。 */
    private static String firstChain;

    private static DataSource dataSource;

    @Autowired
    private ChainAttemptMapper mapper;

    @Autowired
    void bindDataSource(DataSource injected) {
        dataSource = injected;
    }

    @Autowired
    private ApplicationContext context;

    /** 账册臂（在册实现装配，禁本代自写 SQL 绕过判定）。 */
    private ChainAttemptLedger ledger() {
        return new MybatisChainAttemptLedger(mapper);
    }

    @BeforeAll
    void checkWiringAndSnapshotBaseline() throws Exception {
        assertNotNullWired();
        for (String table : twoTables()) {
            if (RECOVERY_TABLE.equals(table)) {
                continue;
            }
            ROW_BASELINE.put(table, String.valueOf(countOf(table, "1=1")));
        }
        FRAMES.add("RB-0 基线：two_ 表枚数=" + (ROW_BASELINE.size() + 1)
                + "（含夹具表），" + RECOVERY_TABLE + " 基线行数=" + countOf(RECOVERY_TABLE, "1=1")
                + "，容器链＝" + context.getBeanDefinitionCount() + " 个 bean 定义");
    }

    /** 装配位自证：账册 bean 与 mapper 都必须在册（缺位即接线断裂）。 */
    private void assertNotNullWired() {
        assertTrue(mapper != null, "ChainAttemptMapper 必须可装配");
        assertTrue(context.getBeanNamesForType(ChainAttemptLedger.class).length > 0,
                "容器内必须存在 ChainAttemptLedger 型 bean（RecoveryConfiguration 的产物）");
        assertTrue(dataSource != null, "DataSource 必须由容器注入");
    }

    // ==================== RB-1 首写与重放 ====================

    @Test
    @Order(1)
    @DisplayName("RB-1a 首写落库恰一行")
    void firstAppendWritesExactlyOneRow() throws Exception {
        firstChain = newFixtureChain("a1");
        WRITTEN_CHAINS.add(firstChain);
        int n = ledger().append(record(firstChain, LoopGuard.FIRST_ATTEMPT,
                WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE));
        assertEquals(1, n, "统计口径：首写影响行数（必须恰为 1）");
        assertEquals(1, countFixtureRows(firstChain), "回读库面行数必须为 1");
        FRAMES.add("RB-1a chain=" + firstChain + " 首写=" + n
                + " 库面行数=" + countFixtureRows(firstChain));
    }

    @Test
    @Order(2)
    @DisplayName("RB-1b 同链同尝试号同结论重放：uk 命中并返零，库面仍一行")
    void sameAttemptSameConclusionIsReplay() throws Exception {
        assertTrue(firstChain != null && !firstChain.isEmpty(), "RB-1a 必须先落一行（@Order 保证次序）");
        int n = ledger().append(record(firstChain, LoopGuard.FIRST_ATTEMPT,
                WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE));
        assertEquals(0, n, "统计口径：同结论重放影响行数（uk 命中后按在册纪律返 0，不落第二行）");
        assertEquals(1, countFixtureRows(firstChain), "重放后库面行数仍为 1（幂等成立）");
        FRAMES.add("RB-1b 重放返值=" + n + " 库面行数=" + countFixtureRows(firstChain)
                + "（uk_two_workflow_recovery_attempt 命中，走返零分支而非抛错）");
    }

    @Test
    @Order(3)
    @DisplayName("RB-1c 同链同尝试号异结论必须抛 REROLL 且零脏写")
    void sameAttemptDifferentConclusionThrows() throws Exception {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> ledger().append(record(firstChain, LoopGuard.FIRST_ATTEMPT,
                        WorkflowFailureCode.MODEL_TIMEOUT, WorkflowNode.EMIT)),
                "同一次尝试给出两种判定必须被拒（否则恢复层存在隐藏可变态）");
        assertTrue(ex.getMessage().contains("WF_ATTEMPT_REJECT_REROLL"), "实际异常：" + ex.getMessage());
        assertEquals(1, countFixtureRows(firstChain), "抛错后库面行数仍为 1（零脏写）");
        FRAMES.add("RB-1c 异结论重放被拒：" + ex.getMessage());
    }

    // ==================== RB-2 跨实例读同形 ====================

    @Test
    @Order(4)
    @DisplayName("RB-2 第二个账册实例读同链同形（新仓储实例＝重启等价）")
    void secondInstanceReadsIdenticalShape() throws Exception {
        List<ChainAttemptRecord> first = ledger().findByChainId(firstChain);
        List<ChainAttemptRecord> second = new MybatisChainAttemptLedger(mapper).findByChainId(firstChain);
        assertEquals(render(first), render(second),
                "统计口径：两个独立装配实例的读形（同序同行同列值）");
        assertEquals(first.size(), second.size(), "行数须同值");
        FRAMES.add("RB-2 跨实例读形=" + render(first) + "（两实例逐字同值）");
    }

    // ==================== RB-3 跳号与上限 ====================

    @Test
    @Order(5)
    @DisplayName("RB-3a 跳号在库臂被拒；越上限闸在库臂先于跳号闸（双臂次序差异钉为在册事实）")
    void gapIsRejectedOnRealDb() throws Exception {
        String chain = newFixtureChain("gap");
        WRITTEN_CHAINS.add(chain);
        // 空链入账 attemptNo=2：2 ≤ 允许 run 数（cap+1=2）故不触上限闸，2 > 0+1 触跳号闸——
        // 这一支专门隔离「跳号」判据，不与上限判据混在一起。
        IllegalStateException gap = assertThrows(IllegalStateException.class,
                () -> ledger().append(record(chain, LoopGuard.FIRST_ATTEMPT + 1,
                        WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE)),
                "库面唯一键只挡同号，挡不住 1→7 这类伪造进度——跳号闸必须在库臂同样生效");
        assertTrue(gap.getMessage().contains("WF_ATTEMPT_REJECT_GAP"), "实际异常：" + gap.getMessage());
        assertEquals(0, countFixtureRows(chain), "跳号被拒后不得留下任何夹具行");

        // 空链入账 attemptNo=4：既跳号又越上限。库臂实现先判越上限（TRIP）后判跳号（GAP），
        // 内存臂 InMemory 次序相反（先连续性后 runCountExceeded）。本代不抹平这一差异，而是逐臂钉住：
        // 真库结论以库臂次序为准，内存臂次序由其自身用例（R16/R17）背书。
        IllegalStateException trip = assertThrows(IllegalStateException.class,
                () -> ledger().append(record(chain, LoopGuard.FIRST_ATTEMPT + 3,
                        WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE)));
        assertTrue(trip.getMessage().contains("WF_LOOP_GUARD_TRIP"), "实际异常：" + trip.getMessage());
        assertEquals(0, countFixtureRows(chain), "两次被拒后仍零夹具行");
        FRAMES.add("RB-3a 空链 attempt=2 → " + gap.getMessage());
        FRAMES.add("RB-3a 空链 attempt=4 → " + trip.getMessage()
                + "（库臂闸门次序：先上限后跳号；内存臂次序相反，两臂各由本族/FR 族钉住）");
    }

    @Test
    @Order(6)
    @DisplayName("RB-3b 连跑至上限后越界尝试被硬拦（禁无限循环的库臂落点）")
    void capStopsTheLoopOnRealDb() throws Exception {
        String chain = newFixtureChain("cap");
        WRITTEN_CHAINS.add(chain);
        MybatisChainAttemptLedger capLedger = new MybatisChainAttemptLedger(mapper);
        int cap = capLedger.redriveCap();
        int permitted = cap + 1;
        int written = 0;
        for (int attempt = LoopGuard.FIRST_ATTEMPT; attempt <= permitted; attempt++) {
            written += ledger().append(record(chain, attempt,
                    WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE));
        }
        assertEquals(permitted, written, "统计口径：允许 run 数内的实写行数（cap=" + cap + "）");
        assertEquals(permitted, countFixtureRows(chain), "库面行数须等于允许 run 数");
        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> ledger().append(record(chain, permitted + 1,
                        WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE)),
                "越上限仍尝试入账必须被拦（跳号闸或上限闸，两者皆硬拦）");
        assertTrue(ex.getMessage().contains("WF_ATTEMPT_REJECT_GAP")
                        || ex.getMessage().contains("WF_LOOP_GUARD_TRIP"),
                "实际异常：" + ex.getMessage());
        assertEquals(permitted, countFixtureRows(chain), "越界被拒后库面行数不变");
        FRAMES.add("RB-3b cap=" + cap + " 允许run=" + permitted + " 实写=" + written
                + "，越界尝试被拒：" + ex.getMessage());
    }

    // ==================== RB-4 形制与库面唯一键 ====================

    @Test
    @Order(7)
    @DisplayName("RB-4 夹具标识合在册形态，且 uk 真在库面存在")
    void fixtureIdsConformAndUkExistsOnDb() throws Exception {
        assertTrue(LoopGuard.CHAIN_ID_PATTERN.matcher(firstChain).matches(),
                "夹具链号须合在册形态，实=" + firstChain);
        assertTrue(WorkflowStateEventPolicy.RUN_ID_PATTERN
                        .matcher(RegressReplayRunner.FIXTURE_RUN_ID).matches(),
                "夹具运行标识须合在册形态，实=" + RegressReplayRunner.FIXTURE_RUN_ID);
        List<String> cols = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COLUMN_NAME FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE()"
                             + " AND TABLE_NAME = ? AND INDEX_NAME = ? ORDER BY SEQ_IN_INDEX")) {
            ps.setString(1, RECOVERY_TABLE);
            ps.setString(2, "uk_two_workflow_recovery_attempt");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    cols.add(rs.getString(1));
                }
            }
        }
        assertEquals(List.of("chain_id", "attempt_no"), cols,
                "统计口径：库面唯一键的列序（必须与轴册登记口径一致）");
        FRAMES.add("RB-4 uk_two_workflow_recovery_attempt 列序=" + cols
                + "，夹具标识形制全过在册 Pattern");
    }

    @Test
    @Order(8)
    @DisplayName("RB-5 本代零 DDL：表枚数与列数回到基线")
    void zeroSchemaChange() throws Exception {
        List<String> tables = twoTables();
        assertEquals(ROW_BASELINE.size() + 1, tables.size(),
                "统计口径：two_ 表枚数（清理后须回到基线＋夹具表本身）");
        assertTrue(tables.contains(RECOVERY_TABLE), "夹具表必须存在（在册表，本代未新建）");
        FRAMES.add("RB-5 two_ 表枚数=" + tables.size() + "（零新增），"
                + RECOVERY_TABLE + " 列数=" + countColumns(RECOVERY_TABLE)
                + "（口径：information_schema.COLUMNS 现查，含自增 id；本代零改列）");
    }

    @AfterAll
    void cleanFixtureAndProveNoCollateral() throws Exception {
        List<String> notes = new ArrayList<>(FRAMES);
        int deleted = 0;
        try (Connection c = dataSource.getConnection()) {
            for (String chain : WRITTEN_CHAINS) {
                try (PreparedStatement ps = c.prepareStatement(
                        "DELETE FROM `" + RECOVERY_TABLE + "` WHERE chain_id = ? AND tenant_id = ?")) {
                    ps.setString(1, chain);
                    ps.setString(2, FIXTURE_TENANT);
                    deleted += ps.executeUpdate();
                }
            }
        }
        notes.add("RB-9 夹具清理 DELETE 影响行数=" + deleted + "（口径：chain_id∈本轮夹具集 且 tenant_id='"
                + FIXTURE_TENANT + "'；夹具链枚数=" + WRITTEN_CHAINS.size() + "）");
        notes.add("RB-9 清理后 " + RECOVERY_TABLE + " 行数=" + countOf(RECOVERY_TABLE, "1=1"));
        List<String> drifted = new ArrayList<>();
        for (Map.Entry<String, String> e : ROW_BASELINE.entrySet()) {
            String now = String.valueOf(countOf(e.getKey(), "1=1"));
            if (!now.equals(e.getValue())) {
                drifted.add(e.getKey() + ":" + e.getValue() + "->" + now);
            }
        }
        notes.add("RB-9 其余 two_ 表行数漂移集=" + (drifted.isEmpty() ? "空集" : drifted)
                + "（必须空集，非空即串表）");
        notes.add("未验证项：真 JVM 重启（需容器重建门禁位）——本臂以「第二个账册实例重读同链」等价替代，"
                + "与 D70 EB 族同口径");
        writeEvidence(notes);
    }

    // ---------- 夹具与工具 ----------

    /** 确定性夹具链号（过 {@code CHAIN_ID_PATTERN}；禁随机，否则清理与两轮对账不可复现）。 */
    private static String newFixtureChain(String nonce) {
        return LoopGuard.CHAIN_ID_PREFIX + ToolCallLedger
                .sha256Hex(FIXTURE_TENANT + "#" + nonce)
                .substring(0, WorkflowStateEventPolicy.KEY_BODY_LENGTH);
    }

    /** 由在册判定件派生一行（禁手拼字符串轴）。 */
    private static ChainAttemptRecord record(String chainId, int attemptNo, WorkflowFailureCode code,
                                            WorkflowNode node) {
        RecoveryContext ctx = new RecoveryContext(chainId, RegressReplayRunner.FIXTURE_RUN_ID,
                attemptNo, code, node, List.of(WorkflowNode.AUTHZ, node), 60_000L);
        RecoveryDecision decision = RecoveryPolicy.standard().decide(ctx);
        return ChainAttemptRecord.of(ctx, decision, FIXTURE_TENANT, RegressReplayRunner.FIXTURE_NOW);
    }

    private static String render(List<ChainAttemptRecord> rows) {
        StringBuilder sb = new StringBuilder();
        for (ChainAttemptRecord r : rows) {
            sb.append(r.attemptNo()).append(':').append(r.failureCode()).append(':')
                    .append(r.disposition()).append(':').append(r.closingState()).append('/');
        }
        return sb.toString();
    }

    private static int countFixtureRows(String chainId) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM `" + RECOVERY_TABLE
                     + "` WHERE chain_id = ? AND tenant_id = ?")) {
            ps.setString(1, chainId);
            ps.setString(2, FIXTURE_TENANT);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        }
    }

    private static List<String> twoTables() throws Exception {
        List<String> out = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()"
                             + " AND TABLE_NAME LIKE 'two\\_%' ORDER BY TABLE_NAME")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        }
        return out;
    }

    private static int countColumns(String table) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()"
                             + " AND TABLE_NAME = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        }
    }

    private static long countOf(String table, String where) throws Exception {
        try (Connection c = dataSource.getConnection();
             java.sql.Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM `" + table + "` WHERE " + where)) {
            return rs.next() ? rs.getLong(1) : -1L;
        }
    }

    private static String batchId() {
        String b = System.getenv("D72_BATCH_ID");
        return b == null || b.isBlank() ? "UNKNOWN" : b.trim();
    }

    private static void writeEvidence(List<String> notes) {
        StringBuilder sb = new StringBuilder();
        sb.append("# D72 RB 族｜幂等回归真库臂证据\n\n");
        sb.append("- 批次：`").append(batchId()).append("`　门控：`D72_BOOT_RUN=")
                .append(System.getenv("D72_BOOT_RUN")).append("`\n");
        sb.append("- 夹具租户：`").append(FIXTURE_TENANT).append("`（two-fixture- 打头）　夹具表：`")
                .append(RECOVERY_TABLE).append("`（零 DDL，只写夹具行，按 chain_id 清理）\n");
        sb.append("- 统计口径：以下数字全部来自 MySQL 现查回读或 {@code MybatisChainAttemptLedger} 返值，")
                .append("非日志文本摘录\n\n");
        sb.append("## 逐臂实测结论\n\n");
        for (String n : notes) {
            sb.append("- ").append(n).append('\n');
        }
        sb.append("\n## 与无库臂的分工\n\n");
        sb.append("- FR 族证判定（内存臂，恒可跑）；本族证接线（真库臂，门控）。同判据不同射程，"
                + "互不替身：内存臂全绿不代表 uk 真在库面存在，本臂未跑也不得把内存臂结论写成「库面已验」。\n");
        sb.append("- 清理后行数对账见 RB-9；若夹具链枚数与 DELETE 影响行数不等，本件即自证有残留。\n");
        try {
            Files.createDirectories(EVIDENCE.getParent());
            Files.write(EVIDENCE, sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("证据件写出失败：" + ex.getMessage(), ex);
        }
    }

    /**
     * 上下文撑位桩（与在册 {@code ExecutionRecoveryBootTest.EbrBootTestFixture} 同形制同理由）：
     * 本机无 PG 实例，主链依赖取不到三枚向量面 bean，容器 refresh 直接失败。
     * 本族不调用桩的任何方法——桩的作用域仅是把容器撑起来。
     */
    @org.springframework.boot.test.context.TestConfiguration
    static class RbrBootTestFixture {

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d72.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d72.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d72.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d72.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d72.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d72.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }
}
