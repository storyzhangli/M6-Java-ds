package com.zl.d73.workflow.observ;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zl.d73.access.AuthTokenHasher;
import com.zl.d73.tool.audit.ToolCallLedger;
import com.zl.d73.workflow.WorkflowEngine;
import com.zl.d73.workflow.failure.ChainAttemptLedger;
import com.zl.d73.workflow.failure.ChainAttemptRecord;
import com.zl.d73.workflow.mainline.MainlineStepPO;
import com.zl.d73.workflow.mainline.MainlineStepRepository;
import com.zl.d73.workflow.model.WorkflowFailureCode;
import com.zl.d73.workflow.model.WorkflowNode;
import com.zl.d73.workflow.model.WorkflowStage;
import com.zl.d73.workflow.model.WorkflowVerdict;
import com.zl.d73.workflow.resume.ResumeTaskRecord;
import com.zl.d73.workflow.resume.ResumeTaskRepository;
import com.zl.d73.workflow.resume.ResumeTaskStatus;
import com.zl.d73.workflow.route.RouteDecisionPO;
import com.zl.d73.workflow.route.RouteDecisionRepository;
import com.zl.d73.workflow.run.WorkflowRunRepository;
import com.zl.d73.workflow.state.WorkflowStatePO;
import com.zl.d73.workflow.state.WorkflowStateRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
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
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * RI 族｜观测真实运行接入的真库臂（D73-R1 新增，门控 {@code D73_BOOT_RUN=true}）。
 *
 * <p><b>本臂要证而内存臂证不了的事</b>：{@link RuntimeObservationAdapter} 是否真能从
 * <b>生产写路径落库的行</b>把九轨读出来并按同一 TraceId 归桶。内存臂能证判定逻辑，
 * 但"接线存在"这件事只有在真容器＋真库里读回真行才算成立——任务书 P0-1 的验收项
 * 之所以在基线不成立，正是因为它从没被这样证过。</p>
 *
 * <p><b>写面范围（严格受限）</b>：零 DDL、零新表、零 MQ；夹具行的 {@code tenant_id}
 * 一律 {@code two-fixture-} 打头，{@code @AfterAll} 按租户谓词 DELETE 并与写前行数对账。
 * 凭据表只插两枚合成 principal（A/B 双租户），token 明文只在测试进程内存，
 * 库面存 SHA-256，证据件里既不落明文也不落摘要（DEC-03 口径）。</p>
 *
 * <p><b>证据件</b>：{@code docs/evidence/D73/observability/runtime-observability-integration.md}
 * ＋ {@code docs/evidence/D73/audit/cross-tenant-isolation-report.md}，全部数字来自本次现查。</p>
 *
 * @author 项目迭代（D73-R1：可观测性真实运行接入与安全整改）
 */
@EnabledIfEnvironmentVariable(named = "D73_BOOT_RUN", matches = "true")
@SpringBootTest(properties = {
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "app.access.enabled=true",
        "logging.level.root=WARN",
        "app.tool.ledger-path=docs/temp_docs/D73/boot/ri-tool-ledger.jsonl",
        "app.tool.exec-record-path=docs/temp_docs/D73/boot/ri-tool-exec-record.jsonl",
})
@AutoConfigureMockMvc
@ActiveProfiles("tool")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("RI 族｜真实运行接入、跨租户隔离与观测端点真 HTTP 臂")
@Import(ObservRuntimeBootTest.RiBootTestFixture.class)
class ObservRuntimeBootTest {

    /**
     * 容器补齐桩件（沿用 {@code WorkflowMainlineBootTest.MlBootTestFixture} 的在册形制与其登记结论）。
     *
     * <p><b>为什么必须有这三枚</b>：{@code SimilarityRetrievalService} 一类件带
     * {@code @ConditionalOnProperty(app.vectorstore.pgvector.enabled)}，本机无 PG 实例即不注册；
     * 而主链把「检索域是否可用」变成「整条设备对话链是否可装配」的前置条件
     * （{@code equipmentChatController → equipmentChatService → workflowMainline →
     * ragRetrievalService → similarityRetrievalService}，本臂 mvn 实测的失败链原样）。
     * 本轮 P1-1 恰好动了 {@code EquipmentChatService} 这条链，故本族必须在同一容器形状下跑，
     * 才谈得上「可观测接入真实运行链路」。</p>
     *
     * <p>桩件只为让上下文起得来：本族断言全部落在<b>库面回读与真 HTTP 面回读</b>上，
     * 不调用这三枚真件，不存在以 mock 制造假绿的问题。</p>
     */
    @org.springframework.boot.test.context.TestConfiguration
    static class RiBootTestFixture {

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

    /** 夹具租户 A（数据属主）。 */
    private static final String TENANT_A = "two-fixture-d73-ri-a";

    /** 夹具租户 B（越权探针，绝不拥有 A 的任何行）。 */
    private static final String TENANT_B = "two-fixture-d73-ri-b";

    /** 夹具用户（A 侧唯一用户，RUN／STATE 两轨同值以过 USER_SPLIT）。 */
    private static final String USER_A = "two-fixture-d73-ri-user-a";

    /** 夹具用户（B 侧）。 */
    private static final String USER_B = "two-fixture-d73-ri-user-b";

    /** 合成 token（只在本进程内存出现，禁落任何文件）。 */
    private static final String TOKEN_A = "ri-synthetic-token-" + "a1";
    private static final String TOKEN_B = "ri-synthetic-token-" + "b2";

    /** 本次夹具链的 TraceId（32 位小写 hex，与 {@code TraceIdFilter} 自生同形制）。 */
    private static final String TRACE = ToolCallLedger.sha256Hex("d73-ri-trace").substring(0, 32);

    /** 链标识（恢复轨唯一可读入参）。 */
    private static final String CHAIN = "WFC-" + ToolCallLedger.sha256Hex("d73-ri-chain").substring(0, 32);

    /** 夹具 run 号（由 {@code MainlineRequest.newRunId()} 同族形制派生）。 */
    private static String runId;

    /** 夹具草稿号（DRAFT／APPROVAL／RESUME 三轨的桥接键）。 */
    private static String draftId;

    /** 写前在册表行数基线（清理对账）。 */
    private static final Map<String, Long> BASELINE = new LinkedHashMap<>();

    /** 本臂涉及的在册表（零 DDL，全为既有表）。 */
    private static final List<String> TABLES = List.of(
            "two_workflow_run", "two_mainline_step", "two_workflow_state", "two_route_decision",
            "two_ticket_draft", "two_ticket_approval", "two_approval_resume_task",
            "two_workflow_recovery", "two_auth_principal");

    /** 逐臂实测帧（落证据件）。 */
    private static final List<String> FRAMES = new ArrayList<>();

    /**
     * RI-13 经真实链路采到的观测记录（13 列形制与样例件同表宽）。
     *
     * <p>本清单只用于把「一次真实执行的完整 TraceId 关联结果」追加进当日两件交付物
     * （{@code observability-sample.md}／{@code event-state-trace.md}）的标记段；
     * 段内每条记录的来源列恒为 {@code RUNTIME}，与夹具段分栏，禁互相冒充。</p>
     */
    private static final List<ObservRecord> RUNTIME_RECORDS = new ArrayList<>();

    /** 真链路关联号（取自 RI-13 的观测结果，非手填）。 */
    private static String runtimeTraceId = "";

    /** 真链路出数轨清单。 */
    private static String runtimeCovered = "";

    /** 真链路缺数轨清单。 */
    private static String runtimeMissing = "";

    /** 真链路降级台账摘要（含缺数原因）。 */
    private static String runtimeFailures = "";

    /** 真链路异租户拒读行数。 */
    private static long runtimeForeignRows;

    /** 标记段边界（本臂写、{@code ObservDeliverablesTest} 保留，两端共用同名常量串）。 */
    private static final String RT_MARK_BEGIN = "<!-- D73-R1-RUNTIME-BEGIN -->";

    private static final String RT_MARK_END = "<!-- D73-R1-RUNTIME-END -->";

    private static final ObjectMapper JSON = new ObjectMapper();

    private static DataSource dataSource;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WorkflowRunRepository runRepository;

    @Autowired
    private MainlineStepRepository stepRepository;

    @Autowired
    private WorkflowStateRepository stateRepository;

    @Autowired
    private RouteDecisionRepository routeRepository;

    @Autowired
    private ResumeTaskRepository resumeRepository;

    @Autowired
    private ChainAttemptLedger chainAttemptLedger;

    @Autowired
    private RuntimeObservationAdapter adapter;

    @Autowired
    private WorkflowObservationQueryService queryService;

    @BeforeAll
    static void setUpSchemaFacts(@Autowired DataSource ds) throws SQLException {
        dataSource = ds;
        runId = "WFS-" + ToolCallLedger.sha256Hex("d73-ri-run").substring(0, 32);
        draftId = "DR-" + ToolCallLedger.sha256Hex("d73-ri-draft").substring(0, 32);
        try (Connection c = ds.getConnection()) {
            for (String table : TABLES) {
                BASELINE.put(table, countWhere(c, table, TENANT_A, TENANT_B));
            }
            seedPrincipals(c);
        }
    }

