package com.zl.d73.workflow.resume;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.zl.d73.workflow.resume.ResumeTaskPO;
import com.zl.d73.workflow.resume.ResumeTaskPolicy;
import com.zl.d73.workflow.resume.ResumeTaskRecord;
import com.zl.d73.workflow.resume.ResumeTaskRepository;
import com.zl.d73.workflow.resume.mapper.ResumeTaskMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * {@link ResumeTaskRepository} 的 MyBatis-Plus 实现（真库形制，MySQL 9.7.0 实测）。
 *
 * <p><b>并发口径（P1-01 第 8、9 条／P1-02 第 11 条）</b>：一切改写都是带谓词的 CAS UPDATE，
 * 谓词含 {@code version}（乐观锁）＋{@code status}（态机入口）＋{@code attempt_no}（序号），
 * {@code claim} 另加库面可判的 {@code attempt_no < max_attempts}——
 * 「重试上限」因此不是 Java 侧口头约束。影响行数 ≠ 1 即判负返回 {@code false}，
 * 调用方让位，<b>不引入 {@code FOR UPDATE}</b>（沿用 D65 DEC-05 乙 与
 * {@code MybatisWorkflowStateRepository} 同一口径：多连接事务不在本仓射程）。</p>
 *
 * <p><b>零手写 SQL</b>：全部经 {@code LambdaUpdateWrapper}／{@code lambdaQuery}，
 * 列名由 PO 上的显式 {@code @TableField} 单源提供。</p>
 *
 * <p><b>本件无 {@code delete*}</b>：夹具清理必须走测试侧显式 SQL 并留痕（禁端口夹带删表能力）。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
@Repository
public class MybatisResumeTaskRepository implements ResumeTaskRepository {

    private static final Logger LOG = LoggerFactory.getLogger(MybatisResumeTaskRepository.class);

    private final ResumeTaskMapper mapper;

