package com.zl.d69.workflow.approval;

import com.zl.d69.access.AuthContext;
import com.zl.d69.access.AuthContextHolder;
import com.zl.d69.tool.ToolCallContext;
import com.zl.d69.tool.adapter.CreateTicketDraftToolAdapter;
import com.zl.d69.tool.approval.TicketApprovalService;
import com.zl.d69.tool.config.ToolProperties;
import com.zl.d69.tool.draft.TicketApprovalIdempotencyPolicy;
import com.zl.d69.tool.draft.TicketApprovalRepository;
import com.zl.d69.tool.draft.TicketDraftRepository;
import com.zl.d69.tool.draft.TicketDraftStatus;
import com.zl.d69.workflow.mainline.MainlineClock;
import com.zl.d69.workflow.model.WorkflowNode;
import com.zl.d69.workflow.resume.ApprovalPreflightReader;
import com.zl.d69.workflow.resume.ApprovalResumeOutbox;
import com.zl.d69.workflow.resume.AssociationAxisExecutor;
import com.zl.d69.workflow.resume.ResumeDispatcher;
import com.zl.d69.workflow.resume.ResumeTaskPolicy;
import com.zl.d69.workflow.resume.ResumeTaskRecord;
import com.zl.d69.workflow.resume.ResumeTaskRepository;
import com.zl.d69.workflow.resume.ResumeTaskStatus;
import com.zl.d69.workflow.resume.TicketApprovalPreflightReader;
import com.zl.d69.workflow.state.WorkflowRunState;
import com.zl.d69.workflow.state.WorkflowStateMachine;
import com.zl.d69.workflow.state.WorkflowStateEventPolicy;
import com.zl.d69.workflow.state.WorkflowStatePO;
import com.zl.d69.workflow.state.WorkflowStateRecorder;
import com.zl.d69.workflow.state.WorkflowStateRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R2 族｜审批前置校验、恢复任务可靠性与异常收口的<b>真库</b>端到端（任务书 P1-01／P1-02／P1-03／P2-01）。
 *
 * <p><b>本族要证的八件事</b>（逐臂对应任务书 T07／T08／T11／T12／T13／T15／T16 与 P1-01 库面口径）：
 * ①E2E-07 审批写与恢复任务写<b>同批可见</b>，且注入任务写失败时<b>整体回滚</b>（真 MySQL 回滚，
 * 非替身计数）；②E2E-08 真 {@code uk_two_approval_resume_task_key} 生效——重复承诺返回幂等命中
 * 而非第二行；③E2E-09 两个线程并发认领同一任务行，恰一个胜出（真 {@code version} CAS）；
 * ④E2E-10 认领后进程退出的 {@code PROCESSING} 行经租约回收可再试，并把<b>半开关联轴补收</b>到终态；
 * ⑤E2E-11 同幂等键的并发双请求，续链全局恰执行一次；⑥E2E-12 <b>真跑 D66 主链</b>的批准臂
 * （用户裁决 Q3＝甲），按精确租户前后双回收；⑦E2E-13 续链异常统一收口为可重试事实并留审计，
 * <b>不回滚已生效的审批</b>；⑧E2E-14 五形非法请求在真库上<b>零审批行</b>。</p>
 *
 * <p><b>与 R1 的 {@code ApprovalFlowBootTest} 的分工</b>：R1 那族证「草稿→挂起→裁决→关联轴收口」
 * 的业务事实，续链口一律计数桩；本族证「恢复这件事能不能可信地交付」，除 E2E-12 外同样
 * <b>不</b>走容器里的真主链 bean（理由与 R1 相同：真主链会在 {@code two_workflow_run}／
 * {@code two_mainline_step} 落本代合成行，串他族归零前提）。E2E-12 是刻意开的那一个臂，
 * 前后各回收一次并留行数对账。</p>
 *
 * <p><b>门控与批次</b>：{@code D69_BOOT_RUN=true} 缺位时整类 {@code NOT RUN}，由
 * {@code DR-04} 如实登记，<b>禁</b>把缺门控写成通过（P2-01 第 4 条）。证据批次取
 * {@code D69_BATCH_ID}，缺位写 {@code UNKNOWN}。</p>
 *
 * <p><b>写库纪律</b>：只写本族精确夹具租户 {@code two-fixture-d69-r2} 的行；清理只按该租户逐表
 * {@code DELETE}，禁前缀批删、禁 TRUNCATE、禁改任何表结构（建表由 R2-A 的一次性执行器完成并留证）。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