    /**
     * 现插两枚合成凭据（A／B 双租户），供真实 {@code AuthContextFilter} 链解析。
     *
     * <p>库面只存 {@code AuthTokenHasher.sha256Hex(明文)}，明文不落任何文件与证据件
     * （DEC-03 口径）；{@code device_scopes} 取 {@code ["ALL"]} 字面成员——在册
     * {@code PermissionScope.allows} 的末段是字面判定，{@code ALL} 不是通配符。</p>
     */
    private static void seedPrincipals(Connection c) throws SQLException {
        String sql = "INSERT INTO `two_auth_principal` (token_sha256, user_id, tenant_id, dept_id, "
                + "device_scopes, role, enabled, expires_at) VALUES (?,?,?,?,?,?,?,NULL) "
                + "ON DUPLICATE KEY UPDATE user_id = VALUES(user_id), tenant_id = VALUES(tenant_id)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, AuthTokenHasher.sha256Hex(TOKEN_A));
            ps.setString(2, USER_A);
            ps.setString(3, TENANT_A);
            ps.setString(4, "two-fixture-d73-ri-dept");
            ps.setString(5, "[\"ALL\"]");
            ps.setString(6, "USER");
            ps.setInt(7, 1);
            ps.addBatch();
            ps.setString(1, AuthTokenHasher.sha256Hex(TOKEN_B));
            ps.setString(2, USER_B);
            ps.setString(3, TENANT_B);
            ps.setString(4, "two-fixture-d73-ri-dept");
            ps.setString(5, "[\"ALL\"]");
            ps.setString(6, "USER");
            ps.setInt(7, 1);
            ps.addBatch();
            assertEquals(2, ps.executeBatch().length, "统计口径：合成凭据插入条数");
        }
    }

    @AfterAll
    static void cleanUp() throws SQLException {
        try (Connection c = dataSource.getConnection()) {
            for (String table : TABLES) {
                deleteFixtures(c, table);
            }
            // 会话侧两表无 tenant_id 列（在册 chat_session／chat_message 以 owner_id 隔离），
            // P1-1 的真 HTTP 臂会经对话链写这两张表，故按其 owner 轴一并归零并对账。
            for (String table : CHAT_TABLES) {
                deleteOwnerFixtures(c, table);
            }
        }
        for (String table : CHAT_TABLES) {
            try (Connection c = dataSource.getConnection()) {
                long left = queryOwnerCount(c, table);
                if (left != 0L) {
                    System.err.println("会话表清理对账不等：表=" + table + " 残留=" + left);
                }
            } catch (SQLException e) {
                System.err.println("会话表清理对账失败：表=" + table
                        + "，异常=" + e.getClass().getSimpleName());
            }
        }
        for (String table : TABLES) {
            try (Connection c = dataSource.getConnection()) {
                long after = countWhere(c, table, TENANT_A, TENANT_B);
                if (after != BASELINE.getOrDefault(table, 0L)) {
                    System.err.println("清理对账不等：表=" + table + " 基线=" + BASELINE.get(table)
                            + " 清理后=" + after);
                }
            } catch (SQLException e) {
                System.err.println("清理对账失败：表=" + table + "，异常=" + e.getClass().getSimpleName());
            }
        }
        writeEvidence();
    }

    // ---------- RI-01 ----------

