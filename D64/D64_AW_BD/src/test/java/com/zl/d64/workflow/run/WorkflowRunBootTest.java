package com.zl.d64.workflow.run;

import com.zl.d64.workflow.WorkflowEngine;
import com.zl.d64.workflow.model.WorkflowFailureCode;
import com.zl.d64.workflow.model.WorkflowNode;
import com.zl.d64.workflow.model.WorkflowStage;
import com.zl.d64.workflow.model.WorkflowVerdict;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WF-B 族｜{@code two_workflow_run} 真库臂（DEC-11 乙 建表落地 + DEC-10 甲 容器轮）。
 *
 * <p><b>本族存在的理由</b>：WF-1～WF-4 共 51 例只证映射与拒写面，没有一行真的落到 MySQL，
 * 因此「表真的建出来了」「列形制与 DDL 一致」「{@code uk_two_workflow_run_id} 真的拦重复」
 * 三件事只有在这里才成立。容器只装数据源与 MyBatis 装配（关工具面、关 MCP Server）——
 * 本轮要证的只是仓储接线，不重复在册 V5/N 族的职责。</p>
 *
 * <p><b>门控</b>：{@code D64_BOOT_RUN=true} 缺位时整类跳过，记 {@code NOT RUN}，不入回归基线
 * （对齐 {@code McpV5WriteFaceBootTest} 的既有纪律，禁把需要真库的臂伪装成常跑用例）。</p>
 *
 * <p><b>数据边界</b>：只写 {@code two_workflow_run}；合成行 {@code tenant_id} 一律以
 * {@code two-fixture-} 打头，收尾按该谓词清理归零。前后对账只读 {@code information_schema}
 * 与 {@code COUNT}，零 ALTER、零 DDL、不碰其它 {@code two_} 表。</p>
 *
 * @author D64 项目迭代（Workflow 与 Agent 的边界设计）
 */
