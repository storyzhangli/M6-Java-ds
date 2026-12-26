package com.zl.d73.workflow.observ;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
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

import com.zl.d73.logging.LogMaskingUtils;
import com.zl.d73.tool.audit.ToolCallLedger;

/**
 * OB 族｜工作流安全与可观测性的真库臂（门控 {@code D73_BOOT_RUN=true}，DEC-06）。
 *
 * <p><b>本臂只证内存臂证不了的两件事</b>：① 轨册（{@link ObservTrack}）的关联轴形制是从 DDL 文本
 * 归纳来的，本臂以 {@code information_schema} 现查列面，与建表文本、轨册声明<b>三方对账</b>，
 * 任一失配即判红——内存臂无法证明归纳未跑偏；② 判定链在<b>真库往返数据</b>上仍然成立：
 * 夹具行按在册列形制写库后，一律以 {@code SELECT} 回读值重建 {@link ObservRecord}（禁复用写入时的
 * 内存串），再交 {@link WorkflowObservationLedger} 判定，故本臂同时覆盖 MySQL 侧的
 * 字符集／列宽／{@code DATETIME(6)} 差值口径与唯一键承载。</p>
 *
 * <p><b>库面动作范围（严格限于已授权项，DEC-07）</b>：零 DDL、零新表；只在
 * {@code two_workflow_run}／{@code two_workflow_state}／{@code two_mainline_step}／
 * {@code two_ticket_draft}／{@code two_workflow_recovery} 五张在册表写夹具行，
 * {@code tenant_id} 一律 {@code two-fixture-} 打头；{@code @AfterAll} 按租户显式
 * {@code DELETE} 并与写入前行数对账，禁按表全清。</p>
 *
 * <p><b>口径</b>：本臂证据件里的每个数字都是本次现查所得，非 DDL 摘录、非日志摘录；
 * 门控未开启时整个类跳过（{@code @EnabledIfEnvironmentVariable}），不产假证据件。</p>
 *
 * @author  zl
 * @since   2026-12-26
 */
@EnabledIfEnvironmentVariable(named = "D73_BOOT_RUN", matches = "true")
@SpringBootTest(properties = {
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "app.access.enabled=false",
        "logging.level.root=WARN",
        "app.tool.ledger-path=docs/temp_docs/D73/boot/tool-ledger.jsonl",
        "app.tool.exec-record-path=docs/temp_docs/D73/boot/tool-exec-record.jsonl",
})
@ActiveProfiles("tool")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@org.springframework.context.annotation.Import(ObBootTest.ObservBootTestFixture.class)
@DisplayName("OB 族｜真库可观测面：轨册列面三方对账、夹具往返、二跳与 uk 承载")
class ObBootTest {

    /** 夹具租户（{@code two-fixture-} 打头，与在册 boot 族同纪律；清理与对账的唯一谓词）。 */
    private static final String FIXTURE_TENANT = "two-fixture-d73-observ";

    /** 夹具用户（同一用户在 RUN／STATE 两轨必须同值，属主轴判据）。 */
    private static final String FIXTURE_USER = "u-d73-observ-01";

    /** 夹具会话。 */
    private static final String FIXTURE_SESSION = "SESS-" + ToolCallLedger.sha256Hex("d73-observ-session").substring(0, 32);

    /** 本代夹具表（在册表，零 DDL）。 */
    private static final String RECOVERY_TABLE = "two_workflow_recovery";

    /** 参与写面的在册表（清理与行数对账口径）。 */
    private static final List<String> WRITTEN_TABLES = List.of(
            "two_workflow_run", "two_workflow_state", "two_mainline_step",
            "two_ticket_draft", RECOVERY_TABLE);

    /** 夹具链号（确定性派生，uk 承载臂与清理共用，禁按表全清）。 */
    private static final String FIXTURE_CHAIN = "WFC-" + ToolCallLedger.sha256Hex("d73-observ-chain").substring(0, 32);

    /** 夹具 TraceId：本代 {@code TraceIdFilter} 口径（32 位小写十六进制）。 */
    private static final String TRACE_HEX = ToolCallLedger.sha256Hex("d73-observ-trace").substring(0, 32);

    /** 夹具 TraceId：上游透传的带前缀形态（在册 {@code TRACE_PREFIXED} 正则口径）。 */
    private static final String TRACE_PREFIXED = "WFT-"
            + ToolCallLedger.sha256Hex("d73-observ-foreign").substring(0, 32).toUpperCase(Locale.ROOT);

    /** 夹具 run 号（OB-3 写入后由后续臂复用，禁各臂自造导致跨臂不可对账）。 */
    private static String hostRunId;

    /** 带前缀 TraceId 的宿主 run 号。 */
    private static String prefixedRunId;

    /** 夹具草稿号（DRAFT 轨桥接键）。 */
    private static String fixtureDraftId;

    /** 写入前十张 two_ 表的行数基线（清理对账口径）。 */
    private static final Map<String, Long> BASELINE = new LinkedHashMap<>();

    /** 真库臂证据件（门控开启才写，禁在无库环境留假件）。 */
    private static final Path EVIDENCE =
            Paths.get("..", "..", "docs", "evidence", "D73", "db", "boot-observ-trace.md");

    /** 逐臂实测串（汇总落证据件）。 */
    private static final List<String> FRAMES = new ArrayList<>();

    /** 合成凭据标记（形如口令的哨兵串，用于证明脱敏确有发生；非真实凭据，禁与真实凭据同形）。 */
    private static final String CREDENTIAL_MARKER = "synthetic-credential-must-not-persist";

