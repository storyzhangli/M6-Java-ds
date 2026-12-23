package com.zl.d70.workflow.execution;

import com.zl.d70.workflow.mainline.MainlineClock;
import com.zl.d70.workflow.mainline.mapper.MainlineStepMapper;
import com.zl.d70.workflow.model.WorkflowNode;
import com.zl.d70.workflow.run.mapper.TwoWorkflowRunMapper;
import com.zl.d70.workflow.state.WorkflowRunState;
import com.zl.d70.workflow.state.WorkflowStateEventPolicy;
import com.zl.d70.workflow.state.WorkflowStateMachine;
import com.zl.d70.workflow.state.WorkflowStatePO;
import com.zl.d70.workflow.state.WorkflowStateRecorder;
import com.zl.d70.workflow.state.WorkflowStateRepository;
import com.zl.d70.workflow.state.mapper.TwoWorkflowStateMapper;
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
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EB 族｜执行记录与持久化状态真容器臂（ 代：执行记录与持久化状态）。
 *
 * <p><b>本族证明什么</b>：当日质量判据三条必须落在真库真容器上——
 * ①<b>重启后恢复未完成流程</b>（DEC-05 甲：以<b>新仓储实例重扫</b>作重启等价——本包零内存态，
 * 新实例的读数只能来自库面，故「重启」在这条臂上是可证的）；②<b>并发更新</b>
 * （同一行两笔同版本并发收口，恰一笔生效，库面 {@code version} 只前移一版）；
 * ③<b>重复触发</b>（已收口行既不再进入未完成集，单行重放亦零写库）。</p>
 *
 * <p><b>为什么必须真库</b>：{@code scanOpen} 的未完成谓词、册内 {@code LIMIT} 通道、
 * {@code advanceCas} 的 {@code WHERE version=?} 语义只有 MySQL 实连才可证伪。
 * ES 族用内存假端口证明了编排，证不了 SQL 形制；本族反过来——不证明判定序，只证明接线。</p>
 *
 * <p><b>时钟口径</b>：夹具建行时刻一律由 {@code clock.now()} 派生（阈值 15 分钟），
 * 陈旧臂取 {@code now-2h}，在途臂取 {@code now}——禁用常量时刻，否则真实时钟走完一天后
 * 「在途臂」会被判成陈旧，本族将随日期腐化。</p>
 *
 * <p><b>库面动作范围（严格限于已授权项）</b>：零 DDL（DEC-01 甲，三轨表全部在册）；
 * 写入行 {@code tenant_id} 一律 {@code two-fixture-} 打头；{@code @AfterAll} 显式
 * {@code DELETE ... WHERE tenant_id = ?} 清理并留痕；对其余 {@code two_} 表只做
 * {@code COUNT(*)} 快照，零写入零改结构。</p>
 *
 * <p><b>门控</b>：{@code D70_BOOT_RUN=true} 缺位时整类跳过并记 {@code NOT RUN}，
 * 与 D66／D67／D68 的 boot 臂同纪律。</p>
 *
 * @author  项目迭代（执行记录与持久化状态）
 */