@EnabledIfEnvironmentVariable(named = "D64_BOOT_RUN", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        "app.tool.enabled=false",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "logging.level.root=WARN",
})
@Import(WorkflowRunBootTest.WfBootTestFixture.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("WF-B 族｜two_workflow_run 真库：装配、写入、业务轴回读、唯一键与清理归零")
class WorkflowRunBootTest {

    private static final String PREFIX = "two-fixture-";

    private static final String TENANT = PREFIX + "tenant-wf";

    private static final String USER = PREFIX + "user-wf";

    private static final String TABLE = "two_workflow_run";

    private static final Path EVIDENCE = Path.of("../../docs/evidence/D64/db/boot-workflow-run.md");

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final List<String> FRAMES = new ArrayList<>();

    private static DataSource dataSource;

    @Autowired
    void bindDataSource(DataSource injected) {
        dataSource = injected;
    }

    @Autowired
    private WorkflowRunRepository repository;

    /** 合法基线桩件（与 {@code WorkflowEngineTest#legal} 同一取法，走全 8 步）。 */
    private static WorkflowEngine.Decision legal(WorkflowNode node) {
        return switch (node) {
            case EMIT -> WorkflowEngine.Decision.proceed(WorkflowVerdict.DEFER_TO_HUMAN,
                    WorkflowStage.PENDING_APPROVAL);
            case APPROVAL -> WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER,
                    WorkflowStage.APPROVED);
            default -> WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
        };
    }

    @BeforeAll
    void reconcileBefore() throws Exception {
        frame("容器已启动（profile=tool、app.tool.enabled=false、spring.ai.mcp.server.enabled=false）");
        frame("仓储实现类 = " + repository.getClass().getName());
        int residue = fixtureRows();
        frame("前态对账：本代合成行（tenant_id LIKE '" + PREFIX + "%'）= " + residue
                + " 行；同表其它行 = " + otherRows() + " 行");
        assertEquals(0, residue, "前态必须无残留合成行，否则上一轮清理未归零");
    }

    @AfterAll
    void cleanupAndClose() throws Exception {
        int removed = purgeFixtureRows();
        int left = fixtureRows();
        frame("清理：DELETE tenant_id LIKE '" + PREFIX + "%' 影响 " + removed
                + " 行；本代残留 " + left + " 行；同表其它行 " + otherRows() + " 行");
        writeEvidence();
        assertEquals(0, left, "本代合成数据必须清理归零");
    }

    @Test
    @DisplayName("B1｜八步全链：真库写入一行且逐列回读与 RunResult 一致（业务轴取 APPROVAL 步）")
    void fullChainRoundTrip() {
        String runId = PREFIX + "run-b1-" + System.nanoTime();
        WorkflowEngine.RunResult r = WorkflowEngine.run(runId, (node, prev, history) -> legal(node));
        assertEquals(8, r.size(), "全链应为 8 步，实=" + r.path());

        LocalDateTime started = LocalDateTime.now().minusSeconds(2);
        assertEquals(1, repository.append(r, TENANT, USER, runId, started),
                "append 必须返回实际落库行数 1");

        List<TwoWorkflowRunPO> rows = repository.findByRunId(runId);
        assertEquals(1, rows.size(), "run_id 唯一定位应恰 1 行");
        TwoWorkflowRunPO po = rows.get(0);
        assertNotNull(po.getId(), "自增主键应回填");

        Map<String, String> expect = new LinkedHashMap<>();
        expect.put("runId", runId);
        expect.put("tenantId", TENANT);
        expect.put("userId", USER);
        expect.put("entryNode", WorkflowNode.AUTHZ.name());
        expect.put("terminalNode", WorkflowNode.AUDIT.name());
        expect.put("nodePath", r.path());
        expect.put("verdict", r.businessVerdict().name());
        expect.put("finalStage", r.businessStage().name());
        expect.put("failureCode", WorkflowRunRecorder.NO_FAILURE);
        expect.put("traceId", runId);

        List<String> drift = new ArrayList<>();
        expect.forEach((column, want) -> {
            String got = switch (column) {
                case "runId" -> po.getRunId();
                case "tenantId" -> po.getTenantId();
                case "userId" -> po.getUserId();
                case "entryNode" -> po.getEntryNode();
                case "terminalNode" -> po.getTerminalNode();
                case "nodePath" -> po.getNodePath();
                case "verdict" -> po.getVerdict();
                case "finalStage" -> po.getFinalStage();
                case "failureCode" -> po.getFailureCode();
                default -> po.getTraceId();
            };
            if (!want.equals(got)) {
                drift.add(column + ": 期望=[" + want + "] 实=[" + got + "]");
            }
        });
        assertTrue(drift.isEmpty(), "逐列回读漂移：" + drift);
        assertEquals(r.size(), po.getNodeCount(), "node_count 列漂移");
        assertEquals(Boolean.TRUE, po.getAudited(), "audited 列漂移");
        assertNotNull(po.getStartedAt(), "started_at 未落库");
        assertNotNull(po.getFinishedAt(), "finished_at 未落库");
        assertTrue(!po.getFinishedAt().isBefore(po.getStartedAt()),
                "finished_at 不得早于 started_at，实=" + po.getStartedAt() + " -> " + po.getFinishedAt());
        assertEquals(WorkflowStage.APPROVED.name(), po.getFinalStage(),
                "业务轴应取最后一个非 AUDIT 步（APPROVAL）的阶段");

        frame("B1 PASS run_id=" + runId + " id=" + po.getId() + " node_path=" + po.getNodePath()
                + " node_count=" + po.getNodeCount() + " verdict=" + po.getVerdict()
                + " final_stage=" + po.getFinalStage()
                + " failure_code=[" + po.getFailureCode() + "] audited=" + po.getAudited()
                + " started_at=" + po.getStartedAt() + " finished_at=" + po.getFinishedAt());
    }

    @Test
    @DisplayName("B2｜越权拒绝链：真库记业务轴 DENIED/TOOL_DENIED_ROLE，收口轴 ANSWER 不入表")
    void deniedChainRecordsBusinessAxis() {
        String runId = PREFIX + "run-b2-" + System.nanoTime();
        WorkflowEngine.RunResult r = WorkflowEngine.run(runId, (node, prev, history) ->
                node == WorkflowNode.AUTHZ
                        ? WorkflowEngine.Decision.failed(WorkflowVerdict.DENIED, WorkflowStage.DENIED,
                                WorkflowFailureCode.TOOL_DENIED_ROLE)
                        : legal(node));
        assertEquals(2, r.size(), "AUTHZ 拒绝应直接收口，路径=" + r.path());
        assertEquals(WorkflowVerdict.DENIED, r.businessVerdict());
        assertEquals(WorkflowVerdict.ANSWER, r.finalVerdict(),
                "收口轴（AUDIT 步）恒 ANSWER；台账若取它即把拒绝洗成放行（§13 死路 4）");

        assertEquals(1, repository.append(r, TENANT, USER, runId, LocalDateTime.now()));
        TwoWorkflowRunPO po = repository.findByRunId(runId).get(0);
        assertEquals("DENIED", po.getVerdict(), "verdict 列必须是业务轴，实=" + po.getVerdict());
        assertEquals(WorkflowStage.DENIED.name(), po.getFinalStage(),
                "final_stage 列必须是业务轴阶段，实=" + po.getFinalStage());
        assertEquals(WorkflowFailureCode.TOOL_DENIED_ROLE.code(), po.getFailureCode(),
                "failure_code 列必须是业务轴失败码，实=" + po.getFailureCode());
        assertEquals("AUTHZ>AUDIT", po.getNodePath(), "node_path 列漂移，实=" + po.getNodePath());
        assertEquals(2, po.getNodeCount(), "node_count 列漂移");
        assertEquals(Boolean.TRUE, po.getAudited());

        frame("B2 PASS run_id=" + runId + " node_path=" + po.getNodePath() + " verdict=" + po.getVerdict()
                + " final_stage=" + po.getFinalStage() + " failure_code=" + po.getFailureCode()
                + "（收口轴=" + r.finalVerdict().name() + "/" + r.finalStage().name() + "，未入表）");
    }

    @Test
    @DisplayName("B3｜run_id 唯一键生效：重复写同 run_id 被拒且表内仍只 1 行")
    void duplicateRunIdRejected() {
        String runId = PREFIX + "run-b3-" + System.nanoTime();
        WorkflowEngine.RunResult r = WorkflowEngine.run(runId, (node, prev, history) -> legal(node));
        LocalDateTime now = LocalDateTime.now();
        assertEquals(1, repository.append(r, TENANT, USER, runId, now));
        Exception thrown = org.junit.jupiter.api.Assertions.assertThrows(Exception.class,
                () -> repository.append(r, TENANT, USER, runId, now),
                "重复 run_id 必须被 uk_two_workflow_run_id 拒绝");
        String msg = thrown + " || cause=" + rootCause(thrown);
        assertTrue(msg.contains("Duplicate") || msg.contains("uk_two_workflow_run_id"),
                "异常语义应指向重复键，实=" + brief(msg));
        assertEquals(1, repository.findByRunId(runId).size(), "拒绝后该 run_id 仍应恰 1 行");
        frame("B3 PASS 重复写被拒（异常类=" + thrown.getClass().getName()
                + "），表内该 run_id 仍 1 行");
    }

    @Test
    @DisplayName("B4｜真库列形制：15 列全 NOT NULL、utf8mb4_0900_ai_ci、四枚索引、零凭据列")
    void tableShapeOnRealDb() throws Exception {
        List<String> columns = new ArrayList<>();
        List<String> nullable = new ArrayList<>();
        query("SELECT COLUMN_NAME, IS_NULLABLE FROM information_schema.COLUMNS"
                        + " WHERE TABLE_SCHEMA='ai_db' AND TABLE_NAME='" + TABLE + "' ORDER BY ORDINAL_POSITION",
                rs -> {
                    columns.add(rs.getString(1));
                    nullable.add(rs.getString(2));
                });
        assertEquals(15, columns.size(), "列数应为 15（DDL 声明 14 业务列 + id），实=" + columns.size() + " -> " + columns);
        assertEquals(List.of("id", "run_id", "tenant_id", "user_id", "entry_node", "terminal_node",
                        "node_path", "node_count", "verdict", "final_stage", "failure_code", "audited",
                        "trace_id", "started_at", "finished_at"),
                columns, "列名与列序漂移");
        assertTrue(!nullable.contains("YES"), "本表所有列必须 NOT NULL，实有可空列=" + nullable);
        for (String c : columns) {
            String low = c.toLowerCase();
            assertTrue(!low.contains("token") && !low.contains("secret") && !low.contains("password")
                    && !low.contains("key"), "出现凭据形态列名：" + c + "（DEC-03 实质读法要求零凭据列）");
        }

        List<String> collation = new ArrayList<>();
        query("SELECT TABLE_COLLATION FROM information_schema.TABLES"
                        + " WHERE TABLE_SCHEMA='ai_db' AND TABLE_NAME='" + TABLE + "'",
                rs -> collation.add(rs.getString(1)));
        assertEquals(1, collation.size(), "表在 ai_db 中不可查（建表未落地？）");
        assertEquals("utf8mb4_0900_ai_ci", collation.get(0),
                "排序规则须对齐同目录母版（D51/F12 实测基准）");

        List<String> indexes = new ArrayList<>();
        query("SELECT DISTINCT INDEX_NAME FROM information_schema.STATISTICS"
                        + " WHERE TABLE_SCHEMA='ai_db' AND TABLE_NAME='" + TABLE + "'",
                rs -> indexes.add(rs.getString(1)));
        // 排序在 Java 侧做：MySQL 侧 ORDER BY 走列排序规则（大小写不敏感），
        // 会把 PRIMARY 排到 idx_* 之后，与期望常量的字典序不同轴（本轮实测纠偏）。
        java.util.Collections.sort(indexes);
        assertEquals(List.of("PRIMARY", "idx_two_workflow_run_tenant", "idx_two_workflow_run_trace",
                        "uk_two_workflow_run_id"),
                indexes, "索引集漂移");

        frame("B4 PASS 列数=" + columns.size() + "（全 NOT NULL） collate=" + collation.get(0)
                + " 索引=" + indexes);
    }

    @Test
    @DisplayName("B5｜读面语义：按租户计数只含本代行，不存在键返空集（空结果≠失败）")
    void tenantScopedReads() {
        String runId = PREFIX + "run-b5-" + System.nanoTime();
        WorkflowEngine.RunResult r = WorkflowEngine.run(runId, (node, prev, history) -> legal(node));
        assertEquals(1, repository.append(r, TENANT, USER, runId, LocalDateTime.now()));
        assertTrue(repository.countByTenant(TENANT) >= 1L,
                "本租户计数应 ≥1（同 JVM 内前序臂亦写本租户），实=" + repository.countByTenant(TENANT));
        assertEquals(0L, repository.countByTenant(PREFIX + "no-such-tenant"),
                "空租户必须返 0，不得返 null/抛错");
        assertTrue(repository.findByRunId(PREFIX + "run-not-exist").isEmpty(),
                "不存在的 run_id 应返空集");
        frame("B5 PASS countByTenant(" + TENANT + ")=" + repository.countByTenant(TENANT)
                + "，空租户=0，不存在 run_id=空集");
    }

    /**
     * 容器补齐桩件：知识域三服务在 {@code app.tool.enabled=false} 下仍被 Controller 构造器依赖
     * （在册事实，非本代引入），沿用 {@code McpTransportCallFlowTest.BootTestFixture} 的同一形制。
     * 本代工作流轨迹面不调用它们，桩件只为让上下文起得来。
     */
    @TestConfiguration
    static class WfBootTestFixture {

        @Bean
        @Primary
        com.zl.d64.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d64.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @Bean
        @Primary
        com.zl.d64.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d64.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @Bean
        @Primary
        com.zl.d64.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d64.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }

    // ---------- 支撑件（仅本类使用） ----------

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

    private static long otherRows() throws SQLException {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT COUNT(*) FROM " + TABLE + " WHERE tenant_id NOT LIKE ?")) {
            ps.setString(1, PREFIX + "%");
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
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

    private static String rootCause(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur.getClass().getName() + ": " + cur.getMessage();
    }

    private static String brief(String s) {
        String t = s == null ? "" : s.replaceAll("\\s+", " ").trim();
        return t.length() <= 300 ? t : t.substring(0, 300) + "…";
    }

    /** 只追记事实行，禁凭据明文／摘要。 */
    private static void frame(String note) {
        FRAMES.add(LocalDateTime.now().format(TS) + "  " + note);
        System.out.println("[WF-B] " + note);
    }

    private static void writeEvidence() {
        StringBuilder sb = new StringBuilder();
        sb.append("# D64 WF-B 真库臂证据（DEC-11 乙 建表落地 + DEC-10 甲 容器轮）\n\n");
        sb.append("生成时刻=").append(LocalDateTime.now().format(TS))
                .append("　门控=`D64_BOOT_RUN=true`　测试类=`WorkflowRunBootTest`\n\n");
        sb.append("统计口径：本表行数按 `tenant_id LIKE '").append(PREFIX)
                .append("%'` 区分「本代合成行」与「同表其它行」；列名/列序/索引集/COLLATE 均来自 `information_schema` 现查，非 DDL 转述。\n\n");
        sb.append("## 逐帧\n\n```\n");
        for (String line : FRAMES) {
            sb.append(line).append('\n');
        }
        sb.append("```\n\n## 边界声明\n\n");
        sb.append("- 本代 DDL 只在 `ai_db` 建 `two_workflow_run` 一张表，其它 `two_` 表零改动（前后行数见同目录 `ddl-workflow-run.md`）。\n");
        sb.append("- 数据源连接串与口令由容器 yml + 环境变量提供；本件不落任何凭据明文或摘要（本表亦无凭据列）。\n");
        sb.append("- 合成行以 `two-fixture-` 租户标记，收尾按该谓词 DELETE 归零；本类不做 UPDATE/ALTER。\n");
        try {
            Files.createDirectories(EVIDENCE.getParent());
            Files.writeString(EVIDENCE, sb.toString(), StandardCharsets.UTF_8);
            System.out.println("[WF-B] 证据件落盘 " + EVIDENCE.toAbsolutePath().normalize());
        } catch (IOException e) {
            System.out.println("[WF-B] 证据件落盘失败：" + e);
        }
    }
}