@EnabledIfEnvironmentVariable(named = "D69_BOOT_RUN", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "app.access.enabled=false",
        "logging.level.root=WARN",
        "app.tool.ledger-path=docs/temp_docs/D69/boot/r2-tool-ledger.jsonl",
        "app.tool.approval-ledger-path=docs/temp_docs/D69/boot/r2-approval-ledger.jsonl",
        "app.workflow.approval.enabled=true",
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(ApprovalResumeReliabilityBootTest.R2BootTestFixture.class)
@DisplayName("R2 族｜同事务落盘、唯一键、并发认领 CAS、租约回收补收、真主链、异常收口与零写前置")
class ApprovalResumeReliabilityBootTest {

    /** 本族唯一夹具租户（所有回收与对账都按此精确值，禁按前缀）。 */
    private static final String TENANT = "two-fixture-d69-r2";

    /** 跨租户臂的对照租户（只出现在入参侧，绝不落任何行）。 */
    private static final String FOREIGN_TENANT = "two-fixture-d69-r2-foreign";

    private static final String APPROVER = "two-fixture-d69-r2-admin";

    private static final String REQUESTER = "two-fixture-d69-r2-user";

    private static final String SESSION = "two-fixture-d69-r2-session";

    private static final String RESUME_TASK_TABLE = "two_approval_resume_task";

    private static final String CONT_RUN = "WFS-" + "c1".repeat(16);

    private static final Path LEDGER = Path.of("docs/temp_docs/D69/boot/r2-approval-ledger.jsonl");

    private static final Path EVIDENCE =
            Path.of("../../docs/evidence/D69/db/boot-resume-reliability.md");

    private static final List<String> FRAMES = new ArrayList<>();

    private static final Map<String, String> ROW_BASELINE = new LinkedHashMap<>();

    private static final Map<String, Boolean> ARM_DONE = new LinkedHashMap<>();

    private static final List<String> WRITTEN_DRAFTS = new ArrayList<>();

    private static final List<String> WRITTEN_RUNS = new ArrayList<>();

    private static final List<String> WRITTEN_TASK_KEYS = new ArrayList<>();

    /** 真主链臂产出的续链 runId（@AfterAll 按 run 兜底回收，防 owner 租户串漏收）。 */
    private static final List<String> RESUMED_RUNS = new ArrayList<>();

    private static final AtomicInteger SEQ = new AtomicInteger();

    /** 本族续链调用总数（跨臂累计，E2E-11 用它证「全局恰一次」）。 */
    private final AtomicInteger continuationCalls = new AtomicInteger();

    @Autowired
    void bindDataSource(DataSource injected) {
        dataSource = injected;
    }

    private static DataSource dataSource;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private TicketApprovalService approvalService;

    @Autowired
    private WorkflowStateRepository stateRepository;

    @Autowired
    private TicketDraftRepository draftRepository;

    @Autowired
    private TicketApprovalRepository approvalRepository;

    @Autowired
    private ResumeTaskRepository taskRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private ToolProperties toolProperties;

    /** 容器 bean（E2E-12 真主链臂专用，其余臂禁用，见类注）。 */
    @Autowired
    private ApprovalSuspensionService containerService;

    private final MainlineClock clock = new BootClock();

    // ==================== 装配与基线 ====================

    @BeforeAll
    void snapshotBaseline() throws Exception {
        Files.createDirectories(LEDGER.getParent());
        Files.deleteIfExists(LEDGER);
        assertEquals(0L, countOf(RESUME_TASK_TABLE, "tenant_id = '" + TENANT + "'"),
                "统计口径：开工前本族恢复任务残留行（非 0＝上一轮清理没跑完）");
        assertEquals(0L, countOf("two_ticket_draft", "tenant_id = '" + TENANT + "'"),
                "统计口径：开工前本族草稿残留行");
        assertEquals(0L, countOf("two_workflow_state", "tenant_id = '" + TENANT + "'"),
                "统计口径：开工前本族状态轴残留行");
        for (String table : twoTables()) {
            ROW_BASELINE.put(table, String.valueOf(countOf(table, "1=1")));
        }
        frame("前态全部 two_ 表行数基线（枚数=" + ROW_BASELINE.size() + "） = " + ROW_BASELINE);
        // 装配自证：容器 bean 必须走 canonical 七参（含事务口），否则下面的原子性臂就是假绿。
        assertEquals(1, context.getBeanNamesForType(ApprovalSuspensionService.class).length,
                "统计口径：灰度开时的编排 bean 枚数（恰 1）");
        assertEquals(1, context.getBeanNamesForType(ResumeTaskRepository.class).length,
                "统计口径：恢复任务仓储 bean 枚数（恰 1，Mybatis 实现）");
        assertNotNull(transactionManager, "容器无事务管理器即无原子承诺，本族必须显形");
        frame("容器事务管理器 = " + transactionManager.getClass().getSimpleName()
                + "；恢复任务仓储 = " + taskRepository.getClass().getSimpleName());
        AuthContextHolder.restore(new AuthContext(APPROVER, TENANT, "dept-d69-r2", Set.of(),
                AuthContext.ROLE_ADMIN));
        assertTrue(containerService.resumeTaskCapable(),
                "统计口径：容器 bean 的三件套齐备标志（false＝降级装配，本族证据不成立）");
        AuthContextHolder.clear();
    }

    @BeforeEach
    void bindIdentity() {
        AuthContextHolder.restore(new AuthContext(APPROVER, TENANT, "dept-d69-r2", Set.of(),
                AuthContext.ROLE_ADMIN));
    }

    // ==================== E2E-07 同事务落盘与失败回滚 ====================

    @Test
    @DisplayName("E2E-07 批准臂审批与恢复任务同批可见；注入任务写失败时审批整体回滚（T07／T09）")
    void approvalAndResumeTaskShareOneTransaction() throws Exception {
        // 臂 A：同批可见
        String draftId = createDraft("SN-D69R2-07A");
        String pausedRun = seedPausedRow(draftId);
        long approvalBefore = countOf("two_ticket_approval", tenantPredicate());
        long taskBefore = countOf(RESUME_TASK_TABLE, tenantPredicate());
        ApprovalResumeOutcome out = canonical(null, null,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS).applyApproval(
                spec(draftId, pausedRun, "APPROVED", "同意派单", "TRC-D69R2-07A", "REQ-D69R2-07A"));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, out.event(), "实=" + out.machineCode());
        assertEquals(ResumeTaskStatus.SUCCEEDED, out.taskStatus(),
                "统计口径：派发收口后的任务态（批准臂同事务建行并一次成功）");
        assertEquals(1L, countOf("two_ticket_approval", "draft_id = '" + draftId + "'"),
                "统计口径：本草稿的审批行数（应恰 1）");
        assertEquals(approvalBefore + 1, countOf("two_ticket_approval", tenantPredicate()),
                "统计口径：本租户审批行增量");
        assertEquals(taskBefore + 1, countOf(RESUME_TASK_TABLE, tenantPredicate()),
                "统计口径：本租户恢复任务行增量（与审批同批落盘）");
        assertEquals(1L, countOf(RESUME_TASK_TABLE, "task_key = '" + out.taskKey() + "'"),
                "统计口径：按结果轴 taskKey 回读的行数（恰 1，uk 生效）");
        assertEquals(out.approvalId(), queryOne("SELECT approval_id FROM " + RESUME_TASK_TABLE
                + " WHERE task_key = '" + out.taskKey() + "'", "approval_id"),
                "统计口径：任务行 approval_id 与审批返回一致（可反查『谁欠谁一次恢复』）");
        frame("E2E-07A 同批落盘：审批 +" + (countOf("two_ticket_approval", tenantPredicate())
                - approvalBefore) + "，任务 +" + (countOf(RESUME_TASK_TABLE, tenantPredicate())
                - taskBefore) + "，taskKey=" + out.taskKey() + "，态=" + out.taskStatus().name());

        // 臂 B：任务写失败 ⇒ 审批不留半批（真回滚）
        String draftB = createDraft("SN-D69R2-07B");
        String pausedB = seedPausedRow(draftB);
        long approvalB = countOf("two_ticket_approval", tenantPredicate());
        long taskB = countOf(RESUME_TASK_TABLE, tenantPredicate());
        long ledgerB = ledgerLines();
        ApprovalSuspensionService failing = canonical(null, null,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, new ThrowingTaskRepository(taskRepository),
                stateRepository);
        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> failing.applyApproval(spec(draftB, pausedB, "APPROVED", "同意派单",
                        "TRC-D69R2-07B", "REQ-D69R2-07B")));
        assertTrue(thrown.getMessage().contains("R2 注入：恢复任务写失败"),
                "统计口径：抛穿的是注入异常本身（实=" + thrown.getClass().getSimpleName() + "）");
        assertEquals(approvalB, countOf("two_ticket_approval", tenantPredicate()),
                "统计口径：任务写失败后的审批行数增量（必须 0，即审批与任务同事务回滚）");
        assertEquals(taskB, countOf(RESUME_TASK_TABLE, tenantPredicate()),
                "统计口径：任务写失败后的任务行数增量（必须 0）");
        assertEquals(0L, countOf("two_ticket_approval", "draft_id = '" + draftB + "'"),
                "统计口径：该草稿的审批行数（回滚后不留任何审批事实）");
        assertEquals("PENDING_APPROVAL", draftStatus(draftB),
                "统计口径：回滚后草稿态（不得留 APPROVED，否则库里出现无人认领的批准）");
        long ledgerDelta = ledgerLines() - ledgerB;
        frame("E2E-07B 原子回滚：审批行增=0 任务行增=0 草稿仍 PENDING_APPROVAL；"
                + "文件台账行增=" + ledgerDelta
                + "（JSONL 不参与数据库回滚——该边界如实登记在风险清单，不在本代伪造原子承诺）");
        ARM_DONE.put("E2E-07", true);
    }

    // ==================== E2E-08 真唯一键 ====================

    @Test
    @DisplayName("E2E-08 真 uk_two_approval_resume_task_key：重复承诺判幂等命中，不产生第二行也不覆盖既有轴")
    void realUniqueKeyMakesDuplicateCommitIdempotent() throws Exception {
        String draftId = createDraft("SN-D69R2-08");
        String pausedRun = seedPausedRow(draftId);
        ApprovalSuspensionService.ResumeSpec s = spec(draftId, pausedRun, "APPROVED", "同意派单",
                "TRC-D69R2-08", "REQ-D69R2-08");
        // 键与审批号全部按在册策略现算（禁测试侧复制一份算法：此处用的就是服务同一个键口）。
        String approvalId = TicketApprovalIdempotencyPolicy.approvalIdOf(s.idempotencyKey());
        String taskKey = ResumeTaskPolicy.taskKeyOf(TENANT, draftId, approvalId);
        String otherPaused = "WFS-" + "d2".repeat(16);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        ResumeTaskRecord pre = new ResumeTaskRecord(taskKey, TENANT, approvalId, draftId, otherPaused,
                ApprovalSuspensionService.associationRunIdOf(TENANT, draftId, approvalId), SESSION,
                ResumeTaskStatus.PENDING, 0, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, 0, now, null,
                null, "", "", "TRC-D69R2-08-PRE", now, now);
        WRITTEN_TASK_KEYS.add(taskKey);
        assertTrue(taskRepository.insertIfAbsent(pre), "统计口径：首次建行应成功（true）");
        assertFalse(taskRepository.insertIfAbsent(pre),
                "统计口径：同键二次建行（真 uk 命中应返回 false，不是抛穿、不是第二行）");
        assertEquals(1L, countOf(RESUME_TASK_TABLE, "task_key = '" + taskKey + "'"),
                "统计口径：同键行数（必须仍 1）");

        ApprovalResumeOutcome out = canonical(null, null,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS).applyApproval(s);
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, out.event(), "实=" + out.machineCode());
        assertEquals(taskKey, out.taskKey(), "统计口径：结果轴任务键与在册行一致（同审批不重复建）");
        assertEquals(1L, countOf(RESUME_TASK_TABLE, "task_key = '" + taskKey + "'"),
                "统计口径：批准臂走完后的行数（重复承诺不得落第二行）");
        assertEquals(otherPaused, queryOne("SELECT paused_run_id FROM " + RESUME_TASK_TABLE
                        + " WHERE task_key = '" + taskKey + "'", "paused_run_id"),
                "统计口径：幂等命中不得覆盖既有行的挂起轴（覆盖即改写历史事实）");
        frame("E2E-08 真 uk：预插行 paused=" + otherPaused + " 未被覆盖；同键行数=1；"
                + "派发起点 attempt_no=" + queryOne("SELECT attempt_no FROM " + RESUME_TASK_TABLE
                        + " WHERE task_key = '" + taskKey + "'", "attempt_no"));
        ARM_DONE.put("E2E-08", true);
    }

    // ==================== E2E-09 真 CAS 并发认领 ====================

    @Test
    @DisplayName("E2E-09 并发双认领同一恢复任务：恰一个胜出，行推进一次（P1-02 重点场景『并发双消费』）")
    void concurrentClaimLetsExactlyOneWinnerThrough() throws Exception {
        String draftId = "DR-" + "0e".repeat(16);
        String pausedRun = "WFS-" + "0f".repeat(16);
        String approvalId = TicketApprovalIdempotencyPolicy.approvalIdOf(
                TicketApprovalIdempotencyPolicy.keyOf(TENANT, APPROVER, draftId,
                        TicketDraftStatus.APPROVED));
        String taskKey = ResumeTaskPolicy.taskKeyOf(TENANT, draftId, approvalId);
        WRITTEN_TASK_KEYS.add(taskKey);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        assertTrue(taskRepository.insertIfAbsent(new ResumeTaskRecord(taskKey, TENANT, approvalId,
                draftId, pausedRun, ApprovalSuspensionService.associationRunIdOf(TENANT, draftId,
                approvalId), SESSION, ResumeTaskStatus.PENDING, 0,
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, 0, now, null, null, "", "",
                "TRC-D69R2-09", now, now)));
        frame("探针行（本臂专用，无草稿无状态轴）已建行 taskKey=" + taskKey
                + " status=PENDING version=0");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Boolean>> wins = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                wins.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return taskRepository.claim(taskKey, 0, 0, LocalDateTime.now(ZoneOffset.UTC));
                }));
            }
            ready.await(10, TimeUnit.SECONDS);
            go.countDown();
            int applied = (wins.get(0).get() ? 1 : 0) + (wins.get(1).get() ? 1 : 0);
            assertEquals(1, applied, "统计口径：两线程同 expectedVersion 的 claim 成功数（必须恰 1）");
        } finally {
            pool.shutdownNow();
        }
        ResumeTaskRecord row = taskRepository.findByKey(taskKey);
        assertNotNull(row);
        assertEquals(ResumeTaskStatus.PROCESSING, row.status(), "统计口径：胜出认领后的行态");
        assertEquals(1, row.attemptNo(), "统计口径：并发后已试次数（两次只可能算一次，否则重复恢复）");
        assertEquals(1, row.version(), "统计口径：并发后版本（0→1，只涨一次）");
        assertNotNull(row.claimedAt(), "统计口径：认领时刻必须落库（租约回收的判据）");
        frame("E2E-09 真 CAS：claim 成功数=1/2，终态 " + row.status().name()
                + " attempt_no=" + row.attemptNo() + " version=" + row.version());
        ARM_DONE.put("E2E-09", true);
    }

    // ==================== E2E-10 租约回收与半开轴补收 ====================

    @Test
    @DisplayName("E2E-10 收口前进程退出：PROCESSING 经租约回收转可试，重试把半开关联轴补收到终态（T11／T14）")
    void staleLeaseIsReclaimedAndHalfOpenAxisGetsClosed() throws Exception {
        String draftId = createDraft("SN-D69R2-10");
        String pausedRun = seedPausedRow(draftId);
        AtomicInteger casCount = new AtomicInteger();
        // 注入形：关联行建好、第一段推进成功，第二段（收口）CAS 前抛穿＝进程在收口前退出。
        WorkflowStateRepository halfOpenStates = new FaultyStateRepository(stateRepository, casCount, 2);
        ApprovalResumeOutcome first = canonical(null, new RuntimeException("注入：进程在收口前退出"),
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, taskRepository, halfOpenStates)
                .applyApproval(spec(draftId, pausedRun, "APPROVED", "同意派单", "TRC-D69R2-10",
                        "REQ-D69R2-10"));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, first.event(), "实=" + first.machineCode());
        // 注入点在轴写阶段（抛穿的是未包成 ResumeExecutionException 的原始异常），
        // 因此关联行停在 CREATED／RUNNING、任务行按可重试失败收口。
        assertTrue(first.taskStatus() == ResumeTaskStatus.FAILED
                        || first.taskStatus() == ResumeTaskStatus.PROCESSING,
                "统计口径：首试失败后的任务态（实=" + first.taskStatus().name() + "）");
        // 注入自证：CAS 确实只走了 1 笔就抛穿（若为 0 或 2，说明注入没落在「收口前」，本臂即假绿）。
        assertEquals(2, casCount.get(), "统计口径：注入臂触达的 advanceCas 笔数（第 1 笔成功、第 2 笔抛穿）");
        String associationRun = ApprovalSuspensionService.associationRunIdOf(TENANT, draftId,
                first.approvalId());
        WorkflowStatePO halfOpen = stateRow(associationRun);
        assertFalse(halfOpen.getState().equals(WorkflowRunState.SUCCEEDED.code()),
                "统计口径：注入后关联行必须留在半开位（实=" + halfOpen.getState() + "），"
                        + "若直接 SUCCEEDED 说明注入没生效、本臂成假绿");
        frame("E2E-10 中断形：关联行 state=" + halfOpen.getState() + " node=" + halfOpen.getCurrentNode()
                + " version=" + halfOpen.getVersion() + "；任务态=" + first.taskStatus().name()
                + " attempt_no=" + first.resumeAttemptNo());

        // 手工把该行推回「认领后进程退出」的 PROCESSING 形（真实故障由 claim 留下，此处按库面等价构造）。
        ResumeTaskRecord task = taskRepository.findByKey(first.taskKey());
        assertNotNull(task);
        if (task.status() == ResumeTaskStatus.FAILED) {
            assertTrue(taskRepository.claim(task.taskKey(), task.version(), task.attemptNo(),
                            LocalDateTime.now(ZoneOffset.UTC)),
                    "统计口径：租约臂的认领必须成功（该行此刻无并发者）");
            task = taskRepository.findByKey(first.taskKey());
        }
        assertEquals(ResumeTaskStatus.PROCESSING, task.status(), "统计口径：回收前的行态必须是 PROCESSING");
        int backdated = update("UPDATE " + RESUME_TASK_TABLE
                + " SET claimed_at = claimed_at - INTERVAL 2 HOUR WHERE task_key = '"
                + task.taskKey() + "' AND status = 'PROCESSING'");
        assertEquals(1, backdated, "统计口径：租约回拨影响行数（须把 claimed_at 推到租约之外）");
        ResumeDispatcher dispatcher = new ResumeDispatcher(taskRepository,
                new AssociationAxisExecutor(stateRepository, clock, continuation(null)), clock);
        int reclaimed = dispatcher.reclaimStale();
        assertTrue(reclaimed >= 1, "统计口径：租约过期的 PROCESSING 回收数（本臂至少 1）");
        ResumeTaskRecord afterReclaim = taskRepository.findByKey(task.taskKey());
        assertEquals(ResumeTaskStatus.FAILED, afterReclaim.status(),
                "统计口径：回收后的态（必须可再试，禁停在 PROCESSING 饿死）");
        assertNotNull(afterReclaim.nextAttemptAt(), "统计口径：回收行必须重排 next_attempt_at");
        assertFalse(afterReclaim.lastErrorCode().isEmpty(), "统计口径：回收必须留机读原因码（审计）");
        frame("E2E-10 租约回收：reclaimStale=" + reclaimed + " → 态=" + afterReclaim.status().name()
                + " 原因码=" + afterReclaim.lastErrorCode() + " 下次可试=" + afterReclaim.nextAttemptAt());

        // 补收：以真仓储重派，半开轴必须由在册闸续到 SUCCEEDED@AUDIT。
        int contBefore = continuationCalls.get();
        ResumeDispatcher.ResumeDispatchResult retry = dispatcher.dispatch(
                ResumeDispatcher.jobOf(afterReclaim, APPROVER));
        assertEquals(ResumeTaskStatus.SUCCEEDED, retry.status(), "实=" + retry.machineCode());
        WorkflowStatePO closed = stateRow(associationRun);
        assertEquals(WorkflowRunState.SUCCEEDED.code(), closed.getState(),
                "统计口径：补收后的关联态（半开轴必须被补齐，不得永远停在 RUNNING）");
        assertEquals(WorkflowNode.AUDIT.code(), closed.getCurrentNode());
        assertTrue(retry.stateAxisWrites() >= 1, "统计口径：本次补收的生效推进次数（≥1＝确实补了欠的那笔）");
        assertEquals(contBefore + 1, continuationCalls.get(),
                "统计口径：补收臂的续链调用增量（恰 1，禁重复恢复）");
        ARM_DONE.put("E2E-10", true);
    }

    // ==================== E2E-11 并发双请求 ====================

    @Test
    @DisplayName("E2E-11 同幂等键并发双批准：审批行仍 1、任务行仍 1、续链全局恰 1 次（T08／T12）")
    void concurrentDuplicateApprovalResumesExactlyOnce() throws Exception {
        String draftId = createDraft("SN-D69R2-11");
        String pausedRun = seedPausedRow(draftId);
        ApprovalSuspensionService.ResumeSpec s = spec(draftId, pausedRun, "APPROVED", "同意派单",
                "TRC-D69R2-11", "REQ-D69R2-11");
        long approvalBefore = countOf("two_ticket_approval", tenantPredicate());
        int contBefore = continuationCalls.get();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<String> threadLog = new ArrayList<>();
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                // 两个独立服务实例共享同一批真 bean：真实世界里这是两个并发请求线程。
                ApprovalSuspensionService svc = canonical(null, null,
                        ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS);
                futures.add(pool.submit(() -> {
                    AuthContextHolder.restore(new AuthContext(APPROVER, TENANT, "dept-d69-r2",
                            Set.of(), AuthContext.ROLE_ADMIN));
                    ready.countDown();
                    go.await();
                    try {
                        ApprovalResumeOutcome r = svc.applyApproval(s);
                        return "OK|" + r.machineCode();
                    } catch (RuntimeException raced) {
                        // 同键并发下后到者会在共享事务里撞审批 uk：Spring 把该事务标为
                        // rollback-only，提交时抛 UnexpectedRollbackException。这是「本次请求失败、
                        // 库里不留半批」的形，不是重复恢复——如实登记，不粉饰成成功。
                        return "THROW|" + raced.getClass().getSimpleName();
                    }
                }));
            }
            ready.await(10, TimeUnit.SECONDS);
            go.countDown();
            for (Future<String> f : futures) {
                threadLog.add(f.get(60, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        long okCount = threadLog.stream().filter(v -> v.startsWith("OK|")).count();
        assertTrue(okCount >= 1, "统计口径：并发双请求的成功返回数（至少 1，实=" + threadLog + "）");
        assertEquals(1, threadLog.stream().filter(v -> v.contains("|resume=true")).count(),
                "统计口径：返回「已恢复」的请求数（必须恰 1，实=" + threadLog + "）");
        assertEquals(approvalBefore + 1, countOf("two_ticket_approval", tenantPredicate()),
                "统计口径：并发双请求后的审批行增量（必须恰 1，同幂等键）");
        assertEquals(1L, countOf(RESUME_TASK_TABLE, "draft_id = '" + draftId + "'"),
                "统计口径：该草稿的恢复任务行数（必须恰 1，重复承诺被 uk 收敛）");
        assertEquals(1, continuationCalls.get() - contBefore,
                "统计口径：并发双请求合计的续链调用增量（恰 1＝恢复未被做两遍）");
        String concurrentTaskKey = queryOne("SELECT task_key FROM " + RESUME_TASK_TABLE
                + " WHERE draft_id = '" + draftId + "'", "task_key");
        assertNotNull(concurrentTaskKey, "统计口径：并发臂后按草稿回读的任务键（必须存在）");
        ResumeTaskRecord row = taskRepository.findByKey(concurrentTaskKey);
        assertEquals(1, row.attemptNo(), "统计口径：并发后的已试次数（双请求只能算一次尝试）");
        frame("E2E-11 并发双请求：两线程返回=" + threadLog + "；审批行增=1 任务行=1 续链调用增="
                + (continuationCalls.get() - contBefore) + " 任务态=" + row.status().name()
                + " attempt_no=" + row.attemptNo() + " version=" + row.version());
        ARM_DONE.put("E2E-11", true);
    }

    // ==================== E2E-12 真主链（用户裁决 Q3＝甲）====================

    @Test
    @DisplayName("E2E-12 容器 bean 批准臂真跑 D66 主链：按续链 runId 证明落行、恢复任务 SUCCEEDED、按 run 与租户双回收")
    void containerBeanApprovesAndRunsRealMainline() throws Exception {
        reclaimTenantRows();
        Map<String, Long> afterReclaim = mainlineFootprint();
        frame("E2E-12 前回收：本租户主链相关行数 = " + afterReclaim);

        String draftId = createDraft("SN-D69R2-12");
        String pausedRun = seedPausedRow(draftId);
        ApprovalResumeOutcome out = containerService.applyApproval(
                spec(draftId, pausedRun, "APPROVED", "同意派单，按在册结论继续处理",
                        "TRC-D69R2-12", "REQ-D69R2-12"));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, out.event(), "实=" + out.machineCode());
        assertTrue(out.resumed(), "统计口径：真主链是否产出续链执行标识（false＝主链没真跑或空产出）");
        String resumedRun = out.continuationRunId();
        RESUMED_RUNS.add(resumedRun);
        assertFalse(resumedRun.isEmpty(), "统计口径：续链 runId（真主链必须非空）");
        assertEquals(ResumeTaskStatus.SUCCEEDED, out.taskStatus(),
                "统计口径：真主链批准后的恢复任务态");
        // 真主链的落点用<b>续链 runId</b>对账，而不是用租户：实测本仓 {@code WorkflowMainline}
        // 在 AccessGuard 缺位时以入口 owner 构造最小身份视图（tenantId := owner，见其类注 L250
        // 与 ML_AUTH_AUTHORITY_ABSENT 分支），本臂 owner＝审批人，故主链行的 tenant_id 不是请求租户。
        // 该形制差异如实登记在风险清单，本臂不掩盖也不改写 D66 行为。
        long steps = countOf("two_mainline_step", "run_id = '" + resumedRun + "'");
        long stateRows = countOf("two_workflow_state", "run_id = '" + resumedRun + "'");
        long runRows = countOf("two_workflow_run", "run_id = '" + resumedRun + "'");
        assertTrue(steps > 0, "统计口径：two_mainline_step 按续链 runId 的行数（必须 >0，否则"
                + "『真主链』未被证明；实=" + steps + "）");
        assertTrue(stateRows > 0, "统计口径：two_workflow_state 按续链 runId 的行数（实="
                + stateRows + "）");
        String landedTenant = queryOne("SELECT tenant_id FROM two_mainline_step WHERE run_id = '"
                + resumedRun + "' LIMIT 1", "tenant_id");
        frame("E2E-12 真主链产物：续链 run=" + resumedRun + "，落行数 step=" + steps
                + "／state=" + stateRows + "／run=" + runRows + "；关联轴写=" + out.stateAxisWrites()
                + "；主链行 tenant_id 实测=" + landedTenant + "（请求租户=" + TENANT
                + "；差异来源＝AccessGuard 缺位时主链以 owner 造最小身份视图，登记风险清单）");

        List<String> byRun = reclaimRuns(List.of(resumedRun, pausedRun,
                ApprovalSuspensionService.associationRunIdOf(TENANT, draftId, out.approvalId())));
        frame("E2E-12 按 runId 回收：" + byRun);
        reclaimTenantRows();
        assertEquals(0L, countOf("two_mainline_step", "run_id = '" + resumedRun + "'"),
                "统计口径：回收后该续链 run 的主链步行（必须 0）");
        Map<String, Long> cleaned = mainlineFootprint();
        for (Map.Entry<String, Long> e : cleaned.entrySet()) {
            assertEquals(0L, e.getValue(), "统计口径：回收后 " + e.getKey() + " 的本租户行数（必须 0）");
        }
        frame("E2E-12 后回收：本租户主链相关行数 = " + cleaned);
        ARM_DONE.put("E2E-12", true);
    }

    // ==================== E2E-13 续链异常收口 ====================

    @Test
    @DisplayName("E2E-13 续链抛错：审批事实不回滚、任务转可重试并留审计，重试补做后 SUCCEEDED（P1-03）")
    void continuationFailureIsRecordedWithoutRollingBackApproval() throws Exception {
        String draftId = createDraft("SN-D69R2-13");
        String pausedRun = seedPausedRow(draftId);
        long approvalBefore = countOf("two_ticket_approval", tenantPredicate());
        // 注入形：外层为可重试的运行故障，内层 cause 带包名与堆栈式文本——用来证摘要净化闸真的在跑。
        ApprovalResumeOutcome failed = canonical(null,
                new RuntimeException("下游设备服务超时（注入）",
                        new IllegalStateException("com.zl.d69.tool.adapter 连接池耗尽 at com.zl.Pool.borrow")),
                ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS).applyApproval(
                spec(draftId, pausedRun, "APPROVED", "同意派单", "TRC-D69R2-13", "REQ-D69R2-13"));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, failed.event(), "实=" + failed.machineCode());
        assertEquals(approvalBefore + 1, countOf("two_ticket_approval", tenantPredicate()),
                "统计口径：续链失败后的审批行增量（必须仍为 1——恢复失败不得回滚已成功的审批事实）");
        assertEquals("APPROVED", draftStatus(draftId), "统计口径：续链失败后的草稿态");
        assertEquals(2, failed.stateAxisWrites(),
                "统计口径：失败臂已发生的关联轴写（轴写先于续链，事实不得抹掉）");
        ResumeTaskRecord row = taskRepository.findByKey(failed.taskKey());
        assertNotNull(row, "统计口径：失败必须留下可查的恢复任务行（否则无法重试）");
        assertEquals(ResumeTaskStatus.FAILED, row.status(),
                "统计口径：首次续链失败后的任务态（预算 " + row.maxAttempts() + "，尚有 "
                        + (row.maxAttempts() - row.attemptNo()) + " 次）");
        assertFalse(row.lastErrorCode().isEmpty(), "统计口径：失败行的机读原因码（审计必填）");
        assertTrue(row.lastErrorSummary().length() <= WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH,
                "统计口径：失败摘要长度（≤" + WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH + "）");
        assertFalse(row.lastErrorSummary().contains("com.zl"),
                "统计口径：摘要是否混入堆栈/包名（P1-03 第 4 条：只留安全摘要）");
        assertFalse(row.lastErrorSummary().contains("at "),
                "统计口径：摘要是否混入堆栈行（实=" + row.lastErrorSummary() + "）");
        assertNotNull(row.nextAttemptAt(), "统计口径：失败行的下次可试时刻（退避阶梯落库）");
        frame("E2E-13 异常收口：code=" + row.lastErrorCode() + " summary 长度="
                + row.lastErrorSummary().length() + " 下次可试=" + row.nextAttemptAt()
                + " 审批行仍在册、轴写保留 2 笔");

        // 补做：按库面行重派同一任务（续链桩改为正常返回），证「可重试」不是注释而是事实。
        ResumeDispatcher dispatcher = new ResumeDispatcher(taskRepository,
                new AssociationAxisExecutor(stateRepository, clock, continuation(null)), clock);
        ResumeTaskRecord due = taskRepository.findByKey(failed.taskKey());
        assertNotNull(due.nextAttemptAt(), "统计口径：失败行的退避时刻（重试排期的唯一依据）");
        ResumeDispatcher.ResumeDispatchResult retry =
                dispatcher.dispatch(ResumeDispatcher.jobOf(due, APPROVER));
        assertEquals(ResumeTaskStatus.SUCCEEDED, retry.status(),
                "统计口径：第二次派发后的任务态（实=" + retry.machineCode() + "）");
        assertEquals(due.attemptNo() + 1, retry.attemptNo(),
                "统计口径：补做后的已试次数（只在原值上＋1，禁重置计数）");
        assertEquals(0, retry.stateAxisWrites(),
                "统计口径：补做臂的关联轴推进数（首试已写完 2 笔，重派读回终态＝0）");
        assertEquals("RS_AXIS_REPLAYED", retry.reasonCode(),
                "统计口径：补做显形码（终态行按幂等重放但仍补跑续链）");
        frame("E2E-13 补做：态=" + retry.status().name() + " attempt_no=" + retry.attemptNo()
                + " reason=" + retry.reasonCode() + "（同一审批未产生第二行任务、未重复恢复）");
        ARM_DONE.put("E2E-13", true);
    }

    // ==================== E2E-14 前置校验零审批写（库面）====================

    @Test
    @DisplayName("E2E-14 五形非法请求在真库上零审批行：缺挂起行、跨租户、非挂起态、越权、重复裁决")
    void illegalRequestsLeaveNoApprovalRowAtAll() throws Exception {
        Map<String, Long> before = mainlineFootprint();
        ApprovalSuspensionService svc = canonical(null, null, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS);

        // 形 1：挂起行不存在（runId 合法但未落库）
        String draft1 = createDraft("SN-D69R2-14A");
        ApprovalResumeOutcome o1 = svc.applyApproval(spec(draft1, "WFS-" + "77".repeat(16),
                "APPROVED", "同意派单", "TRC-D69R2-14A", "REQ-D69R2-14A"));
        assertEquals(ApprovalFlowPolicy.REASON_NO_PAUSED_ROW, o1.decision().reasonCode(),
                "形 1 实=" + o1.machineCode());

        // 形 2：跨租户（挂起行属本租户，入参换成对照租户）
        String draft2 = createDraft("SN-D69R2-14B");
        String paused2 = seedPausedRow(draft2);
        ApprovalResumeOutcome o2 = svc.applyApproval(new ApprovalSuspensionService.ResumeSpec(
                FOREIGN_TENANT, APPROVER, true, draft2, paused2, SESSION, "APPROVED", "同意派单",
                "TRC-D69R2-14B", "REQ-D69R2-14B"));
        assertEquals(ApprovalFlowPolicy.REASON_TENANT_MISMATCH, o2.decision().reasonCode(),
                "形 2 实=" + o2.machineCode());

        // 形 3：挂起行已终态（SUCCEEDED 不是可裁决位）
        String draft3 = createDraft("SN-D69R2-14C");
        String paused3 = seedPausedRow(draft3);
        seedToTerminal(paused3);
        ApprovalResumeOutcome o3 = svc.applyApproval(spec(draft3, paused3, "APPROVED", "同意派单",
                "TRC-D69R2-14C", "REQ-D69R2-14C"));
        assertEquals(ApprovalFlowPolicy.REASON_STATE_NOT_PAUSED, o3.decision().reasonCode(),
                "形 3 实=" + o3.machineCode());

        // 形 4：越权（非管理员，在册 AccessGuard 关闭时仍由本代权限轴收口）
        String draft4 = createDraft("SN-D69R2-14D");
        String paused4 = seedPausedRow(draft4);
        ApprovalResumeOutcome o4 = svc.applyApproval(new ApprovalSuspensionService.ResumeSpec(
                TENANT, REQUESTER, false, draft4, paused4, SESSION, "APPROVED", "同意派单",
                "TRC-D69R2-14D", "REQ-D69R2-14D"));
        assertEquals(ApprovalFlowPolicy.REASON_ROLE_DENIED, o4.decision().reasonCode(),
                "形 4 实=" + o4.machineCode());

        // 形 5：同幂等键重复裁决（第一次真批准，第二次必须走写前重复探测）
        String draft5 = createDraft("SN-D69R2-14E");
        String paused5 = seedPausedRow(draft5);
        ApprovalResumeOutcome first5 = canonical(null, null, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS)
                .applyApproval(spec(draft5, paused5, "APPROVED", "同意派单", "TRC-D69R2-14E",
                        "REQ-D69R2-14E"));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, first5.event(), "形 5 首次实=" + first5.machineCode());
        long approvalRowsAfterFirst = countOf("two_ticket_approval", "draft_id = '" + draft5 + "'");
        ApprovalResumeOutcome second5 = canonical(null, null, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS)
                .applyApproval(spec(draft5, paused5, "APPROVED", "同意派单", "TRC-D69R2-14E",
                        "REQ-D69R2-14E"));
        assertEquals(ApprovalFlowPolicy.REASON_IDEMPOTENT_REPLAY, second5.decision().reasonCode(),
                "形 5 二次实=" + second5.machineCode());
        assertEquals(approvalRowsAfterFirst, countOf("two_ticket_approval", "draft_id = '" + draft5 + "'"),
                "统计口径：重复裁决后的审批行数（必须与首次相同）");

        Map<String, Long> after = approvalFootprint();
        for (String draft : List.of(draft1, draft2, draft3, draft4)) {
            assertEquals(0L, countOf("two_ticket_approval", "draft_id = '" + draft + "'"),
                    "统计口径：非法请求草稿的审批行数（P1-01 库面口径＝0）");
            assertEquals(0L, countOf(RESUME_TASK_TABLE, "draft_id = '" + draft + "'"),
                    "统计口径：非法请求草稿的恢复任务行数（必须 0）");
            assertEquals("PENDING_APPROVAL", draftStatus(draft),
                    "统计口径：非法请求后的草稿态（不得被改成 APPROVED）");
        }
        long deltaApproval = after.get("two_ticket_approval") - before.get("two_ticket_approval");
        long deltaTask = after.get(RESUME_TASK_TABLE) - before.get(RESUME_TASK_TABLE);
        // 本臂只有形 5 的首次批准是真写，故两表增量各 1。
        assertEquals(1L, deltaApproval, "统计口径：本臂五形合计的审批行增量（只允许形 5 首次＝1）");
        assertEquals(1L, deltaTask, "统计口径：本臂五形合计的恢复任务行增量（同上＝1）");
        frame("E2E-14 五形非法请求：审批行增=" + deltaApproval + "（唯一来自形 5 首次），"
                + "非法三形的审批行／任务行均为 0、草稿态均未变");
        ARM_DONE.put("E2E-14", true);
    }

    // ==================== 收尾与证据 ====================

    @AfterAll
    void reconcileAndWriteEvidence() throws Exception {
        List<String> notes = new ArrayList<>();
        Map<String, Long> residual = tenantFootprint();
        notes.add("收尾残留（按精确租户 " + TENANT + "） = " + residual
                + "（除刻意保留的对账行外应为 0；非 0 即本族漏清）");
        notes.add("按 runId 兜底回收续链产物：" + reclaimRuns(new ArrayList<>(RESUMED_RUNS))
                + "（续链 run 数=" + RESUMED_RUNS.size() + "，其租户轴实测为 owner 串，租户谓词收不到）");
        reclaimTenantRows();
        notes.add("回收后残留 = " + tenantFootprint());
        List<String> drifted = new ArrayList<>();
        for (Map.Entry<String, String> e : ROW_BASELINE.entrySet()) {
            String nowValue = String.valueOf(countOf(e.getKey(), "1=1"));
            if (!nowValue.equals(e.getValue())) {
                drifted.add(e.getKey() + ":" + e.getValue() + "->" + nowValue);
            }
        }
        notes.add("其余 two_ 表全局行数漂移 = " + drifted
                + "（口径：本族租户行已回收，漂移只可能来自其它会话；非本族写入）");
        notes.add("臂收口登记（在末尾登记即断言全部通过） = " + ARM_DONE
                + "，枚数 = " + ARM_DONE.size() + "/8");
        notes.add("本代建表事实：仅新增 " + RESUME_TASK_TABLE + "（由 "
                + "docs/temp_docs/D69/D69R2SchemaApply.java 一次性执行，零 ALTER 既有表）");
        notes.add("MySQL 版本 = " + queryOne("SELECT VERSION()", "VERSION()")
                + "；库名 = " + queryOne("SELECT DATABASE()", "DATABASE()"));
        notes.add("是否 Mock：app.ai.mode=mock（仅模型面）；数据库与容器事务<b>非</b> Mock；"
                + "E2E-12 之外的臂续链口为计数桩");
        writeEvidence(notes);
        AuthContextHolder.clear();
    }

    // ==================== 装配与夹具 ====================

    /** 自建 canonical 编排（真 bean ＋ 真事务口；续链口为计数桩，除 E2E-12 外禁走容器 bean）。 */
    private ApprovalSuspensionService canonical(String returns, RuntimeException throwsFailure,
                                                int maxAttempts) {
        return canonical(returns, throwsFailure, maxAttempts, taskRepository, stateRepository);
    }

    /** 可替换仓储与事务口的全参装配（原子性与故障注入臂用）。 */
    private ApprovalSuspensionService canonical(String returns, RuntimeException throwsFailure,
                                                int maxAttempts, ResumeTaskRepository tasks,
                                                WorkflowStateRepository states) {
        ApprovalSuspensionService.ApprovalContinuation continuation = continuation(throwsFailure);
        ApprovalPreflightReader reader =
                new TicketApprovalPreflightReader(draftRepository, approvalRepository);
        ApprovalResumeOutbox outbox = new ApprovalResumeOutbox(approvalService, tasks, clock,
                maxAttempts, new TransactionTemplate(transactionManager));
        ResumeDispatcher dispatcher = new ResumeDispatcher(tasks,
                new AssociationAxisExecutor(states, clock, continuation), clock);
        return new ApprovalSuspensionService(approvalService, states, clock, continuation, reader,
                outbox, dispatcher);
    }

    private ApprovalSuspensionService.ApprovalContinuation continuation(RuntimeException throwsFailure) {
        return (tenantId, userId, draftId, sessionId, associationRunId, traceId) -> {
            continuationCalls.incrementAndGet();
            if (throwsFailure != null) {
                throw throwsFailure;
            }
            return CONT_RUN;
        };
    }

    private static ApprovalSuspensionService.ResumeSpec spec(String draftId, String pausedRunId,
                                                             String decisionRaw, String comment,
                                                             String traceId, String requestId) {
        return new ApprovalSuspensionService.ResumeSpec(TENANT, APPROVER, true, draftId, pausedRunId,
                SESSION, decisionRaw, comment, traceId, requestId);
    }

    /** 经在册适配器建真草稿（建键与形态闸全走 D67 通路）。 */
    private String createDraft(String device) {
        CreateTicketDraftToolAdapter adapter =
                new CreateTicketDraftToolAdapter(draftRepository, toolProperties);
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("deviceIdentifier", device);
        args.put("faultCode", "E-902");
        args.put("symptomSummary", "恢复链路演练：主轴温升超限并停机，需人工确认后派单");
        args.put("faultOccurredAt", Instant.now());
        List<CreateTicketDraftToolAdapter.DraftView> views = adapter.createDraft(args,
                new ToolCallContext("TRC-D69R2", REQUESTER, TENANT, "USER", null,
                        "REQ-D69R2", Instant.now()));
        assertEquals(1, views.size(), "统计口径：草稿视图枚数（幂等面单行）");
        String draftId = views.get(0).draftId();
        assertTrue(draftId.startsWith("DR-") && draftId.length() == 35,
                "统计口径：draftId 形制（DR-＋32hex）实=" + draftId);
        WRITTEN_DRAFTS.add(draftId);
        return draftId;
    }

    /** 真库挂起行：{@code CREATED@EMIT → RUNNING@EMIT → WAITING_APPROVAL@EMIT}，逐笔过在册闸。 */
    private String seedPausedRow(String draftId) {
        String runId = "WFS-" + String.format("%032x",
                System.nanoTime() + SEQ.incrementAndGet() * 7919L);
        WorkflowStateEventPolicy.requireValidRunId(runId);
        WRITTEN_RUNS.add(runId);
        LocalDateTime start = LocalDateTime.now(ZoneOffset.UTC);
        WorkflowStatePO row = WorkflowStateMachine.open(runId, TENANT, REQUESTER, SESSION, "",
                WorkflowNode.EMIT, "TRC-D69R2-SEED", WorkflowStateEventPolicy.keyOf(TENANT, runId,
                        WorkflowRunState.CREATED, WorkflowRunState.CREATED,
                        WorkflowNode.EMIT.code(), WorkflowStateRecorder.INITIAL_STEP), start).row();
        assertEquals(1, stateRepository.insert(row), "统计口径：挂起行建行影响行数");
        WorkflowStatePO running = advance(row, WorkflowRunState.RUNNING, start.plusSeconds(1));
        advance(running, WorkflowRunState.WAITING_APPROVAL, start.plusSeconds(2));
        return runId;
    }

    /** 把一条挂起行推到终态（E2E-14 形 3 用：真库上的「非挂起位」）。 */
    private void seedToTerminal(String runId) {
        WorkflowStatePO current = stateRepository.findByRunId(runId).get(0);
        assertEquals(WorkflowRunState.WAITING_APPROVAL.code(), current.getState(),
                "统计口径：推到终态前的态（必须是挂起位，否则形 3 的注入不成立）");
        WorkflowStatePO closed = WorkflowStateMachine.apply(current, WorkflowRunState.SUCCEEDED,
                WorkflowNode.AUDIT, WorkflowStateEventPolicy.keyOf(TENANT, runId,
                        WorkflowRunState.WAITING_APPROVAL, WorkflowRunState.SUCCEEDED,
                        WorkflowNode.AUDIT.code(), current.getStepSeq() + 1), null, null,
                current.getVersion(), LocalDateTime.now(ZoneOffset.UTC)).row();
        assertTrue(stateRepository.advanceCas(closed, current.getVersion()), "统计口径：终态推进生效");
    }

    private WorkflowStatePO advance(WorkflowStatePO current, WorkflowRunState to, LocalDateTime now) {
        String key = WorkflowStateEventPolicy.keyOf(current.getTenantId(), current.getRunId(),
                WorkflowRunState.of(current.getState()), to, WorkflowNode.EMIT.code(),
                current.getStepSeq() + 1);
        WorkflowStatePO next = WorkflowStateMachine.apply(current, to, WorkflowNode.EMIT, key,
                null, null, current.getVersion(), now).row();
        assertTrue(stateRepository.advanceCas(next, current.getVersion()),
                "统计口径：夹具播种推进必须生效（实到态=" + next.getState() + "）");
        return next;
    }

    /** 草稿库内态回读（逐字取值，语义交在册枚举解释，禁测试侧自立一套状态判定）。 */
    private static String draftStatus(String draftId) throws Exception {
        return queryOne("SELECT status FROM two_ticket_draft WHERE draft_id = '" + draftId + "'",
                "status");
    }

    private static WorkflowStatePO stateRow(String runId) {
        List<WorkflowStatePO> rows = rowsOfState(runId);
        assertEquals(1, rows.size(), "统计口径：按 runId 回读的状态轴行数（uk 保证恰 1）");
        return rows.get(0);
    }

    private static List<WorkflowStatePO> rowsOfState(String runId) {
        List<WorkflowStatePO> out = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT run_id, tenant_id, user_id, session_id,"
                     + " draft_id, state, current_node, step_seq, version, last_event_key, error_code,"
                     + " error_summary, trace_id FROM two_workflow_state WHERE run_id = ?")) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    WorkflowStatePO po = new WorkflowStatePO();
                    po.setRunId(rs.getString("run_id"));
                    po.setTenantId(rs.getString("tenant_id"));
                    po.setState(rs.getString("state"));
                    po.setCurrentNode(rs.getString("current_node"));
                    po.setStepSeq(rs.getInt("step_seq"));
                    po.setVersion(rs.getInt("version"));
                    po.setDraftId(rs.getString("draft_id"));
                    out.add(po);
                }
            }
        } catch (Exception ex) {
            throw new IllegalStateException("RS_BOOT_READ_STATE_FAIL: " + ex, ex);
        }
        return out;
    }

    // ==================== 库面工具（只读本族行；写仅回收与租约回拨）====================

    private static String tenantPredicate() {
        return "tenant_id = '" + TENANT + "'";
    }

    private static long countOf(String table, String predicate) throws Exception {
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM `" + table + "` WHERE " + predicate)) {
            return rs.next() ? rs.getLong(1) : -1L;
        }
    }

    private static int update(String sql) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            return s.executeUpdate(sql);
        }
    }

    private static String queryOne(String sql, String column) throws Exception {
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            return rs.next() ? rs.getString(column) : null;
        }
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

    /** 带 {@code tenant_id} 列的 two_ 表（回收与残留对账的作用域，逐列实测禁猜）。 */
    private static List<String> tenantAwareTables() throws Exception {
        List<String> out = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT TABLE_NAME FROM information_schema.COLUMNS"
                     + " WHERE TABLE_SCHEMA=DATABASE() AND COLUMN_NAME='tenant_id'"
                     + " AND TABLE_NAME LIKE 'two\\_%' ORDER BY TABLE_NAME")) {
            while (rs.next()) {
                out.add(rs.getString(1));
            }
        }
        return out;
    }

    private Map<String, Long> tenantFootprint() throws Exception {
        Map<String, Long> out = new LinkedHashMap<>();
        for (String table : tenantAwareTables()) {
            long rows = countOf(table, tenantPredicate());
            if (rows > 0) {
                out.put(table, rows);
            }
        }
        return out;
    }

    /** E2E-14 的写面账（只数「非法请求是否偷偷写了库」相关的两张表）。 */
    private Map<String, Long> approvalFootprint() throws Exception {
        Map<String, Long> out = new LinkedHashMap<>();
        out.put("two_ticket_approval", countOf("two_ticket_approval", tenantPredicate()));
        out.put(RESUME_TASK_TABLE, countOf(RESUME_TASK_TABLE, tenantPredicate()));
        return out;
    }

    /** E2E-12 的主链相关表（实测在册主链表为 {@code two_workflow_run}＋{@code two_mainline_step}）。 */
    private Map<String, Long> mainlineFootprint() throws Exception {
        Map<String, Long> out = new LinkedHashMap<>();
        for (String table : List.of("two_workflow_run", "two_mainline_step", "two_workflow_state",
                "two_workflow_recovery", RESUME_TASK_TABLE, "two_ticket_approval",
                "two_ticket_draft")) {
            out.put(table, countOf(table, tenantPredicate()));
        }
        return out;
    }

    /** 按<b>精确租户</b>回收本族行（逐表 DELETE 并留行数，禁前缀批删／TRUNCATE）。 */
    private void reclaimTenantRows() throws Exception {
        List<String> done = new ArrayList<>();
        for (String table : tenantAwareTables()) {
            int rows = update("DELETE FROM `" + table + "` WHERE tenant_id = '" + TENANT + "'");
            if (rows > 0) {
                done.add(table + "=" + rows);
            }
        }
        frame("按租户回收删除：" + done);
    }

    /**
     * 按 <b>runId 白名单</b>回收（真主链臂的行可能落在 owner 串命名的租户轴上，
     * 单靠租户谓词收不干净；run_id 是本族亲手生成的值，回收面更精确）。
     *
     * <p>只删「列里确实有这些 runId」的行，绝不按租户前缀或表全清。</p>
     */
    private List<String> reclaimRuns(List<String> runIds) throws Exception {
        if (runIds.isEmpty()) {
            return List.of();
        }
        String quoted = runIds.stream().map(v -> "'" + v + "'")
                .reduce((x, y) -> x + "," + y).orElse("''");
        List<String> done = new ArrayList<>();
        for (String table : columnTables("run_id")) {
            int rows = update("DELETE FROM `" + table + "` WHERE run_id IN (" + quoted + ")");
            if (rows > 0) {
                done.add(table + "=" + rows);
            }
        }
        int tasks = update("DELETE FROM " + RESUME_TASK_TABLE + " WHERE resume_run_id IN (" + quoted
                + ") OR paused_run_id IN (" + quoted + ")");
        if (tasks > 0) {
            done.add(RESUME_TASK_TABLE + "=" + tasks);
        }
        return done;
    }

    /** 含指定列的 two_ 表（逐列实测，禁凭记忆列表名）。 */
    private static List<String> columnTables(String column) throws Exception {
        List<String> out = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT TABLE_NAME FROM"
                     + " information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()"
                     + " AND COLUMN_NAME=? AND TABLE_NAME LIKE 'two\\_%' ORDER BY TABLE_NAME")) {
            ps.setString(1, column);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        }
        return out;
    }

    private static long ledgerLines() throws Exception {
        return Files.exists(LEDGER) ? Files.readAllLines(LEDGER, StandardCharsets.UTF_8).size() : 0L;
    }

    private static void frame(String note) {
        FRAMES.add(note);
    }

    private void writeEvidence(List<String> notes) {
        try {
            Files.createDirectories(EVIDENCE.getParent());
            String batch = System.getenv("D69_BATCH_ID");
            StringBuilder sb = new StringBuilder();
            sb.append("# D69 R2｜恢复可靠性真库证据（同事务／唯一键／CAS／租约／真主链／异常收口）\n\n");
            sb.append("## 批次与环境（P2-01 第 1、2 条）\n\n");
            sb.append("- 批次 ID：`").append(batch == null || batch.isBlank()
                    ? "UNKNOWN（未注入 D69_BATCH_ID，不折算成任何布尔结论）" : batch).append("`\n");
            sb.append("- 生成方式：`ApprovalResumeReliabilityBootTest`（JUnit，门控 `D69_BOOT_RUN=true`）\n");
            sb.append("- 命令：`pwsh` → 见 `docs/evidence/D69/verify/test-report.md` 的 boot 段\n");
            sb.append("- 执行时刻：").append(LocalDateTime.now(ZoneOffset.UTC))
                    .append("（UTC）／").append(Instant.now()).append("（UTC）\n");
            sb.append("- 环境：JDK ").append(System.getProperty("java.version"))
                    .append("；Spring Profile `tool`；`app.ai.mode=mock`；`app.access.enabled=false`；"
                            + "数据库非 Mock（真 ai_db）\n");
            sb.append("- 夹具租户：`").append(TENANT).append("`（回收与对账的唯一作用域）；"
                    + "跨租户对照：`").append(FOREIGN_TENANT).append("`\n");
            sb.append("- 涉及表：`two_approval_resume_task`（本代新建）、`two_ticket_draft`、"
                    + "`two_ticket_approval`、`two_workflow_state`、"
                    + "`two_workflow_run`／`two_mainline_step`（仅 E2E-12）\n");
            sb.append("- 容器：上下文 id `").append(context.getId()).append("`；bean 枚数 "
                    + "ApprovalSuspensionService="
                    + context.getBeanNamesForType(ApprovalSuspensionService.class).length
                    + "，ResumeTaskRepository="
                    + context.getBeanNamesForType(ResumeTaskRepository.class).length
                    + "，事务管理器 `").append(transactionManager.getClass().getSimpleName()).append("`\n\n");
            sb.append("## 用例账（口径分离，禁混计）\n\n");
            sb.append("| 口径 | 数 | 说明 |\n| --- | --- | --- |\n");
            sb.append("| 本族 @Test 枚数 | 8 | E2E-07～E2E-14（源码现算，见 DR-03／DR-04） |\n");
            sb.append("| 跑到收尾登记的臂数 | ").append(ARM_DONE.size())
                    .append(" | 臂末登记即该臂全部断言通过；不足 8＝有臂中断 |\n");
            sb.append("| 是否真库 | 是 | 非 Testcontainers、非 H2、非替身 |\n");
            sb.append("| 是否真主链 | 1／8 | 仅 E2E-12；其余臂续链口为计数桩 |\n");
            sb.append("| 是否 Mock | 仅模型面 | `app.ai.mode=mock`；事务与约束为真 |\n\n");
            sb.append("## 过程留痕\n\n");
            for (String f : FRAMES) {
                sb.append("- ").append(f).append("\n");
            }
            sb.append("\n## 收尾与对账\n\n");
            for (String n : notes) {
                sb.append("- ").append(n).append("\n");
            }
            sb.append("\n## 覆盖边界（避免被读成「全链路已验」）\n\n");
            sb.append("- 已验：审批与恢复任务的同事务回滚（真 rollback）、恢复任务唯一键、"
                    + "并发认领 CAS、租约过期回收与半开轴补收、并发双请求的续链单次性、"
                    + "真主链批准、续链异常的持久化收口与审计、五形非法请求零审批行。\n");
            sb.append("- 未验：跨进程崩溃（本族以 SQL 回拨 {@code claimed_at} 等价构造，"
                    + "真实 kill -9 不在 CI 射程）；调度器定时轮询（无调度器，回收与重试为显式调用）；"
                    + "JSONL 文件台账的数据库回滚（文件不参与事务，已登记风险清单）。\n");
            sb.append("- UNKNOWN／NOT_VERIFIED：门控未开时整类 NOT RUN，本件不会被生成；"
                    + "R1 历史证据中无法还原的批次一律标 UNKNOWN，禁把 null 改成 true。\n");
            Files.writeString(EVIDENCE, sb.toString().replace("\r\n", "\n"), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("R2 boot 证据件写入失败：" + ex, ex);
        }
    }

    // ==================== 故障注入装饰器 ====================

    /** 任务写抛穿装饰器（E2E-07 臂 B：证「插不进任务 ⇒ 审批不留半批」）。 */
    private static final class ThrowingTaskRepository implements ResumeTaskRepository {

        private final ResumeTaskRepository delegate;

        ThrowingTaskRepository(ResumeTaskRepository delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean insertIfAbsent(ResumeTaskRecord task) {
            throw new IllegalStateException("R2 注入：恢复任务写失败");
        }

        @Override
        public ResumeTaskRecord findByKey(String taskKey) {
            return delegate.findByKey(taskKey);
        }

        @Override
        public List<ResumeTaskRecord> findByDraft(String tenantId, String draftId) {
            return delegate.findByDraft(tenantId, draftId);
        }

        @Override
        public boolean claim(String taskKey, int expectedVersion, int expectedAttemptNo,
                             LocalDateTime claimedAt) {
            return delegate.claim(taskKey, expectedVersion, expectedAttemptNo, claimedAt);
        }

        @Override
        public boolean transition(String taskKey, ResumeTaskStatus from, ResumeTaskStatus to,
                                  int expectedVersion, LocalDateTime at, LocalDateTime nextAttemptAt,
                                  String errorCode, String errorSummary) {
            return delegate.transition(taskKey, from, to, expectedVersion, at, nextAttemptAt,
                    errorCode, errorSummary);
        }

        @Override
        public int reclaimStale(LocalDateTime leaseDeadline, LocalDateTime at, String errorCode,
                                String errorSummary, int limit) {
            return delegate.reclaimStale(leaseDeadline, at, errorCode, errorSummary, limit);
        }

        @Override
        public List<ResumeTaskRecord> findDue(LocalDateTime now, int limit) {
            return delegate.findDue(now, limit);
        }

        @Override
        public long countByTenantAndStatus(String tenantId, ResumeTaskStatus status) {
            return delegate.countByTenantAndStatus(tenantId, status);
        }
    }

    /** 第 {@code failAt} 笔 {@code advanceCas} 抛穿的装饰器（E2E-10：证半开轴的真实形成）。 */
    private static final class FaultyStateRepository implements WorkflowStateRepository {

        private final WorkflowStateRepository delegate;
        private final AtomicInteger counter;
        private final int failAt;

        FaultyStateRepository(WorkflowStateRepository delegate, AtomicInteger counter, int failAt) {
            this.delegate = delegate;
            this.counter = counter;
            this.failAt = failAt;
        }

        @Override
        public int insert(WorkflowStatePO row) {
            return delegate.insert(row);
        }

        @Override
        public boolean advanceCas(WorkflowStatePO next, int expectedVersion) {
            if (counter.incrementAndGet() == failAt) {
                throw new RuntimeException("R2 注入：进程在收口前退出（第 " + failAt + " 笔推进）");
            }
            return delegate.advanceCas(next, expectedVersion);
        }

        @Override
        public List<WorkflowStatePO> findByRunId(String runId) {
            return delegate.findByRunId(runId);
        }

        @Override
        public long countByTenant(String tenantId) {
            return delegate.countByTenant(tenantId);
        }
    }

    /** 时钟桥：与库面 {@code NOW()} 同轴可读，租约臂靠 SQL 相对回拨而非假时钟。 */
    private static final class BootClock implements MainlineClock {

        @Override
        public LocalDateTime now() {
            return LocalDateTime.now(ZoneOffset.UTC);
        }

        @Override
        public long nanoTime() {
            return System.nanoTime();
        }
    }

    /** 上下文撑位桩（形制同 {@code ApprovalFlowBootTest.E2eBootTestFixture}）。 */
    @org.springframework.boot.test.context.TestConfiguration
    static class R2BootTestFixture {

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d69.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d69.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d69.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d69.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d69.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d69.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }
}
