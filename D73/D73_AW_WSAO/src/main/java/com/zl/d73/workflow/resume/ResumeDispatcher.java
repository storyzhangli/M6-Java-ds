package com.zl.d73.workflow.resume;

import com.zl.d73.workflow.mainline.MainlineClock;
import com.zl.d73.workflow.resume.ResumeFailureKind;
import com.zl.d73.workflow.resume.ResumeTaskPolicy;
import com.zl.d73.workflow.resume.ResumeTaskRecord;
import com.zl.d73.workflow.resume.ResumeTaskStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 恢复任务派发器（P1-02 的「可查询、可重试、可审计」与 P1-03 的「异常统一收口」落点）。
 *
 * <p><b>本件绝不调用审批写入口</b>——这是 P1-02 第 9 条（重试恢复任务不得重复执行审批写入）
 * 的结构性保证，而不是靠约定：本件的依赖里根本没有 {@code TicketApprovalService}，
 * 重试无论发生多少次，都不可能再落一行审批记录（由 {@code RT-11} 反射扫描断言）。</p>
 *
 * <p><b>认领即让位</b>：一切推进先过 {@code claim} CAS（{@code version}＋{@code status}＋
 * {@code attempt_no < max_attempts}）。判负者<b>直接返回</b>，不重试、不补偿——
 * 「两个并发审批请求最多一个成功推进」在库面上由此成立（P1-01 第 9 条）。</p>
 *
 * <p><b>收口三分</b>（P1-03 第 3 条）：成功→{@code SUCCEEDED}；可重试失败且未达上限→
 * {@code FAILED}＋退避排期；不可重试（业务拒绝／状态冲突）或已达上限→{@code TERMINAL}（人工）。
 * 三种收口都留 {@code last_error_code}，故审计可对账，不存在「静默失败」。</p>
 *
 * <p><b>身份口径</b>：重试作业的触发身份由调度方<b>自带</b>（{@code operatorUserId}），
 * 不复用当初的审批人——否则「谁触发了这次恢复」在审计上等于伪造（见 {@link ResumeJob} 类注）。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
public final class ResumeDispatcher {

    private static final Logger LOG = LoggerFactory.getLogger(ResumeDispatcher.class);

    /** 租约回收的默认批量（防一次扫描把整表拖出，逐行 CAS 故批量即上限）。 */
    public static final int RECLAIM_LIMIT = 50;

    /** 缺失任务行的显形码（禁静默当成功，也禁凭空建行）。 */
    public static final String REASON_TASK_MISSING = "RS_TASK_MISSING";

    /** 认领被抢先的显形码（并发让位，非失败）。 */
    public static final String REASON_CLAIM_LOST = "RS_CLAIM_LOST";

    /** 任务已成功的显形码（重复消费不重复推进）。 */
    public static final String REASON_ALREADY_SUCCEEDED = "RS_ALREADY_SUCCEEDED";

    /** 任务已转人工的显形码（禁自动复活）。 */
    public static final String REASON_ALREADY_TERMINAL = "RS_ALREADY_TERMINAL";

    private final ResumeTaskRepository tasks;
    private final ResumeExecution execution;
    private final MainlineClock clock;

    public ResumeDispatcher(ResumeTaskRepository tasks, ResumeExecution execution,
                            MainlineClock clock) {
        if (tasks == null || execution == null || clock == null) {
            throw new IllegalArgumentException("RS_REJECT_NULL: 任务仓储、执行口与时钟三者不可为 null");
        }
        this.tasks = tasks;
        this.execution = execution;
        this.clock = clock;
    }