    /** 脱敏前原文（含凭据形态，只在内存出现，禁落库、禁落证据件）。 */
    private static final String RAW_LEAKY_SUMMARY = "工具返回 500，Authorization: Bearer " + CREDENTIAL_MARKER;

    /** 在册脱敏口对 {@link #RAW_LEAKY_SUMMARY} 的产物（OB-3 入列、OB-7 验回读保真）。 */
    private static String maskedSummary = "";

    /** 落库摘要所依托的载荷（敏感键名取自在册 sensitiveFields）。 */
    private static Map<String, String> summaryPayload() {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("message", RAW_LEAKY_SUMMARY);
        payload.put("authorization", "Bearer " + CREDENTIAL_MARKER);
        payload.put("tool", "spare_part_stock_query");
        return payload;
    }

    private static DataSource dataSource;

    @Autowired
    private ApplicationContext context;

    @Autowired
    void bindDataSource(DataSource injected) {
        dataSource = injected;
    }

    // ==================== OB-1 库面基线与 DDL 双向对账 ====================

    @Test
    @Order(1)
    @DisplayName("OB-1 容器与库面基线：two_ 表集合、逐表列数与建表文本双向对账，并行数基线登记")
    void liveSchemaReconcilesWithDdlText() throws Exception {
        assertNotNull(dataSource, "DataSource 必须可装配");
        assertTrue(context.getBeanDefinitionCount() > 100, "容器装配自证：bean 定义数过少即接线断裂");

        Map<String, Integer> live = liveColumnCounts();
        Map<String, Integer> ddl = ddlColumnCounts();
        for (ObservTrack track : ObservTrack.values()) {
            if (track.table().startsWith("two_")) {
                BASELINE.put(track.table(), countOf(track.table(), "1=1"));
            }
        }

        assertTrue(live.keySet().containsAll(ddl.keySet()),
                "库面缺少本代建表文件在册的表：" + ddl.keySet().stream().filter(t -> !live.containsKey(t)).toList());
        List<String> drift = new ArrayList<>();
        for (Map.Entry<String, Integer> e : ddl.entrySet()) {
            int real = live.get(e.getKey());
            if (real != e.getValue()) {
                drift.add(e.getKey() + " 建表文本=" + e.getValue() + " 库面=" + real);
            }
        }
        assertTrue(drift.isEmpty(), "列数漂移（库面与建表文本不一致）：" + drift);
        List<String> liveOnly = live.keySet().stream().filter(t -> !ddl.containsKey(t)).toList();
        assertEquals(10, ddl.size(), "统计口径：本代 resources/db 里 schema-two-*.sql 的建表枚数");
        frame("OB-1", "库面 two_ 表 " + live.size() + " 枚；本代建表文件在册 10 枚逐表列数与库面全等；"
                + "库面另有的前代表＝" + liveOnly + "（本代零建表，不参与列数对账）；"
                + "写面基线行数=" + BASELINE + "，容器 bean=" + context.getBeanDefinitionCount());
    }

    // ==================== OB-2 轨册声明与真库列面对账 ====================

    @Test
    @Order(2)
    @DisplayName("OB-2 轨册对账：直轴必有 trace_id、二跳必无、耗时／序号／用户三轴声明逐列命中")
    void trackBookMatchesRealColumns() throws Exception {
        List<String> direct = new ArrayList<>();
        List<String> bridge = new ArrayList<>();
        List<String> userBearing = new ArrayList<>();
        for (ObservTrack track : ObservTrack.values()) {
            String table = track.table();
            if (!table.startsWith("two_")) {
                frame("OB-2", track.name() + " 落点为台账文件（非库表），列面对账由 OS／OD 族覆盖");
                continue;
            }
            Set<String> cols = columnsOf(table);
            assertFalse(cols.isEmpty(), table + " 列面现查为空");
            boolean hasTrace = cols.contains("trace_id");
            assertEquals(track.traceAxis() == ObservTraceAxis.DIRECT, hasTrace,
                    track.name() + " 关联轴声明（" + track.traceAxis() + "）与库面 trace_id 列不符");
            (hasTrace ? direct : bridge).add(table);
            if (track.traceAxis() == ObservTraceAxis.BRIDGE) {
                assertTrue(cols.contains(track.bridgeKey()),
                        track.name() + " 声明的桥接列 " + track.bridgeKey() + " 不在 " + table);
            }
            assertEquals(track.carriesUserColumn(), cols.contains("user_id"),
                    track.name() + " 的 user_id 列声明与库面不符");
            if (cols.contains("user_id")) {
                userBearing.add(table);
            }
            for (String need : requiredColumns(track)) {
                assertTrue(cols.contains(need), track.name() + " 声明轴所需列 " + need + " 不在 " + table);
            }
        }
        assertEquals(6, direct.size(),
                "统计口径：直轴轨共 7 枚，其中 TOOL 轨落点为台账文件（非库表），故带 trace_id 的库表为 6 张");
        assertEquals(2, bridge.size(), "统计口径：二跳轴轨对应库表枚数");
        frame("OB-2", "九轨逐列对账通过：直轴库表 " + direct.size() + " 张＝" + direct
                + "；无 trace_id 的二跳库表 " + bridge.size() + " 张＝" + bridge
                + "（桥接列 draft_id／run_id 在册）；带 user_id 列的库表＝" + userBearing);
    }

    // ==================== OB-3 夹具写库与 TraceId 形态往返 ====================

