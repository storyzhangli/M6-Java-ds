package com.zl.d73.workflow.resume;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zl.d73.tool.audit.ToolCallLedger;
import com.zl.d73.workflow.mainline.MainlineClock;
import java.lang.reflect.Field;
import java.sql.SQLTimeoutException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * RR 族｜可恢复性与幂等的 R1 回归（D73-R1 任务书 P1-3）。
 *
 * <p><b>本族不是重跑 D72 的恢复测试</b>。D72 交付的 {@code ApprovalResumeReliabilityTest}／
 * {@code ExecutionRecoveryServiceTest} 已经把「认领让位、退避排期、终态枚举」证过一轮；
 * 本轮因 P0-3 在 {@link ResumeDispatcher} 上<b>新增了租户内派发重载</b>
 * （{@code dispatchDue(limit, operator, trustedTenantId)}），并且改动了三处取号轴
 * （{@code EquipmentChatService}／{@code ToolInvokeService}／{@code TicketApprovalController}），
 * 所以必须按任务书点名的六个场景<b>在改动后的基线上重证一次</b>，否则「改动没打挂恢复」
 * 只是推断。六臂＝重启恢复、重复事件、数据库超时、审批回写、工具重复响应、租户内扫描。</p>
 *
 * <p><b>夹具口径</b>：仓储是内存假件，但<b>逐条镜像在册 {@code MybatisResumeTaskRepository}
 * 的谓词</b>（认领 CAS 绑 {@code version}＋{@code attemptNo}＋态属 {PENDING,FAILED}＋
 * {@code attempt_no < max_attempts}；收口 CAS 绑 {@code version}＋{@code from} 态；
 * 到期集＝PENDING 或（FAILED 且 {@code next_attempt_at<=now}）；租约回收＝PROCESSING 且
 * {@code claimed_at<deadline}）。镜像而非简化，是为了让「假绿」无处藏：
 * 若假件放宽了谓词，六臂照样绿，那才是任务书 §13 说的自证陷阱。</p>
 *
 * <p><b>零库面副作用</b>：本族非 boot 臂，不连库、不建表、不清数据；
 * 真库面的恢复链路仍由 {@code ExecutionRecoveryBootTest}／{@code ApprovalResumeReliabilityBootTest}
 * 在 {@code D73_BOOT_RUN=true} 下覆盖（终轮全量里一并统计）。</p>
 *
 * @author 项目迭代（D73-R1：可观测性真实运行接入与安全整改）
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@DisplayName("RR 族｜重启恢复、重复事件、库超时、审批回写、工具重复响应与租户内扫描")
class RecoveryRegressionR1Test {

    private static final String TENANT_A = "two-fixture-d73-r1-rr-a";

    private static final String TENANT_B = "two-fixture-d73-r1-rr-b";

    private static final String OPERATOR = "two-fixture-d73-r1-rr-scheduler";