    /**
     * 派发一次恢复（审批提交后同线程的首次尝试，以及任何一次重试都走这里）。
     *
     * @param job 恢复作业（可由任务行重建）
     * @return 收口结果（含认领后的态、已试次数、状态轴写次与显形原因码）
     */
    public ResumeDispatchResult dispatch(ResumeJob job) {
        if (job == null) {
            throw new IllegalArgumentException("RS_REJECT_NULL: 派发作业不可为 null");
        }
        String taskKey = ResumeTaskPolicy.taskKeyOf(job.tenantId(), job.draftId(), job.approvalId());
        ResumeTaskRecord task = tasks.findByKey(taskKey);
        if (task == null) {
            LOG.warn("恢复任务行缺失，禁凭空推进：code={}，taskKey={}", REASON_TASK_MISSING, taskKey);
            return ResumeDispatchResult.of(taskKey, null, 0, 0, "", REASON_TASK_MISSING, false);
        }
        if (!task.tenantId().equals(job.tenantId()) || !task.draftId().equals(job.draftId())) {
            // 跨租户／跨草稿的键碰撞或调用方越界：既不推进也不改态，显形即返（T15）。
            LOG.warn("恢复任务与作业轴不符，拒派发：code=RS_REJECT_TENANT_MISMATCH，taskKey={}", taskKey);
            return ResumeDispatchResult.of(taskKey, task.status(), task.attemptNo(), 0, "",
                    "RS_REJECT_TENANT_MISMATCH", false);
        }
        if (task.status() == ResumeTaskStatus.SUCCEEDED) {
            return ResumeDispatchResult.of(taskKey, task.status(), task.attemptNo(), 0,
                    "", REASON_ALREADY_SUCCEEDED, false);
        }
        if (task.status() == ResumeTaskStatus.TERMINAL) {
            return ResumeDispatchResult.of(taskKey, task.status(), task.attemptNo(), 0,
                    "", REASON_ALREADY_TERMINAL, false);
        }
        LocalDateTime claimedAt = clock.now();
        if (!tasks.claim(taskKey, task.version(), task.attemptNo(), claimedAt)) {
            return ResumeDispatchResult.of(taskKey, task.status(), task.attemptNo(), 0, "",
                    REASON_CLAIM_LOST, false);
        }
        int attemptNo = task.attemptNo() + 1;
        int version = task.version() + 1;
        ResumeExecution.ResumeRunResult run;
        try {
            run = execution.run(job);
        } catch (ResumeExecution.ResumeExecutionException typed) {
            return closeFailed(taskKey, version, attemptNo, task.maxAttempts(), typed.kind(),
                    typed.safeCode(), typed.safeSummary(), typed.axisWrites());
        } catch (RuntimeException raw) {
            ResumeFailureKind kind = ResumeTaskPolicy.kindOf(raw);
            return closeFailed(taskKey, version, attemptNo, task.maxAttempts(), kind,
                    ResumeTaskPolicy.codeOf(raw), ResumeTaskPolicy.summaryOf(kind, raw), 0);
        }
        LocalDateTime done = clock.now();
        boolean closed = tasks.transition(taskKey, ResumeTaskStatus.PROCESSING,
                ResumeTaskStatus.SUCCEEDED, version, done, null, "", "");
        if (!closed) {
            // 认领后本行只可能被我方改写；判负说明库面出现第三方推进，必须显形而非当成成功。
            LOG.error("恢复已成功但收口 CAS 判负（库面出现第三方推进）：code=RS_CAS_LOST_ON_CLOSE，"
                    + "taskKey={}", taskKey);
            return ResumeDispatchResult.of(taskKey, ResumeTaskStatus.PROCESSING, attemptNo,
                    run.stateAxisWrites(), run.continuationRunId(), "RS_CAS_LOST_ON_CLOSE", true);
        }
        return ResumeDispatchResult.of(taskKey, ResumeTaskStatus.SUCCEEDED, attemptNo,
                run.stateAxisWrites(), run.continuationRunId(),
                run.idempotentReplay() ? "RS_AXIS_REPLAYED" : "", true);
    }

    /**
     * 批量派发到期任务（重试入口）。
     *
     * @param limit          单次批量上限（1..{@link #RECLAIM_LIMIT}）
     * @param operatorUserId 调度方身份（人工或调度器主体，禁复用审批人）
     * @return 实际收口为 {@code SUCCEEDED} 的任务数
     */
    public int dispatchDue(int limit, String operatorUserId) {
        if (limit < 1 || limit > RECLAIM_LIMIT) {
            throw new IllegalArgumentException("RS_REJECT_LIMIT_RANGE: 批量应属 1.." + RECLAIM_LIMIT
                    + "（实测=" + limit + "）");
        }
        if (operatorUserId == null || operatorUserId.isBlank()) {
            throw new IllegalArgumentException("RS_REJECT_IDENTITY_BLANK: 重试必须带调度方身份");
        }
        List<ResumeTaskRecord> due = tasks.findDue(clock.now(), limit);
        int succeeded = 0;
        for (ResumeTaskRecord task : due) {
            ResumeDispatchResult result = dispatch(jobOf(task, operatorUserId));
            if (result.status() == ResumeTaskStatus.SUCCEEDED) {
                succeeded++;
            }
        }
        if (!due.isEmpty()) {
            LOG.info("恢复任务到期批量={} 收口成功={}（其余为让位／再失败／转人工）", due.size(), succeeded);
        }
        return succeeded;
    }

