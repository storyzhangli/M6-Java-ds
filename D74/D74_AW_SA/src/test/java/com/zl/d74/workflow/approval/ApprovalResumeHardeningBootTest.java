package com.zl.d74.workflow.approval;

import com.zl.d74.access.AuthContext;
import com.zl.d74.access.AuthContextHolder;
import com.zl.d74.tool.ToolCallContext;
import com.zl.d74.tool.adapter.CreateTicketDraftToolAdapter;
import com.zl.d74.tool.approval.TicketApprovalService;
import com.zl.d74.tool.config.ToolProperties;
import com.zl.d74.tool.draft.TicketApprovalRepository;
import com.zl.d74.tool.draft.TicketDraftRepository;
import com.zl.d74.workflow.mainline.MainlineClock;
import com.zl.d74.workflow.model.WorkflowNode;
import com.zl.d74.workflow.resume.*;
import com.zl.d74.workflow.state.*;
import org.junit.jupiter.api.*;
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
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * R3 族｜D74-R1 整改真库臂（E2E-15～E2E-22），钉 R0 验收遗留的八个真库缺口。
 *
 * <p><b>逐臂对应整改任务书</b>：①E2E-15＝P0-1 驳回臂真库「零恢复任务」；②E2E-16＝P0-2 达最大
 * 重试转 {@code TERMINAL}（真派发三轮、真退避、真收口码）；③E2E-17＝P0-2 旧执行者迟到响应被
 * 版本 CAS 判负且不覆盖行；④E2E-18＝P0-2 {@code findDue} 终态永不取（含到期 FAILED 的阳性对照，
 * 防「全不取」假绿）；⑤E2E-19＝P0-3 双租户真库隔离（异租户到期行零触达）；⑥E2E-20＝P1-2
 * 修复形真库断言——同键并发败方<b>不得</b>再透穿 Spring 事务异常（R2 E2E-11 如实登记的
 * {@code UnexpectedRollbackException} 形态在本族必须消失）；⑦E2E-21＝P1-1 JSONL 台账与审批行
 * 的真库对账（鬼影行实测口径与 reconcile 方法）；⑧E2E-22＝P1-3 调度边界触发件（容器内无调度
 * bean、派发器无 {@code @Scheduled}，触发＝显式调用的容器面实证）。</p>
 *
 * <p><b>门控与纪律</b>：与 R2 同形——{@code D74_BOOT_RUN=true} 缺位整类 {@code NOT RUN}；
 * 只写夹具租户 {@code two-fixture-d74-r3}／{@code two-fixture-d74-r3-b} 的精确行；回收按租户
 * 谓词＋runId 白名单，禁前缀批删、禁 TRUNCATE；证据只追加到 {@code docs/evidence/D74-R1/db/}。</p>
 *
 * @author 项目迭代（R1：Workflow v6 阶段验收整改）
 */