    private static final String APPROVER = "two-fixture-d73-r1-rr-approver";

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 26, 10, 0, 0);

    // ---------- RR-01 重启恢复 ----------

    @Test
    @Order(1)
    @DisplayName("RR-01 进程重启后仅凭库行复活：不重复推进已成功任务，且能接管遗留 PROCESSING")
    void restartResumesFromRowsOnly() {
        FakeTasks tasks = new FakeTasks();
        MutableClock clock = new MutableClock(T0);
        CounterExecution exec = new CounterExecution();
        exec.next = new ResumeExecution.ResumeRunResult(1, "WFS-continuation-0001", false);

        String draft = draft("a1");
        String approval = approval("a1");
        tasks.insertIfAbsent(newTask(TENANT_A, draft, approval, 3, clock.now()));

        // 首进程：正常收口成功
        ResumeDispatcher firstProcess = new ResumeDispatcher(tasks, exec, clock);
        ResumeDispatcher.ResumeDispatchResult first =
                firstProcess.dispatch(job(TENANT_A, draft, approval));
        assertTrue(first.resumed(), "首进程应完成恢复，实＝" + first.machineCode());
        assertEquals(1, exec.calls, "首进程恰好执行一次续链");

        // 模拟进程重启：新建派发器（内存态清零），任务键只能从库行重建
        ResumeDispatcher afterRestart = new ResumeDispatcher(tasks, exec, clock);
        ResumeDispatcher.ResumeDispatchResult replay =
                afterRestart.dispatch(job(TENANT_A, draft, approval));
        assertEquals(ResumeTaskStatus.SUCCEEDED, replay.status(), "重启后读到的是已收口行");
        assertEquals(ResumeDispatcher.REASON_ALREADY_SUCCEEDED, replay.reasonCode(),
                "已成功任务重复消费必须显形为不推进，禁再跑一次续链");
        assertEquals(1, exec.calls, "重启重放不得二次推进执行口");

        // 遗留 PROCESSING（认领后进程退出）：新进程先回收再接管
        String draft2 = draft("a2");
        String approval2 = approval("a2");
        tasks.insertIfAbsent(newTask(TENANT_A, draft2, approval2, 3, clock.now()));
        ResumeTaskRecord orphan = tasks.findByKey(key(TENANT_A, draft2, approval2));
        tasks.store.put(orphan.taskKey(), copy(orphan, ResumeTaskStatus.PROCESSING,
                orphan.version() + 1, orphan.attemptNo() + 1, null,
                T0.minusHours(1), null, orphan.lastErrorCode(), orphan.lastErrorSummary()));
        int reclaimed = afterRestart.reclaimStale();
        assertEquals(1, reclaimed, "过期租约应回置为可重试（候选＝实际，本假件无第三方争用）");
        ResumeDispatcher.ResumeDispatchResult taken =
                afterRestart.dispatch(job(TENANT_A, draft2, approval2));
        assertEquals(ResumeTaskStatus.SUCCEEDED, taken.status(),
                "回收后新进程必须能接管，实＝" + taken.machineCode());
        assertEquals(2, exec.calls, "接管轮再执行一次续链");
    }

    // ---------- RR-02 重复事件 ----------

    @Test
    @Order(2)
    @DisplayName("RR-02 同一事件重复投递：任务键唯一、派发只成一次、计数可对账")
    void duplicateEventsAreIdempotent() {
        FakeTasks tasks = new FakeTasks();
        MutableClock clock = new MutableClock(T0);
        CounterExecution exec = new CounterExecution();
        exec.next = new ResumeExecution.ResumeRunResult(1, "WFS-continuation-0002", false);
        ResumeDispatcher dispatcher = new ResumeDispatcher(tasks, exec, clock);

        String draft = draft("b1");
        String approval = approval("b1");
        ResumeTaskRecord row = newTask(TENANT_A, draft, approval, 3, clock.now());
        assertTrue(tasks.insertIfAbsent(row), "首次投递应建行");
        assertFalse(tasks.insertIfAbsent(row), "同键重复投递不得再建行");
        assertEquals(1, tasks.store.size(), "统计口径：本臂任务表行数（重复投递后仍为 1）");

        ResumeDispatcher.ResumeDispatchResult a = dispatcher.dispatch(job(TENANT_A, draft, approval));
        ResumeDispatcher.ResumeDispatchResult b = dispatcher.dispatch(job(TENANT_A, draft, approval));
        assertTrue(a.resumed(), "首个事件应完成恢复");
        assertEquals(ResumeDispatcher.REASON_ALREADY_SUCCEEDED, b.reasonCode(),
                "重复事件应显形为已收口，禁静默当成功");
        assertEquals(1, exec.calls, "重复事件合计只推进一次执行口");
        assertEquals(1L, tasks.countByTenantAndStatus(TENANT_A, ResumeTaskStatus.SUCCEEDED),
                "统计口径：成功态行数");
        assertEquals(0L, tasks.countByTenantAndStatus(TENANT_A, ResumeTaskStatus.PROCESSING),
                "统计口径：遗留 PROCESSING 行数（重复投递不得留悬空行）");
    }

    // ---------- RR-03 数据库超时 ----------

    @Test
    @Order(3)
    @DisplayName("RR-03 库超时按可重试收口：落 FAILED＋退避排期，到期后二次尝试成功")
    void databaseTimeoutIsRetried() {
        FakeTasks tasks = new FakeTasks();
        MutableClock clock = new MutableClock(T0);
        CounterExecution exec = new CounterExecution();
        ResumeDispatcher dispatcher = new ResumeDispatcher(tasks, exec, clock);

        String draft = draft("c1");
        String approval = approval("c1");
        tasks.insertIfAbsent(newTask(TENANT_A, draft, approval, 3, clock.now()));

        // 第一次：续链抛库超时（在册 ResumeTaskPolicy#kindOf 归为 RUNTIME_FAILURE＝可重试）
        exec.throwing = new ResumeExecution.ResumeExecutionException(
                ResumeFailureKind.RUNTIME_FAILURE, "RS_DB_TIMEOUT", "库操作超时（零原文）",
                new SQLTimeoutException("timeout"), 0);
        ResumeDispatcher.ResumeDispatchResult failed = dispatcher.dispatch(job(TENANT_A, draft, approval));
        assertEquals(ResumeTaskStatus.FAILED, failed.status(),
                "库超时必须落 FAILED 而非终态，实＝" + failed.machineCode());
        ResumeTaskRecord afterFail = tasks.findByKey(key(TENANT_A, draft, approval));
        assertNotNull(afterFail.nextAttemptAt(), "可重试收口必须留退避排期，否则任务永久悬空");
        assertTrue(afterFail.nextAttemptAt().isAfter(clock.now()),
                "退避排期应晚于当前时刻，实＝" + afterFail.nextAttemptAt());
        assertEquals("RS_DB_TIMEOUT", afterFail.lastErrorCode(), "失败原因码必须落账可审计");
        assertEquals(1, afterFail.attemptNo(), "统计口径：已试次数");

        // 到期前不得被捞起；到期后二次尝试成功
        List<ResumeTaskRecord> beforeDue = tasks.findDue(
                afterFail.nextAttemptAt().minusSeconds(1), 10);
        assertTrue(beforeDue.stream().noneMatch(r -> r.taskKey().equals(afterFail.taskKey())),
                "退避未到期不得进入到期集");
        exec.throwing = null;
        exec.next = new ResumeExecution.ResumeRunResult(1, "WFS-continuation-0003", false);
        // 推进到退避时刻（时钟由注入位给，禁在断言里取系统时间）
        clock.moveTo(afterFail.nextAttemptAt());
        List<ResumeTaskRecord> due = tasks.findDue(clock.now(), 10);
        assertTrue(due.stream().anyMatch(r -> r.taskKey().equals(afterFail.taskKey())),
                "到期集必须捞到该任务");
        assertEquals(1, dispatcher.dispatchDue(10, OPERATOR), "批量派发应收口成功 1 个");
        assertEquals(2, exec.calls, "统计口径：执行口调用次数（首轮失败＋重试成功）");
    }

    // ---------- RR-04 审批回写 ----------

    @Test
    @Order(4)
    @DisplayName("RR-04 恢复重试绝不回写审批事实：结构无审批依赖，行为零审批写")
    void retryNeverRewritesApprovalFacts() {
        FakeTasks tasks = new FakeTasks();
        MutableClock clock = new MutableClock(T0);
        CounterExecution exec = new CounterExecution();
        exec.next = new ResumeExecution.ResumeRunResult(1, "WFS-continuation-0004", false);
        ResumeDispatcher dispatcher = new ResumeDispatcher(tasks, exec, clock);

        String draft = draft("d1");
        String approval = approval("d1");
        tasks.insertIfAbsent(newTask(TENANT_A, draft, approval, 3, clock.now()));

        // 结构性证据：派发器的字段类型面不得出现任何审批写入口（在册 RT-11 同法，本轮复核）
        List<String> approvalTypedFields = new ArrayList<>();
        for (Field f : ResumeDispatcher.class.getDeclaredFields()) {
            String type = f.getType().getName();
            if (type.contains("Approval") && !type.contains("ResumeTask")) {
                approvalTypedFields.add(f.getName() + ":" + type);
            }
        }
        assertTrue(approvalTypedFields.isEmpty(),
                "派发器持有审批写入口＝重试可再落审批事实，实＝" + approvalTypedFields);

        // 行为性证据：同一任务被反复派发（成功＋重放），审批事实写次恒为 0
        for (int i = 0; i < 4; i++) {
            dispatcher.dispatch(job(TENANT_A, draft, approval));
        }
        assertEquals(1, exec.calls, "反复派发只推进一次续链");
        assertEquals(0, exec.approvalWrites, "重试路径的审批写入次数必须恒为 0");
        ResumeTaskRecord row = tasks.findByKey(key(TENANT_A, draft, approval));
        assertEquals(ResumeTaskStatus.SUCCEEDED, row.status());
        assertEquals(2, row.version(), "统计口径：版本前移次数（认领＋收口各一次，四派发不多推）");
    }

    // ---------- RR-05 工具重复响应 ----------

    @Test
    @Order(5)
    @DisplayName("RR-05 工具重复响应（幂等重放）：状态轴零写、显形 RS_AXIS_REPLAYED、不判失败")
    void duplicateToolResponseIsReplayNotFailure() {
        FakeTasks tasks = new FakeTasks();
        MutableClock clock = new MutableClock(T0);
        CounterExecution exec = new CounterExecution();
        // 幂等重放口径（在册断言）：idempotentReplay=true 时 stateAxisWrites 必须为 0
        exec.next = new ResumeExecution.ResumeRunResult(0, "WFS-continuation-0005", true);
        ResumeDispatcher dispatcher = new ResumeDispatcher(tasks, exec, clock);

        String draft = draft("e1");
        String approval = approval("e1");
        tasks.insertIfAbsent(newTask(TENANT_A, draft, approval, 3, clock.now()));
        ResumeDispatcher.ResumeDispatchResult replay = dispatcher.dispatch(job(TENANT_A, draft, approval));

        assertEquals(ResumeTaskStatus.SUCCEEDED, replay.status(),
                "重放不是失败：应正常收口，实＝" + replay.machineCode());
        assertEquals("RS_AXIS_REPLAYED", replay.reasonCode(),
                "重放必须显形为轴未推进，禁与真推进混成一格");
        assertEquals(0, replay.stateAxisWrites(), "统计口径：状态轴生效推进次数（重放应为 0）");
        assertTrue(replay.resumed(), "重放仍产出续链 run 标识，供轨迹对账");

        // 重放后再来一次同键投递：不得凭空多出一行
        assertFalse(tasks.insertIfAbsent(newTask(TENANT_A, draft, approval, 3, clock.now())),
                "同键重放不得二次建行");
        assertEquals(1L, tasks.countByTenantAndStatus(TENANT_A, ResumeTaskStatus.SUCCEEDED),
                "统计口径：成功态行数");
    }

    // ---------- RR-06 租户内扫描（P0-3 新增重载的行为面） ----------

    @Test
    @Order(6)
    @DisplayName("RR-06 租户内派发：异租户到期行不认领、不改态、不计数")
    void tenantScopedDispatchSkipsForeignRows() {
        FakeTasks tasks = new FakeTasks();
        MutableClock clock = new MutableClock(T0);
        CounterExecution exec = new CounterExecution();
        exec.next = new ResumeExecution.ResumeRunResult(1, "WFS-continuation-0006", false);
        ResumeDispatcher dispatcher = new ResumeDispatcher(tasks, exec, clock);

        tasks.insertIfAbsent(newTask(TENANT_A, draft("f1"), approval("f1"), 3, clock.now()));
        tasks.insertIfAbsent(newTask(TENANT_B, draft("f2"), approval("f2"), 3, clock.now()));
        ResumeTaskRecord foreignBefore = tasks.findByKey(key(TENANT_B, draft("f2"), approval("f2")));

        assertEquals(1, dispatcher.dispatchDue(10, OPERATOR, TENANT_A),
                "租户内派发只应收口本租户的 1 个到期任务");
        ResumeTaskRecord foreignAfter = tasks.findByKey(key(TENANT_B, draft("f2"), approval("f2")));
        assertEquals(ResumeTaskStatus.PENDING, foreignAfter.status(),
                "异租户行必须仍是 PENDING（未认领、未改态）");
        assertEquals(foreignBefore.version(), foreignAfter.version(),
                "异租户行的版本不得被跨租户扫描前移");
        assertEquals(foreignBefore.claimedAt(), foreignAfter.claimedAt(),
                "异租户行不得被写上他租户的认领时刻");
        assertEquals(1, exec.calls, "统计口径：执行口调用次数（只跑本租户一次）");

        // 对照：不带租户的两参重载会扫到两租户——这正是本轮把租户收敛落在派发侧的原因
        int bothTenants = dispatcher.dispatchDue(10, OPERATOR);
        assertEquals(1, bothTenants, "剩余到期行（B 租户）在无租户谓词口径下被扫到并收口");
        assertEquals(ResumeTaskStatus.SUCCEEDED,
                tasks.findByKey(key(TENANT_B, draft("f2"), approval("f2"))).status(),
                "对照成立：同一行只在无租户收敛口径下才被他租户扫描推进");
        assertEquals(2, exec.calls, "统计口径：两次批量派合计执行口调用");

        // 可信租户缺失即拒（禁匿名扫描，与查询侧同一 fail-closed 口径）
        assertThrowsIllegal(() -> dispatcher.dispatchDue(10, OPERATOR, null));
        assertThrowsIllegal(() -> dispatcher.dispatchDue(10, OPERATOR, "  "));
        assertThrowsIllegal(() -> dispatcher.dispatchDue(0, OPERATOR, TENANT_A));
        assertThrowsIllegal(() -> dispatcher.dispatchDue(10, " ", TENANT_A));
    }

    // ---------- 夹具 ----------

    /** 形制闸：draftId＝{@code DR-}＋32 hex；runId＝{@code WFS-}＋32 hex（在册 {@code *_PATTERN}）。 */
    private static String idOf(String prefix, String seed) {
        return prefix + ToolCallLedger.sha256Hex(seed).substring(0, 32);
    }

    private static String draft(String seed) {
        return idOf("DR-", seed);
    }

    private static String approval(String seed) {
        return idOf("AP-", seed);
    }

    private static String run(String seed) {
        return idOf("WFS-", seed);
    }

    private static String key(String tenant, String draftId, String approvalId) {
        return ResumeTaskPolicy.taskKeyOf(tenant, draftId, approvalId);
    }

    private static ResumeJob job(String tenant, String draftId, String approvalId) {
        return new ResumeJob(tenant, APPROVER, draftId, run("paused-" + draftId),
                run("resume-" + draftId), "two-fixture-d73-r1-rr-session", approvalId,
                "rr-trace-" + draftId);
    }

    private static ResumeTaskRecord newTask(String tenant, String draftId, String approvalId,
                                            int maxAttempts, LocalDateTime at) {
        return new ResumeTaskRecord(key(tenant, draftId, approvalId), tenant, approvalId, draftId,
                run("paused-" + draftId), run("resume-" + draftId),
                "two-fixture-d73-r1-rr-session", ResumeTaskStatus.PENDING, 0, maxAttempts, 0,
                null, null, null, "", "", "rr-trace-" + draftId, at, at);
    }

    private static ResumeTaskRecord copy(ResumeTaskRecord r, ResumeTaskStatus status, int version,
                                         int attemptNo, LocalDateTime nextAttemptAt,
                                         LocalDateTime claimedAt, LocalDateTime finishedAt,
                                         String errorCode, String errorSummary) {
        return new ResumeTaskRecord(r.taskKey(), r.tenantId(), r.approvalId(), r.draftId(),
                r.pausedRunId(), r.resumeRunId(), r.sessionId(), status, attemptNo,
                r.maxAttempts(), version, nextAttemptAt, claimedAt, finishedAt, errorCode,
                errorSummary, r.traceId(), r.createdAt(), claimedAt == null ? r.updatedAt() : claimedAt);
    }

    private static void assertThrowsIllegal(Runnable action) {
        boolean thrown = false;
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            thrown = e.getMessage() != null && e.getMessage().startsWith("RS_REJECT_");
        }
        assertTrue(thrown, "应抛带在册机读前缀 RS_REJECT_ 的非法参数异常");
    }

    /** 可推进的注入时钟（本族禁取系统时钟，退避排期必须可判）。 */
    private static final class MutableClock implements MainlineClock {
        private LocalDateTime now;
        private long nanos;

        private MutableClock(LocalDateTime start) {
            this.now = start;
            this.nanos = 0L;
        }

        private void moveTo(LocalDateTime at) {
            this.now = at;
        }

        @Override
        public LocalDateTime now() {
            return now;
        }

        @Override
        public long nanoTime() {
            // 单调读数每次前进 1 秒：耗时口径在本族不参与判定，只满足接口契约
            nanos += 1_000_000_000L;
            return nanos;
        }
    }

    /** 执行口假件：计数续链调用与（不存在的）审批写次。 */
    private static final class CounterExecution implements ResumeExecution {
        private int calls;
        private int approvalWrites;
        private ResumeRunResult next;
        private RuntimeException throwing;

        @Override
        public ResumeRunResult run(ResumeJob job) {
            calls++;
            if (throwing != null) {
                throw throwing;
            }
            return next;
        }
    }

    /**
     * 任务表内存假件：逐条镜像 {@code MybatisResumeTaskRepository} 的 CAS 与扫描谓词。
     *
     * <p>镜像点（缺一项即可能造出假绿）：认领绑 {@code version}＋{@code attemptNo}＋态属
     * {PENDING,FAILED}＋{@code attempt_no<max_attempts} 且 {@code attempt_no/version} 同增；
     * 收口绑 {@code version}＋{@code from} 态并 {@code version+1}、终态落 {@code finished_at}；
     * 到期集＝PENDING ∪（FAILED 且 {@code next_attempt_at<=now}）；租约回收只挑
     * PROCESSING 且 {@code claimed_at<deadline} 且逐行走收口 CAS。</p>
     */
    private static final class FakeTasks implements ResumeTaskRepository {
        private final Map<String, ResumeTaskRecord> store = new LinkedHashMap<>();

        @Override
        public boolean insertIfAbsent(ResumeTaskRecord task) {
            return store.putIfAbsent(task.taskKey(), task) == null;
        }

        @Override
        public ResumeTaskRecord findByKey(String taskKey) {
            return store.get(taskKey);
        }

        @Override
        public List<ResumeTaskRecord> findByDraft(String tenantId, String draftId) {
            List<ResumeTaskRecord> out = new ArrayList<>();
            for (ResumeTaskRecord r : store.values()) {
                if (r.tenantId().equals(tenantId) && r.draftId().equals(draftId)) {
                    out.add(r);
                }
            }
            return out;
        }

        @Override
        public boolean claim(String taskKey, int expectedVersion, int expectedAttemptNo,
                             LocalDateTime claimedAt) {
            ResumeTaskRecord r = store.get(taskKey);
            if (r == null || r.version() != expectedVersion || r.attemptNo() != expectedAttemptNo) {
                return false;
            }
            if (r.status() != ResumeTaskStatus.PENDING && r.status() != ResumeTaskStatus.FAILED) {
                return false;
            }
            if (r.attemptNo() >= r.maxAttempts()) {
                return false;
            }
            store.put(taskKey, new ResumeTaskRecord(r.taskKey(), r.tenantId(), r.approvalId(),
                    r.draftId(), r.pausedRunId(), r.resumeRunId(), r.sessionId(),
                    ResumeTaskStatus.PROCESSING, r.attemptNo() + 1, r.maxAttempts(),
                    r.version() + 1, null, claimedAt, r.finishedAt(), r.lastErrorCode(),
                    r.lastErrorSummary(), r.traceId(), r.createdAt(), claimedAt));
            return true;
        }

        @Override
        public boolean transition(String taskKey, ResumeTaskStatus from, ResumeTaskStatus to,
                                  int expectedVersion, LocalDateTime at,
                                  LocalDateTime nextAttemptAt, String errorCode,
                                  String errorSummary) {
            ResumeTaskRecord r = store.get(taskKey);
            if (r == null || r.version() != expectedVersion || r.status() != from) {
                return false;
            }
            boolean terminal = to.terminal();
            store.put(taskKey, new ResumeTaskRecord(r.taskKey(), r.tenantId(), r.approvalId(),
                    r.draftId(), r.pausedRunId(), r.resumeRunId(), r.sessionId(), to,
                    r.attemptNo(), r.maxAttempts(), r.version() + 1, nextAttemptAt,
                    r.claimedAt(), terminal ? at : null,
                    errorCode == null ? "" : errorCode, errorSummary == null ? "" : errorSummary,
                    r.traceId(), r.createdAt(), at));
            return true;
        }

        @Override
        public int reclaimStale(LocalDateTime leaseDeadline, LocalDateTime at, String errorCode,
                                String errorSummary, int limit) {
            List<ResumeTaskRecord> stale = new ArrayList<>();
            for (ResumeTaskRecord r : store.values()) {
                if (r.status() == ResumeTaskStatus.PROCESSING && r.claimedAt() != null
                        && r.claimedAt().isBefore(leaseDeadline)) {
                    stale.add(r);
                    if (stale.size() >= limit) {
                        break;
                    }
                }
            }
            int moved = 0;
            for (ResumeTaskRecord r : stale) {
                if (transition(r.taskKey(), ResumeTaskStatus.PROCESSING, ResumeTaskStatus.FAILED,
                        r.version(), at, ResumeTaskPolicy.reclaimNextAttemptAt(at), errorCode,
                        errorSummary)) {
                    moved++;
                }
            }
            return moved;
        }

        @Override
        public List<ResumeTaskRecord> findDue(LocalDateTime now, int limit) {
            // 镜像在册实现的入参闸（MybatisResumeTaskRepository#findDue）：时钟必由注入、批量 1..1000
            if (now == null) {
                throw new IllegalArgumentException("RS_REJECT_TIME_NULL: 扫描时刻必由时钟注入");
            }
            if (limit < 1 || limit > 1_000) {
                throw new IllegalArgumentException("RS_REJECT_LIMIT_RANGE: 取件批量应属 1..1000（实测="
                        + limit + "）");
            }
            List<ResumeTaskRecord> out = new ArrayList<>();
            for (ResumeTaskRecord r : store.values()) {
                boolean due = r.status() == ResumeTaskStatus.PENDING
                        || (r.status() == ResumeTaskStatus.FAILED && r.nextAttemptAt() != null
                        && !r.nextAttemptAt().isAfter(now));
                if (due) {
                    out.add(r);
                    if (out.size() >= limit) {
                        break;
                    }
                }
            }
            return out;
        }

        @Override
        public long countByTenantAndStatus(String tenantId, ResumeTaskStatus status) {
            long n = 0L;
            for (ResumeTaskRecord r : store.values()) {
                if (r.tenantId().equals(tenantId) && r.status() == status) {
                    n++;
                }
            }
            return n;
        }
    }
}