    /**
     * 租户内批量派发（R1／P0-3 新增重载，任务书"后台恢复扫描按租户"）。
     *
     * <p><b>为什么不改端口加租户谓词</b>：{@code ResumeTaskRepository} 与 D65 冻结端口同形制，
     * 其谓词面被 {@code ApprovalResumeReliabilityTest.FakeTasks}（四条谓词逐条镜像）与
     * {@code ApprovalResumeDeliverablesTest} 的形制对账断言共同锁住，加一法即同时破两处契约。
     * 故本代把租户边界落在<b>派发侧</b>：{@code findDue} 取回的行按
     * {@code task.tenantId()} 与可信租户逐行比对，异租户行<b>不入派发、不改状态、不认领</b>，
     * 只累计并 WARN。库面无 {@code tenant_id} 谓词的 {@code reclaimStale} 仍属跨租户写，
     * 已登记为待授权项（见交付物"已知边界"）。</p>
     *
     * @param trustedTenantId 服务端可信租户（空值即拒，禁匿名扫描）
     * @return 收口成功的任务数（跨租户让位数另由日志给出，不计入）
     */
    public int dispatchDue(int limit, String operatorUserId, String trustedTenantId) {
        if (trustedTenantId == null || trustedTenantId.isBlank()) {
            throw new IllegalArgumentException("RS_REJECT_IDENTITY_BLANK: 租户内派发必须带可信租户");
        }
        /* 与两参重载同一身份闸：调度方身份缺失即拒——租户收敛只解决"能扫谁的行"，
           不解决"谁来扫"。审计轴上出现空操作者的恢复推进，等同于伪造触发身份（P1-03 第 4 条）。 */
        if (operatorUserId == null || operatorUserId.isBlank()) {
            throw new IllegalArgumentException("RS_REJECT_IDENTITY_BLANK: 重试必须带调度方身份");
        }
        if (limit < 1 || limit > RECLAIM_LIMIT) {
            throw new IllegalArgumentException("RS_REJECT_LIMIT_RANGE: 批量应属 1.." + RECLAIM_LIMIT
                    + "（实测=" + limit + "）");
        }
        List<ResumeTaskRecord> due = tasks.findDue(clock.now(), limit);
        int foreign = 0;
        int succeeded = 0;
        for (ResumeTaskRecord task : due) {
            if (!trustedTenantId.equals(task.tenantId())) {
                foreign++;
                continue;
            }
            ResumeDispatchResult result = dispatch(jobOf(task, operatorUserId));
            if (result.status() == ResumeTaskStatus.SUCCEEDED) {
                succeeded++;
            }
        }
        if (foreign > 0) {
            LOG.warn("到期批量扫描按租户收敛：可信租户={} 跳过异租户行={}（未认领、未改态）",
                    trustedTenantId, foreign);
        }
        if (!due.isEmpty()) {
            LOG.info("租户内恢复派发：候选={} 收口成功={} 异租户跳过={}", due.size(), succeeded, foreign);
        }
        return succeeded;
    }

    /**
     * 回收「认领后进程退出」留下的 PROCESSING 行（P1-02 重点场景第 3 条）。
     *
     * @return 实际回置为 FAILED 的行数（候选≠成功，逐行 CAS）
     */
    public int reclaimStale() {
        LocalDateTime now = clock.now();
        LocalDateTime leaseDeadline = now.minusNanos(
                java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(ResumeTaskPolicy.CLAIM_LEASE_MILLIS));
        return tasks.reclaimStale(leaseDeadline, now, "RS_RESUME_LEASE_EXPIRED",
                ResumeTaskPolicy.summaryOf(ResumeFailureKind.RUNTIME_FAILURE, null), RECLAIM_LIMIT);
    }

