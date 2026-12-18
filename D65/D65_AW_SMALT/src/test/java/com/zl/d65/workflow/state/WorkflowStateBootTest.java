package com.zl.d65.workflow.state;

import com.zl.d65.workflow.model.WorkflowFailureCode;
import com.zl.d65.workflow.model.WorkflowNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SM-B 族｜{@code two_workflow_state} 真库臂（DEC-01 甲 建表落地 ＋ DEC-10 甲 容器轮）。
 *
 * <p><b>本族存在的理由</b>：SM-1～SM-7 共 63 例只证<b>判据形状</b>，没有一行真的落到 MySQL。
 * 「表真的建出来了」「{@code WHERE run_id=? AND version=?} 在真并发下恰一胜」
 * 「{@code uk_two_workflow_state_run} 真的拦重复」「512 截断在真列宽下成立」四件事
 * 只有在这里才成立（项目规范 §4.4：涉及 Bean 装配／序列化／数据库时不得只靠单元测试）。</p>
 *
 * <p><b>门控</b>：{@code D65_BOOT_RUN=true} 缺位时整类跳过，记 {@code NOT RUN}，
 * 不入回归基线（对齐 {@code WorkflowRunBootTest} 的在册纪律）。</p>
 *
 * <p><b>数据边界（DEC-02 甲）</b>：只写 {@code two_workflow_state}；合成行 {@code tenant_id}
 * 一律以 {@code two-fixture-} 打头，收尾按该谓词清理归零；前后对账只读
 * {@code information_schema} 与 {@code COUNT}，零 ALTER、零 DDL、不碰任何既有表。</p>
 *
 * @author D65 项目迭代（工作流状态机与合法转换）
 */