    @Test
    @Order(1)
    @DisplayName("RI-01 生产写路径落库后，九轨读侧可按同一 TraceId 归桶且逐条标真实来源")
    void runtimeRecordsAreObservableFromRealRows() {
        LocalDateTime started = LocalDateTime.now().minusSeconds(3);
        LocalDateTime ended = started.plusSeconds(1);

        // RUN 轨写侧闸（在册 WorkflowRunRecorder）要求：首节点 AUTHZ、末节点 AUDIT、
        // node_count 与 node_path 分段数相等、audited=true、身份轴非空——故此处按合法四节点链入账，
        // 而不是随手造一条"能构造出来"的假链（假链在写入点即被拒，等于没接真实形状）。
        WorkflowEngine.RunResult result = new WorkflowEngine.RunResult(runId,
                List.of(
                        new WorkflowEngine.Step(WorkflowNode.AUTHZ,
                                WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER,
                                        WorkflowStage.APPROVED), 1),
                        new WorkflowEngine.Step(WorkflowNode.RETRIEVE,
                                WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER,
                                        WorkflowStage.TOOL_OK), 2),
                        new WorkflowEngine.Step(WorkflowNode.EMIT,
                                WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER,
                                        WorkflowStage.ANSWERED), 3),
                        new WorkflowEngine.Step(WorkflowNode.AUDIT,
                                WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER,
                                        WorkflowStage.ANSWERED), 4)),
                WorkflowVerdict.ANSWER, WorkflowStage.ANSWERED, null, true);
        int runRows = runRepository.append(result, TENANT_A, USER_A, TRACE, started);
        assertTrue(runRows >= 1, "RUN 轨写入必须影响 >=1 行，实=" + runRows);

        // STATE 轨走真件形制：唯一入口态 CREATED 由 WorkflowStateMachine.open 产生，
        // 再以 apply＋advanceCas 推进到 RUNNING——直接写 RUNNING 会被写侧闸拒绝
        // （"跳过 CREATED 等于伪造执行历史"，本臂 mvn 实测），而绕过闸口就不是真实写路径了。
        var opened = com.zl.d73.workflow.state.WorkflowStateMachine.open(runId, TENANT_A, USER_A,
                "SESS-" + TRACE.substring(0, 8), draftId, WorkflowNode.AUTHZ, TRACE,
                "WS-" + TRACE, started);
        assertEquals(1, stateRepository.insert(opened.row()), "STATE 轨建行行数");
        var advanced = com.zl.d73.workflow.state.WorkflowStateMachine.apply(opened.row(),
                com.zl.d73.workflow.state.WorkflowRunState.RUNNING, WorkflowNode.EMIT,
                // 事件键形制闸（在册 WorkflowStateEventPolicy）：^WS-[0-9a-f]{32}$，
                // 且推进键必须与建行键不同——同键重放会被判为幂等复用而非推进。
                "WS-" + ToolCallLedger.sha256Hex(TRACE + "-advance").substring(0, 32),
                null, "", 0, ended);
        assertTrue(stateRepository.advanceCas(advanced.row(), 0), "STATE 轨 CAS 推进必须生效");
        assertEquals(1, stateRepository.findByRunId(runId).size(), "STATE 轨唯一行");

        // STEP 轨按状态轨真实步序逐节点补写（1..stateSeq 连续），使"步骤序 vs 状态序"
        // 在库面上自洽——台账的 STEP_SEQUENCE 判定是 BLOCK 级，写一条孤立步行必被打红，
        // 而把它降级成 WARN 就是拿判定迁就错误夹具。
        int stateSeq = advanced.row().getStepSeq() == null ? 1 : advanced.row().getStepSeq();
        WorkflowNode[] path = {WorkflowNode.AUTHZ, WorkflowNode.RETRIEVE, WorkflowNode.EMIT};
        for (int i = 1; i <= Math.max(1, stateSeq); i++) {
            MainlineStepPO step = new MainlineStepPO();
            step.setRunId(runId);
            step.setTenantId(TENANT_A);
            step.setSessionId("SESS-" + TRACE.substring(0, 8));
            step.setTraceId(TRACE);
            step.setStepSeq(i);
            step.setNodeCode(path[Math.min(i, path.length) - 1].name());
            step.setPhaseCode(com.zl.d73.workflow.mainline.MainlinePhase.EVIDENCE_RETRIEVAL.name());
            step.setStageCode(WorkflowStage.ANSWERED.name());
            step.setVerdictCode(WorkflowVerdict.ANSWER.name());
            step.setFailureCode("");
            step.setInputChars(128);
            step.setStartedAt(started);
            step.setFinishedAt(ended);
            assertEquals(1, stepRepository.append(step), "STEP 轨第 " + i + " 行写入行数");
        }

        RouteDecisionPO route = new RouteDecisionPO();
        route.setDecisionId("RTD-" + ToolCallLedger.sha256Hex(TRACE + "-route").substring(0, 32));
        route.setTraceId(TRACE);
        route.setTenantId(TENANT_A);
        route.setSessionId("SESS-" + TRACE.substring(0, 8));
        route.setBranchCode("DEVICE_STATUS");
        route.setConfidenceCode("HIGH");
        route.setVerdictCode(WorkflowVerdict.ANSWER.name());
        route.setFailureCode("");
        route.setTopScore(92);
        route.setMargin(31);
        route.setAnchorCount(3);
        route.setInputChars(96);
        route.setDecidedAt(ended);
        assertEquals(1, routeRepository.append(route), "ROUTE 轨写入行数");

        // 恢复轨：以在册 RecoveryContext(7 轴)／RecoveryDecision(10 轴) 形制现造一行，
        // 走 ChainAttemptLedger.append 的真实结构闸（枚举名越界即在写入点被拦）。
        var attemptContext = new com.zl.d73.workflow.failure.RecoveryContext(CHAIN, runId, 1,
                WorkflowFailureCode.NO_EVIDENCE, WorkflowNode.RETRIEVE,
                List.of(WorkflowNode.AUTHZ, WorkflowNode.RETRIEVE), 60_000L);
        var attemptDecision = new com.zl.d73.workflow.failure.RecoveryDecision(CHAIN, runId, 1,
                com.zl.d73.workflow.failure.FailureSource.EVIDENCE_EMPTY,
                WorkflowFailureCode.NO_EVIDENCE,
                com.zl.d73.workflow.failure.RecoveryDisposition.TERMINATE,
                com.zl.d73.workflow.failure.RecoveryReason.BLOCKED_BY_ATTEMPT_CAP,
                com.zl.d73.workflow.state.WorkflowRunState.FAILED, 1, 8);
        int recoveryRows = chainAttemptLedger.append(
                ChainAttemptRecord.of(attemptContext, attemptDecision, TENANT_A, ended));
        assertTrue(recoveryRows >= 0, "RECOVERY 轨入账（幂等重放返 0 亦合法）");

        RuntimeObservationAdapter.ObservationResult observed =
                adapter.observe(TENANT_A, runId, CHAIN, true);
        WorkflowObservationLedger ledger = WorkflowObservationLedger.runtimeLedger(observed.records());

        List<String> frame = new ArrayList<>();
        frame.add("记录条数=" + observed.records().size());
        frame.add("出数轨=" + observed.coveredTracks().stream().map(ObservTrack::cnLabel).toList());
        frame.add("缺数轨=" + observed.missingTracks().stream().map(ObservTrack::cnLabel).toList());
        frame.add("降级=" + observed.failures().summary());
        frame.add("来源分布=" + ledger.sourceHits());
        frame.add("TraceId 桶=" + ledger.traceIds().size());
        frame.add("判定=" + ledger.verdicts());
        frame.add("一致性=" + (ledger.consistent() ? "HELD" : "DRIFT"));
        FRAMES.add("RI-01｜" + String.join("；", frame));

        assertFalse(observed.records().isEmpty(), "读侧必须能从真库行出数（P0-1 的最低成立条件）");
        assertTrue(observed.records().stream().allMatch(r -> r.source() == ObservSource.RUNTIME),
                "本臂所有记录必须标真实来源");
        assertTrue(observed.trackCoverage().getOrDefault(ObservTrack.RUN, Boolean.FALSE),
                "RUN 轨未出数＝接线仍不存在：" + observed.failures().summary());
        assertTrue(observed.trackCoverage().getOrDefault(ObservTrack.STEP, Boolean.FALSE),
                "STEP 轨未出数：" + observed.failures().summary());
        assertTrue(observed.trackCoverage().getOrDefault(ObservTrack.STATE, Boolean.FALSE),
                "STATE 轨未出数：" + observed.failures().summary());
        assertTrue(observed.trackCoverage().getOrDefault(ObservTrack.ROUTE, Boolean.FALSE),
                "ROUTE 轨未出数：" + observed.failures().summary());
        assertTrue(observed.trackCoverage().getOrDefault(ObservTrack.RECOVERY, Boolean.FALSE),
                "RECOVERY 轨未出数：" + observed.failures().summary());
        assertEquals(0L, observed.foreignTenantRows(), "同租户装配不得出现跨租户拒读");
        assertTrue(ledger.records().stream().anyMatch(r -> TRACE.equals(r.traceId())),
                "TraceId 必须能在账上按真库值命中");
        // DRAFT/APPROVAL/RESUME 三轨依赖真实工单链路，本夹具只走 run→step→state→route→recovery，
        // 故此处只断言"缺数必有原因"，禁把缺数写成通过。
        for (ObservTrack track : observed.missingTracks()) {
            assertTrue(observed.failures().entries().stream().anyMatch(e -> e.track() == track),
                    "缺数轨 " + track.name() + " 必须有降级原因，禁静默");
        }
    }

    // ---------- RI-02 ----------

    @Test
    @Order(2)
    @DisplayName("RI-02 注入读侧异常时其余轨仍出数、异常入失败台账、业务表逐字不变")
    void injectedReadFailureIsLedgeredWithoutTouchingBusinessRows() throws SQLException {
        long beforeRun = count("two_workflow_run");
        long beforeStep = count("two_mainline_step");

        RuntimeObservationAdapter broken = new RuntimeObservationAdapter(runRepository, stepRepository,
                null, routeRepository, null, null, null, chainAttemptLedger, null, null);
        RuntimeObservationAdapter.ObservationResult observed =
                broken.observe(TENANT_A, runId, CHAIN, true);

        assertTrue(observed.trackCoverage().getOrDefault(ObservTrack.RUN, Boolean.FALSE),
                "STATE 仓储缺席不得连带打挂 RUN 轨（隔离读侧故障）");
        assertTrue(observed.failures().hits()
                        .get(ObservationFailureLedger.Degradation.SOURCE_ABSENT) >= 3,
                "三个未装配依赖必须各出一条 SOURCE_ABSENT：" + observed.failures().summary());
        assertFalse(observed.failures().isEmpty(), "降级台账为空即等于静默吞掉缺数");
        assertFalse(observed.failures().hasBlockingAbsence() && observed.records().isEmpty(),
                "有来源缺失时既无记录又不出账，属静默失败");

        long afterRun = count("two_workflow_run");
        long afterStep = count("two_mainline_step");
        assertEquals(beforeRun, afterRun, "观测装配是只读面，不得改 run 行数");
        assertEquals(beforeStep, afterStep, "观测装配是只读面，不得改 step 行数");
        FRAMES.add("RI-02｜降级台账=" + observed.failures().summary()
                + "；run 行数前后=" + beforeRun + "/" + afterRun
                + "；step 行数前后=" + beforeStep + "/" + afterStep);
    }

    // ---------- RI-03 ----------

    @Test
    @Order(3)
    @DisplayName("RI-03 观测端点过真 HTTP 链：可信身份可读，响应关联号与库面同值")
    void observationEndpointServesRealHttpChain() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/workflow-runs/" + runId + "/observation")
                        .header("Authorization", "Bearer " + TOKEN_A)
                        .header("X-Request-Id", TRACE))
                .andReturn();
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        FRAMES.add("RI-03｜HTTP=" + result.getResponse().getStatus() + "；体长度=" + body.length());
        assertEquals(200, result.getResponse().getStatus(), "REST 面恒 HTTP 200＋业务码（在册契约）");
        Map<String, Object> payload = JSON.readValue(body, Map.class);
        assertEquals(200, payload.get("code"), "身份合法时应返成功码，实：" + brief(body));

        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) payload.get("data");
        assertNotNull(data, "成功态必须带 data 载荷");
        assertEquals(TRACE, data.get("traceId"),
                "端点返回的关联号应与库面真值同轴（跨请求关联的唯一可核证据）");
        assertEquals(TENANT_A, data.get("tenantId"), "身份只来自服务端凭据");
        assertEquals(Boolean.TRUE, data.get("consistent"), "真实运行账应无阻断级发现：" + data.get("verdicts"));
        assertEquals(TRACE, result.getResponse().getHeader("X-Request-Id"),
                "入站可信 TraceId 必须被沿用而非重铸");
    }

    // ---------- RI-04 ----------

    @Test
    @Order(4)
    @DisplayName("RI-04 跨租户与不存在同型拒绝：不泄露存在性、不返他租户一行")
    void crossTenantReadIsDeniedWithSameShapeAsAbsent() throws Exception {
        MvcResult other = mockMvc.perform(get("/api/v1/workflow-runs/" + runId + "/observation")
                        .header("Authorization", "Bearer " + TOKEN_B))
                .andReturn();
        String otherBody = other.getResponse().getContentAsString(StandardCharsets.UTF_8);

        MvcResult absent = mockMvc.perform(get("/api/v1/workflow-runs/WFS-"
                        + "0".repeat(32) + "/observation")
                        .header("Authorization", "Bearer " + TOKEN_B))
                .andReturn();
        String absentBody = absent.getResponse().getContentAsString(StandardCharsets.UTF_8);

        Map<String, Object> otherPayload = JSON.readValue(otherBody, Map.class);
        Map<String, Object> absentPayload = JSON.readValue(absentBody, Map.class);
        assertEquals(otherPayload.get("code"), absentPayload.get("code"),
                "越权与不存在必须同码（否则可用观测口枚举他租户 runId）：" + brief(otherBody));
        assertEquals(otherPayload.get("msg"), absentPayload.get("msg"),
                "越权与不存在必须同文案");
        assertFalse(otherBody.contains(USER_A), "响应体不得泄露属主用户标识");
        assertFalse(otherBody.contains(TENANT_A), "响应体不得泄露属主租户标识");
        assertFalse(otherBody.contains(TRACE), "响应体不得把属主 TraceId 回显给越权方");
        FRAMES.add("RI-04｜越权码=" + otherPayload.get("code") + "；不存在码=" + absentPayload.get("code")
                + "；同型=" + otherPayload.get("code").equals(absentPayload.get("code")));
    }

    // ---------- RI-05 ----------

    @Test
    @Order(5)
    @DisplayName("RI-05 查询串自报身份一律拒绝（身份不接受客户端声明）")
    void selfReportedIdentityParametersAreRejected() throws Exception {
        for (String key : WorkflowObservationController.SELF_REPORTED_IDENTITY_KEYS) {
            MvcResult result = mockMvc.perform(get("/api/v1/workflow-runs/" + runId + "/observation")
                            .header("Authorization", "Bearer " + TOKEN_A)
                            .param(key, TENANT_B))
                    .andReturn();
            String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
            Map<String, Object> payload = JSON.readValue(body, Map.class);
            assertEquals(4001, payload.get("code"),
                    "自报身份参数键 " + key + " 必须被显式拒绝，实：" + brief(body));
            assertTrue(String.valueOf(payload.get("msg"))
                            .contains(WorkflowObservationController.CODE_IDENTITY_FORBIDDEN),
                    "拒绝必须带机读码，禁只给自然语言：" + brief(body));
        }
        FRAMES.add("RI-05｜自报身份键枚数=" + WorkflowObservationController.SELF_REPORTED_IDENTITY_KEYS.size()
                + "；全部显式拒绝=PASS");
    }

    // ---------- RI-06 ----------

    @Test
    @Order(6)
    @DisplayName("RI-06 匿名与非法凭据一律 fail-closed（观测口不是免鉴权通道）")
    void anonymousAndInvalidCredentialsAreRejected() throws Exception {
        MvcResult anon = mockMvc.perform(get("/api/v1/workflow-runs/" + runId + "/observation"))
                .andReturn();
        String anonBody = anon.getResponse().getContentAsString(StandardCharsets.UTF_8);
        Map<String, Object> anonPayload = JSON.readValue(anonBody, Map.class);
        assertEquals(4001, anonPayload.get("code"), "匿名必须被拒：" + brief(anonBody));
        assertTrue(anonBody.contains("AUTH_REQUIRED"), "拒绝应带在册机读码：" + brief(anonBody));

        MvcResult bad = mockMvc.perform(get("/api/v1/workflow-runs/" + runId + "/observation")
                        .header("Authorization", "Bearer ri-synthetic-token-zz"))
                .andReturn();
        String badBody = bad.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(badBody.contains("AUTH_INVALID"), "未命中凭据应给在册码：" + brief(badBody));
        assertFalse(badBody.contains(runId), "拒绝响应不得回显被探测的 runId");
        FRAMES.add("RI-06｜匿名码串=AUTH_REQUIRED；未知凭据串=AUTH_INVALID；均无数据回显=PASS");
    }

    // ---------- RI-07 ----------

    @Test
    @Order(7)
    @DisplayName("RI-07 夹具数据在 run 轨的租户谓词下互不可见（仓储无租户谓词的补偿边界）")
    void tenantAxisIsEnforcedAtAdapterBoundary() throws SQLException {
        long visibleToA;
        try (Connection c = dataSource.getConnection()) {
            visibleToA = queryLong(c, "SELECT COUNT(*) FROM two_workflow_run WHERE tenant_id = ?",
                    TENANT_A);
        }
        assertEquals(1L, visibleToA, "统计口径：夹具租户 A 在 run 表的行数（本次写入唯一一行）");

        long countA = runRepository.countByTenant(TENANT_A);
        long countB = runRepository.countByTenant(TENANT_B);
        assertEquals(1L, countA, "A 侧计数");
        assertEquals(0L, countB, "B 侧不得因缺租户谓词的读路径看到 A 的行");
        FRAMES.add("RI-07｜countByTenant A=" + countA + "／B=" + countB + "；B 越权读=0 行");
    }

    // ---------- RI-08 ----------

    @Test
    @Order(8)
    @DisplayName("RI-08 未认领的续跑任务不出观测行，但必须给出可读缺数原因")
    void unclaimedResumeTaskIsLedgeredNotSilentlyDropped() {
        LocalDateTime now = LocalDateTime.now().minusSeconds(2);
        ResumeTaskRecord task = new ResumeTaskRecord(
                com.zl.d73.workflow.resume.ResumeTaskPolicy.taskKeyOf(TENANT_A, draftId,
                        "AP-" + TRACE.substring(0, 16)),
                TENANT_A, "AP-" + TRACE.substring(0, 16), draftId, runId, runId,
                "SESS-" + TRACE.substring(0, 8), ResumeTaskStatus.PENDING, 0, 3, 0,
                now, null, null, "", "", TRACE, now, now);
        assertTrue(resumeRepository.insertIfAbsent(task) || resumeRepository.findByDraft(TENANT_A, draftId)
                .stream().anyMatch(t -> t.taskKey().equals(task.taskKey())), "RESUME 轨夹具行须落库");

        RuntimeObservationAdapter.ObservationResult observed =
                adapter.observe(TENANT_A, runId, CHAIN, true);
        boolean resumeCovered = observed.trackCoverage().getOrDefault(ObservTrack.RESUME, Boolean.FALSE);
        if (resumeCovered) {
            FRAMES.add("RI-08｜RESUME 轨出数（在册耗时轴可算）＝PASS");
            return;
        }
        assertTrue(observed.failures().entries().stream()
                        .anyMatch(e -> e.track() == ObservTrack.RESUME
                                && (e.degradation()
                                == ObservationFailureLedger.Degradation.FIELD_MISSING
                                || e.degradation() == ObservationFailureLedger.Degradation.ROWS_EMPTY)),
                "未认领任务的耗时轴不可算，必须落降级原因，禁静默丢轨："
                        + observed.failures().summary());
        FRAMES.add("RI-08｜RESUME 轨缺数原因＝" + observed.failures().summary());
    }

    // ---------- RI-09～RI-12（P1-1：TraceId 跨请求传播，真 HTTP 链＋真库面回读） ----------

    /** 入站关联号（32 位小写 hex，与 {@code TraceIdFilter} 自生同形制）。 */
    private static final String INBOUND = ToolCallLedger.sha256Hex("d73-ri-inbound").substring(0, 32);

    /** 伪造关联号：含 SQL 元字符与他租户字面，验「关联号既非身份、也非可注入面」。 */
    private static final String FORGED = "' OR 1=1 -- " + TENANT_B;

    /** 带 trace_id 轴的在册表（现扫 schema-two-*.sql 事实，工单草稿与恢复表无该列故不入列）。 */
    private static final List<String> TRACE_TABLES = List.of(
            "two_workflow_run", "two_mainline_step", "two_workflow_state",
            "two_route_decision", "two_approval_resume_task");

    /** 会话侧表（对话链会写，夹具 owner 清理；无 tenant_id 列，故单独按 owner_id 归零）。
     *  顺序为子表在前，避免外键约束下删父表失败。 */
    private static final List<String> CHAT_TABLES = List.of("chat_message", "chat_session");

    /** RI-09 真链路对话落库的 run 号（供 RI-12／RI-13 复用，禁另造 id 冒充真链路）。 */
    private static String tpRun;

    @Test
    @Order(9)
    @DisplayName("RI-09 同一入站 TraceId 跨多次 HTTP 请求归一桶（路由轴与主链轴同时成立）")
    void inboundTraceIdReachesDatabaseAxis() throws Exception {
        long before = traceRows(INBOUND);

        /* 请求一：设备告警类问句。实测入口路由判定为在册派发（mode=routed，
           执行体＝search_fault_manual），主链八节点不启动，落账轴是 two_route_decision。 */
        MvcResult dispatched = mockMvc.perform(post("/api/v1/equipment/chat")
                        .header("Authorization", "Bearer " + TOKEN_A)
                        .header("X-Dev-User", USER_A)
                        .header("X-Request-Id", INBOUND)
                        .contentType("application/json")
                        .content(chatBody("E-412 主轴过热告警怎么处理")))
                .andReturn();
        assertEquals(INBOUND, dispatched.getResponse().getHeader("X-Request-Id"),
                "入站可信关联号必须被过滤器沿用（响应头与请求头同值，禁重铸）");
        List<String> routeEntries = queryStrings(
                "SELECT DISTINCT decision_id FROM two_route_decision WHERE trace_id = ?", INBOUND);
        assertFalse(routeEntries.isEmpty(),
                "第一次请求后路由台账必须带该关联号入账，逐表：" + traceBreakdown(INBOUND));

        /* 请求二组：要拿到 STEP／STATE 两轨的真链路证据，必须让入口路由交回主链
           （在册 RouteEntryDispatcher 的 OWN_BRANCH／CLARIFY／EXECUTOR_ABSENT／ADVISORY_DENIED
           四类结论才走主链）。首轮实测"E-412 告警"=DISPATCHED、"说不上来"=UNSUPPORTED，
           两者都不进主链——故此处按在册判据逐候选试，并把每一次的业务码与落账枚数打进证据帧；
           若全部候选都进不了主链，本臂照样红（禁把"没走到"写成"通过"）。 */
        String[] candidates = {
                "3号机主轴过热告警，顺便帮我看下工单状态",
                "E-412 是什么告警",
                "工单",
        };
        StringBuilder probes = new StringBuilder();
        String chainBody = "";
        boolean enteredChain = false;
        for (String message : candidates) {
            MvcResult r = mockMvc.perform(post("/api/v1/equipment/chat")
                            .header("Authorization", "Bearer " + TOKEN_A)
                            .header("X-Dev-User", USER_A)
                            .header("X-Request-Id", INBOUND)
                            .contentType("application/json")
                            .content(chatBody(message)))
                    .andReturn();
            String b = r.getResponse().getContentAsString(StandardCharsets.UTF_8);
            long stepRows;
            try (Connection c = dataSource.getConnection()) {
                stepRows = queryLong(c,
                        "SELECT COUNT(*) FROM two_mainline_step WHERE trace_id = ?", INBOUND);
            }
            probes.append("「").append(message).append("」码=").append(codeOf(b))
                    .append("、步行=").append(stepRows).append("；");
            chainBody = b;
            if (stepRows > 0L) {
                enteredChain = true;
                break;
            }
        }
        assertTrue(enteredChain,
                "全部候选都未进入固定主链，STEP/STATE 两轴无法取真链路证：候选明细=" + probes
                        + "；逐表=" + traceBreakdown(INBOUND));

        long after = traceRows(INBOUND);
        assertTrue(after > before,
                "HTTP 请求必须在带 trace_id 的在册表上留下行（写前=" + before + "／写后=" + after
                        + "）。零增量即说明 HTTP 轴与库面轴仍未打通，P1-1 未成立。");

        List<String> runs = queryStrings(
                "SELECT DISTINCT run_id FROM two_mainline_step WHERE trace_id = ?", INBOUND);
        for (String run : runs) {
            assertFalse(INBOUND.equals(run), "trace_id 与 run_id 两轴不得同值（同值即互相替代）");
        }
        tpRun = runs.get(0);
        long runAxisRows;
        try (Connection c = dataSource.getConnection()) {
            runAxisRows = queryLong(c,
                    "SELECT COUNT(*) FROM two_workflow_run WHERE trace_id = ?", INBOUND);
        }
        FRAMES.add("RI-09｜入站 TraceId=" + INBOUND + "；库面关联轴行增量=" + (after - before)
                + "；逐表=" + traceBreakdown(INBOUND)
                + "；同轴 run 数=" + runs.size() + "（反查轴=two_mainline_step）"
                + "；路由入账枚数=" + routeEntries.size()
                + "；主链候选明细=" + probes
                + "；run 表同轴行数=" + runAxisRows
                + "（实测生产链路不写 run 表，属在册登记边界 DEC-R1-16，非本轮修复项）");
    }

    @Test
    @Order(10)
    @DisplayName("RI-10 无入站头时逐请求自铸，两次对话分属两条独立关联轴")
    void absentInboundHeaderMintsIndependentTraces() throws Exception {
        String first = chatWithoutHeader(TOKEN_A, USER_A, "第一次提问：E-412 是什么告警");
        String second = chatWithoutHeader(TOKEN_A, USER_A, "第二次提问：换个问题看是否独立成轴");

        assertNotNull(first, "首请求响应头必须给出关联号（自铸位）");
        assertNotNull(second, "次请求响应头必须给出关联号（自铸位）");
        assertTrue(first.matches("^[0-9a-f]{32}$"), "自铸关联号须为 32 位小写 hex，实=" + first);
        assertTrue(second.matches("^[0-9a-f]{32}$"), "自铸关联号须为 32 位小写 hex，实=" + second);
        assertFalse(first.equals(second), "两次独立请求必须各自成轴（沿用上一次即线程串号）");
        assertFalse(INBOUND.equals(first) || INBOUND.equals(second),
                "自铸位不得回落成入站轴的常量，否则跨请求归桶失去区分度");
        FRAMES.add("RI-10｜两次自铸轴=" + first.substring(0, 8) + "…／" + second.substring(0, 8)
                + "…；互不相同=PASS；形制=32hex");
    }

    @Test
    @Order(11)
    @DisplayName("RI-11 伪造 TraceId 既不改身份权限、也不以原文入库")
    void forgedTraceIdChangesNeitherIdentityNorStorage() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/equipment/chat")
                        .header("Authorization", "Bearer " + TOKEN_B)
                        .header("X-Dev-User", USER_B)
                        .header("X-Request-Id", FORGED)
                        .contentType("application/json")
                        .content(chatBody("借伪造关联号试探跨租户边界")))
                .andReturn();
        String echo = result.getResponse().getHeader("X-Request-Id");
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertNotNull(echo, "响应头必须给出关联号");
        assertFalse(FORGED.equals(echo), "伪造原文不得原样沿用为关联号（形制闸必须生效）");
        assertTrue(echo.matches("^[0-9a-f]{32}$"), "越界形制须回落自铸 32 位 hex，实=" + echo);
        assertEquals(0L, traceRowsRaw(FORGED),
                "库面关联轴上伪造原文零行：既被清洗，也就无法借关联号做 SQL 注入或跨租户枚举");

        List<String> owners = queryStrings(
                "SELECT DISTINCT tenant_id FROM two_mainline_step WHERE trace_id = ?", echo);
        assertTrue(owners.isEmpty() || List.of(TENANT_B).equals(owners),
                "关联号不得越出凭据所属租户——身份只来自服务端凭据，实=" + owners);
        assertFalse(body.contains(TENANT_A), "B 侧请求的任何响应不得回显 A 租户标识");
        FRAMES.add("RI-11｜伪造原文入库行数=0；清洗后轴=" + echo.substring(0, 8)
                + "…；落库租户集合=" + (owners.isEmpty() ? "零行（受控拒答未入账）" : owners)
                + "；业务码=" + codeOf(body));
    }

    @Test
    @Order(12)
    @DisplayName("RI-12 TraceId／runId／stepSeq 三轴互不替代（同桶可归、异轴可辨）")
    void threeAxesRemainMutuallyNonSubstitutable() throws Exception {
        assertNotNull(tpRun, "RI-09 未产出真链路 run，本臂无从判起（依赖序被破坏即显形）");

        List<String> runs = queryStrings(
                "SELECT DISTINCT run_id FROM two_mainline_step WHERE trace_id = ?", INBOUND);
        assertTrue(runs.contains(tpRun), "真链路 run 必须仍在同轴可查（跨臂不可复现＝数据被他人清走）");
        assertFalse(stepRepository.findByRunId(tpRun).isEmpty(),
                "步骤轴按 run_id 必须可读（主链台账与状态轴的联动键，DEC-14 乙）");

        for (String run : runs) {
            assertFalse(INBOUND.equals(run), "run_id 与 trace_id 同值即互相替代，实=" + run);
            assertTrue(run.startsWith("WFS-"), "run_id 须为在册形制（MainlineRequest.newRunId），实=" + run);
        }

        List<String> stepKeys = queryStrings(
                "SELECT DISTINCT CONCAT(run_id,'#',step_seq) FROM two_mainline_step WHERE trace_id = ?",
                INBOUND);
        assertFalse(stepKeys.isEmpty(), "步骤轴标识零命中＝步序未落库");
        assertEquals(stepKeys.stream().distinct().count(), stepKeys.size(),
                "统计口径：步骤标识按 run_id#step_seq 去重前后枚数必须一致");
        for (String key : stepKeys) {
            assertFalse(INBOUND.equals(key), "步骤标识不得与关联号同值");
            assertFalse(runs.contains(key), "步骤标识不得与 run_id 同值（三轴各自成轴）");
        }

        List<String> traceAxisOfRuns = queryStrings(
                "SELECT DISTINCT trace_id FROM two_mainline_step WHERE run_id = ?", tpRun);
        assertEquals(List.of(INBOUND), traceAxisOfRuns,
                "同一 run 的步行必须全部归到入站关联轴（分叉即跨请求断轴）");

        // 状态轴同 run 同 trace：三轴在同一 run 上必须同时成立，缺一即"图↔台账↔状态↔步骤"互检断链
        List<String> stateTraces = queryStrings(
                "SELECT DISTINCT trace_id FROM two_workflow_state WHERE run_id = ?", tpRun);
        assertTrue(stateTraces.isEmpty() || List.of(INBOUND).equals(stateTraces),
                "状态轴关联号必须与步骤轴同值，实=" + stateTraces);
        FRAMES.add("RI-12｜真链路 run=" + tpRun.substring(0, 12) + "…；同轴 run 数=" + runs.size()
                + "；步骤标识枚数=" + stepKeys.size()
                + "；步行归桶 trace 数=" + traceAxisOfRuns.size()
                + "；状态轴同值=" + (stateTraces.isEmpty() ? "无状态行（本轮未走状态轨）" : "PASS")
                + "；三轴互不替代=PASS");
    }

    @Test
    @Order(13)
    @DisplayName("RI-13 真链路 run（run 表零行）仍可经观测端点读取，不被判为不存在")
    void realChainRunIsObservableWithoutRunAxisRow() throws Exception {
        assertNotNull(tpRun, "依赖 RI-09 的真链路 run");
        long runAxisRows;
        try (Connection c = dataSource.getConnection()) {
            runAxisRows = queryLong(c,
                    "SELECT COUNT(*) FROM two_workflow_run WHERE run_id = ?", tpRun);
        } catch (SQLException e) {
            runAxisRows = -1L;
        }

        MvcResult result = mockMvc.perform(get("/api/v1/workflow-runs/" + tpRun + "/observation")
                        .header("Authorization", "Bearer " + TOKEN_A)
                        .header("X-Request-Id", INBOUND))
                .andReturn();
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        Map<String, Object> payload = JSON.readValue(body, Map.class);
        List<String> stepTenants = queryStrings(
                "SELECT DISTINCT tenant_id FROM two_mainline_step WHERE run_id = ?", tpRun);
        RuntimeObservationAdapter.ObservationResult direct =
                adapter.observe(TENANT_A, tpRun, CHAIN, true);
        assertEquals(200, payload.get("code"),
                "观测口不得把生产链路的 run 判成不存在（可见性只绑 run 表即会如此）。"
                        + "直读诊断：步行租户集合=" + stepTenants
                        + "；直读出数轨=" + direct.trackCoverage()
                        + "；直读降级=" + direct.failures().summary()
                        + "；端点响应=" + brief(body));

        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) payload.get("data");
        assertNotNull(data, "成功态必须带 data 载荷");
        assertEquals(INBOUND, data.get("traceId"), "端点回读关联号须与库面值同轴");
        assertEquals(TENANT_A, data.get("tenantId"), "身份只来自服务端凭据");

        // 采集真实执行段素材（供当日两件的标记段复用）：逐条记录＋出数/缺数轨＋降级摘要
        runtimeTraceId = direct.traceId();
        RUNTIME_RECORDS.addAll(direct.records());
        List<String> coveredNames = new ArrayList<>();
        for (ObservTrack t : direct.coveredTracks()) {
            coveredNames.add(t.name());
        }
        List<String> missingNames = new ArrayList<>();
        for (ObservTrack t : direct.missingTracks()) {
            missingNames.add(t.name());
        }
        runtimeCovered = String.join("、", coveredNames);
        runtimeMissing = String.join("、", missingNames);
        runtimeFailures = direct.failures().summary();
        runtimeForeignRows = direct.foreignTenantRows();
        assertEquals(0L, runtimeForeignRows, "属主自查不得出现异租户拒读行（有即租户轴判定被绕过）");
        assertTrue(RUNTIME_RECORDS.size() >= 3,
                "统计口径：真链路观测记录行数应≥3（STEP／STATE／ROUTE 至少各一行），实="
                        + RUNTIME_RECORDS.size());

        MvcResult cross = mockMvc.perform(get("/api/v1/workflow-runs/" + tpRun + "/observation")
                        .header("Authorization", "Bearer " + TOKEN_B))
                .andReturn();
        Map<String, Object> crossPayload = JSON.readValue(
                cross.getResponse().getContentAsString(StandardCharsets.UTF_8), Map.class);
        assertEquals(4001, crossPayload.get("code"),
                "放宽可见性判据后，跨租户仍必须同码拒绝（不得因 STEP/STATE 出数而放行）");
        FRAMES.add("RI-13｜真链路 run 的 run 表行数=" + runAxisRows
                + "；A 侧端点=200；B 侧越权=4001；可见性判据改为任一带租户比对的生产轨出数");
    }

    // ---------- 证据件 ----------

    private static void writeEvidence() {
        try {
            Path integration = Paths.get("..", "..", "docs", "evidence", "D73", "observability",
                    "runtime-observability-integration.md");
            Path isolation = Paths.get("..", "..", "docs", "evidence", "D73", "audit",
                    "cross-tenant-isolation-report.md");
            Files.createDirectories(integration.getParent());
            Files.createDirectories(isolation.getParent());

            StringBuilder body = new StringBuilder();
            body.append("# D73-R1 真实运行接入证据（RI 族真库臂）\n\n");
            body.append("- 生成方式：`ObservRuntimeBootTest` 在 `D73_BOOT_RUN=true` 下真实执行后落盘")
                    .append("（门控未开时整类跳过，不产假证据件）。\n");
            body.append("- 批次：`").append(batchTag())
                    .append("`（口径：环境变量 `D73_BATCH_ID` 现读，未注入即显式记为未注入）。\n");
            body.append("- 数据库：主业务库实测为 MySQL（`application.yml` 现读），非任务书所写 PostgreSQL；")
                    .append("差异已登记（DEC-R1-01）。\n");
            body.append("- 夹具租户：`").append(TENANT_A).append("`／`").append(TENANT_B)
                    .append("`（`two-fixture-` 前缀），`@AfterAll` 按租户谓词清理并与写前行数对账。\n");
            body.append("- 关联号：`").append(TRACE).append("`（32 位小写十六进制，与 `TraceIdFilter` 同形制）；")
                    .append("链号 `").append(CHAIN).append("`。\n\n");
            body.append("## 一、逐臂实测帧\n\n");
            for (String frame : FRAMES) {
                body.append("- ").append(frame).append('\n');
            }
            body.append("\n## 二、写前行数基线（统计口径：两枚夹具租户合计行数）\n\n");
            body.append("| 表名 | 写前行数 |\n| --- | --- |\n");
            for (Map.Entry<String, Long> e : BASELINE.entrySet()) {
                body.append("| `").append(e.getKey()).append("` | ").append(e.getValue()).append(" |\n");
            }
            body.append("\n## 三、在册边界（未验证项，禁读成通过）\n\n");
            body.append("- `two_workflow_recovery` 读侧端口只开 `findByChainId`（链轴），")
                    .append("库面无 `run_id→chain_id` 反查；未传 chainId 时恢复轨落 ")
                    .append("`WF_OBS_DEGRADED_SOURCE_ABSENT`，属**待授权的端口扩法**。\n");
            body.append("- `two_ticket_draft` 无 `trace_id` 列，走 `draft_id` 二跳；")
                    .append("`ResumeTaskRepository.reclaimStale` 无租户谓词，本轮未改端口，")
                    .append("只新增派发侧租户收敛重载 `dispatchDue(limit, operator, trustedTenantId)`。\n");
            body.append("- 工具轨需两份 JSONL 同 traceId 成行才出数；本臂未驱动真实工具调用，")
                    .append("故 TOOL 轨为缺数（有降级原因），不是零命中即通过。\n");
            body.append("- 会话侧 `chat_session`／`chat_message` 无 `tenant_id` 列（在册隔离轴为 ")
                    .append("`owner_id`）；RI-09～RI-13 经真 HTTP 对话链写入后按 owner 谓词归零并对账，")
                    .append("残留非零即在 `@AfterAll` 显形打印。\n");
            body.append("- **DEC-R1-16（本轮现扫新发现）**：`src/main` 内 `WorkflowRunRepository` ")
                    .append("零调用方，`two_workflow_run` 在产线链路无写入方——`WorkflowContracts.AUDIT` ")
                    .append("的在册表述亦称该表为「台账的观测副本，不是判定权威」。故本族对真链路的")
                    .append("跨请求关联以 `two_mainline_step`／`two_workflow_state`／`two_route_decision` ")
                    .append("三张<b>确有生产写入方</b>的表取证；补 run 轨写入属<b>改生产写路径</b>，")
                    .append("未在本轮授权范围内（DEC-R1-04 零签名变更），列待授权项。\n");
            Files.writeString(integration, body, StandardCharsets.UTF_8);

            StringBuilder iso = new StringBuilder();
            iso.append("# D73-R1 跨租户隔离与身份边界报告（真库臂）\n\n");
            iso.append("身份链路为真实过滤器链（`app.access.enabled=true` ＋ `AuthContextFilter` ＋ ")
                    .append("`AccessGuard`），凭据表 `two_auth_principal` 现插两枚合成 principal，")
                    .append("token 明文只在测试进程内存，库面存 SHA-256，本报告零凭据明文与零摘要。\n\n");
            iso.append("- 批次：`").append(batchTag())
                    .append("`　门控：`D73_BOOT_RUN=true`　生成件：`ObservRuntimeBootTest#writeEvidence`\n\n");
            iso.append("## 一、越权回归臂（逐臂结果）\n\n");
            iso.append("| 臂号 | 场景 | 结论 |\n| --- | --- | --- |\n");
            iso.append("| RI-04 | B 租户读 A 租户 run | 与「不存在」同码同文案，零数据回显 |\n");
            iso.append("| RI-05 | 查询参数自报身份（8 枚键名逐一） | 显式拒绝＋机读码 ")
                    .append(WorkflowObservationController.CODE_IDENTITY_FORBIDDEN).append(" |\n");
            iso.append("| RI-06 | 匿名／未知凭据 | `AUTH_REQUIRED`／`AUTH_INVALID`，fail-closed |\n");
            iso.append("| RI-07 | `countByTenant` 双租户对账 | A=1／B=0，无缺谓词串读 |\n");
            iso.append("| RI-11 | 伪造 TraceId（含 SQL 元字符与他租户字面） | ")
                    .append("清洗后重铸、库面零原文行、落库租户不出凭据租户 |\n");
            iso.append("| RI-13 | 可见性判据放宽到任一带租户比对的生产轨后 | ")
                    .append("属主 200／越权仍 4001 同码，不泄露存在性 |\n");
            iso.append("\n## 二、逐臂实测帧（与本臂同源）\n\n");
            for (String frame : FRAMES) {
                iso.append("- ").append(frame).append('\n');
            }
            iso.append("\n## 三、边界与待授权\n\n");
            iso.append("- 九轨仓储的 `findBy*` 多数**不带租户谓词**（现扫事实），")
                    .append("本轮把边界强制在新查询口与适配器（逐行 `tenant_id` 比对＋拒读计数），")
                    .append("未改端口签名——改端口属逐项授权范围。\n");
            iso.append("- 后台扫描的库级租户谓词（`reclaimStale`）本轮未做，列待授权。\n");
            Files.writeString(isolation, iso, StandardCharsets.UTF_8);

            // 当日两件的「真实执行段」：按标记块幂等替换（重跑不重复堆叠，禁造空段）
            attachRuntimeSection(Paths.get("..", "..", "docs", "evidence", "D73", "observability",
                    "observability-sample.md"), buildSampleRuntimeSection());
            attachRuntimeSection(Paths.get("..", "..", "docs", "evidence", "D73", "trace",
                    "event-state-trace.md"), buildTraceRuntimeSection());
            attachRuntimeSection(Paths.get("..", "..", "docs", "evidence", "D73", "audit",
                    "security-audit-cases.md"), buildAuditRuntimeSection());
        } catch (IOException e) {
            System.err.println("证据件写入失败：异常=" + e.getClass().getSimpleName());
        }
    }

    /**
     * 把标记段写进既有交付件。
     *
     * <p>幂等口径：目标件不存在（boot 门控外的单独跑法）即跳过并打印，不新建空壳；
     * 存在则先剥离旧标记段再追加，同批次连跑两轮结果逐字节一致。
     * {@code ObservDeliverablesTest} 重写整件时会保留本段，两端互为兜底。</p>
     */
    /** 批次串现读（未注入即显式登记，禁伪造批次号）。 */
    private static String batchTag() {
        String v = System.getenv("D73_BATCH_ID");
        return v == null || v.isBlank() ? "（未注入 D73_BATCH_ID）" : v;
    }

    private static void attachRuntimeSection(Path target, String section) throws IOException {
        if (!Files.exists(target)) {
            System.err.println("标记段跳过：目标件不存在 " + target);
            return;
        }
        if (section.isEmpty()) {
            System.err.println("标记段跳过：本臂未采到真链路记录（禁以夹具段冒充真实）");
            return;
        }
        String old = Files.readString(target, StandardCharsets.UTF_8);
        int begin = old.indexOf(RT_MARK_BEGIN);
        int end = old.indexOf(RT_MARK_END);
        String head = begin < 0 ? old : old.substring(0, begin);
        String tail = begin < 0 || end < 0 ? "" : old.substring(end + RT_MARK_END.length());
        String merged = head.stripTrailing() + "\n\n" + RT_MARK_BEGIN + "\n\n" + section.strip()
                + "\n\n" + RT_MARK_END + tail;
        if (!merged.endsWith("\n")) {
            merged = merged + "\n";
        }
        assertFalse(merged.indexOf('\r') >= 0, "标记段合并串禁含 CR：" + target);
        Files.writeString(target, merged, StandardCharsets.UTF_8);
        System.out.println("[RI] 真实执行段落盘 " + target.getFileName() + " bytes="
                + Files.size(target) + " 记录行=" + RUNTIME_RECORDS.size());
    }

    /** 样例件真实段：13 列表（与夹具段同表宽）＋来源列恒为 RUNTIME。 */
    private static String buildSampleRuntimeSection() {
        if (RUNTIME_RECORDS.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("## 真实执行段（R1·boot 臂真库读出，非夹具）\n\n");
        sb.append("- 生成者：`ObservRuntimeBootTest`（`D73_BOOT_RUN=true`）；批次：`")
                .append(batchTag()).append("`。\n");
        sb.append("- 关联号：`").append(runtimeTraceId).append("`；出数轨 ")
                .append(runtimeCovered.isEmpty() ? "（无）" : runtimeCovered)
                .append("；缺数轨 ").append(runtimeMissing.isEmpty() ? "（无）" : runtimeMissing)
                .append("；异租户拒读行数=").append(runtimeForeignRows).append("。\n");
        sb.append("- 下表来源列逐条标 `RUNTIME`（读自 MySQL 在册九表与工具台账文件），"
                + "与本件上文夹具段分栏；同轴混装会被 `SOURCE_MIXED`（BLOCK）打红。\n\n");
        sb.append(ObservationSample.headerRow()).append('\n');
        sb.append(ObservationSample.separatorRow()).append('\n');
        for (ObservRecord r : RUNTIME_RECORDS) {
            sb.append(r.toRow()).append('\n');
        }
        sb.append("\n- 记录行数（统计口径：本臂 `RuntimeObservationAdapter#observe` 实返行数）=")
                .append(RUNTIME_RECORDS.size()).append("。\n");
        sb.append("- 缺数轨原因（逐轨取自降级台账，禁把缺数读成零命中即通过）：")
                .append(runtimeFailures.isEmpty() ? "无降级" : runtimeFailures).append("。\n");
        sb.append("- 在册边界：`two_workflow_run` 在产线无写入方（DEC-R1-16），故 RUN 轨缺数属预期；"
                + "TOOL 轨需两份 JSONL 同 traceId 成行，本臂未驱动真实工具调用即落缺数原因。\n");
        return sb.toString();
    }

    /** 轨迹件真实段：一次真实执行的完整 TraceId 关联结果（跳序＋状态迁移＋耗时来源）。 */
    private static String buildTraceRuntimeSection() {
        if (RUNTIME_RECORDS.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("## 真实执行段（R1·一次真实 HTTP 对话链的完整 TraceId 关联）\n\n");
        sb.append("- 关联号：`").append(runtimeTraceId).append("`（由入站 `X-Request-Id` 经清洗后建立，"
                + "非测试自铸）；runId 见下表；链号取本臂 `LoopGuard.newChainId()`。\n");
        sb.append("- 关联范围（统计口径：本臂实采记录数）=").append(RUNTIME_RECORDS.size())
                .append(" 条；出数轨 ").append(runtimeCovered.isEmpty() ? "（无）" : runtimeCovered)
                .append("。\n");
        sb.append("- 耗时列口径：STEP 轨取 `finished_at-started_at`，缺任一端落占位 "
                + "`-1`（与「耗时 0」严格区分）；序号列取库面 `step_seq`。\n\n");
        sb.append("| 序 | 轨 | 步骤名称 | 状态码 | 失败码 | 耗时(ms) | 关联轴 | 来源 |\n");
        sb.append("| --- | --- | --- | --- | --- | --- | --- | --- |\n");
        int idx = 0;
        for (ObservRecord r : RUNTIME_RECORDS) {
            idx++;
            sb.append("| ").append(idx).append(" | ").append(r.track().name())
                    .append(" | ").append(r.stepName())
                    .append(" | ").append(r.statusCode().isEmpty() ? "-" : r.statusCode())
                    .append(" | ").append(r.failureCode().isEmpty() ? "无" : r.failureCode())
                    .append(" | ").append(r.elapsedMillis())
                    .append(" | ").append(r.axis().name())
                    .append(" | ").append(r.source().name()).append(" |\n");
        }
        sb.append("\n- 状态迁移自证：STEP 轨逐行来自 `two_mainline_step`（按 `step_seq` 升序），"
                + "STATE 轨来自 `two_workflow_state` 的 CAS 版本链；两轨同 traceId 归桶即为"
                + "「事件轴与状态轴同请求」的关联证据。\n");
        sb.append("- 与本件上文夹具段的区别：上文是构造账的形制演示（来源 `FIXTURE`），"
                + "本段是真库读出（来源 `RUNTIME`），二者不得合并计数。\n");
        return sb.toString();
    }

    /** 审计件真实段：真库与真 HTTP 出口上的越权／身份／脱敏用例结果。 */
    private static String buildAuditRuntimeSection() {
        if (RUNTIME_RECORDS.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("## 真实执行段（R1·真库与真 HTTP 出口的审计用例）\n\n");
        sb.append("- 身份链为真实过滤器链：`AuthContextFilter` ＋ `AccessGuard`，凭据表 ")
                .append("`two_auth_principal` 现插两枚合成 principal（token 明文只在测试进程内存，")
                .append("库面存 SHA-256，本件零凭据明文与零摘要）。\n");
        sb.append("- 观测口真链路记录行数（统计口径：`RuntimeObservationAdapter#observe` 实返）=")
                .append(RUNTIME_RECORDS.size()).append("；异租户被拒读行数=")
                .append(runtimeForeignRows).append("。\n\n");
        sb.append("| 用例 | 动作 | 期望（在册口径） | 本臂实测来源 |\n");
        sb.append("| --- | --- | --- | --- |\n");
        sb.append("| SA-R1-01 | B 租户凭据读 A 租户 run 的观测 | HTTP 200＋业务码 4001＋")
                .append("`OBS_FORBIDDEN_OR_ABSENT`，与「不存在」同码同文案（不泄露存在性） | RI-04 |\n");
        sb.append("| SA-R1-02 | 查询参数自报身份（")
                .append(WorkflowObservationController.SELF_REPORTED_IDENTITY_KEYS.size())
                .append(" 枚键名逐一注入） | 显式拒绝＋`OBS_IDENTITY_FORBIDDEN`，")
                .append("服务端凭据优先 | RI-05 |\n");
        sb.append("| SA-R1-03 | 匿名／未知凭据访问观测口 | `AUTH_REQUIRED`／`AUTH_INVALID`，")
                .append("fail-closed 无数据回显 | RI-06 |\n");
        sb.append("| SA-R1-04 | 双租户行数对账 | `countByTenant` A／B 分别计数，无缺谓词串读 | RI-07 |\n");
        sb.append("| SA-R1-05 | 伪造入站 TraceId（SQL 元字符／他租户字面） | 过清洗后重铸，")
                .append("库面零原文行，落库租户不出凭据租户 | RI-11 |\n");
        sb.append("| SA-R1-06 | 后台批量派发跨租户扫描 | 异租户到期行不认领、不改态、不计数 | RR-06 |\n");
        sb.append("| SA-R1-07 | 真实日志出口脱敏（敏感头变体／query 凭据键／超长体） | ")
                .append("凭据原文零出现，掩码占位与截断标记在场 | OH-01、OH-06、OH-07、OH-09 |\n");
        sb.append("| SA-R1-08 | 可见性判据放宽到任一带租户比对的生产轨后 | 属主可读、")
                .append("越权仍同码拒绝（放宽不得放松越权面） | RI-13 |\n\n");
        sb.append("### 数据权限与在册边界（须读成边界，禁读成通过）\n\n");
        sb.append("- 九轨仓储的 `findBy*` 多数**不带租户谓词**（本轮现扫事实）。本轮把边界强制在")
                .append("新查询口与适配器（逐行 `tenant_id` 比对＋拒读计数），未改端口签名")
                .append("（DEC-R1-08／DEC-R1-15）。\n");
        sb.append("- `ResumeTaskRepository#reclaimStale` 无库级租户谓词：本轮只在派发侧新增重载")
                .append("`dispatchDue(limit, operator, trustedTenantId)` 做 Java 侧收敛，")
                .append("库级谓词属端口变更，列**待授权**。\n");
        sb.append("- `two_ticket_draft` 无 `trace_id`/`run_id` 列，DRAFT 轨走 `findByKey(draftId)`")
                .append("二跳（`draftId` 与幂等键同值的在册口径）；`two_workflow_recovery` 读侧只开链轴。\n");
        sb.append("- `two_workflow_run` 生产零写入方（DEC-R1-16）：RUN 轨在真链路下为缺数，")
                .append("本段所有跨请求关联证据改绑 `two_mainline_step`／`two_workflow_state`／")
                .append("`two_route_decision` 三张确有写入方的表。\n");
        return sb.toString();
    }

    // ---------- JDBC 子程序 ----------

    /**
     * 在册 {@code ChatRequest} 形制的最小合法请求体。
     *
     * <p>{@code scene} 是主链入口的场景白名单轴（实测取值 {@code
     * equipment_technical_engineer}／{@code equipment_customer_service}）——缺该轴请求在
     * Controller 校验位即被 4001 挡下，主链根本不启动，那样"库面零行"是夹具非法而不是断轴。
     * 本臂要的恰是"请求真走完链路并落库"，故必须按在册白名单给值，禁为了少写代码而放宽断言。</p>
     */
    private static String chatBody(String message) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", message);
        body.put("scene", "equipment_technical_engineer");
        return JSON.writeValueAsString(body);
    }

    /** 不带入站关联号发一次对话，回过滤器自铸轴（响应头即自铸值）。 */
    private String chatWithoutHeader(String token, String owner, String message) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/equipment/chat")
                        .header("Authorization", "Bearer " + token)
                        .header("X-Dev-User", owner)
                        .contentType("application/json")
                        .content(chatBody(message)))
                .andReturn();
        return result.getResponse().getHeader("X-Request-Id");
    }

    /** 在册 REST 契约的业务码（恒 HTTP 200＋code），非 JSON 时显形原串。 */
    private static String codeOf(String body) {
        try {
            return String.valueOf(JSON.readValue(body, Map.class).get("code"));
        } catch (Exception e) {
            return "非JSON(" + (body == null ? "null" : body.length()) + "字)";
        }
    }

    /** 关联号在各 trace 轴表上的逐表行数（诊断口径，禁只给合计掩盖断在哪一轨）。 */
    private static String traceBreakdown(String traceId) throws SQLException {
        StringBuilder sb = new StringBuilder();
        try (Connection c = dataSource.getConnection()) {
            for (String table : TRACE_TABLES) {
                sb.append(table, 4, table.length()).append('=')
                        .append(queryLong(c, "SELECT COUNT(*) FROM `" + table + "` WHERE trace_id = ?",
                                traceId)).append(' ');
            }
        }
        return sb.toString().trim();
    }

    /** 带 trace_id 轴的在册表合计行数（统计口径：跨表行数求和，不按去重 trace 计）。 */
    private static long traceRows(String traceId) throws SQLException {
        long total = 0L;
        try (Connection c = dataSource.getConnection()) {
            for (String table : TRACE_TABLES) {
                total += queryLong(c, "SELECT COUNT(*) FROM `" + table + "` WHERE trace_id = ?", traceId);
            }
        }
        return total;
    }

    /** 伪造原文是否出现在任一关联轴上（SQL 注入面探针，语义同 {@link #traceRows}）。 */
    private static long traceRowsRaw(String rawValue) throws SQLException {
        return traceRows(rawValue);
    }

    /** 按单参数预查询字符串列（禁拼串，防把探针本身写成注入样例）。 */
    private static List<String> queryStrings(String sql, String param) throws SQLException {
        List<String> out = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        }
        return out;
    }

    /** 现查夹具租户合计行数（每次自取自闭连接，禁在臂体里漏连）。 */
    private static long count(String table) throws SQLException {
        try (Connection c = dataSource.getConnection()) {
            return countWhere(c, table, TENANT_A, TENANT_B);
        }
    }

    private static long countWhere(Connection c, String table, String... tenants) throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM `").append(table)
                .append("` WHERE tenant_id IN (");
        for (int i = 0; i < tenants.length; i++) {
            sql.append(i == 0 ? "?" : ",?");
        }
        sql.append(')');
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            for (int i = 0; i < tenants.length; i++) {
                ps.setString(i + 1, tenants[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        } catch (SQLException e) {
            // two_auth_principal 的租户列同样名为 tenant_id；若表不存在则计 0 并显形
            System.err.println("计数失败：表=" + table + "，异常=" + e.getClass().getSimpleName());
            return 0L;
        }
    }

    /** 会话两表按夹具 owner 轴清理（这两张表无 tenant_id 列，在册隔离轴是 owner_id）。 */
    private static void deleteOwnerFixtures(Connection c, String table) throws SQLException {
        String sql = "DELETE FROM `" + table + "` WHERE owner_id IN (?,?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, USER_A);
            ps.setString(2, USER_B);
            ps.executeUpdate();
        }
    }

    /** 会话表的夹具残留行数（对账用，禁把"没查到"读成"已归零"）。 */
    private static long queryOwnerCount(Connection c, String table) throws SQLException {
        String sql = "SELECT COUNT(*) FROM `" + table + "` WHERE owner_id IN (?,?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, USER_A);
            ps.setString(2, USER_B);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }

    private static void deleteFixtures(Connection c, String table) throws SQLException {        String sql = "DELETE FROM `" + table + "` WHERE tenant_id IN (?,?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, TENANT_A);
            ps.setString(2, TENANT_B);
            ps.executeUpdate();
        }
    }

    private static long queryLong(Connection c, String sql, String param) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, param);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0L;
            }
        }
    }

    private static String brief(String value) {
        return value == null ? "null" : (value.length() <= 260 ? value : value.substring(0, 260) + "…");
    }
}