    /** 由任务行重建作业（重试路径的唯一作业来源，禁从内存缓存复活——那会让重启后不可重试）。 */
    public static ResumeJob jobOf(ResumeTaskRecord task, String operatorUserId) {
        return new ResumeJob(task.tenantId(), operatorUserId, task.draftId(), task.pausedRunId(),
                task.resumeRunId(), task.sessionId(), task.approvalId(), task.traceId());
    }

    private ResumeDispatchResult closeFailed(String taskKey, int version, int attemptNo,
                                             int maxAttempts, ResumeFailureKind kind, String code,
                                             String summary, int axisWrites) {
        LocalDateTime at = clock.now();
        boolean exhausted = ResumeTaskPolicy.exhausted(attemptNo, maxAttempts)
                || ResumeTaskPolicy.dispositionOf(kind) == ResumeTaskPolicy.Action.TERMINATE;
        ResumeTaskStatus target = exhausted ? ResumeTaskStatus.TERMINAL : ResumeTaskStatus.FAILED;
        LocalDateTime next = exhausted ? null : ResumeTaskPolicy.nextAttemptAt(at, attemptNo);
        boolean moved = tasks.transition(taskKey, ResumeTaskStatus.PROCESSING, target, version, at,
                next, code, summary);
        if (!moved) {
            LOG.error("恢复失败收口 CAS 判负：code={}，taskKey={}，目标态={}，已发生轴写={}",
                    "RS_CAS_LOST_ON_CLOSE", taskKey, target.name(), axisWrites);
            return ResumeDispatchResult.of(taskKey, ResumeTaskStatus.PROCESSING, attemptNo, axisWrites,
                    "", "RS_CAS_LOST_ON_CLOSE", true);
        }
        LOG.warn("恢复作业收口：态={}，分类={}，已试={}/{}，原因码={}（审批事实不回滚）",
                target.name(), kind.name(), attemptNo, maxAttempts, code);
        return ResumeDispatchResult.of(taskKey, target, attemptNo, axisWrites, "", code, true);
    }

    /**
     * 一次派发的结果（DTO，只读）。
     *
     * @param taskKey           任务键
     * @param status            收口后的任务态；{@code null}＝未取得任务行（配合 {@link #reasonCode()}）
     * @param attemptNo         认领后的已试次数（未认领时为行内原值）
     * @param stateAxisWrites   关联状态轴生效推进次数（0／1／2）
     * @param continuationRunId 续链产出的执行标识（空串＝未产出）
     * @param reasonCode        显形原因码（空串＝正常收口）
     * @param claimed           本次是否成功认领（{@code false}＝让位或前置拒绝）
     * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
     */
    public record ResumeDispatchResult(String taskKey, ResumeTaskStatus status, int attemptNo,
                                       int stateAxisWrites, String continuationRunId,
                                       String reasonCode, boolean claimed) {

        /** 轴位数（结构测试现算对账）。 */
        public static final int AXIS_WIDTH = 7;

        public ResumeDispatchResult {
            reasonCode = reasonCode == null ? "" : reasonCode;
            continuationRunId = continuationRunId == null ? "" : continuationRunId;
            if (status == null && reasonCode.isEmpty()) {
                throw new IllegalArgumentException("RS_REJECT_RESULT_FORM: 无任务行必须带显形原因码");
            }
            if (status != null && status.terminal() && status != ResumeTaskStatus.SUCCEEDED
                    && reasonCode.isEmpty()) {
                throw new IllegalArgumentException("RS_REJECT_TERMINAL_NOREASON: 转人工收口必须留原因码");
            }
        }

        /** 本次派发是否真的把恢复做完了。 */
        public boolean resumed() {
            return status == ResumeTaskStatus.SUCCEEDED && !continuationRunId.isEmpty();
        }

        static ResumeDispatchResult of(String taskKey, ResumeTaskStatus status, int attemptNo,
                                       int writes, String continuationRunId, String reasonCode,
                                       boolean claimed) {
            return new ResumeDispatchResult(taskKey, status, attemptNo, writes, continuationRunId,
                    reasonCode, claimed);
        }

        /** 机读串（零原文）。 */
        public String machineCode() {
            return "RS-OUT|" + (status == null ? "-" : status.name()) + "|try=" + attemptNo
                    + "|writes=" + stateAxisWrites + "|claimed=" + claimed
                    + "|reason=" + (reasonCode.isEmpty() ? "-" : reasonCode);
        }
    }
}