@EnabledIfEnvironmentVariable(named = "D70_BOOT_RUN", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "app.access.enabled=false",
        "logging.level.root=WARN",
        "app.tool.ledger-path=docs/temp_docs/D70/boot/tool-ledger.jsonl",
        "app.tool.exec-record-path=docs/temp_docs/D70/boot/tool-exec-record.jsonl",
        ExecutionRecoveryConfiguration.GRAY_PREFIX + "."
                + ExecutionRecoveryConfiguration.GRAY_KEY + "=true",
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@org.springframework.context.annotation.Import(ExecutionRecoveryBootTest.EbrBootTestFixture.class)
@DisplayName("EB 族｜真容器真库：重启重扫、并发单写、重复触发零变化")
class ExecutionRecoveryBootTest {

    private static final String STATE_TABLE = "two_workflow_state";

    private static final String STEP_TABLE = "two_mainline_step";

    private static final String RUN_TABLE = "two_workflow_run";

    private static final String FIXTURE_TENANT = "two-fixture-d70-exec";

    private static final String FIXTURE_USER = "u-d70-exec";

    private static final Path EVIDENCE =
            Path.of("../../docs/evidence/D70/db/boot-execution-recovery.md");

    /** 逐臂结论（{@code @AfterAll} 汇总落证据件，禁只写日志不落盘）。 */
    private static final List<String> FRAMES = new ArrayList<>();

    /** {@code two_} 表行数基线（清理后必须逐表回到基线，除本表）。 */
    private static final Map<String, String> ROW_BASELINE = new LinkedHashMap<>();

    /** 本轮夹具 run 标识集（清理与对账共用，禁按表全清）。 */
    private static final List<String> WRITTEN_RUNS = new ArrayList<>();

    /** 建线基准时刻（＝注入时钟读数，禁常量，防随日期腐化）。 */
    private static LocalDateTime base;

    private static String staleRunId;

    private static String freshRunId;

    private static DataSource dataSource;

    @Autowired
    void bindDataSource(DataSource injected) {
        dataSource = injected;
    }

    @Autowired
    private ApplicationContext context;

    @Autowired
    private WorkflowStateRepository stateRepository;

    @Autowired
    private ExecutionRecordRepository records;

    @Autowired
    private ExecutionRecoveryService service;

    @Autowired
    private TwoWorkflowStateMapper stateMapper;

    @Autowired
    private MainlineStepMapper stepMapper;

    @Autowired
    private TwoWorkflowRunMapper runMapper;

    @Autowired
    private MainlineClock clock;

    // ==================== EB-0 基线快照与夹具建行 ====================

    @BeforeAll
    void snapshotAndSeedFixture() throws Exception {
        Files.createDirectories(Path.of("docs/temp_docs/D70/boot"));
        base = clock.now();
        staleRunId = newRunId("stale");
        freshRunId = newRunId("fresh");
        WRITTEN_RUNS.add(staleRunId);
        WRITTEN_RUNS.add(freshRunId);
        for (String t : twoTables()) {
            ROW_BASELINE.put(t, String.valueOf(countOf(t, "1=1")));
        }
        insertRow(staleRunId, base.minusHours(2));
        insertRow(freshRunId, base);
        FRAMES.add("EB-0 基线快照表数=" + ROW_BASELINE.size()
                + "，建行 " + WRITTEN_RUNS.size() + " 行（陈旧臂末次推进 T-2h，在途臂末次推进 T-0）；"
                + "本代零 DDL，夹具仅两行");
    }

    // ==================== EB-1 装配面 ====================

    @Test
    @Order(1)
    @DisplayName("EB-1a 装配面：灰度开态下端口与服务各恰 1 枚 bean，实现类型与阈值正确")
    void beansAreWired() {
        Map<String, ExecutionRecordRepository> ports =
                context.getBeansOfType(ExecutionRecordRepository.class);
        assertEquals(1, ports.size(), "统计口径：读端口 bean 枚数（出现 2 枚即双 bean 事故）");
        assertTrue(ports.values().iterator().next() instanceof MybatisExecutionRecordRepository,
                "端口实现必须是本代 Mybatis 件");
        Map<String, ExecutionRecoveryService> services =
                context.getBeansOfType(ExecutionRecoveryService.class);
        assertEquals(1, services.size(), "统计口径：恢复服务 bean 枚数");
        assertEquals(ExecutionRecoveryConfiguration.STALE_MILLIS_SOURCE, records.staleMillis(),
                "bean 生效阈值必须等于在册来源（阈值单源）");
        assertNotNull(clock, "MainlineClock bean 必须可得（本包不自取系统钟）");
        FRAMES.add("EB-1a bean：端口=" + ports.keySet() + "，服务=" + services.keySet()
                + "，生效阈值=" + records.staleMillis() + "ms");
    }

    @Test
    @Order(2)
    @DisplayName("EB-1b 开态来源可追：属性源注入，主配置缺键即为关")
    void switchOriginIsTraceable() {
        String value = context.getEnvironment()
                .getProperty(ExecutionRecoveryConfiguration.GRAY_FULL_KEY);
        assertEquals("true", value, "本臂属性源必须显式开态，否则后续臂全部失去意义");
        assertNotNull(context.getBean(ExecutionRecoveryConfiguration.class),
                "配置类必须被容器登记（否则上述两枚 bean 来源另有其人）");
        FRAMES.add("EB-1b 灰度键现值=" + value + "（来源＝本类 @TestPropertySource；"
                + "主配置缺键即关，见 EG-3a／EG-3c 闸）");
    }

    // ==================== EB-2 只读扫描与分桶 ====================

    @Test
    @Order(3)
    @DisplayName("EB-2a 真库扫描：未完成集两行，分桶＝陈旧 1＋在途 1，且前后 version 不变")
    void scanIsReadOnlyAndBucketsAreCorrect() throws Exception {
        long versionBefore = versionOf(staleRunId);
        List<ExecutionRecord> rows = records.scanOpen(FIXTURE_TENANT, 20);
        assertEquals(2, rows.size(), "统计口径：未完成集行数（终态行不得出现）");
        int stale = 0;
        int inFlight = 0;
        for (ExecutionRecord r : rows) {
            if (r.verdict() == ExecutionVerdict.STALE_UNFINISHED) {
                stale++;
                assertEquals(staleRunId, r.getRunId(), "陈旧桶只能是 T-2h 臂");
            } else if (r.verdict() == ExecutionVerdict.IN_FLIGHT) {
                inFlight++;
            } else {
                throw new IllegalStateException("本代夹具只应落这两桶，实=" + r.verdict());
            }
        }
        assertEquals(1, stale, "统计口径：陈旧桶行数");
        assertEquals(1, inFlight, "统计口径：在途桶行数（龄期 0 不得被判陈旧）");
        assertEquals(versionBefore, versionOf(staleRunId), "只读扫描一旦推版本即越权");
        assertEquals(2, records.countOpen(FIXTURE_TENANT), "countOpen 必须与 scanOpen 同谓词");
        ExecutionScanOutcome scan = service.scanOnly(FIXTURE_TENANT, 20);
        scan.assertConsistent();
        assertEquals(0, scan.closed() + scan.reused() + scan.yielded() + scan.skipped(),
                "只读臂动作计数必须恒 0");
        FRAMES.add("EB-2a scanOpen 行数=" + rows.size() + "（陈旧=" + stale + "，在途=" + inFlight
                + "），countOpen=" + records.countOpen(FIXTURE_TENANT)
                + "，只读臂动作合计=0，version 前后=" + versionBefore + "（未变）");
    }

    @Test
    @Order(4)
    @DisplayName("EB-2b 两读径同判：按 run 点读与扫描集的判定、版本一致")
    void pointReadMatchesScan() {
        List<ExecutionRecord> one = records.findByRunId(FIXTURE_TENANT, staleRunId);
        assertEquals(1, one.size(), "统计口径：按 run 点读行数");
        assertEquals(ExecutionVerdict.STALE_UNFINISHED, one.get(0).verdict());
        ExecutionRecord fromScan = null;
        for (ExecutionRecord r : records.scanOpen(FIXTURE_TENANT, 20)) {
            if (r.getRunId().equals(staleRunId)) {
                fromScan = r;
            }
        }
        assertNotNull(fromScan, "扫描集必须包含陈旧臂");
        assertEquals(fromScan.verdict(), one.get(0).verdict());
        assertEquals(fromScan.getVersion(), one.get(0).getVersion(),
                "版本是 CAS 凭据，不得因取数路径而异");
        assertEquals(0, one.get(0).driftNotes().size(),
                "步序轴零行时不得报节点漂移（否则本代夹具全是噪声）");
        FRAMES.add("EB-2b 点读判定=" + one.get(0).verdict().code() + "，version="
                + one.get(0).getVersion() + "，龄期=" + one.get(0).getAgeMillis() + "ms，"
                + "漂移清单=" + one.get(0).driftNotes().size() + " 条");
    }

    // ==================== EB-3 重启恢复等价 ====================

    @Test
    @Order(5)
    @DisplayName("EB-3a 重启等价：新仓储实例（零内存态）重扫得同一未完成集并收口一行")
    void freshInstancesSeeSameUnfinishedSet() {
        ExecutionRecordRepository revived = new MybatisExecutionRecordRepository(stateMapper,
                stepMapper, runMapper, clock, ExecutionRecoveryConfiguration.STALE_MILLIS_SOURCE);
        ExecutionRecoveryService revivedService =
                new ExecutionRecoveryService(revived, stateRepository, clock);
        List<ExecutionRecord> rows = revived.scanOpen(FIXTURE_TENANT, 20);
        assertEquals(2, rows.size(), "新实例读数只能来自库面：行数必须与容器实例一致");
        assertEquals(1, rows.stream()
                .filter(r -> r.verdict() == ExecutionVerdict.STALE_UNFINISHED).count(),
                "统计口径：新实例陈旧桶行数");
        ExecutionScanOutcome outcome = revivedService.recoverStale(FIXTURE_TENANT, 20);
        outcome.assertConsistent();
        assertEquals(1, outcome.closed(), "统计口径：重启等价臂生效收口行数");
        assertEquals(0, outcome.yielded() + outcome.reused() + outcome.skipped());
        FRAMES.add("EB-3a 新实例重扫行数=" + rows.size() + "，生效收口=" + outcome.closed()
                + "，分桶=" + outcome.counts()
                + "（本臂即「重启后恢复未完成流程」的等价形态：无调度、无启动钩子、须显式调用）");
    }

    @Test
    @Order(6)
    @DisplayName("EB-3b 收口后库面可机检：EXPIRED、version＋1、step_seq＋1、摘要与事件键在册")
    void closedRowIsMachineCheckable() throws Exception {
        Map<String, String> row = readRow(staleRunId);
        assertEquals(WorkflowRunState.EXPIRED.code(), row.get("state"),
                "状态轴必须被推到 EXPIRED（本代唯一收口目标态）");
        assertEquals("1", row.get("version"), "统计口径：version 增量（初值 0，只前移一版）");
        assertEquals(String.valueOf(WorkflowStateRecorder.INITIAL_STEP + 1), row.get("step_seq"),
                "统计口径：step_seq 必须严格 +1");
        assertEquals(ExecutionRecoveryService.SUMMARY_STALE_EXPIRED, row.get("error_summary"),
                "错误摘要轴必须落本代在册摘要原文");
        assertTrue(WorkflowStateEventPolicy.isValidKey(row.get("last_event_key")),
                "事件键必须过在册形态闸");
        assertTrue(row.get("error_code").isEmpty(), "EXPIRED 不借失败码（零扩枚举承诺）");
        long spanMinutes = Long.parseLong(row.get("span_minutes"));
        assertTrue(spanMinutes > 60,
                "推进时刻必须晚于建线时刻 T-2h（实测差=" + spanMinutes + " 分钟）");
        FRAMES.add("EB-3b 库面回读 state=" + row.get("state") + "，version=" + row.get("version")
                + "，step_seq=" + row.get("step_seq") + "，事件键形态＝WS-前缀＋32 位十六进制合规，"
                + "摘要长度=" + row.get("error_summary").length()
                + "，推进与建线跨度=" + spanMinutes + " 分钟");
    }

    // ==================== EB-4 重复触发 ====================

    @Test
    @Order(7)
    @DisplayName("EB-4a 重复触发（轮次面）：第二轮只剩在途臂，动作计数全 0 且零写库")
    void secondRoundIsNoOp() {
        long versionBefore = readVersionQuiet(staleRunId);
        ExecutionScanOutcome second = service.recoverStale(FIXTURE_TENANT, 20);
        second.assertConsistent();
        assertEquals(0, second.closed(), "已收口行不得被二次推进");
        assertEquals(0, second.reused() + second.yielded() + second.skipped(),
                "终态行已被未完成谓词排除，不该出现在任何动作桶");
        assertEquals(1, second.countOf(ExecutionVerdict.IN_FLIGHT),
                "统计口径：第二轮未完成集只剩在途臂");
        assertEquals(0, second.countOf(ExecutionVerdict.STALE_UNFINISHED),
                "统计口径：第二轮陈旧桶行数");
        assertEquals(versionBefore, readVersionQuiet(staleRunId), "第二轮必须零写库");
        FRAMES.add("EB-4a 第二轮 scanned=" + second.scanned() + "，closed=" + second.closed()
                + "，version 前后=" + versionBefore + "（未变）");
    }

    @Test
    @Order(8)
    @DisplayName("EB-4b 重复触发（单行面）：拿已终态行再收一次，落重放桶且 version 不变")
    void terminalRowReplayIsSideEffectFree() {
        ExecutionRecord snapshot = records.findByRunId(FIXTURE_TENANT, staleRunId).get(0);
        assertTrue(snapshot.terminal(), "点读不做未完成过滤，旧 run 现值必为终态");
        long versionBefore = readVersionQuiet(staleRunId);
        ExecutionRecoveryService.CloseResult r = service.closeOne(snapshot, clock.now());
        assertEquals(ExecutionRecoveryService.CloseResult.REPLAYED, r,
                "对终态行再动作必须落重放桶：既不生效也不抛");
        assertEquals(versionBefore, readVersionQuiet(staleRunId),
                "统计口径：重放后 version（必须与重放前同值）");
        FRAMES.add("EB-4b 终态行单行收口结局=" + r + "，version 仍="
                + readVersionQuiet(staleRunId));
    }

    // ==================== EB-5 并发更新 ====================

    @Test
    @Order(9)
    @DisplayName("EB-5a 并发收口：两线程同快照同版本，恰一枚生效且库面只前移一版")
    void concurrentCloseWritesExactlyOnce() throws Exception {
        String runId = newRunId("race");
        WRITTEN_RUNS.add(runId);
        insertRow(runId, base.minusHours(3));
        long baseVersion = versionOf(runId);
        List<ExecutionRecord> snapshots = records.findByRunId(FIXTURE_TENANT, runId);
        assertEquals(1, snapshots.size());
        ExecutionRecord record = snapshots.get(0);
        assertEquals(ExecutionVerdict.STALE_UNFINISHED, record.verdict(), "夹具自检：必须可动作");

        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<ExecutionRecoveryService.CloseResult>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    return service.closeOne(record, clock.now());
                }));
            }
            List<ExecutionRecoveryService.CloseResult> results = new ArrayList<>();
            for (Future<ExecutionRecoveryService.CloseResult> f : futures) {
                results.add(f.get(30, TimeUnit.SECONDS));
            }
            long closedCount = results.stream()
                    .filter(x -> x == ExecutionRecoveryService.CloseResult.CLOSED).count();
            assertEquals(1, closedCount,
                    "统计口径：并发两笔中生效枚数（必须恰 1，实=" + results + "）");
            assertEquals(1, results.size() - closedCount, "另一笔必须让位或按重放计，不得也生效");
            assertEquals(baseVersion + 1, versionOf(runId),
                    "库面 version 只能前移一版；+2 即 CAS 谓词失效（「禁无限循环」的库面证据）");
            assertEquals(WorkflowRunState.EXPIRED.code(), readRow(runId).get("state"));
            FRAMES.add("EB-5a 并发结局集=" + results + "，baseVersion=" + baseVersion
                    + " → 收口后 version=" + versionOf(runId) + "（增量恰 1）");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @Order(10)
    @DisplayName("EB-5b 轮次叠加：两轮 recoverStale 串行，首轮生效一次、次轮零变化")
    void repeatedScanRoundIsSideEffectFree() throws Exception {
        String runId = newRunId("round");
        WRITTEN_RUNS.add(runId);
        insertRow(runId, base.minusHours(4));
        ExecutionScanOutcome first = service.recoverStale(FIXTURE_TENANT, 20);
        first.assertConsistent();
        assertEquals(1, first.closed(), "统计口径：首轮生效行数（本租户只剩 round 臂可动）");
        long afterFirst = versionOf(runId);
        ExecutionScanOutcome second = service.recoverStale(FIXTURE_TENANT, 20);
        second.assertConsistent();
        assertEquals(0, second.closed(), "次轮不得对同一行二次推进");
        assertEquals(afterFirst, versionOf(runId), "统计口径：两轮叠加后 version（等价一轮）");
        FRAMES.add("EB-5b 首轮 closed=" + first.closed() + " scanned=" + first.scanned()
                + "，次轮 closed=" + second.closed() + " scanned=" + second.scanned()
                + "，version 两轮同值=" + versionOf(runId));
    }

    // ==================== EB-6 零新表与列轴对账 ====================

    @Test
    @Order(11)
    @DisplayName("EB-6a 零新表自证：三轨在册表列数与在册口径同值，本代未增表")
    void noNewTableAndColumnAxesMatch() throws Exception {
        List<String> tables = twoTables();
        assertTrue(tables.contains(STATE_TABLE), "在册状态表必须存在");
        assertEquals(16, countColumns(STATE_TABLE), "统计口径：two_workflow_state 列数（在册 16）");
        assertEquals(14, countColumns(STEP_TABLE), "统计口径：two_mainline_step 列数（在册 14）");
        assertEquals(15, countColumns(RUN_TABLE), "统计口径：two_workflow_run 列数（在册 15）");
        assertEquals(ROW_BASELINE.size(), tables.size(),
                "本代零 DDL：two_ 表枚数必须与基线快照同值（实=" + tables.size()
                        + "，基线=" + ROW_BASELINE.size() + "）");
        FRAMES.add("EB-6a two_ 表枚数=" + tables.size() + "（与基线同值，零新增），"
                + "三轨列数=16/14/15，本代零 DDL 零改列");
    }

    // ==================== EB-9 夹具清理与零串表自证 ====================

    @AfterAll
    void cleanFixtureAndProveNoCollateral() throws Exception {
        List<String> notes = new ArrayList<>(FRAMES);
        int deleted;
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "DELETE FROM `" + STATE_TABLE + "` WHERE tenant_id = ?")) {
            ps.setString(1, FIXTURE_TENANT);
            deleted = ps.executeUpdate();
        }
        notes.add("夹具清理 DELETE 影响行数=" + deleted + "（口径：tenant_id = '" + FIXTURE_TENANT
                + "'；本轮夹具 run 枚数=" + WRITTEN_RUNS.size() + "）");
        notes.add("清理后 " + STATE_TABLE + " 行数=" + countOf(STATE_TABLE, "1=1")
                + "，基线=" + ROW_BASELINE.get(STATE_TABLE));
        List<String> drifted = new ArrayList<>();
        for (Map.Entry<String, String> e : ROW_BASELINE.entrySet()) {
            if (STATE_TABLE.equals(e.getKey())) {
                continue;
            }
            String now = String.valueOf(countOf(e.getKey(), "1=1"));
            if (!now.equals(e.getValue())) {
                drifted.add(e.getKey() + ":" + e.getValue() + "->" + now);
            }
        }
        notes.add("其余 two_ 表行数漂移集=" + (drifted.isEmpty() ? "空集" : drifted)
                + "（必须空集，非空即串表）");
        notes.add("未验证项①：真 JVM 重启臂（需容器重建门禁位，本轮以新仓储实例重扫等价，"
                + "DEC-05 甲 已锁口径）");
        notes.add("未验证项②：队列化恢复与定时扫描（DEC 未授权，本代零引入，故无对应臂）");
        notes.add("同轮次序声明：本类 11 臂按 @Order 单线程顺序执行，EB-3a 的写动作先于 EB-3b／"
                + "EB-4a／EB-4b 的读断言，证据内数字即该次序下的实测值");
        writeEvidence(notes);
    }

    // ---------- 夹具与工具 ----------

    /** 经 D65 唯一入口建一行 CREATED（时刻由入参给定，本类不自取系统钟）。 */
    private void insertRow(String runId, LocalDateTime at) {
        String key = WorkflowStateEventPolicy.keyOf(FIXTURE_TENANT, runId,
                WorkflowRunState.CREATED, WorkflowRunState.CREATED,
                WorkflowNode.RETRIEVE.code(), WorkflowStateRecorder.INITIAL_STEP);
        WorkflowStatePO row = WorkflowStateMachine.open(runId, FIXTURE_TENANT, FIXTURE_USER,
                "sess-d70-exec", "", WorkflowNode.RETRIEVE, "trace-d70-exec", key, at).row();
        assertEquals(1, stateRepository.insert(row), "统计口径：建行影响行数（必须为 1）");
    }

    /** 确定性 run 标识：{@code WFS-} ＋ sha256(租户|nonce) 前 16 字节十六进制。 */
    private static String newRunId(String nonce) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest((FIXTURE_TENANT + "|" + nonce)
                    .getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("WFS-");
            for (int i = 0; i < 16; i++) {
                sb.append(Character.forDigit((d[i] >> 4) & 0xF, 16));
                sb.append(Character.forDigit(d[i] & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("WF_EXEC_REJECT_ID_UNAVAILABLE: runId 派生失败", ex);
        }
    }

    private static List<String> twoTables() throws Exception {
        List<String> out = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = "
                             + "DATABASE() AND TABLE_NAME LIKE 'two\\_%' ORDER BY TABLE_NAME")) {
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
                     "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = "
                             + "DATABASE() AND TABLE_NAME = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        }
    }

    private static long countOf(String table, String where) throws Exception {
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM `" + table + "` WHERE " + where)) {
            return rs.next() ? rs.getLong(1) : -1L;
        }
    }

    /** 回读关键列（跨度用库侧 TIMESTAMPDIFF，禁把 DATETIME 转字符串再解析）。 */
    private static Map<String, String> readRow(String runId) throws Exception {
        Map<String, String> out = new LinkedHashMap<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT state, version, step_seq,"
                     + " last_event_key, error_code, error_summary,"
                     + " TIMESTAMPDIFF(MINUTE, started_at, updated_at) AS span_minutes"
                     + " FROM `" + STATE_TABLE + "` WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "回读必须命中夹具行");
                out.put("state", nz(rs.getString("state")));
                out.put("version", String.valueOf(rs.getInt("version")));
                out.put("step_seq", String.valueOf(rs.getInt("step_seq")));
                out.put("last_event_key", nz(rs.getString("last_event_key")));
                out.put("error_code", nz(rs.getString("error_code")));
                out.put("error_summary", nz(rs.getString("error_summary")));
                out.put("span_minutes", String.valueOf(rs.getLong("span_minutes")));
            }
        }
        return out;
    }

    private static long versionOf(String runId) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT version FROM `" + STATE_TABLE + "` WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "回读必须命中夹具行");
                return rs.getLong(1);
            }
        }
    }

    private static long readVersionQuiet(String runId) {
        try {
            return versionOf(runId);
        } catch (Exception ex) {
            throw new IllegalStateException("回读 version 失败：" + ex.getMessage(), ex);
        }
    }

    private static String nz(String v) {
        return v == null ? "" : v;
    }

    private static void writeEvidence(List<String> notes) {
        StringBuilder sb = new StringBuilder();
        sb.append("# D70 EB 族｜执行记录与持久化状态真容器臂证据\n\n");
        sb.append("- 批次：").append(batchId()).append('\n');
        sb.append("- 夹具租户：`").append(FIXTURE_TENANT)
                .append("`（本轮夹具 run 枚数=").append(WRITTEN_RUNS.size()).append("）\n");
        sb.append("- 灰度键：`").append(ExecutionRecoveryConfiguration.GRAY_FULL_KEY)
                .append("=true`（来源＝本类属性源注入；主配置缺键即关）\n");
        sb.append("- 陈旧阈值：`ResumeTaskPolicy.CLAIM_LEASE_MILLIS`=")
                .append(ExecutionRecoveryConfiguration.STALE_MILLIS_SOURCE).append("ms（单源，本包零时间字面量）\n");
        sb.append("- 零 DDL：本代未增表未改列（DEC-01 甲）；三轨列数 16/14/15\n");
        sb.append("- 统计口径：以下逐臂数字全部来自 MySQL 现查回读或 {@code ExecutionScanOutcome} 现算，")
                .append("非日志文本摘录\n\n");
        sb.append("## 逐臂实测结论\n\n");
        for (String n : notes) {
            sb.append("- ").append(n).append('\n');
        }
        try {
            Files.createDirectories(EVIDENCE.getParent());
            Files.writeString(EVIDENCE, sb.toString(), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("证据件写出失败：" + ex.getMessage(), ex);
        }
    }

    private static String batchId() {
        String b = System.getenv("D70_BATCH_ID");
        return b == null || b.isBlank() ? "UNKNOWN" : b.trim();
    }

    /**
     * 上下文撑位桩（与 {@code RecoveryBootTest.RbfBootTestFixture} 同一形制、同一理由）。
     *
     * <p>本机 {@code app.vectorstore.pgvector.enabled=false}（无 PG 实例）时，
     * {@code MainlineConfiguration#mainlineDependencies} 第 8 个参数取不到
     * {@code SimilarityRetrievalService}，容器 refresh 直接 {@code NoSuchBeanDefinitionException}
     * ——这是<b>环境缺件</b>，不是本代缺陷（D67 已在册同条结论）。</p>
     *
     * <p><b>本族不调用这三枚桩的任何方法</b>：判据全落在真库回读与容器装配事实上，
     * 因此不存在「用 mock 制造假绿」——桩的作用域仅是把上下文撑起来。</p>
     */
    @org.springframework.boot.test.context.TestConfiguration
    static class EbrBootTestFixture {

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d70.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d70.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d70.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d70.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d70.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d70.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }
}