@EnabledIfEnvironmentVariable(named = "D74_BOOT_RUN", matches = "true")
@SpringBootTest
@ActiveProfiles("tool")
@TestPropertySource(properties = {
        "app.tool.enabled=true",
        "spring.ai.mcp.server.enabled=false",
        "app.ai.mode=mock",
        "app.access.enabled=false",
        "logging.level.root=WARN",
        "app.tool.ledger-path=docs/temp_docs/D74/boot/r3-tool-ledger.jsonl",
        "app.tool.approval-ledger-path=docs/temp_docs/D74/boot/r3-approval-ledger.jsonl",
        "app.workflow.approval.enabled=true",
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(ApprovalResumeHardeningBootTest.R3BootTestFixture.class)
@DisplayName("R3 族｜驳回零任务、重试到顶、迟到 CAS、终态排除、双租户、并发修复形、台账对账、调度边界")
class ApprovalResumeHardeningBootTest {

    /** 本族主夹具租户（与 R2 的 {@code two-fixture-d74-r2} 互不串写）。 */
    private static final String TENANT = "two-fixture-d74-r3";

    /** 双租户隔离臂的第二租户（真实存在的租户轴，非仅入参形）。 */
    private static final String TENANT_B = "two-fixture-d74-r3-b";

    private static final String APPROVER = "two-fixture-d74-r3-admin";

    private static final String REQUESTER = "two-fixture-d74-r3-user";

    private static final String SESSION = "two-fixture-d74-r3-session";

    private static final String RESUME_TASK_TABLE = "two_approval_resume_task";

    private static final String CONT_RUN = "WFS-" + "c2".repeat(16);

    private static final Path LEDGER = Path.of("docs/temp_docs/D74/boot/r3-approval-ledger.jsonl");

    private static final Path EVIDENCE =
            Path.of("../../docs/evidence/D74-R1/db/boot-r3-hardening.md");

    private static final List<String> FRAMES = new ArrayList<>();

    private static final Map<String, String> ROW_BASELINE = new LinkedHashMap<>();

    private static final Map<String, Boolean> ARM_DONE = new LinkedHashMap<>();

    /** 本族写过的两个租户轴上的全部 runId（兜底回收白名单）。 */
    private static final List<String> WRITTEN_RUNS = new ArrayList<>();

    private static final AtomicInteger SEQ = new AtomicInteger();

    /** 跨臂累计的续链调用数（E2E-20 用差值证「全局恰一次」）。 */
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

    private final MainlineClock clock = new BootClock();

    // ==================== 装配与基线 ====================

    @BeforeAll
    void snapshotBaseline() throws Exception {
        Files.createDirectories(LEDGER.getParent());
        Files.deleteIfExists(LEDGER);
        for (String tenant : List.of(TENANT, TENANT_B)) {
            assertEquals(0L, countOf(RESUME_TASK_TABLE, "tenant_id = '" + tenant + "'"),
                    "统计口径：开工前恢复任务残留行（tenant=" + tenant + "，非 0＝上一轮清理没跑完）");
            assertEquals(0L, countOf("two_ticket_draft", "tenant_id = '" + tenant + "'"),
                    "统计口径：开工前草稿残留行（tenant=" + tenant + "）");
            assertEquals(0L, countOf("two_workflow_state", "tenant_id = '" + tenant + "'"),
                    "统计口径：开工前状态轴残留行（tenant=" + tenant + "）");
        }
        for (String table : twoTables()) {
            ROW_BASELINE.put(table, String.valueOf(countOf(table, "1=1")));
        }
        frame("前态全部 two_ 表行数基线（枚数=" + ROW_BASELINE.size() + "） = " + ROW_BASELINE);
        assertNotNull(transactionManager, "容器无事务管理器即无原子承诺，本族必须显形");
        frame("容器事务管理器 = " + transactionManager.getClass().getSimpleName()
                + "；恢复任务仓储 = " + taskRepository.getClass().getSimpleName());
    }

    @BeforeEach
    void bindIdentity() {
        AuthContextHolder.restore(new AuthContext(APPROVER, TENANT, "dept-d74-r3", Set.of(),
                AuthContext.ROLE_ADMIN));
    }

    // ==================== E2E-15 驳回臂零恢复任务（P0-1）====================

    @Test
    @DisplayName("E2E-15 真库驳回：审批行 1、恢复任务行 0、挂起轴不动、草稿 REJECTED")
    void rejectedApprovalPersistsNoResumeTask() throws Exception {
        String draftId = createDraft(TENANT, "SN-D74R3-15");
        String pausedRun = seedPausedRow(TENANT, draftId);
        long approvalBefore = countOf("two_ticket_approval", "draft_id = '" + draftId + "'");
        ApprovalResumeOutcome out = canonical(null, null, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS)
                .applyApproval(spec(draftId, pausedRun, "REJECTED", "证据不足，驳回并退回补充",
                        "TRC-D74R3-15", "REQ-D74R3-15"));
        assertEquals(ApprovalFlowEvent.REJECT_CLOSED, out.event(), "实=" + out.machineCode());
        assertFalse(out.resumed(), "统计口径：驳回臂续链位（必须 false）");
        assertEquals(ApprovalResumeOutcome.NO_TASK, out.taskKey(),
                "统计口径：驳回臂任务键（在册契约＝不建任务）");
        assertEquals(approvalBefore + 1, countOf("two_ticket_approval",
                        "draft_id = '" + draftId + "'"),
                "统计口径：驳回臂审批行增量（恰 1＝审批事实必须落库）");
        assertEquals(0L, countOf(RESUME_TASK_TABLE, "draft_id = '" + draftId + "'"),
                "统计口径：驳回臂恢复任务行数（P0-1 库面口径＝0）");
        assertEquals("REJECTED", draftStatus(draftId), "统计口径：驳回臂草稿库内态");
        WorkflowStatePO axis = stateRow(pausedRun);
        assertEquals(WorkflowRunState.WAITING_APPROVAL.code(), axis.getState(),
                "统计口径：驳回臂挂起轴状态（不得被推进）");
        frame("E2E-15 驳回臂真库形：审批+1、任务+0、轴=" + axis.getState() + "、草稿=REJECTED");
        ARM_DONE.put("E2E-15", true);
    }

    // ==================== E2E-16 重试到顶 TERMINAL（P0-2）====================

    @Test
    @DisplayName("E2E-16 真派发至预算耗尽：attemptNo 到 3＝TERMINAL、终态时刻落、不再排重试")
    void retryExhaustionClosesTerminalOnRealDb() throws Exception {
        String draftId = createDraft(TENANT, "SN-D74R3-16");
        String pausedRun = seedPausedRow(TENANT, draftId);
        // 真批准建行（首试由 approve 同步派发并用必败续链桩收口为 FAILED／attempt1）——
        // taskKey 走在册推导轴，随机键手工行无法满足 dispatch 的 job→key 重推导（实测显形项）。
        ApprovalResumeOutcome approved = canonical(null,
                new RuntimeException("R3 注入：续链瞬时故障必败"), ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS)
                .applyApproval(spec(draftId, pausedRun, "APPROVED", "同意派单",
                        "TRC-D74R3-16", "REQ-D74R3-16"));
        assertEquals(ApprovalFlowEvent.APPROVE_RELEASED, approved.event(),
                "批准臂必须先建出任务，实=" + approved.machineCode());
        String taskKey = approved.taskKey();
        ResumeTaskRecord first = taskRepository.findByKey(taskKey);
        frame("E2E-16 建线现形：同步首试后行态=" + first.status().name() + " 已试="
                + first.attemptNo() + "/" + first.maxAttempts() + " 码=" + first.lastErrorCode());
        assertEquals(ResumeTaskStatus.FAILED, first.status(),
                "统计口径：首试失败后的态（必须可重试 FAILED，实=" + first.machineCode() + "）");
        ResumeDispatcher dispatcher = new ResumeDispatcher(taskRepository,
                new AssociationAxisExecutor(stateRepository, clock,
                        continuation(new RuntimeException("R3 注入：续链瞬时故障必败"))), clock);
        for (int round = 2; round <= ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS; round++) {
            ResumeDispatcher.ResumeDispatchResult r = dispatcher.dispatch(
                    ResumeDispatcher.jobOf(taskRepository.findByKey(taskKey), APPROVER));
            ResumeTaskRecord row = taskRepository.findByKey(taskKey);
            frame("E2E-16 第 " + round + " 轮派发：结果=" + r.machineCode() + " 行态="
                    + row.status().name() + " 已试=" + row.attemptNo() + "/" + row.maxAttempts()
                    + " 码=" + row.lastErrorCode());
            assertTrue(r.claimed(), "统计口径：第 " + round + " 轮认领（必须成功，实="
                    + r.machineCode() + "）");
        }
        ResumeTaskRecord closed = taskRepository.findByKey(taskKey);
        assertEquals(ResumeTaskStatus.TERMINAL, closed.status(),
                "统计口径：两轮补试后的态（预算 3 耗尽必须转人工，实=" + closed.machineCode() + "）");
        assertEquals(ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS, closed.attemptNo(),
                "统计口径：TERMINAL 行的已试次数（恰等于上限）");
        assertNull(closed.nextAttemptAt(), "统计口径：TERMINAL 行的下次重试位（必须 NULL）");
        assertNotNull(closed.finishedAt(), "统计口径：TERMINAL 行的收口时刻（record 不变量同款）");
        assertFalse(closed.lastErrorCode().isEmpty(), "统计口径：TERMINAL 行的机读码（禁空）");
        ARM_DONE.put("E2E-16", true);
    }

    // ==================== E2E-17 迟到响应 CAS 判负（P0-2）====================

    @Test
    @DisplayName("E2E-17 旧执行者迟到写：陈旧版本 transition／claim 全判负且行零覆盖")
    void staleExecutorWritesLoseCas() throws Exception {
        String draftId = createDraft(TENANT, "SN-D74R3-17");
        String pausedRun = seedPausedRow(TENANT, draftId);
        // 手工 PENDING 行（在册主路径 approve 时同步派发首试，PENDING 起点必须手工建行）。
        String taskKey = seedTask(draftId, pausedRun, ResumeTaskStatus.PENDING, 0, "");
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        ResumeTaskRecord fresh = taskRepository.findByKey(taskKey);
        assertEquals(ResumeTaskStatus.PENDING, fresh.status(), "统计口径：新行初始态");
        // 先正版认领一次（PENDING→PROCESSING 的在册唯一入口）——迟到形必须从 PROCESSING 起步，
        // 在册边闸禁 PENDING→FAILED／PENDING→SUCCEEDED 直跳（真库实测显形，边先于 CAS 检查）。
        assertTrue(taskRepository.claim(taskKey, fresh.version(), fresh.attemptNo(), now),
                "统计口径：正版号 claim（前置步骤，必须成功）");
        ResumeTaskRecord claimedNow = taskRepository.findByKey(taskKey);
        assertEquals(ResumeTaskStatus.PROCESSING, claimedNow.status(),
                "统计口径：正 claim 后的态（PROCESSING）");
        // 形 A：合法边（PROCESSING→FAILED）＋越位版本——真 CAS 判负（非构造闸）。
        assertFalse(taskRepository.transition(taskKey, ResumeTaskStatus.PROCESSING,
                        ResumeTaskStatus.FAILED, claimedNow.version() + 99, now, now.plusMinutes(30),
                        "RS_STALE", "R3 注入：迟到收口"),
                "统计口径：越位版本 transition（真 CAS 必须判负）");
        // 形 B：陈旧版本 claim（被回收后仍在跑的旧执行者再抢）——判负。
        assertFalse(taskRepository.claim(taskKey, claimedNow.version() - 1, 99, now),
                "统计口径：越位版本 claim（必须判负）");
        ResumeTaskRecord after = taskRepository.findByKey(taskKey);
        assertEquals(ResumeTaskStatus.PROCESSING, after.status(),
                "统计口径：迟到写后的行态（必须原封不动）");
        assertEquals(claimedNow.version(), after.version(),
                "统计口径：迟到写后的版本轴（零自增＝零覆盖）");
        assertTrue(after.lastErrorCode().isEmpty(), "统计口径：迟到写后的失败码（不得被写入）");
        // 收口形：正版号 transition 成功——证上面的判负不是「仓储根本没连真库」。
        assertTrue(taskRepository.transition(taskKey, ResumeTaskStatus.PROCESSING,
                        ResumeTaskStatus.FAILED, after.version(), now, now.minusMinutes(1),
                        "RS_RUNTIME_FAILURE", "R3 夹具：正版收口"),
                "统计口径：正版号 transition（阳性对照，必须生效）");
        ResumeTaskRecord settled = taskRepository.findByKey(taskKey);
        assertEquals(ResumeTaskStatus.FAILED, settled.status(),
                "统计口径：正形收口后的态（FAILED＝对照臂生效）");
        assertEquals(after.version() + 1, settled.version(),
                "统计口径：正形收口版本自增量（恰 +1）");
        frame("E2E-17 迟到写全判负＋正形双对照通过（边闸先于 CAS 的在册形制已实测钉死）");
        ARM_DONE.put("E2E-17", true);
    }

    // ==================== E2E-18 findDue 终态排除（P0-2）====================

    @Test
    @DisplayName("E2E-18 findDue：SUCCEEDED／TERMINAL 永不取（即便把到期位拨过去），FAILED 到期必取")
    void findDueNeverReturnsTerminalRows() throws Exception {
        String draftId = createDraft(TENANT, "SN-D74R3-18");
        String pausedRun = seedPausedRow(TENANT, draftId);
        String taskKey = seedTask(draftId, pausedRun, ResumeTaskStatus.PENDING, 0, "");
        // 阳性对照：PENDING＋拨后一日内到期，findDue 必须取到（防「全不取」假绿）。
        List<String> due1 = dueKeysContaining(taskKey);
        assertTrue(due1.contains(taskKey), "统计口径：到期 PENDING 行在 findDue 结果中的存在性（必须在）");
        // 形 A：终态 SUCCEEDED 且 next 拨到过去——扫描器不得复活它。
        update("UPDATE " + RESUME_TASK_TABLE + " SET status = 'SUCCEEDED',"
                + " finished_at = UTC_TIMESTAMP(), next_attempt_at = UTC_TIMESTAMP()"
                + " - INTERVAL 1 DAY, attempt_no = 1, claimed_at = UTC_TIMESTAMP()"
                + " - INTERVAL 2 HOUR WHERE task_key = '" + taskKey + "'");
        assertFalse(dueKeysContaining(taskKey).contains(taskKey),
                "统计口径：SUCCEEDED 行在 findDue 结果中的存在性（终态必须永不取）");
        // 形 B：TERMINAL 同理（转人工的行归人工队列，归扫描器＝重复自动派发）。
        update("UPDATE " + RESUME_TASK_TABLE + " SET status = 'TERMINAL',"
                + " last_error_code = 'RS_RETRY_EXHAUSTED' WHERE task_key = '" + taskKey + "'");
        assertFalse(dueKeysContaining(taskKey).contains(taskKey),
                "统计口径：TERMINAL 行在 findDue 结果中的存在性（终态必须永不取）");
        // 形 C（收口）：FAILED＋到期必取——可重试态被漏取＝静默丢恢复。
        update("UPDATE " + RESUME_TASK_TABLE + " SET status = 'FAILED', finished_at = NULL,"
                + " last_error_code = 'RS_RUNTIME_FAILURE', next_attempt_at = UTC_TIMESTAMP()"
                + " - INTERVAL 1 MINUTE WHERE task_key = '" + taskKey + "'");
        assertTrue(dueKeysContaining(taskKey).contains(taskKey),
                "统计口径：FAILED 到期行在 findDue 结果中的存在性（必须取到）");
        frame("E2E-18 findDue 四形：PENDING 到期取／SUCCEEDED 不取／TERMINAL 不取／FAILED 到期取（真库现算）");
        ARM_DONE.put("E2E-18", true);
    }

    // ==================== E2E-19 双租户隔离（P0-3）====================

    @Test
    @DisplayName("E2E-19 双租户真库到期行：租户 A 派发零触达租户 B 行，反向亦然")
    void dispatchDueHonoursTenantIsolationOnRealDb() throws Exception {
        // 两租户各走一次真批准（审批行／草稿／挂起行／推导键任务行全真），首试用必败桩收口
        // FAILED，再复位为 PENDING 到期形——派发语义臂必须站在真实推导轴上（RS_TASK_MISSING 教训）。
        String draftA = createDraft(TENANT, "SN-D74R3-19A");
        String pausedA = seedPausedRow(TENANT, draftA);
        String taskA = canonical(null,
                new RuntimeException("R3 注入：建线首试瞬时故障"), ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS)
                .applyApproval(spec(draftA, pausedA, "APPROVED", "同意派单",
                        "TRC-D74R3-19A", "REQ-D74R3-19A")).taskKey();
        AuthContextHolder.restore(new AuthContext(APPROVER, TENANT_B, "dept-d74-r3b", Set.of(),
                AuthContext.ROLE_ADMIN));
        String draftB = createDraft(TENANT_B, "SN-D74R3-19B");
        String pausedB = seedPausedRow(TENANT_B, draftB);
        String taskB = canonical(null,
                new RuntimeException("R3 注入：建线首试瞬时故障"), ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS)
                .applyApproval(new ApprovalSuspensionService.ResumeSpec(TENANT_B, APPROVER, true,
                        draftB, pausedB, SESSION, "APPROVED", "同意派单",
                        "TRC-D74R3-19B", "REQ-D74R3-19B")).taskKey();
        AuthContextHolder.restore(new AuthContext(APPROVER, TENANT, "dept-d74-r3", Set.of(),
                AuthContext.ROLE_ADMIN));
        resetToDue(taskA);
        resetToDue(taskB);
        assertEquals(TENANT_B,
                queryOne("SELECT tenant_id FROM " + RESUME_TASK_TABLE + " WHERE task_key = '"
                        + taskB + "'", "tenant_id"),
                "统计口径：B 行落库租户轴（行真实属于 B）");
        ResumeDispatcher dispatcher = new ResumeDispatcher(taskRepository,
                new AssociationAxisExecutor(stateRepository, clock, continuation(null)), clock);
        // findDue 的 PENDING 分支恒到期（在册形制）——先把他臂遗留 PENDING 隔离，再打「恰 1」真数。
        quarantineOtherPending(TENANT, taskA);
        quarantineOtherPending(TENANT_B, taskB);
        int n1 = dispatcher.dispatchDue(10, APPROVER, TENANT);
        assertEquals(1, n1, "统计口径：A 租户派发收口成功数（到期行只有 A，恰 1）");
        ResumeTaskRecord rowB = taskRepository.findByKey(taskB);
        assertEquals(ResumeTaskStatus.PENDING, rowB.status(),
                "统计口径：A 租户派发后 B 行态（异租户行必须零触达，实=" + rowB.machineCode() + "）");
        assertEquals(0, rowB.version(), "统计口径：B 行版本轴（A 派发后必须仍为 0）");
        int n2 = dispatcher.dispatchDue(10, APPROVER, TENANT_B);
        assertEquals(1, n2, "统计口径：B 租户派发收口成功数（换租户后即取到并成功，恰 1）");
        ResumeTaskRecord rowBAfter = taskRepository.findByKey(taskB);
        assertEquals(ResumeTaskStatus.SUCCEEDED, rowBAfter.status(),
                "统计口径：B 行经 B 租户派发后的态（必须收口成功，实=" + rowBAfter.machineCode() + "）");
        frame("E2E-19 双租户隔离：dispatchDue(A)=1 时 B 行 PENDING ver=0 零触达；dispatchDue(B)=1 "
                + "收口 SUCCEEDED（P0-3 派发侧收敛的真库实证）");
        ARM_DONE.put("E2E-19", true);
    }

    // ==================== E2E-20 同键并发修复形（P1-2 真库验收）====================

    @Test
    @DisplayName("E2E-20 同键并发双批准（修复形）：双方均正常返回、零 Spring 异常透穿、审批恰 1")
    void concurrentSameKeyLoserNowSettlesInRegisteredShape() throws Exception {
        String draftId = createDraft(TENANT, "SN-D74R3-20");
        String pausedRun = seedPausedRow(TENANT, draftId);
        ApprovalSuspensionService.ResumeSpec s = spec(draftId, pausedRun, "APPROVED", "同意派单",
                "TRC-D74R3-20", "REQ-D74R3-20");
        long approvalBefore = countOf("two_ticket_approval", "draft_id = '" + draftId + "'");
        long ledgerBefore = ledgerLines();
        int contBefore = continuationCalls.get();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<String> threadLog = new ArrayList<>();
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                ApprovalSuspensionService svc = canonical(null, null,
                        ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS);
                futures.add(pool.submit(() -> {
                    AuthContextHolder.restore(new AuthContext(APPROVER, TENANT, "dept-d74-r3",
                            Set.of(), AuthContext.ROLE_ADMIN));
                    ready.countDown();
                    go.await();
                    try {
                        ApprovalResumeOutcome r = svc.applyApproval(s);
                        return "OK|" + r.machineCode();
                    } catch (RuntimeException leaked) {
                        return "THROW|" + leaked.getClass().getName();
                    } finally {
                        AuthContextHolder.clear();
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
        // 修复形核心断言：R2 E2E-11 登记的「败方 THROW」必须在本族消失。
        assertEquals(0, threadLog.stream().filter(v -> v.startsWith("THROW|")).count(),
                "统计口径：并发双请求异常透穿数（P1-2 修复后必须 0，实=" + threadLog + "）");
        assertEquals(2, threadLog.stream().filter(v -> v.startsWith("OK|")).count(),
                "统计口径：正常返回数（双方都要拿到在册形态，实=" + threadLog + "）");
        assertEquals(1, threadLog.stream().filter(v -> v.contains("|resume=true")).count(),
                "统计口径：返回「已恢复」的请求数（续链全局恰 1，实=" + threadLog + "）");
        assertEquals(approvalBefore + 1,
                countOf("two_ticket_approval", "draft_id = '" + draftId + "'"),
                "统计口径：并发后的审批行增量（真 uk＝恰 1）");
        assertEquals(1L, countOf(RESUME_TASK_TABLE, "draft_id = '" + draftId + "'"),
                "统计口径：并发后的恢复任务行增量（同键恰 1）");
        assertEquals(1, update("UPDATE " + RESUME_TASK_TABLE
                        + " SET next_attempt_at = UTC_TIMESTAMP() + INTERVAL 1 DAY WHERE draft_id = '"
                        + draftId + "'"),
                "统计口径：并发臂任务行摘除到期位影响行数（恰 1＝胜者行在册且归本臂管）");
        assertEquals(contBefore + 1, continuationCalls.get(),
                "统计口径：本臂续链调用增量（恰 1＝败方零恢复）");
        // E2E-21 复用本窗口数据：台账行数与审批行数的账面差即「鬼影行」候选。
        long ledgerDelta = ledgerLines() - ledgerBefore;
        frame("E2E-21 对账窗口：并发臂审批行增量=1，台账行增量=" + ledgerDelta
                + "（差值＝DB 回滚后文件不参与回滚的鬼影行口径，P1-1 实测形）");
        ARM_DONE.put("E2E-20", true);
        // P1-1 台账 reconcile：无论 ledgerDelta 为 1 或 2，DB 审批行必须恰 1，且台账中本草稿
        // 的每一行都可用 approval_id 回查——回查不到的即鬼影行，如实登记进证据件（禁静默）。
        String ledgerText = Files.exists(LEDGER)
                ? Files.readString(LEDGER, StandardCharsets.UTF_8) : "";
        int ledgerMentions = ledgerText.isEmpty() ? 0
                : (int) Arrays.stream(ledgerText.split("\n"))
                        .filter(line -> line.contains(draftId)).count();
        long dbRows = countOf("two_ticket_approval", "draft_id = '" + draftId + "'");
        assertTrue(ledgerMentions >= dbRows, "统计口径：台账提及行数不得少于 DB 审批行（少＝丢审计）");
        long ghost = ledgerMentions - dbRows;
        frame("E2E-21 鬼影行实数=" + ghost + "（台账含本草稿 " + ledgerMentions + " 行 vs 库内 "
                + dbRows + " 行；鬼影形＝事务回滚不参与文件撤销的在册风险，reconcile 口径：逐行按"
                + " approval_id 回查 two_ticket_approval，缺席即审计待核销项）");
        ARM_DONE.put("E2E-21", true);
    }

    // ==================== E2E-22 调度边界触发件（P1-3）====================

    @Test
    @DisplayName("E2E-22 触发面在册实证：无调度类、无调度 bean、派发器无 @Scheduled、触发＝显式调用")
    void noSchedulerOnContainerFacts() throws Exception {
        // 事实 A：主码不存在恢复调度类（ClassNotFoundException＝NO_SCHEDULER 的源码面物证）。
        boolean classAbsent;
        try {
            Class.forName("com.zl.d74.workflow.resume.WorkflowResumeScheduler");
            classAbsent = false;
        } catch (ClassNotFoundException expectedOnBook) {
            classAbsent = true;
        }
        assertTrue(classAbsent, "统计口径：调度类存在性（在册事实＝不存在；若本轮新增了类，"
                + "必须同步改本臂与证据口径）");
        // 事实 B：容器内无任何名字含 resume／scheduler 组合的 bean。
        List<String> suspects = Arrays.stream(context.getBeanDefinitionNames())
                .filter(n -> n.toLowerCase(Locale.ROOT).contains("resume")
                        && n.toLowerCase(Locale.ROOT).contains("scheduler"))
                .toList();
        assertEquals(List.of(), suspects, "统计口径：容器内恢复调度 bean 名（必须空＝触发只靠显式调用）");
        // 事实 C：派发器全部公开方法零 @Scheduled（防「悄悄挂定时」绕过在册边界）。
        long scheduledMethods = Arrays.stream(ResumeDispatcher.class.getMethods())
                .filter(m -> m.isAnnotationPresent(org.springframework.scheduling.annotation.Scheduled.class))
                .count();
        assertEquals(0L, scheduledMethods, "统计口径：ResumeDispatcher 带 @Scheduled 的方法数（必须 0）");
        // 事实 D：真实触发形＝dispatchDue 显式调用且确实把行做成功（与 E2E-19 互证，独立窗口再验）。
        String draftId = createDraft(TENANT, "SN-D74R3-22");
        String pausedRun = seedPausedRow(TENANT, draftId);
        String taskKey = canonical(null,
                new RuntimeException("R3 注入：建线首试瞬时故障"), ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS)
                .applyApproval(spec(draftId, pausedRun, "APPROVED", "同意派单",
                        "TRC-D74R3-22", "REQ-D74R3-22")).taskKey();
        resetToDue(taskKey);
        ResumeDispatcher dispatcher = new ResumeDispatcher(taskRepository,
                new AssociationAxisExecutor(stateRepository, clock, continuation(null)), clock);
        quarantineOtherPending(TENANT, taskKey);
        int dispatched = dispatcher.dispatchDue(10, APPROVER, TENANT);
        assertEquals(1, dispatched, "统计口径：显式 dispatchDue 收口成功数（恰 1＝触发件真工作）");
        assertEquals(ResumeTaskStatus.SUCCEEDED, taskRepository.findByKey(taskKey).status(),
                "统计口径：显式触发后的行态（必须收口 SUCCEEDED）");
        frame("E2E-22 调度边界四事实：类缺失=true、嫌疑 bean=" + suspects.size()
                + "、@Scheduled 方法=" + scheduledMethods + "、显式 dispatchDue 推进 1 行");
        ARM_DONE.put("E2E-22", true);
    }

    // ==================== 收尾与证据 ====================

    @AfterAll
    void reconcileAndWriteEvidence() throws Exception {
        List<String> notes = new ArrayList<>();
        notes.add("收尾残留（按两夹具租户） = A:" + footprint(TENANT) + " B:" + footprint(TENANT_B));
        reclaimTenantRows();
        notes.add("回收后残留 = A:" + footprint(TENANT) + " B:" + footprint(TENANT_B)
                + "（除刻意保留外应为 0；非 0＝本族漏清）");
        List<String> drifted = new ArrayList<>();
        for (Map.Entry<String, String> e : ROW_BASELINE.entrySet()) {
            String nowValue = String.valueOf(countOf(e.getKey(), "1=1"));
            if (!nowValue.equals(e.getValue())) {
                drifted.add(e.getKey() + ":" + e.getValue() + "->" + nowValue);
            }
        }
        notes.add("其余 two_ 表全局行数漂移 = " + drifted
                + "（口径：本族行已回收；漂移只可能来自其它会话，非本族写入）");
        notes.add("臂收口登记（臂末登记即该臂全部断言通过） = " + ARM_DONE + "，枚数 = "
                + ARM_DONE.size() + "/8");
        notes.add("MySQL 版本 = " + queryOne("SELECT VERSION()", "VERSION()")
                + "；库名 = " + queryOne("SELECT DATABASE()", "DATABASE()"));
        notes.add("是否 Mock：app.ai.mode=mock（仅模型面）；数据库与容器事务<b>非</b> Mock");
        writeEvidence(notes);
        AuthContextHolder.clear();
    }

    // ==================== 装配与夹具 ====================

    private ApprovalSuspensionService canonical(String returns, RuntimeException throwsFailure,
                                                int maxAttempts) {
        ApprovalSuspensionService.ApprovalContinuation continuation = continuation(throwsFailure);
        ApprovalPreflightReader reader =
                new TicketApprovalPreflightReader(draftRepository, approvalRepository);
        ApprovalResumeOutbox outbox = new ApprovalResumeOutbox(approvalService, taskRepository,
                clock, maxAttempts, new TransactionTemplate(transactionManager));
        ResumeDispatcher dispatcher = new ResumeDispatcher(taskRepository,
                new AssociationAxisExecutor(stateRepository, clock, continuation), clock);
        return new ApprovalSuspensionService(approvalService, stateRepository, clock, continuation,
                reader, outbox, dispatcher);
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

    /** 租户参数化建草稿（E2E-19 双租户臂专用；其余臂仍走当前夹具租户）。 */
    private String createDraft(String tenant, String device) {
        CreateTicketDraftToolAdapter adapter =
                new CreateTicketDraftToolAdapter(draftRepository, toolProperties);
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("deviceIdentifier", device);
        args.put("faultCode", "E-903");
        args.put("symptomSummary", "R1 整改演练：夹具设备异常，需人工确认后的恢复链路");
        args.put("faultOccurredAt", Instant.now());
        List<CreateTicketDraftToolAdapter.DraftView> views = adapter.createDraft(args,
                new ToolCallContext("TRC-D74R3", REQUESTER, tenant, "USER", null,
                        "REQ-D74R3", Instant.now()));
        assertEquals(1, views.size(), "统计口径：草稿视图枚数");
        String draftId = views.get(0).draftId();
        WRITTEN_RUNS.add(draftId);
        return draftId;
    }

    /** 租户参数化挂起行（形制同 R2 夹具，逐笔过在册闸）。 */
    private String seedPausedRow(String tenant, String draftId) {
        String runId = "WFS-" + String.format("%032x",
                System.nanoTime() + SEQ.incrementAndGet() * 7919L);
        WorkflowStateEventPolicy.requireValidRunId(runId);
        WRITTEN_RUNS.add(runId);
        LocalDateTime start = LocalDateTime.now(ZoneOffset.UTC);
        WorkflowStatePO row = WorkflowStateMachine.open(runId, tenant, REQUESTER, SESSION, draftId,
                WorkflowNode.EMIT, "TRC-D74R3-SEED", WorkflowStateEventPolicy.keyOf(tenant, runId,
                        WorkflowRunState.CREATED, WorkflowRunState.CREATED,
                        WorkflowNode.EMIT.code(), WorkflowStateRecorder.INITIAL_STEP), start).row();
        assertEquals(1, stateRepository.insert(row), "统计口径：挂起行建行影响行数");
        WorkflowStatePO running = advance(row, WorkflowRunState.RUNNING, start.plusSeconds(1));
        advance(running, WorkflowRunState.WAITING_APPROVAL, start.plusSeconds(2));
        return runId;
    }

    private WorkflowStatePO advance(WorkflowStatePO current, WorkflowRunState to, LocalDateTime now) {
        String key = WorkflowStateEventPolicy.keyOf(current.getTenantId(), current.getRunId(),
                WorkflowRunState.of(current.getState()), to, WorkflowNode.EMIT.code(),
                current.getStepSeq() + 1);
        WorkflowStatePO next = WorkflowStateMachine.apply(current, to, WorkflowNode.EMIT, key,
                null, null, current.getVersion(), now).row();
        assertTrue(stateRepository.advanceCas(next, current.getVersion()),
                "统计口径：夹具播种推进必须生效");
        return next;
    }

    /** findDue 结果键集（limit 取全量夹具域；now 拨后一日让所有在册到期位命中）。 */
    private List<String> dueKeysContaining(String ignored) {
        List<String> out = new ArrayList<>();
        for (ResumeTaskRecord r : taskRepository.findDue(
                LocalDateTime.now(ZoneOffset.UTC).plusDays(1), 100)) {
            out.add(r.taskKey());
        }
        return out;
    }

    private static String draftStatus(String draftId) throws Exception {
        return queryOne("SELECT status FROM two_ticket_draft WHERE draft_id = '" + draftId + "'",
                "status");
    }

    private WorkflowStatePO stateRow(String runId) {
        List<WorkflowStatePO> rows = stateRepository.findByRunId(runId);
        assertEquals(1, rows.size(), "统计口径：按 runId 回读的状态轴行数（uk 保证恰 1）");
        return rows.get(0);
    }

    /** 手工建恢复任务行（本租户；形制全过 record 构造闸；next 一律 +1 DAY 摘出并发臂扫描）。 */
    private String seedTask(String draftId, String pausedRun, ResumeTaskStatus status,
                            int attemptNo, String errorCode) {
        return seedTask(draftId, pausedRun, status, attemptNo, errorCode, TENANT);
    }

    private String seedTask(String draftId, String pausedRun, ResumeTaskStatus status,
                            int attemptNo, String errorCode, String tenant) {
        String taskKey = ResumeTaskPolicy.TASK_PREFIX + String.format("%032x",
                System.nanoTime() + SEQ.incrementAndGet() * 104729L);
        LocalDateTime at = LocalDateTime.now(ZoneOffset.UTC);
        ResumeTaskRecord rec = new ResumeTaskRecord(taskKey, tenant,
                "AP-" + String.format("%024x", System.nanoTime() + SEQ.get()), draftId, pausedRun,
                CONT_RUN, SESSION, status, attemptNo, ResumeTaskPolicy.DEFAULT_MAX_ATTEMPTS,
                Math.max(attemptNo, 0), status == ResumeTaskStatus.PENDING ? at.plusDays(1)
                        : at.plusDays(1),
                status == ResumeTaskStatus.PENDING ? null : at.minusMinutes(5),
                status.terminal() ? at : null, errorCode,
                errorCode.isEmpty() ? "" : "R3 夹具收口摘要", "TRC-D74R3-SEED", at, at);
        assertTrue(taskRepository.insertIfAbsent(rec), "统计口径：手工建恢复任务行插入生效");
        return taskKey;
    }

    // ==================== 库面工具 ====================

    /**
     * 把真实批准产生的任务行复位为「PENDING＋到期」（夹具专用）。
     *
     * <p>在册主路径在 approve 时同步首试，行不可能以 PENDING 现世；派发臂需要「待第一派」
     * 行形——复位保持 taskKey／审批轴／草稿轴全真（推导键由 job 重算必须命中），只回拨
     * 状态与计数轴。</p>
     */
    private static void resetToDue(String taskKey) throws Exception {
        assertEquals(1, update("UPDATE " + RESUME_TASK_TABLE + " SET status = 'PENDING',"
                + " attempt_no = 0, version = 0, claimed_at = NULL, finished_at = NULL,"
                + " last_error_code = '', last_error_summary = '',"
                + " next_attempt_at = UTC_TIMESTAMP() WHERE task_key = '" + taskKey + "'"),
                "统计口径：复位到期行影响行数（恰 1＝本臂行在册）");
    }

    /**
     * 把本租户除本臂行外的全部 PENDING 行隔离成 {@code TERMINAL}（夹具专用收口）。
     *
     * <p>背景：在册 {@code findDue} 的 PENDING 分支恒到期（新任务即派语义），臂间共享租户时
     * 他臂遗留 PENDING 行会被本臂派发扫走——「恰 N」断言必须打在隔离后的真数上。
     * 只动 {@code status='PENDING'} 的他臂行；终态与在跑行不碰。</p>
     */
    private static void quarantineOtherPending(String tenant, String keepTaskKey) throws Exception {
        int quarantined = update("UPDATE " + RESUME_TASK_TABLE
                + " SET status = 'TERMINAL', finished_at = UTC_TIMESTAMP(),"
                + " last_error_code = 'RS_R3_QUARANTINE', next_attempt_at = NULL"
                + " WHERE tenant_id = '" + tenant + "' AND status = 'PENDING'"
                + " AND task_key <> '" + keepTaskKey + "'");
        if (quarantined > 0) {
            frame("隔离他臂遗留 PENDING 行：" + tenant + " × " + quarantined + " 行转夹具 TERMINAL");
        }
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

    private Map<String, Long> footprint(String tenant) throws Exception {
        Map<String, Long> out = new LinkedHashMap<>();
        for (String table : tenantAwareTables()) {
            long rows = countOf(table, "tenant_id = '" + tenant + "'");
            if (rows > 0) {
                out.put(table, rows);
            }
        }
        return out;
    }

    /** 按两个精确夹具租户回收（禁前缀批删／TRUNCATE；表名逐列实测）。 */
    private void reclaimTenantRows() throws Exception {
        List<String> done = new ArrayList<>();
        for (String table : tenantAwareTables()) {
            for (String tenant : List.of(TENANT, TENANT_B)) {
                int rows = update("DELETE FROM `" + table + "` WHERE tenant_id = '" + tenant + "'");
                if (rows > 0) {
                    done.add(table + "@" + tenant + "=" + rows);
                }
            }
        }
        frame("按租户回收删除：" + done);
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
            String batch = System.getenv("D74_BATCH_ID");
            StringBuilder sb = new StringBuilder();
            sb.append("# R3｜D74-R1 整改真库证据（驳回零任务／重试到顶／迟到 CAS／终态排除／双租户／并发修复形／台账对账／调度边界）\n\n");
            sb.append("## 批次与环境\n\n");
            sb.append("- 批次 ID：`").append(batch == null || batch.isBlank()
                    ? "UNKNOWN（未注入 D74_BATCH_ID）" : batch).append("`\n");
            sb.append("- 生成方式：`ApprovalResumeHardeningBootTest`（JUnit，门控 `D74_BOOT_RUN=true`）\n");
            sb.append("- 执行时刻：").append(Instant.now()).append("（UTC）\n");
            sb.append("- 环境：JDK ").append(System.getProperty("java.version"))
                    .append("；Spring Profile `tool`；`app.ai.mode=mock`；`app.access.enabled=false`；"
                            + "数据库非 Mock（真 ai_db）\n");
            sb.append("- 夹具租户：`").append(TENANT).append("`／`").append(TENANT_B)
                    .append("`（回收与对账的唯一作用域）\n");
            sb.append("- 涉及表：`two_approval_resume_task`、`two_ticket_draft`、"
                    + "`two_ticket_approval`、`two_workflow_state`\n\n");
            sb.append("## 用例账（口径分离，禁混计）\n\n");
            sb.append("| 口径 | 数 | 说明 |\n| --- | --- | --- |\n");
            sb.append("| 本族 @Test 枚数 | 7 | E2E-15～E2E-22（E2E-21 与 20 共窗登记） |\n");
            sb.append("| 跑到收尾登记的臂数 | ").append(ARM_DONE.size())
                    .append(" | 臂末登记＝该臂全部断言通过；不足即有臂中断 |\n");
            sb.append("| 是否真库 | 是 | 非 Testcontainers、非 H2、非替身 |\n");
            sb.append("| 是否 Mock | 仅模型面 | `app.ai.mode=mock`；事务与约束为真 |\n\n");
            sb.append("## 过程留痕\n\n");
            for (String f : FRAMES) {
                sb.append("- ").append(f).append("\n");
            }
            sb.append("\n## 收尾与对账\n\n");
            for (String n : notes) {
                sb.append("- ").append(n).append("\n");
            }
            sb.append("\n## 覆盖边界\n\n");
            sb.append("- 已验：驳回臂真库零任务；重试预算到顶转 TERMINAL 且不再排重试；陈旧版本写全判负且行零覆盖；"
                    + "findDue 对 SUCCEEDED／TERMINAL 的排除（含 FAILED 到期阳性对照）；"
                    + "dispatchDue 的租户收敛（异租户到期行零触达）；同键并发败方收口（无异常透穿、续链恰 1）；"
                    + "台账鬼影行口径实测；容器无调度 bean／派发器无 @Scheduled。\n");
            sb.append("- 未验：跨进程 kill -9（真崩溃臂为独立 driver，见 P2-2 件）；PG 真库矩阵（凭据缺失，"
                    + "见 p2-pg-compat.md 的 NOT RUN 登记）；调度器定时轮询（触发＝显式调用，容器面已实证）。\n");
            Files.writeString(EVIDENCE, sb.toString().replace("\r\n", "\n"), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("R3 boot 证据件写入失败：" + ex, ex);
        }
    }

    /** 时钟桥：与库面 {@code UTC_TIMESTAMP()} 同轴，租约与到期臂靠 SQL 相对拨动。 */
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

    /** 上下文撑位桩（形制同 R2 族，Mock 掉向量面三个重依赖）。 */
    @org.springframework.boot.test.context.TestConfiguration
    static class R3BootTestFixture {

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d74.knowledge.retrieval.service.SimilarityRetrievalService stubSimilarity() {
            return org.mockito.Mockito.mock(
                    com.zl.d74.knowledge.retrieval.service.SimilarityRetrievalService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d74.knowledge.vectorindex.service.VectorReconciliationService stubRecon() {
            return org.mockito.Mockito.mock(
                    com.zl.d74.knowledge.vectorindex.service.VectorReconciliationService.class);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.zl.d74.knowledge.vectorindex.service.DocumentVectorIndexService stubDocIndex() {
            return org.mockito.Mockito.mock(
                    com.zl.d74.knowledge.vectorindex.service.DocumentVectorIndexService.class);
        }
    }
}