@EnabledIfEnvironmentVariable(named = "D65_BOOT_RUN", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        "app.tool.enabled=false",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "logging.level.root=WARN",
})
@Import(WorkflowStateBootTest.SmBootTestFixture.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("SM-B 族｜two_workflow_state 真库：装配、CAS 真并发、重复事件、列宽与清理归零")
class WorkflowStateBootTest {

    private static final String PREFIX = "two-fixture-";

    private static final String TENANT = PREFIX + "tenant-sm";

    private static final String USER = PREFIX + "user-sm";

    private static final String TABLE = "two_workflow_state";

    private static final Path EVIDENCE = Path.of("../../docs/evidence/D65/db/boot-workflow-state.md");

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final List<String> FRAMES = new ArrayList<>();

    private static final Map<String, String> BASELINE_OTHER_TABLES = new LinkedHashMap<>();

    private static DataSource dataSource;

    @Autowired
    void bindDataSource(DataSource injected) {
        dataSource = injected;
    }

    @Autowired
    private WorkflowStateRepository repository;

    @BeforeAll
    void reconcileBefore() throws Exception {
        frame("容器已启动（profile=tool、app.tool.enabled=false、spring.ai.mcp.server.enabled=false）");
        frame("仓储实现类 = " + repository.getClass().getName());
        int residue = fixtureRows();
        frame("前态对账：本代合成行（tenant_id LIKE '" + PREFIX + "%'）= " + residue + " 行");
        assertEquals(0, residue, "前态必须无残留合成行，否则上一轮清理未归零");
        for (String t : List.of("two_workflow_run", "two_ticket_approval", "two_auth_principal",
                "two_ticket_draft", "two_spare_part_stock", "two_vector_chunk_index",
                "two_vector_index_task")) {
            BASELINE_OTHER_TABLES.put(t, String.valueOf(countOf(t)));
        }
        frame("前态既有表行数基线 = " + BASELINE_OTHER_TABLES);
    }

    @AfterAll
    void cleanupAndClose() throws Exception {
        int removed = purgeFixtureRows();
        int left = fixtureRows();
        frame("清理：DELETE tenant_id LIKE '" + PREFIX + "%' 影响 " + removed
                + " 行；本代残留 " + left + " 行");
        for (Map.Entry<String, String> e : BASELINE_OTHER_TABLES.entrySet()) {
            String now = String.valueOf(countOf(e.getKey()));
            frame("既有表零改动核对：" + e.getKey() + " 前=" + e.getValue() + " 后=" + now
                    + (e.getValue().equals(now) ? " 一致" : " 漂移!"));
            assertEquals(e.getValue(), now, "既有表被改动：" + e.getKey());
        }
        writeEvidence();
        assertEquals(0, left, "本代合成数据必须清理归零");
    }

    @Test
    @DisplayName("SM-B-1 建表在册：表存在、16 列全 NOT NULL、索引集与 collation 与 DDL 同值")
    void tableIsCreatedWithDeclaredShape() throws Exception {
        List<String> columns = new ArrayList<>();
        List<String> nullable = new ArrayList<>();
        query("SELECT COLUMN_NAME, IS_NULLABLE FROM information_schema.COLUMNS"
                        + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='" + TABLE + "'"
                        + " ORDER BY ORDINAL_POSITION", rs -> {
                    columns.add(rs.getString(1));
                    if ("YES".equals(rs.getString(2))) {
                        nullable.add(rs.getString(1));
                    }
                });
        assertEquals(16, columns.size(), "列数必须 16，实=" + columns);
        assertEquals(List.of("id", "run_id", "tenant_id", "user_id", "session_id", "draft_id",
                        "state", "current_node", "step_seq", "version", "last_event_key",
                        "error_code", "error_summary", "trace_id", "started_at", "updated_at"),
                columns, "列名或列序漂移：" + columns);
        assertTrue(nullable.isEmpty(), "本表列必须全 NOT NULL（默认值走 ''，禁 NULL）：" + nullable);

        List<String> indexes = new ArrayList<>();
        query("SELECT DISTINCT INDEX_NAME FROM information_schema.STATISTICS"
                        + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='" + TABLE + "'",
                rs -> indexes.add(rs.getString(1)));
        Collections.sort(indexes);
        // 实测纠偏（D64 同款教训）：information_schema 把 PRIMARY 排首位，Java 字典序 P<i，
        // 故期望常量按 sort 后的实际序书写，而非 DDL 声明序。
        assertEquals(List.of("PRIMARY", "idx_two_workflow_state_event",
                        "idx_two_workflow_state_session", "idx_two_workflow_state_tenant",
                        "uk_two_workflow_state_run"),
                indexes, "索引集漂移");

        List<String> collation = new ArrayList<>();
        query("SELECT TABLE_COLLATION FROM information_schema.TABLES"
                        + " WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='" + TABLE + "'",
                rs -> collation.add(rs.getString(1)));
        assertEquals(List.of("utf8mb4_0900_ai_ci"), collation, "collation 漂移（D51 教训）");
        frame("SM-B-1 PASS 列数=16（全 NOT NULL）索引=" + indexes + " collate=" + collation.get(0));
    }

    @Test
    @DisplayName("SM-B-2 建行并逐列回读：16 列取值与 PO 完全一致（R1/R4 的库面证据）")
    void insertRoundTripMatchesEveryColumn() throws Exception {
        WorkflowStatePO row = openRow("b2");
        assertEquals(1, repository.insert(row));
        List<WorkflowStatePO> back = repository.findByRunId(row.getRunId());
        assertEquals(1, back.size());
        WorkflowStatePO po = back.get(0);
        assertNotNull(po.getId(), "自增主键应回填");
        Map<String, String> expect = new LinkedHashMap<>();
        expect.put("runId", row.getRunId());
        expect.put("tenantId", TENANT);
        expect.put("userId", USER);
        expect.put("sessionId", "two-fixture-session-b2");
        expect.put("draftId", "DR-" + "b".repeat(32));
        expect.put("state", WorkflowRunState.CREATED.code());
        expect.put("currentNode", WorkflowNode.AUTHZ.code());
        expect.put("lastEventKey", row.getLastEventKey());
        expect.put("errorCode", "");
        expect.put("errorSummary", "");
        expect.put("traceId", row.getTraceId());
        List<String> drift = new ArrayList<>();
        expect.forEach((k, want) -> {
            String got = switch (k) {
                case "runId" -> po.getRunId();
                case "tenantId" -> po.getTenantId();
                case "userId" -> po.getUserId();
                case "sessionId" -> po.getSessionId();
                case "draftId" -> po.getDraftId();
                case "state" -> po.getState();
                case "currentNode" -> po.getCurrentNode();
                case "lastEventKey" -> po.getLastEventKey();
                case "errorCode" -> po.getErrorCode();
                case "errorSummary" -> po.getErrorSummary();
                default -> po.getTraceId();
            };
            if (!want.equals(got)) {
                drift.add(k + ": 期望=[" + want + "] 实=[" + got + "]");
            }
        });
        assertTrue(drift.isEmpty(), "逐列回读漂移：" + drift);
        assertEquals(1, po.getStepSeq());
        assertEquals(0, po.getVersion());
        assertNotNull(po.getStartedAt());
        assertNotNull(po.getUpdatedAt());
        frame("SM-B-2 PASS run_id=" + po.getRunId() + " id=" + po.getId()
                + " session_id=" + po.getSessionId() + " draft_id=" + po.getDraftId()
                + " state=" + po.getState() + " step_seq=" + po.getStepSeq()
                + " version=" + po.getVersion());
    }

    @Test
    @DisplayName("SM-B-3 真库并发：8 线程抢同 version ⇒ 恰 1 生效，库面 version 只 +1")
    void eightThreadsRealCasProduceExactlyOneWinner() throws Exception {
        WorkflowStatePO base = openRow("b3");
        assertEquals(1, repository.insert(base));
        List<Boolean> results = Collections.synchronizedList(new ArrayList<>());
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch gate = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> {
                    try {
                        await(gate);
                        // 两枚合法目标态交替（自 CREATED 可达），使键按奇偶可分辨；
                        // 非法目标（如 CREATED 直落 SUCCEEDED）由 SM-3 覆盖，不在真库臂重复。
                        boolean failed = idx % 2 == 1;
                        WorkflowRunState target = failed
                                ? WorkflowRunState.FAILED : WorkflowRunState.RUNNING;
                        WorkflowNode node = WorkflowNode.valueOf(base.getCurrentNode());
                        String key = WorkflowStateRecorder.eventKeyFor(base, target, node);
                        WorkflowStatePO next = WorkflowStateMachine.apply(base, target, node, key,
                                failed ? WorkflowFailureCode.TOOL_UPSTREAM_ERROR : null,
                                "真库并发臂-" + idx, base.getVersion(),
                                LocalDateTime.now()).row();
                        results.add(Boolean.valueOf(repository.advanceCas(next, base.getVersion())));
                    } catch (RuntimeException e) {
                        results.add(Boolean.FALSE);
                        frame("SM-B-3 臂异常（记为判负）：" + e.getClass().getSimpleName()
                                + " " + brief(e.getMessage()));
                    }
                }));
            }
            gate.countDown();
            for (Future<?> f : futures) {
                f.get(60, TimeUnit.SECONDS);
            }
        }
        int wins = 0;
        for (Boolean b : results) {
            if (b.booleanValue()) {
                wins++;
            }
        }
        assertEquals(1, wins, "真库同版本并发必须恰 1 胜，实=" + results);
        WorkflowStatePO persisted = repository.findByRunId(base.getRunId()).get(0);
        assertEquals(base.getVersion() + 1, persisted.getVersion(), "败方不得叠加推进版本");
        assertEquals(base.getStepSeq() + 1, persisted.getStepSeq(), "败方不得叠加推进一步");
        frame("SM-B-3 PASS 胜者=1 落库 version=" + persisted.getVersion()
                + " step_seq=" + persisted.getStepSeq() + " state=" + persisted.getState());
    }

    @Test
    @DisplayName("SM-B-4 判负后重读再推进成功（两步 CAS，库面 version 连续）")
    void retryAfterCasLossSucceedsOnReread() {
        WorkflowStatePO base = openRow("b4");
        assertEquals(1, repository.insert(base));
        WorkflowNode node = WorkflowNode.valueOf(base.getCurrentNode());
        WorkflowStatePO stale = WorkflowStateMachine.apply(base, WorkflowRunState.RUNNING, node,
                WorkflowStateRecorder.eventKeyFor(base, WorkflowRunState.RUNNING, node),
                null, "首次", base.getVersion(), LocalDateTime.now()).row();
        assertTrue(repository.advanceCas(stale, base.getVersion()));
        assertFalse(repository.advanceCas(stale, base.getVersion()),
                "同版本重投必须判负（库面 WHERE version 生效）");
        WorkflowStatePO fresh = repository.findByRunId(base.getRunId()).get(0);
        assertEquals(1, fresh.getVersion());
        WorkflowStatePO second = WorkflowStateMachine.apply(fresh, WorkflowRunState.FAILED, node,
                WorkflowStateRecorder.eventKeyFor(fresh, WorkflowRunState.FAILED, node),
                WorkflowFailureCode.TOOL_UPSTREAM_ERROR, "重读后转失败", fresh.getVersion(),
                LocalDateTime.now()).row();
        assertTrue(repository.advanceCas(second, fresh.getVersion()), "重读版本后应成功");
        WorkflowStatePO persisted = repository.findByRunId(base.getRunId()).get(0);
        assertEquals(2, persisted.getVersion());
        assertEquals(WorkflowRunState.FAILED.code(), persisted.getState());
        assertEquals("TOOL_UPSTREAM_ERROR", persisted.getErrorCode());
        frame("SM-B-4 PASS 两步 CAS 后 version=" + persisted.getVersion()
                + " state=" + persisted.getState() + " error_code=" + persisted.getErrorCode());
    }

    @Test
    @DisplayName("SM-B-5 重复事件与重复建行：同键重放零变化；同 run_id 二次 insert 撞唯一键")
    void duplicateEventAndDuplicateRunAreBothContained() {
        WorkflowStatePO base = openRow("b5");
        assertEquals(1, repository.insert(base));
        WorkflowNode node = WorkflowNode.valueOf(base.getCurrentNode());
        String key = WorkflowStateRecorder.eventKeyFor(base, WorkflowRunState.RUNNING, node);
        WorkflowStatePO next = WorkflowStateMachine.apply(base, WorkflowRunState.RUNNING, node, key,
                null, "一次生效", base.getVersion(), LocalDateTime.now()).row();
        assertTrue(repository.advanceCas(next, base.getVersion()));

        WorkflowStatePO reread = repository.findByRunId(base.getRunId()).get(0);
        WorkflowStateMachine.Outcome replay = WorkflowStateMachine.apply(reread,
                WorkflowRunState.RUNNING, node, key, null, "一次生效", reread.getVersion(),
                LocalDateTime.now().plusHours(1));
        assertTrue(replay.reused(), "同键同载荷必须判为重放");
        assertThrows(IllegalArgumentException.class,
                () -> repository.advanceCas(reread, reread.getVersion()),
                "重放行 version 未推进，仓储层自证闸必须直接拒（不得静默落库）");
        WorkflowStatePO still = repository.findByRunId(base.getRunId()).get(0);
        assertEquals(reread.getVersion(), still.getVersion(), "重放不得改库");
        assertEquals(reread.getUpdatedAt(), still.getUpdatedAt(), "重放不得改时间戳");

        DuplicateKeyException dup = assertThrows(DuplicateKeyException.class,
                () -> repository.insert(openRow("b5")), "同 run_id 二次建行必须撞 uk_two_workflow_state_run");
        frame("SM-B-5 PASS 重放零变化 version=" + still.getVersion() + "；重复建行 rootCause="
                + rootCause(dup));
    }

    @Test
    @DisplayName("SM-B-6 写面约束在库面成立：非 CREATED 建行被应用层拒且零行落库")
    void illegalInsertLeavesNoRow() throws Exception {
        WorkflowStatePO base = openRow("b6");
        base.setState(WorkflowRunState.SUCCEEDED.code());
        assertThrows(IllegalArgumentException.class, () -> repository.insert(base),
                "跳过 CREATED 的建行必须被拒（DEC-01 甲：状态行有唯一入口态）");
        assertEquals(0, countWhere("run_id = '" + base.getRunId() + "'"),
                "拒写后不得留下半行（应用层闸在真库路径上同样生效）");

        WorkflowStatePO fresh = openRow("b6");
        assertEquals(1, repository.insert(fresh));
        long before = countWhere("tenant_id LIKE '" + PREFIX + "%'");
        WorkflowStatePO pending = WorkflowStateMachine.apply(fresh, WorkflowRunState.RUNNING,
                WorkflowNode.valueOf(fresh.getCurrentNode()),
                WorkflowStateRecorder.eventKeyFor(fresh, WorkflowRunState.RUNNING,
                        WorkflowNode.valueOf(fresh.getCurrentNode())), null, "版本漂移臂", 0,
                LocalDateTime.now()).row();
        assertTrue(repository.advanceCas(pending, 0), "首次 CAS 应生效（库面 version 0 -> 1）");
        // 丢更新形制：同一陈旧请求（目标版本 1、期望版本仍 0）重投，
        // 自证闸放行（1 == 0+1），但 WHERE version=0 已无行匹配 ⇒ 必须返 false。
        assertFalse(repository.advanceCas(pending, 0), "陈旧请求重投必须判负（返 false，非抛错）");
        assertThrows(IllegalArgumentException.class,
                () -> repository.advanceCas(pending, pending.getVersion()),
                "目标版本 != 期望版本+1 时仓储层自证闸必须拒（禁静默丢更新）");
        assertEquals(before, countWhere("tenant_id LIKE '" + PREFIX + "%'"),
                "CAS 判负不得改变行数（空结果不等于失败）");
        frame("SM-B-6 PASS 非法建行零落库；错误版本判负且行数不变=" + before);
    }

    @Test
    @DisplayName("SM-B-7 摘要列宽真库核验：入列恒 ≤512 且为前缀截断，FAILED 带 error_code")
    void summaryIsTruncatedWithinRealColumnWidth() {
        WorkflowStatePO base = openRow("b7");
        assertEquals(1, repository.insert(base));
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            longText.append((char) ('a' + (i % 26)));
        }
        WorkflowNode node = WorkflowNode.valueOf(base.getCurrentNode());
        WorkflowStateMachine.Outcome out = WorkflowStateMachine.apply(base,
                WorkflowRunState.FAILED, node,
                WorkflowStateRecorder.eventKeyFor(base, WorkflowRunState.FAILED, node),
                WorkflowFailureCode.TOOL_UPSTREAM_ERROR, longText.toString(), base.getVersion(),
                LocalDateTime.now());
        assertTrue(out.summaryTruncated(), "生效结果必须带截断留痕");
        assertEquals(512, out.row().getErrorSummary().length());
        assertTrue(repository.advanceCas(out.row(), base.getVersion()));
        WorkflowStatePO persisted = repository.findByRunId(base.getRunId()).get(0);
        assertEquals(512, persisted.getErrorSummary().length(),
                "真库列宽 512 必须容得下截断值（超宽会被 MySQL 截或报 1406）");
        assertTrue(longText.toString().startsWith(persisted.getErrorSummary()));
        assertEquals("TOOL_UPSTREAM_ERROR", persisted.getErrorCode());
        assertEquals(WorkflowRunState.FAILED.code(), persisted.getState());
        frame("SM-B-7 PASS error_summary 落库长度=" + persisted.getErrorSummary().length()
                + "（上限 512）error_code=" + persisted.getErrorCode());
    }

    @Test
    @DisplayName("SM-B-8 读面语义：租户计数只含本代行，不存在键返空集（空结果≠失败）")
    void tenantScopedReadsAndEmptyResultSemantics() {
        WorkflowStatePO base = openRow("b8");
        assertEquals(1, repository.insert(base));
        assertTrue(repository.countByTenant(TENANT) >= 1L,
                "本租户计数应 ≥1（同 JVM 内前序臂亦写本租户），实=" + repository.countByTenant(TENANT));
        assertEquals(0L, repository.countByTenant(PREFIX + "no-such-tenant"),
                "空租户必须返 0，不得返 null／抛错");
        assertTrue(repository.findByRunId("WFS-" + "f".repeat(32)).isEmpty(),
                "不存在的 run_id 应返空集（空结果不等于失败）");
        assertThrows(IllegalArgumentException.class, () -> repository.findByRunId("  "),
                "空白 runId 必须拒（禁全表扫）");
        frame("SM-B-8 PASS countByTenant(" + TENANT + ")=" + repository.countByTenant(TENANT)
                + "，空租户=0，不存在 run_id=空集");
    }

    // ---------- 支撑件（仅本类使用） ----------

    /**
     * 容器补齐桩件：知识域三服务在 {@code app.tool.enabled=false} 下仍被 Controller 构造器依赖
     * （在册事实，非本代引入），沿用 {@code WorkflowRunBootTest.WfBootTestFixture} 同一形制。
     * 本代状态面不调用它们，桩件只为让上下文起得来。
     */
    @TestConfiguration
    static class SmBootTestFixture {

        @Bean
        @Primary
        com.zl.d65.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d65.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @Bean
        @Primary
        com.zl.d65.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d65.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @Bean
        @Primary
        com.zl.d65.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d65.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }

    /** 造一行 {@code CREATED}（run_id 由 tag 派生，稳定可重复）。 */
    private WorkflowStatePO openRow(String tag) {
        String hex = Integer.toHexString(("d65sm" + tag).hashCode() & 0x7fffffff);
        StringBuilder pad = new StringBuilder(hex);
        while (pad.length() < 32) {
            pad.append("0123456789abcdef");
        }
        String run = "WFS-" + pad.substring(0, 32);
        String trace = PREFIX + "trace-" + tag;
        String session = "b2".equals(tag) ? PREFIX + "session-b2" : "";
        String draft = "b2".equals(tag) ? "DR-" + "b".repeat(32) : "";
        return WorkflowStateMachine.open(run, TENANT, USER, session, draft, WorkflowNode.AUTHZ,
                trace, WorkflowStateEventPolicy.keyOf(TENANT, run, WorkflowRunState.CREATED,
                        WorkflowRunState.CREATED, WorkflowNode.AUTHZ.code(),
                        WorkflowStateRecorder.INITIAL_STEP), LocalDateTime.now()).row();
    }

    private interface RowHandler {
        void handle(ResultSet rs) throws SQLException;
    }

    private static void query(String sql, RowHandler handler) throws SQLException {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                handler.handle(rs);
            }
        }
    }

    private static long countOf(String table) throws SQLException {
        return countWhereOn(table, "1=1");
    }

    private static long countWhere(String predicate) throws SQLException {
        return countWhereOn(TABLE, predicate);
    }

    private static long countWhereOn(String table, String predicate) throws SQLException {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM `" + table + "` WHERE " + predicate);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0L;
        }
    }

    private static int fixtureRows() throws SQLException {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM " + TABLE + " WHERE tenant_id LIKE ?")) {
            ps.setString(1, PREFIX + "%");
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static int purgeFixtureRows() throws SQLException {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "DELETE FROM " + TABLE + " WHERE tenant_id LIKE ?")) {
            ps.setString(1, PREFIX + "%");
            return ps.executeUpdate();
        }
    }

    private static void await(CountDownLatch gate) {
        try {
            gate.await(60, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String rootCause(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur.getClass().getName() + ": " + brief(cur.getMessage());
    }

    private static String brief(String s) {
        String t = s == null ? "" : s.replaceAll("\\s+", " ").trim();
        return t.length() <= 300 ? t : t.substring(0, 300) + "…";
    }

    /** 只追记事实行，禁凭据明文／摘要原文。 */
    private static void frame(String note) {
        FRAMES.add(LocalDateTime.now().format(TS) + "  " + note);
        System.out.println("[SM-B] " + note);
    }

    private static void writeEvidence() {
        StringBuilder sb = new StringBuilder();
        sb.append("# SM-B 真库臂证据（DEC-01 甲 建表落地 ＋ DEC-10 甲 容器轮）\n\n");
        sb.append("生成时刻=").append(LocalDateTime.now().format(TS))
                .append("　门控=`D65_BOOT_RUN=true`　测试类=`WorkflowStateBootTest`\n\n");
        sb.append("统计口径：本表行数按 `tenant_id LIKE '").append(PREFIX)
                .append("%'` 区分「本代合成行」与「同表其它行」；列名/列序/索引集/COLLATE 均来自 ")
                .append("`information_schema` 现查，非 DDL 转述。索引比对用字典序")
                .append("（`information_schema` 返回序与 DDL 声明序不同轴）。\n\n");
        sb.append("## 逐帧\n\n```\n");
        for (String line : FRAMES) {
            sb.append(line).append('\n');
        }
        sb.append("```\n\n## 边界声明\n\n");
        sb.append("- 本代 DDL 只在 `ai_db` 建 `two_workflow_state` 一张表，其它 `two_` 表零改动")
                .append("（建表前后对账见同目录 `ddl-workflow-state.md`；本类 @AfterAll 再核一次行数基线）。\n");
        sb.append("- 数据源连接串与口令由容器 yml ＋ 环境变量提供；本件不落任何凭据明文或摘要")
                .append("（本表亦无凭据列，DEC-08 实质读法）。\n");
        sb.append("- 合成行以 `two-fixture-` 租户标记，收尾按该谓词 DELETE 归零；")
                .append("本类除该谓词清理外不做 UPDATE/ALTER。\n");
        sb.append("- 并发臂线程数 N=8，取虚拟线程（JDK 21 基线），每线程独占一条连接。\n");
        try {
            Files.createDirectories(EVIDENCE.getParent());
            Files.writeString(EVIDENCE, sb.toString(), StandardCharsets.UTF_8);
            System.out.println("[SM-B] 证据件落盘 " + EVIDENCE.toAbsolutePath().normalize());
        } catch (IOException e) {
            System.out.println("[SM-B] 证据件落盘失败：" + e);
        }
    }

}