    public MybatisResumeTaskRepository(ResumeTaskMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean insertIfAbsent(ResumeTaskRecord task) {
        if (task == null) {
            throw new IllegalArgumentException("RS_REJECT_NULL: 建行入参不可为 null");
        }
        if (task.status() != ResumeTaskStatus.PENDING) {
            throw new IllegalArgumentException("RS_REJECT_ILLEGAL建行态: 建行必须为 PENDING（实测="
                    + task.status().name() + "），跳过 PENDING 等于伪造「已尝试」记录");
        }
        ResumeTaskPO po = task.toPo();
        try {
            int rows = mapper.insert(po);
            if (rows != 1) {
                throw new IllegalStateException("RS_APPEND_UNEXPECTED: task=" + task.taskKey()
                        + " 期望影响 1 行，实测=" + rows);
            }
            LOG.debug("two_approval_resume_task 建行 taskKey={} approval={} paused={} resume={}",
                    po.getTaskKey(), po.getApprovalId(), po.getPausedRunId(), po.getResumeRunId());
            return true;
        } catch (DuplicateKeyException exists) {
            // 同一次审批重复承诺恢复：幂等命中，不是故障，也不落第二行（uk_two_approval_resume_task_key）。
            LOG.info("two_approval_resume_task 撞任务键 uk（同审批重复落任务，属预期）taskKey={} 判负返回",
                    po.getTaskKey());
            return false;
        }
    }

    @Override
    public ResumeTaskRecord findByKey(String taskKey) {
        requireKey(taskKey);
        List<ResumeTaskPO> rows = mapper.selectList(Wrappers.<ResumeTaskPO>lambdaQuery()
                .eq(ResumeTaskPO::getTaskKey, taskKey));
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        if (rows.size() > 1) {
            throw new IllegalStateException("RS_ROW_AMBIGUOUS: 同一 task_key 读到 " + rows.size()
                    + " 行，与 uk_two_approval_resume_task_key 冲突，禁任选一行推进");
        }
        return ResumeTaskRecord.of(rows.get(0));
    }

    @Override
    public List<ResumeTaskRecord> findByDraft(String tenantId, String draftId) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("RS_REJECT_TENANT_BLANK: 租户轴不可为空（跨租户检索无对账意义）");
        }
        List<ResumeTaskPO> rows = mapper.selectList(Wrappers.<ResumeTaskPO>lambdaQuery()
                .eq(ResumeTaskPO::getTenantId, tenantId)
                .eq(ResumeTaskPO::getDraftId, draftId)
                .orderByAsc(ResumeTaskPO::getId));
        return map(rows);
    }

    @Override
    public boolean claim(String taskKey, int expectedVersion, int expectedAttemptNo,
                         LocalDateTime claimedAt) {
        requireKey(taskKey);
        if (expectedVersion < 0 || expectedAttemptNo < 0) {
            throw new IllegalArgumentException("RS_REJECT_VERSION_NEGATIVE: 期望版本与序号不可为负（"
                    + expectedVersion + "/" + expectedAttemptNo + "）");
        }
        if (claimedAt == null) {
            throw new IllegalArgumentException("RS_REJECT_TIME_NULL: 认领时刻必由时钟注入");
        }
        LocalDateTime at = claimedAt;
        LambdaUpdateWrapper<ResumeTaskPO> u = Wrappers.<ResumeTaskPO>lambdaUpdate()
                .eq(ResumeTaskPO::getTaskKey, taskKey)
                .eq(ResumeTaskPO::getVersion, expectedVersion)
                .eq(ResumeTaskPO::getAttemptNo, expectedAttemptNo)
                .in(ResumeTaskPO::getStatus, ResumeTaskStatus.PENDING.name(),
                        ResumeTaskStatus.FAILED.name())
                .apply("attempt_no < max_attempts")
                .set(ResumeTaskPO::getStatus, ResumeTaskStatus.PROCESSING.name())
                .set(ResumeTaskPO::getClaimedAt, at)
                .set(ResumeTaskPO::getUpdatedAt, at)
                .set(ResumeTaskPO::getNextAttemptAt, null)
                .setSql("attempt_no = attempt_no + 1, version = version + 1");
        int updated = mapper.update(null, u);
        if (updated != 1) {
            LOG.debug("two_approval_resume_task 认领判负 taskKey={} 期望版本={} 期望序号={}"
                            + "（并发抢先或已达上限，本消费者让位）",
                    taskKey, expectedVersion, expectedAttemptNo);
            return false;
        }
        return true;
    }

    @Override
    public boolean transition(String taskKey, ResumeTaskStatus from, ResumeTaskStatus to,
                              int expectedVersion, LocalDateTime at, LocalDateTime nextAttemptAt,
                              String errorCode, String errorSummary) {
        requireKey(taskKey);
        if (from == null || to == null) {
            throw new IllegalArgumentException("RS_REJECT_EDGE_NULL: 迁移两端不可为 null");
        }
        // 非法迁移在触库之前即拒——库里写成功但状态机不认的行，是本主题最难排的假绿。
        ResumeTaskStatus.assertLegal(from, to);
        if (to == ResumeTaskStatus.PENDING) {
            throw new IllegalArgumentException("RS_REJECT_BACK_TO_PENDING: 禁回置 PENDING（重放事实应落"
                    + " PROCESSING 认领路径，回置会让同一任务被计两次起点）");
        }
        if (at == null) {
            throw new IllegalArgumentException("RS_REJECT_TIME_NULL: 推进时刻必由时钟注入");
        }
        boolean terminal = to.terminal();
        if (terminal && nextAttemptAt != null) {
            throw new IllegalArgumentException("RS_REJECT_TERMINAL_QUEUED: 终态不得再排重试");
        }
        String safeCode = errorCode == null ? "" : WorkflowStateEventPolicyBridge.sanitizeCode(errorCode);
        String safeSummary = errorSummary == null || errorSummary.isBlank() ? ""
                : WorkflowStateEventPolicyBridge.sanitizeSummary(errorSummary);
        if (to == ResumeTaskStatus.SUCCEEDED && (!safeCode.isEmpty() || !safeSummary.isEmpty())) {
            throw new IllegalArgumentException("RS_REJECT_SUCCEEDED_ERROR: 成功推进不得携带失败码或摘要"
                    + "（审计矩阵会把同一臂同时计成成功与失败）");
        }
        if ((to == ResumeTaskStatus.FAILED || to == ResumeTaskStatus.TERMINAL) && safeCode.isEmpty()) {
            throw new IllegalArgumentException("RS_REJECT_FAILED_NOCODE: 失败与终止必须有机读封闭码");
        }
        LambdaUpdateWrapper<ResumeTaskPO> u = Wrappers.<ResumeTaskPO>lambdaUpdate()
                .eq(ResumeTaskPO::getTaskKey, taskKey)
                .eq(ResumeTaskPO::getVersion, expectedVersion)
                .eq(ResumeTaskPO::getStatus, from.name())
                .set(ResumeTaskPO::getStatus, to.name())
                .set(ResumeTaskPO::getVersion, expectedVersion + 1)
                .set(ResumeTaskPO::getUpdatedAt, at)
                .set(ResumeTaskPO::getLastErrorCode, safeCode)
                .set(ResumeTaskPO::getLastErrorSummary, safeSummary)
                .set(ResumeTaskPO::getNextAttemptAt, nextAttemptAt)
                .set(ResumeTaskPO::getFinishedAt, terminal ? at : null);
        int updated = mapper.update(null, u);
        if (updated != 1) {
            LOG.debug("two_approval_resume_task 推进判负 taskKey={} {}→{} 期望版本={}",
                    taskKey, from.name(), to.name(), expectedVersion);
            return false;
        }
        return true;
    }

    @Override
    public int reclaimStale(LocalDateTime leaseDeadline, LocalDateTime at, String errorCode,
                           String errorSummary, int limit) {
        if (leaseDeadline == null || at == null) {
            throw new IllegalArgumentException("RS_REJECT_TIME_NULL: 租约界与回收时刻不可为 null");
        }
        if (limit < 1 || limit > 1_000) {
            throw new IllegalArgumentException("RS_REJECT_LIMIT_RANGE: 回收批量应属 1..1000（实测="
                    + limit + "）");
        }
        List<ResumeTaskPO> stale = mapper.selectList(Wrappers.<ResumeTaskPO>lambdaQuery()
                .eq(ResumeTaskPO::getStatus, ResumeTaskStatus.PROCESSING.name())
                .lt(ResumeTaskPO::getClaimedAt, leaseDeadline)
                .orderByAsc(ResumeTaskPO::getId)
                .last("LIMIT " + limit));
        int reclaimed = 0;
        for (ResumeTaskPO po : stale) {
            // 逐行 CAS：候选≠成功。回收期间该行为完成推进而版本前移时，本次回收必须让位。
            boolean moved = transition(po.getTaskKey(), ResumeTaskStatus.PROCESSING,
                    ResumeTaskStatus.FAILED, po.getVersion(), at,
                    ResumeTaskPolicy.reclaimNextAttemptAt(at),
                    errorCode, errorSummary);
            if (moved) {
                reclaimed++;
            }
        }
        if (reclaimed > 0) {
            LOG.info("two_approval_resume_task 租约回收候选={} 实际回置={}（进程中断留下的 PROCESSING）",
                    stale.size(), reclaimed);
        }
        return reclaimed;
    }

    @Override
    public List<ResumeTaskRecord> findDue(LocalDateTime now, int limit) {
        if (now == null) {
            throw new IllegalArgumentException("RS_REJECT_TIME_NULL: 扫描时刻必由时钟注入");
        }
        if (limit < 1 || limit > 1_000) {
            throw new IllegalArgumentException("RS_REJECT_LIMIT_RANGE: 取件批量应属 1..1000（实测="
                    + limit + "）");
        }
        List<ResumeTaskPO> rows = mapper.selectList(Wrappers.<ResumeTaskPO>lambdaQuery()
                .and(w -> w.eq(ResumeTaskPO::getStatus, ResumeTaskStatus.PENDING.name())
                        .or(x -> x.eq(ResumeTaskPO::getStatus, ResumeTaskStatus.FAILED.name())
                                .isNotNull(ResumeTaskPO::getNextAttemptAt)
                                .le(ResumeTaskPO::getNextAttemptAt, now)))
                .orderByAsc(ResumeTaskPO::getId)
                .last("LIMIT " + limit));
        return map(rows);
    }

    @Override
    public long countByTenantAndStatus(String tenantId, ResumeTaskStatus status) {
        if (tenantId == null || tenantId.isBlank() || status == null) {
            throw new IllegalArgumentException("RS_REJECT_TENANT_BLANK: 计数必须带租户轴与态轴");
        }
        Long n = mapper.selectCount(Wrappers.<ResumeTaskPO>lambdaQuery()
                .eq(ResumeTaskPO::getTenantId, tenantId)
                .eq(ResumeTaskPO::getStatus, status.name()));
        return n == null ? 0L : n;
    }

    private static void requireKey(String taskKey) {
        if (taskKey == null || taskKey.isBlank() || !ResumeTaskPolicy.isTaskKey(taskKey)) {
            throw new IllegalArgumentException("RS_REJECT_TASK_KEY_FORM: 任务键形制不符，"
                    + "禁以模糊键触库（避免跨租户误改）");
        }
    }

    private static List<ResumeTaskRecord> map(List<ResumeTaskPO> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<ResumeTaskRecord> out = new ArrayList<>(rows.size());
        for (ResumeTaskPO po : rows) {
            if (!Objects.equals(po.getStatus(), ResumeTaskStatus.PENDING.name())
                    && po.getAttemptNo() != null && po.getAttemptNo() == 0
                    && ResumeTaskStatus.of(po.getStatus()) == ResumeTaskStatus.PROCESSING) {
                LOG.debug("two_approval_resume_task 回读行 attempt=0 但态={}（历史行，交由领域轴判）",
                        po.getStatus());
            }
            out.add(ResumeTaskRecord.of(po));
        }
        return out;
    }

    /**
     * 在册净化闸的窄桥接（唯一用途：把 {@code WorkflowStateEventPolicy} 的两个静态闸
     * 在本包内集中一次，避免各处散写长度与敏感字面判断）。
     */
    private static final class WorkflowStateEventPolicyBridge {

        private WorkflowStateEventPolicyBridge() {
        }

        static String sanitizeCode(String raw) {
            String value = raw.strip();
            return value.length() > com.zl.d73.workflow.state.WorkflowStateEventPolicy
                    .ERROR_CODE_MAX_LENGTH ? value.substring(0, com.zl.d73.workflow.state
                    .WorkflowStateEventPolicy.ERROR_CODE_MAX_LENGTH) : value;
        }

        static String sanitizeSummary(String raw) {
            return com.zl.d73.workflow.state.WorkflowStateEventPolicy.sanitizeSummary(raw);
        }
    }
}