    @Test
    @Order(3)
    @DisplayName("OB-3 夹具往返：四张主表写库后 TraceId 逐字保真，形态按在册正则现算分栏")
    void fixtureRowsRoundTripWithExactTraceIds() throws Exception {
        hostRunId = "WFR-" + ToolCallLedger.sha256Hex("d73-observ-run-a").substring(0, 32);
        prefixedRunId = "WFR-" + ToolCallLedger.sha256Hex("d73-observ-run-b").substring(0, 32);
        fixtureDraftId = "TKT-" + ToolCallLedger.sha256Hex("d73-observ-draft").substring(0, 32);

        insertRun(hostRunId, TRACE_HEX, 1_400L, "", 5);
        insertRun(prefixedRunId, TRACE_PREFIXED, 900L, "", 5);
        insertDraft();
        maskedSummary = context.getBean(LogMaskingUtils.class).prepareObject(summaryPayload()).text();
        assertFalse(maskedSummary.contains(CREDENTIAL_MARKER),
                "在册脱敏口必须掩掉凭据串，实落串＝" + maskedSummary);
        assertTrue(maskedSummary.contains(MaskingProbe.onDefaults().maskText()),
                "在册脱敏口必须留掩码占位，实落串＝" + maskedSummary);
        insertState(hostRunId, TRACE_HEX, 3, "TOOL_UPSTREAM_ERROR", maskedSummary, fixtureDraftId);
        insertSteps(hostRunId, TRACE_HEX, 3);

        Map<ObservRecord.TraceShape, Integer> shapes = new LinkedHashMap<>();
        List<String> readBack = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT trace_id FROM `two_workflow_run` WHERE tenant_id = ? ORDER BY run_id")) {
            ps.setString(1, FIXTURE_TENANT);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String v = rs.getString(1);
                    readBack.add(v);
                    shapes.merge(ObservRecord.shapeOf(v), 1, Integer::sum);
                }
            }
        }
        assertEquals(2, readBack.size(), "统计口径：夹具租户在 run 表的行数");
        assertTrue(readBack.contains(TRACE_HEX), "32 位十六进制 TraceId 未逐字回读（列宽或字符集失真）");
        assertTrue(readBack.contains(TRACE_PREFIXED), "带前缀 TraceId 未逐字回读");
        assertEquals(1, shapes.get(ObservRecord.TraceShape.HEX32), "形态分栏（本代自生）：" + shapes);
        assertEquals(1, shapes.get(ObservRecord.TraceShape.PREFIXED), "形态分栏（上游透传）：" + shapes);
        assertEquals(null, shapes.get(ObservRecord.TraceShape.FOREIGN),
                "库面不得出现含非法字符的 TraceId（构造期即应拒收）：" + shapes);
        frame("OB-3", "写库 4 张主表共 " + (2 + 1 + 1 + 3) + " 行夹具；run 表回读 TraceId "
                + readBack.size() + " 枚，形态分布＝" + shapes
                + "，两枚均逐字相等（utf8mb4 与 VARCHAR(64) 往返无失真）");
    }

    // ==================== OB-4 真库往返数据上的十字键判定 ====================

    @Test
    @Order(4)
    @DisplayName("OB-4 真库往返建账：同 trace 的 RUN／STEP／STATE 属主一致，十字键全 OK")
    void realRowsRoundTripIntoCleanLedger() throws Exception {
        List<ObservRecord> records = new ArrayList<>(recordsFor(TRACE_HEX));
        assertFalse(records.isEmpty(), "回读记录为空即接线断裂");
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(records);

        Map<String, String> verdicts = ledger.verdicts();
        List<String> nonOk = new ArrayList<>();
        for (Map.Entry<String, String> e : verdicts.entrySet()) {
            if (!e.getValue().startsWith("OK")) {
                nonOk.add(e.getKey() + "=" + e.getValue());
            }
        }
        assertTrue(ledger.consistent(), "真库往返账本一致性必须为 HELD，判定串＝" + verdicts
                + "，发现清单＝" + ledger.findings());
        assertTrue(nonOk.isEmpty(), "十字键非 OK 项：" + nonOk + "；发现清单＝" + ledger.findings());
        assertEquals(0, ledger.codeHits().size(), "真库往返账本不得有任何机读码命中：" + ledger.codeHits());
        assertTrue(ledger.summary().contains("一致性=HELD"), "汇总串形制：" + ledger.summary());
        frame("OB-4", "由库面回读重建记录 " + records.size() + " 条（RUN 1／STATE 1／STEP 3），"
                + "十字键全 OK＝" + verdicts + "；" + ledger.summary());
    }

    // ==================== OB-5 二跳轴在真库可解析 ====================

    @Test
    @Order(5)
    @DisplayName("OB-5 二跳轴真库承载：恢复轨与草稿轨经 run_id 并入 RUN 轨所在桶")
    void bridgeResolutionWorksAgainstRealRows() throws Exception {
        insertRecovery(1);

        Map<String, String> runToTrace = new LinkedHashMap<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT run_id, tenant_id, attempt_no, closing_state"
                     + " FROM `" + RECOVERY_TABLE + "` WHERE chain_id = ? ORDER BY attempt_no")) {
            ps.setString(1, FIXTURE_CHAIN);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "夹具恢复行写库后必须可回读");
                assertEquals(hostRunId, rs.getString(1), "回读 run_id 与写入不同值");
                assertEquals(FIXTURE_TENANT, rs.getString(2), "回读 tenant_id 与写入不同值");
                assertEquals(1, rs.getInt(3), "回读尝试号");
                runToTrace.put(rs.getString(1), rs.getString(4));
                assertFalse(rs.next(), "统计口径：同链单尝试号必须恰一行");
            }
        }
        assertEquals(1, runToTrace.size(), "统计口径：夹具链当前尝试行枚数");

        List<ObservRecord> records = new ArrayList<>(recordsFor(TRACE_HEX));
        records.add(recoveryRecord(1, runToTrace.get(hostRunId)));
        records.add(draftRecord());

        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(records);
        assertEquals("OK", ledger.verdicts().get("BRIDGE_RESOLUTION"), ledger.findings().toString());
        List<ObservRecord> bucket = ledger.recordsOf(TRACE_HEX);
        assertTrue(bucket.stream().anyMatch(r -> r.track() == ObservTrack.RECOVERY),
                "恢复轨必须经 run_id 二跳并入 RUN 轨所在桶");
        assertTrue(bucket.stream().anyMatch(r -> r.track() == ObservTrack.DRAFT),
                "草稿轨必须经 run_id 二跳并入同一桶");
        assertTrue(ledger.recordsOf(WorkflowObservationLedger.UNRESOLVED).isEmpty(),
                "二跳解析成功即不得留下未解析桶：" + ledger.recordsOf(WorkflowObservationLedger.UNRESOLVED));
        frame("OB-5", "二跳实测：恢复轨 attempt_no＝1、草稿轨 draft_id＝" + fixtureDraftId
                + " 均由库面回读，经 run_id＝" + hostRunId + " 解析并入桶 " + TRACE_HEX
                + "（桶内记录 " + bucket.size() + " 条），BRIDGE_RESOLUTION=OK");

        WorkflowObservationLedger prefixed = WorkflowObservationLedger.of(recordsFor(TRACE_PREFIXED));
        assertTrue(prefixed.verdicts().get("TRACE_FORM").startsWith("OK"),
                "带前缀形态必须计入在册分栏：" + prefixed.verdicts().get("TRACE_FORM"));
        assertTrue(prefixed.verdicts().get("TRACE_FORM").contains("prefix=1"),
                "前缀分栏计数：" + prefixed.verdicts().get("TRACE_FORM"));
        frame("OB-5", "带前缀 TraceId 单独建账的形态分栏＝" + prefixed.verdicts().get("TRACE_FORM")
                + "（该桶只覆盖 RUN 单轨，TRACE_COVERAGE 记 WARN 属事实非缺陷，不参与全 OK 断言）");
    }

    // ==================== OB-6 uk 承载轮数轴 ====================

    @Test
    @Order(6)
    @DisplayName("OB-6 轮数轴库面承载：同 (chain_id, attempt_no) 二次写必被 uk 拦截，跨尝试号可并存")
    void uniqueKeyGuardsAttemptAxis() throws Exception {
        SQLException e = assertThrows(SQLException.class, () -> insertRecovery(1),
                "同链同尝试号必须二次写失败，否则轮数轴在库面无承载");
        assertTrue(e.getSQLState().startsWith("23"), "必须是完整性约束类（SQLState 23xxx），实="
                + e.getSQLState() + " " + e.getMessage());
        assertTrue(String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT).contains("duplicate"),
                "必须是唯一键冲突，实=" + e.getMessage());

        insertRecovery(2);
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM `" + RECOVERY_TABLE + "` WHERE chain_id = ?")) {
            ps.setString(1, FIXTURE_CHAIN);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                assertEquals(2, rs.getInt(1), "统计口径：夹具链的尝试行枚数（尝试号 1＋2）");
            }
        }
        List<ObservRecord> records = new ArrayList<>(recordsFor(TRACE_HEX));
        records.add(recoveryRecord(1, "SUCCEEDED"));
        records.add(recoveryRecord(2, "SUCCEEDED"));
        WorkflowObservationLedger ledger = WorkflowObservationLedger.of(records);
        assertEquals("OK", ledger.verdicts().get("ROUND_CAP"), ledger.findings().toString());
        frame("OB-6", "uk_two_workflow_recovery_attempt 实测拦截同尝试号重复写（SQLState="
                + e.getSQLState() + "），跨尝试号可并存 2 行；轮数轴账本判定 ROUND_CAP=OK，"
                + "在册上界 cap＋1＝" + WorkflowObservationLedger.CHAIN_ATTEMPT_BOUND + " 恰好等于实测枚数");
    }

    // ==================== OB-7 错误摘要落地面 ====================

    @Test
    @Order(7)
    @DisplayName("OB-7 状态轨 error_summary 落地面：入列前脱敏，回读无凭据形态且不越列宽")
    void realErrorSummaryIsMaskedAndBounded() throws Exception {
        List<String> stored = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT error_summary FROM `two_workflow_state`"
                     + " WHERE tenant_id = ? AND error_summary <> ''")) {
            ps.setString(1, FIXTURE_TENANT);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    stored.add(rs.getString(1));
                }
            }
        }
        int columnWidth = 0;
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT CHARACTER_MAXIMUM_LENGTH"
                     + " FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()"
                     + " AND TABLE_NAME = 'two_workflow_state' AND COLUMN_NAME = 'error_summary'")) {
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                columnWidth = rs.getInt(1);
            }
        }
        assertEquals(1, stored.size(), "统计口径：夹具租户的非空错误摘要枚数");
        assertEquals(512, columnWidth, "库面 error_summary 列宽应与建表文本一致");
        assertEquals(maskedSummary, stored.getFirst(), "回读串与入列串不等即字符集或截断失真");
        assertTrue(RAW_LEAKY_SUMMARY.contains(CREDENTIAL_MARKER),
                "口径自证：未过口的原文必须含凭据串，否则本臂不构成反证");
        assertFalse(maskedSummary.contains(CREDENTIAL_MARKER),
                "口径自证：入列串必须已不含凭据原文（差异确由在册脱敏口产生）");
        for (String v : stored) {
            assertTrue(v.length() <= columnWidth, "错误摘要越列宽（" + columnWidth + "）：" + v.length());
            assertFalse(v.contains(CREDENTIAL_MARKER), "在册 error_summary 不得落凭据原文，实＝" + v);
            assertTrue(v.contains(MaskingProbe.onDefaults().maskText()),
                    "已脱敏摘要必须保留在册掩码占位，实＝" + v);
        }
        frame("OB-7", "非空摘要 " + stored.size() + " 枚：入列串与回读串逐字相等（列宽 "
                + columnWidth + "，实测长度 " + stored.getFirst().length()
                + "），含在册掩码占位「" + MaskingProbe.onDefaults().maskText()
                + "」、零凭据原文；同载荷未过口的原文含该哨兵串，证明差异确由在册脱敏口产生");
    }

    // ==================== OB-8 清理与留痕 ====================

    @Test
    @Order(8)
    @DisplayName("OB-8 清理对账与证据件：夹具行清零、基线表行数复原、留痕落 db/boot-observ-trace.md")
    void cleanupReconcilesAndEvidenceIsWritten() throws Exception {
        assertFalse(BASELINE.isEmpty(), "统计口径：OB-1 必须在写夹具之前登记行数基线，否则本臂无从对账");
        long deleted = deleteFixtures();
        assertEquals(9L, deleted, "统计口径：清理影响行数（run 2＋state 1＋step 3＋draft 1＋recovery 2）");
        for (String table : WRITTEN_TABLES) {
            assertEquals(0L, countOf(table, "tenant_id = '" + FIXTURE_TENANT + "'"),
                    table + " 残留本代夹具行");
        }
        List<String> residue = new ArrayList<>();
        for (Map.Entry<String, Long> e : BASELINE.entrySet()) {
            long now = countOf(e.getKey(), "1=1");
            if (now != e.getValue()) {
                residue.add(e.getKey() + " 写夹具前=" + e.getValue() + " 清理后=" + now);
            }
        }
        assertTrue(residue.isEmpty(), "清理后行数未复原至写前基线（含非夹具行被误删的信号）：" + residue);
        frame("OB-8", "清理影响 " + deleted + " 行；五张写面表的本代夹具租户零残留；"
                + BASELINE.size() + " 张轨册库表行数全部复原至写夹具前实测值（逐项＝" + BASELINE + "）");
        writeEvidence("HELD");
    }

    // ==================== 库面读写工具 ====================

    @AfterAll
    void safetyNetCleanupAndEvidence() {
        try {
            if (dataSource != null) {
                deleteFixtures();
            }
        } catch (Exception ignored) {
            frame("AFTER-ALL", "夹具清理异常（须人工核 " + RECOVERY_TABLE + " 的 chain_id="
                    + FIXTURE_CHAIN + " 与五张写面表的 tenant_id=" + FIXTURE_TENANT + "）");
        }
        if (!Files.exists(EVIDENCE)) {
            try {
                writeEvidence("DRIFT");
            } catch (Exception ignored) {
                // 证据件缺失由 RD／OD 族的门控臂判定暴露，禁在此伪造
            }
        }
    }

    private static void frame(String id, String text) {
        FRAMES.add(id + "｜" + text);
    }

    private static String batchId() {
        String b = System.getenv("D73_BATCH_ID");
        return b == null || b.isBlank() ? "UNKNOWN" : b.trim();
    }

    /** 声明轴所需真实列（耗时轴与序号轴逐列，台账文件轨返回空集）。 */
    private static Set<String> requiredColumns(ObservTrack track) {
        Set<String> out = new LinkedHashSet<>();
        if (!track.table().startsWith("two_")) {
            return out;
        }
        switch (track) {
            case RUN, STEP -> {
                out.add("started_at");
                out.add("finished_at");
            }
            case STATE -> {
                out.add("started_at");
                out.add("updated_at");
            }
            case RESUME -> {
                out.add("claimed_at");
                out.add("finished_at");
                out.add("attempt_no");
            }
            case RECOVERY -> {
                out.add("attempt_no");
                out.add("decided_at");
            }
            default -> {
            }
        }
        return out;
    }

    /** 由库面回读某 TraceId 的 RUN／STATE／STEP 三轨记录（列值一律取回读值，禁复用写入串）。 */
    private List<ObservRecord> recordsFor(String trace) throws Exception {
        List<ObservRecord> out = new ArrayList<>();
        try (Connection c = dataSource.getConnection()) {
            try (PreparedStatement ps = c.prepareStatement("SELECT run_id, tenant_id, user_id, entry_node,"
                    + " terminal_node, node_count, final_stage, failure_code,"
                    + " TIMESTAMPDIFF(MICROSECOND, started_at, finished_at) / 1000 AS ms"
                    + " FROM `two_workflow_run` WHERE trace_id = ? AND tenant_id = ?")) {
                ps.setString(1, trace);
                ps.setString(2, FIXTURE_TENANT);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new ObservRecord(ObservTrack.RUN, trace, ObservTraceAxis.DIRECT,
                                rs.getString(1), rs.getString(2), rs.getString(3),
                                rs.getString(4) + ">" + rs.getString(5), Math.max(0L, rs.getLong(9)),
                                ObservRecord.NO_SEQUENCE, rs.getString(7), nullToEmpty(rs.getString(8)),
                                true, true));
                    }
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT run_id, tenant_id, user_id, current_node,"
                    + " step_seq, state, error_code,"
                    + " TIMESTAMPDIFF(MICROSECOND, started_at, updated_at) / 1000 AS ms"
                    + " FROM `two_workflow_state` WHERE trace_id = ? AND tenant_id = ?")) {
                ps.setString(1, trace);
                ps.setString(2, FIXTURE_TENANT);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new ObservRecord(ObservTrack.STATE, trace, ObservTraceAxis.DIRECT,
                                rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                                Math.max(0L, rs.getLong(8)), rs.getInt(5), rs.getString(6),
                                nullToEmpty(rs.getString(7)), true, true));
                    }
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT s.run_id, s.tenant_id, s.node_code,"
                    + " s.phase_code, s.step_seq, s.stage_code, s.failure_code,"
                    + " TIMESTAMPDIFF(MICROSECOND, s.started_at, s.finished_at) / 1000 AS ms"
                    + " FROM `two_mainline_step` s WHERE s.trace_id = ? AND s.tenant_id = ?"
                    + " ORDER BY s.step_seq")) {
                ps.setString(1, trace);
                ps.setString(2, FIXTURE_TENANT);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new ObservRecord(ObservTrack.STEP, trace, ObservTraceAxis.DIRECT,
                                rs.getString(1), rs.getString(2), ObservRecord.NO_ID,
                                rs.getString(3) + "/" + rs.getString(4), Math.max(0L, rs.getLong(8)),
                                rs.getInt(5), rs.getString(6), nullToEmpty(rs.getString(7)), true, true));
                    }
                }
            }
        }
        return out;
    }

    /** 恢复轨记录（库面 {@code trace_id} 列不存在，故走二跳；状态轴取回读 closing_state）。 */
    private ObservRecord recoveryRecord(int attemptNo, String closingState) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT tenant_id, source_code, failed_node, executed_nodes"
                     + " FROM `" + RECOVERY_TABLE + "` WHERE chain_id = ? AND attempt_no = ?")) {
            ps.setString(1, FIXTURE_CHAIN);
            ps.setInt(2, attemptNo);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "夹具恢复行 attempt_no=" + attemptNo + " 回读为空");
                return new ObservRecord(ObservTrack.RECOVERY, "", ObservTraceAxis.BRIDGE, hostRunId,
                        rs.getString(1), ObservRecord.NO_ID,
                        "source_code＝" + empty(rs.getString(2)) + "／failed_node＝" + empty(rs.getString(3))
                                + "／executed_nodes＝" + rs.getInt(4),
                        ObservRecord.NO_DURATION, attemptNo, closingState, ObservRecord.NO_FAILURE, true, true);
            }
        }
    }

    /** 草稿轨记录（库面无 trace_id 与耗时轴，经 state.draft_id → run_id 二跳）。 */
    private ObservRecord draftRecord() throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT d.tenant_id, d.status, d.fault_code,"
                     + " s.run_id FROM `two_ticket_draft` d JOIN `two_workflow_state` s ON s.draft_id = d.draft_id"
                     + " WHERE d.draft_id = ? AND d.tenant_id = ?")) {
                ps.setString(1, fixtureDraftId);
                ps.setString(2, FIXTURE_TENANT);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "夹具草稿行经 state.draft_id 联查为空");
                return new ObservRecord(ObservTrack.DRAFT, "", ObservTraceAxis.BRIDGE, rs.getString(4),
                        rs.getString(1), ObservRecord.NO_ID,
                        "fault_code＝" + empty(rs.getString(3)) + "／status＝" + rs.getString(2),
                        ObservRecord.NO_DURATION, ObservRecord.NO_SEQUENCE, rs.getString(2),
                        ObservRecord.NO_FAILURE, true, true);
            }
        }
    }

    private static String empty(String v) {
        return v == null || v.isEmpty() ? "空" : v;
    }

    private static String nullToEmpty(String v) {
        return v == null ? ObservRecord.NO_FAILURE : v;
    }

    private void insertRun(String runId, String trace, long durationMs, String failureCode, int nodeCount)
            throws Exception {
        LocalDateTime finished = LocalDateTime.now();
        LocalDateTime started = finished.minusNanos(durationMs * 1_000_000L);
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("INSERT INTO `two_workflow_run` (run_id, tenant_id,"
                     + " user_id, entry_node, terminal_node, node_path, node_count, verdict, final_stage,"
                     + " failure_code, audited, trace_id, started_at, finished_at)"
                     + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, runId);
            ps.setString(2, FIXTURE_TENANT);
            ps.setString(3, FIXTURE_USER);
            ps.setString(4, "AUTHZ");
            ps.setString(5, "AUDIT");
            ps.setString(6, "AUTHZ>CLASSIFY>CONTEXT_LOAD>RETRIEVE>EMIT>AUDIT");
            ps.setInt(7, nodeCount);
            ps.setString(8, "ANSWER");
            ps.setString(9, "ANSWERED");
            ps.setString(10, failureCode);
            ps.setBoolean(11, true);
            ps.setString(12, trace);
            ps.setObject(13, started);
            ps.setObject(14, finished);
            ps.executeUpdate();
        }
    }

    private void insertState(String runId, String trace, int stepSeq, String errorCode, String summary,
                             String draftId) throws Exception {
        LocalDateTime updated = LocalDateTime.now();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("INSERT INTO `two_workflow_state` (run_id, tenant_id,"
                     + " user_id, session_id, draft_id, state, current_node, step_seq, version, last_event_key,"
                     + " error_code, error_summary, trace_id, started_at, updated_at)"
                     + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, runId);
            ps.setString(2, FIXTURE_TENANT);
            ps.setString(3, FIXTURE_USER);
            ps.setString(4, FIXTURE_SESSION);
            ps.setString(5, draftId);
            ps.setString(6, "SUCCEEDED");
            ps.setString(7, "AUDIT");
            ps.setInt(8, stepSeq);
            ps.setInt(9, 1);
            ps.setString(10, "WS-" + ToolCallLedger.sha256Hex("d73-observ-event").substring(0, 32));
            ps.setString(11, errorCode);
            ps.setString(12, summary);
            ps.setString(13, trace);
            ps.setObject(14, updated.minusSeconds(2));
            ps.setObject(15, updated);
            ps.executeUpdate();
        }
    }

    private void insertSteps(String runId, String trace, int count) throws Exception {
        String[][] plan = {
                {"AUTHZ", "INPUT_VALIDATE", "ANSWERED", "ANSWER"},
                {"RETRIEVE", "EVIDENCE_RETRIEVAL", "TOOL_OK", "ANSWER"},
                {"AUDIT", "GOVERNANCE", "ANSWERED", "ANSWER"},
        };
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("INSERT INTO `two_mainline_step` (run_id, tenant_id,"
                     + " session_id, trace_id, step_seq, node_code, phase_code, stage_code, verdict_code,"
                     + " failure_code, input_chars, started_at, finished_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            for (int i = 0; i < count; i++) {
                LocalDateTime started = LocalDateTime.now().minusSeconds(10L - i * 2L);
                ps.setString(1, runId);
                ps.setString(2, FIXTURE_TENANT);
                ps.setString(3, FIXTURE_SESSION);
                ps.setString(4, trace);
                ps.setInt(5, i + 1);
                ps.setString(6, plan[i][0]);
                ps.setString(7, plan[i][1]);
                ps.setString(8, plan[i][2]);
                ps.setString(9, plan[i][3]);
                ps.setString(10, "");
                ps.setInt(11, 120 + i);
                ps.setObject(12, started);
                ps.setObject(13, started.plusSeconds(1L));
                ps.addBatch();
            }
            assertEquals(count, ps.executeBatch().length, "统计口径：步骤行批量写入影响条数");
        }
    }

    private void insertDraft() throws Exception {
        LocalDateTime now = LocalDateTime.now();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("INSERT INTO `two_ticket_draft` (draft_id,"
                     + " idempotency_key, tenant_id, actor_user_id, device_identifier, fault_code,"
                     + " fault_window_bucket, status, symptom_summary, source_ref, fault_occurred_at,"
                     + " created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, fixtureDraftId);
            ps.setString(2, "IDK-" + ToolCallLedger.sha256Hex("d73-observ-idk").substring(0, 32));
            ps.setString(3, FIXTURE_TENANT);
            ps.setString(4, FIXTURE_USER);
            ps.setString(5, "DEV-d73-observ-01");
            ps.setString(6, "F-EQUIP-NOISE");
            ps.setLong(7, now.toLocalDate().toEpochDay());
            ps.setString(8, "PENDING_APPROVAL");
            ps.setString(9, "设备运行异响，需核替换件库存（合成夹具，零真实设备标识）");
            ps.setString(10, "SRC-d73-observ");
            ps.setObject(11, now.minusMinutes(5L));
            ps.setObject(12, now);
            ps.setObject(13, now);
            ps.executeUpdate();
        }
    }

    /** 写夹具恢复行（列名与取值形制逐字对齐 {@code schema-two-workflow-recovery.sql}）。 */
    private void insertRecovery(int attemptNo) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("INSERT INTO `" + RECOVERY_TABLE + "` (chain_id, run_id,"
                     + " tenant_id, attempt_no, source_code, failure_code, failed_node, disposition_code,"
                     + " reason_code, closing_state, executed_nodes, budget_remained_ms, decided_at)"
                     + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, FIXTURE_CHAIN);
            ps.setString(2, hostRunId);
            ps.setString(3, FIXTURE_TENANT);
            ps.setInt(4, attemptNo);
            ps.setString(5, "");
            ps.setString(6, "");
            ps.setString(7, "");
            ps.setString(8, "CLOSE_WITH_ANSWER");
            ps.setString(9, "NO_FAILURE");
            ps.setString(10, "SUCCEEDED");
            ps.setInt(11, 3);
            ps.setLong(12, 1_000L);
            ps.setObject(13, LocalDateTime.now());
            ps.executeUpdate();
        }
    }

    private static long deleteFixtures() throws Exception {
        long total = 0L;
        try (Connection c = dataSource.getConnection()) {
            for (String table : WRITTEN_TABLES) {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM `" + table + "` WHERE tenant_id = ?")) {
                    ps.setString(1, FIXTURE_TENANT);
                    total += ps.executeUpdate();
                }
            }
        }
        return total;
    }

    private Map<String, Integer> liveColumnCounts() throws Exception {
        Map<String, Integer> out = new TreeMap<>();
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT TABLE_NAME, COUNT(*) FROM information_schema.COLUMNS"
                     + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'two\\_%' GROUP BY TABLE_NAME"
                     + " ORDER BY TABLE_NAME")) {
            while (rs.next()) {
                out.put(rs.getString(1), rs.getInt(2));
            }
        }
        return out;
    }

    /** 从本代 resources 的建表文本现算表集与列枚数（与库面侧独立取数，防同源自证）。 */
    private static Map<String, Integer> ddlColumnCounts() throws IOException {
        Map<String, Integer> out = new TreeMap<>();
        Path dir = Paths.get("src", "main", "resources", "db");
        for (Path p : Files.list(dir).filter(f -> f.getFileName().toString().startsWith("schema-two-")).toList()) {
            for (String stmt : splitCreateTable(Files.readString(p, StandardCharsets.UTF_8))) {
                out.put(tableNameOf(stmt), columnCountOf(stmt));
            }
        }
        return out;
    }

    /** 抽出建表语句体（先排除注释行里的同名字样——在册死路 ⑬）。 */
    private static List<String> splitCreateTable(String text) {
        List<String> out = new ArrayList<>();
        int idx = 0;
        while (true) {
            int hit = text.indexOf("CREATE TABLE IF NOT EXISTS", idx);
            if (hit < 0) {
                return out;
            }
            int lineStart = text.lastIndexOf('\n', hit) + 1;
            if (text.substring(lineStart, hit).trim().startsWith("--")) {
                idx = hit + 10;
                continue;
            }
            int open = text.indexOf('(', hit);
            out.add(text.substring(hit, matchingParen(text, open)));
            idx = open + 1;
        }
    }

    private static int matchingParen(String text, int open) {
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '(') {
                depth++;
            } else if (ch == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        throw new IllegalStateException("WF_OBS_REJECT_DDL_PARSE: 建表语句括号不闭合");
    }

    private static String tableNameOf(String stmt) {
        String head = stmt.split("\\(", 2)[0].toLowerCase(Locale.ROOT);
        return head.substring(head.indexOf("exists") + 6).trim().replace("`", "");
    }

    private static int columnCountOf(String stmt) {
        int count = 0;
        for (String line : stmt.split("\n")) {
            if (line.trim().startsWith("`")) {
                count++;
            }
        }
        return count;
    }

    private Set<String> columnsOf(String table) throws Exception {
        Set<String> out = new LinkedHashSet<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()"
                             + " AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1).toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    private static long countOf(String table, String where) throws Exception {
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM `" + table + "` WHERE " + where)) {
            return rs.next() ? rs.getLong(1) : -1L;
        }
    }

    private static void writeEvidence(String verdict) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("# D73 OB 族｜可观测与安全真库臂证据\n\n");
        sb.append("- 本代模块：`D73_AW_WSAO`　批次：`").append(batchId())
                .append("`　门控：`D73_BOOT_RUN=").append(System.getenv("D73_BOOT_RUN")).append("`\n");
        sb.append("- 夹具租户：`").append(FIXTURE_TENANT).append("`（two-fixture- 打头）　夹具用户：`")
                .append(FIXTURE_USER).append("`　夹具链：`").append(FIXTURE_CHAIN).append("`\n");
        sb.append("- 夹具 TraceId：本代自生 `").append(TRACE_HEX).append("`（32 位小写十六进制）／上游透传 `")
                .append(TRACE_PREFIXED).append("`（带前缀）\n");
        sb.append("- 库面动作范围：零 DDL、零新表；只在 ").append(WRITTEN_TABLES)
                .append(" 写夹具行，其余表只读；清理按 tenant_id 显式 DELETE 并与行数基线对账\n");
        sb.append("- 统计口径：以下数字全部来自本次 MySQL 现查回读（information_schema 与业务表），")
                .append("非建表文本摘录、非日志摘录；账本记录一律由回读值重建，禁复用写入内存串\n");
        sb.append("- 本臂总结论：`").append(verdict).append("`\n\n");
        sb.append("## 逐臂实测结论\n\n");
        for (String f : FRAMES) {
            sb.append("- ").append(f).append('\n');
        }
        sb.append("\n## 与内存臂的分工\n\n");
        sb.append("- OS／OT／OM／OA／OD 五族证判定语义与交付物形制（恒可跑、无库依赖）；本臂证轨册归纳未跑偏")
                .append("（库面列面三方对账、uk 承载、真库往返后判定链仍成立）。同判据不同射程，互不替身。\n");
        sb.append("- 本臂写面全部为合成夹具，未触碰任何非夹具租户行；清理影响行数与前后行数基线均已入帧，")
                .append("可独立复核。\n");
        sb.append("- 在册偏差登记项（本臂只登记不擅改）：`two_ticket_draft`／`two_workflow_recovery` 无 ")
                .append("`trace_id` 列，故本代走 run_id 二跳解析；`TraceIdFilter.REQUEST_ATTRIBUTE` 仍为 ")
                .append("`com.zl.d01.springai.logging.REQUEST_ID`（跨代遗留串）。\n");
        Files.createDirectories(EVIDENCE.getParent());
        Files.write(EVIDENCE, sb.toString().getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    /**
     * 上下文撑位桩（与在册 {@code RegressBootTest} 的桩配置同形制同理由）：本机无 PG 实例，
     * 主链依赖取不到三枚向量面 bean，容器 refresh 直接失败。本族不调用桩的任何方法——
     * 桩的作用域仅是把容器撑起来，不参与本臂判据。
     */
    @org.springframework.boot.test.context.TestConfiguration
    static class ObservBootTestFixture {

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d73.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d73.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d73.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d73.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d73.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d73.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }
}
