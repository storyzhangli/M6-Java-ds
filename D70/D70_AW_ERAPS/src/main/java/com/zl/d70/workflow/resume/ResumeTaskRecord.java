package com.zl.d70.workflow.resume;

import com.zl.d70.workflow.resume.ResumeTaskPolicy;
import com.zl.d70.workflow.resume.ResumeTaskStatus;
import com.zl.d70.workflow.state.WorkflowStateEventPolicy;

import java.time.LocalDateTime;

/**
 * 恢复任务的领域轴（19 轴，无库内自增主键——{@code id} 只属持久化形制）。
 *
 * <p><b>本件的存在价值是把「状态不变量」钉在构造期</b>，而不是等落库后再靠 SQL 约束发现：
 * 例如 {@code SUCCEEDED} 却没有 {@code finishedAt}、{@code FAILED} 却填了 {@code finishedAt}
 * （会让扫描器再也取不到它，等于静默丢恢复）、{@code attemptNo} 越过 {@code maxAttempts}
 * 却仍是非终态（无限重试的物理入口）——这些在库里都是合法行，只有构造期能拦住。</p>
 *
 * <p><b>敏感面</b>：{@link #lastErrorSummary} 必须是<b>已净化</b>摘要（调用方先过
 * {@code WorkflowStateEventPolicy#sanitizeSummary}），本件二次校验长度与敏感字面；
 * {@code null} 一律规约为空串，禁 {@code NA}／{@code null} 字面入库。</p>
 *
 * @param taskKey          恢复任务幂等标识（{@code ART-}＋32hex）
 * @param tenantId         可信租户
 * @param approvalId       所承诺恢复的审批标识
 * @param draftId          工单草稿标识（{@code DR-}＋32hex）
 * @param pausedRunId      挂起 run 标识（只读引用）
 * @param resumeRunId      关联状态行标识（恢复落点）
 * @param sessionId        会话轴（空串＝无会话）
 * @param status           任务态（5 值封闭）
 * @param attemptNo        已尝试次数
 * @param maxAttempts      尝试上限快照
 * @param version          CAS 版本轴
 * @param nextAttemptAt    下次可尝试时刻（{@code null}＝不在重试队列）
 * @param claimedAt        认领时刻
 * @param finishedAt       收口时刻
 * @param lastErrorCode    最近失败封闭码（空串＝无失败）
 * @param lastErrorSummary 最近失败安全摘要（已净化）
 * @param traceId          观测轴
 * @param createdAt        建行时刻
 * @param updatedAt        最后改写时刻
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
public record ResumeTaskRecord(String taskKey, String tenantId, String approvalId, String draftId,
                               String pausedRunId, String resumeRunId, String sessionId,
                               ResumeTaskStatus status, int attemptNo, int maxAttempts, int version,
                               LocalDateTime nextAttemptAt, LocalDateTime claimedAt,
                               LocalDateTime finishedAt, String lastErrorCode,
                               String lastErrorSummary, String traceId, LocalDateTime createdAt,
                               LocalDateTime updatedAt) {

    /** 轴位数（结构测试现算对账）。 */
    public static final int AXIS_WIDTH = 19;

    public ResumeTaskRecord {
        if (taskKey == null || !ResumeTaskPolicy.isTaskKey(taskKey)) {
            throw new IllegalArgumentException("RS_REJECT_TASK_KEY_FORM: 恢复任务键形制不符（应为 "
                    + ResumeTaskPolicy.TASK_PREFIX + "＋" + WorkflowStateEventPolicy.KEY_BODY_LENGTH
                    + " 位十六进制）");
        }
        if (tenantId == null || tenantId.isBlank() || approvalId == null || approvalId.isBlank()) {
            throw new IllegalArgumentException("RS_REJECT_IDENTITY_BLANK: 租户与审批标识不可为空"
                    + "（无锚点的恢复任务无法对账，禁落库）");
        }
        WorkflowStateEventPolicy.requireValidDraftId(draftId);
        WorkflowStateEventPolicy.requireValidRunId(pausedRunId);
        WorkflowStateEventPolicy.requireValidRunId(resumeRunId);
        WorkflowStateEventPolicy.requireValidSessionId(sessionId == null ? "" : sessionId);
        if (status == null) {
            throw new IllegalArgumentException("RS_REJECT_STATUS_NULL: 任务态不可为空");
        }
        if (maxAttempts < 1 || maxAttempts > ResumeTaskStatus.MAX_ATTEMPTS_LIMIT) {
            throw new IllegalArgumentException("RS_REJECT_MAX_ATTEMPTS_RANGE: 上限应属 1.."
                    + ResumeTaskStatus.MAX_ATTEMPTS_LIMIT + "（实测=" + maxAttempts
                    + "，越界即无界重试或永不可试）");
        }
        if (attemptNo < 0 || attemptNo > maxAttempts) {
            throw new IllegalArgumentException("RS_REJECT_ATTEMPT_RANGE: 已试次数越界（attemptNo="
                    + attemptNo + "，maxAttempts=" + maxAttempts + "）");
        }
        if (version < 0) {
            throw new IllegalArgumentException("RS_REJECT_VERSION_NEGATIVE: 版本轴不可为负（实测="
                    + version + "）");
        }
        lastErrorCode = lastErrorCode == null ? "" : lastErrorCode;
        lastErrorSummary = lastErrorSummary == null ? "" : lastErrorSummary;
        traceId = traceId == null ? "" : traceId;
        sessionId = sessionId == null ? "" : sessionId;
        if (lastErrorCode.length() > WorkflowStateEventPolicy.ERROR_CODE_MAX_LENGTH) {
            throw new IllegalArgumentException("RS_REJECT_ERROR_CODE_LENGTH: 失败码超列宽（实测="
                    + lastErrorCode.length() + " > " + WorkflowStateEventPolicy.ERROR_CODE_MAX_LENGTH + "）");
        }
        if (lastErrorSummary.length() > WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH) {
            throw new IllegalArgumentException("RS_REJECT_SUMMARY_LENGTH: 摘要超列宽（实测="
                    + lastErrorSummary.length() + " > " + WorkflowStateEventPolicy.SUMMARY_MAX_LENGTH
                    + "），必须先过 sanitizeSummary");
        }
        if (!lastErrorSummary.isEmpty()) {
            // 二次防御：调用方漏过净化闸时，构造期即拒（与 WorkflowStateRecorder 的摘要闸同族）。
            WorkflowStateEventPolicy.requireNoSensitive(lastErrorSummary);
        }
        if (createdAt == null || updatedAt == null) {
            throw new IllegalArgumentException("RS_REJECT_TIME_NULL: 建行与改写时刻必由时钟注入");
        }
        assertStatusInvariants(status, attemptNo, maxAttempts, claimedAt, finishedAt,
                lastErrorCode, nextAttemptAt);
    }

    /**
     * 状态不变量（本件的核心价值，逐条对应一种「库里合法、语义上必坏」的行形）。
     */
    private static void assertStatusInvariants(ResumeTaskStatus status, int attemptNo, int maxAttempts,
                                               LocalDateTime claimedAt, LocalDateTime finishedAt,
                                               String lastErrorCode, LocalDateTime nextAttemptAt) {
        switch (status) {
            case PENDING -> {
                if (claimedAt != null || finishedAt != null) {
                    throw new IllegalArgumentException("RS_REJECT_PENDING_DIRTY: PENDING 行不得带认领或"
                            + "收口时刻（带了说明这条任务已被消费过，态与事实不符）");
                }
                if (attemptNo != 0) {
                    throw new IllegalArgumentException("RS_REJECT_PENDING_ATTEMPT: PENDING 行已试次数应为"
                            + " 0（实测=" + attemptNo + "）");
                }
            }
            case PROCESSING -> {
                if (claimedAt == null || finishedAt != null) {
                    throw new IllegalArgumentException("RS_REJECT_PROCESSING_FORM: PROCESSING 行必填认领"
                            + "时刻且必空收口时刻");
                }
                if (attemptNo < 1) {
                    throw new IllegalArgumentException("RS_REJECT_PROCESSING_ATTEMPT: PROCESSING 行已试"
                            + "次数应 ≥1（实测=" + attemptNo + "）");
                }
            }
            case SUCCEEDED -> {
                if (finishedAt == null) {
                    throw new IllegalArgumentException("RS_REJECT_SUCCEEDED_NOFINISH: 成功收口必须落时刻");
                }
                if (!lastErrorCode.isEmpty()) {
                    throw new IllegalArgumentException("RS_REJECT_SUCCEEDED_ERROR: 成功行不得留失败码"
                            + "（会让审计矩阵把同一臂同时计成成功与失败）");
                }
                if (nextAttemptAt != null) {
                    throw new IllegalArgumentException("RS_REJECT_SUCCEEDED_QUEUED: 成功行不得再排重试");
                }
            }
            case FAILED -> {
                if (finishedAt != null) {
                    throw new IllegalArgumentException("RS_REJECT_FAILED_FINISHED: FAILED 是<b>可重试</b>"
                            + "态，填收口时刻会让扫描器永久取不到它（静默丢恢复）");
                }
                if (lastErrorCode.isEmpty()) {
                    throw new IllegalArgumentException("RS_REJECT_FAILED_NOCODE: 失败必须有机读码，"
                            + "禁只留一句人话摘要");
                }
            }
            case TERMINAL -> {
                if (finishedAt == null) {
                    throw new IllegalArgumentException("RS_REJECT_TERMINAL_NOFINISH: 转人工收口必须落时刻");
                }
                if (lastErrorCode.isEmpty()) {
                    throw new IllegalArgumentException("RS_REJECT_TERMINAL_NOCODE: 人工介入必须有机读原因码");
                }
                if (nextAttemptAt != null) {
                    throw new IllegalArgumentException("RS_REJECT_TERMINAL_QUEUED: 终止行不得再排重试");
                }
            }
            default -> throw new IllegalArgumentException("RS_REJECT_STATUS_UNKNOWN: 未在册的任务态");
        }
        if (status.terminal() && attemptNo == 0) {
            throw new IllegalArgumentException("RS_REJECT_TERMINAL_ZERO_ATTEMPT: 终态却零尝试，"
                    + "说明该行未经认领即被改写（违反 claim CAS 唯一入口）");
        }
        if (attemptNo > maxAttempts) {
            throw new IllegalArgumentException("RS_REJECT_ATTEMPT_OVERFLOW: 已试次数越过预算（attemptNo="
                    + attemptNo + "，maxAttempts=" + maxAttempts + "），只能由缺 CAS 条件的写造成");
        }
        // 口径：{@code PROCESSING} 允许 {@code attemptNo == maxAttempts}（最后一次尝试正在跑），
        // 但 {@code FAILED} 的语义是「到期后还会再试」，预算耗尽仍留 FAILED 即无限循环的物理入口。
        if (status == ResumeTaskStatus.FAILED && attemptNo >= maxAttempts) {
            throw new IllegalArgumentException("RS_REJECT_UNBOUNDED_RETRY: 已达上限仍留 FAILED（attemptNo="
                    + attemptNo + "，maxAttempts=" + maxAttempts + "），预算耗尽应转 TERMINAL 交人工");
        }
    }

    /** 领域轴 → 持久化轴（逐列显式赋值，禁 BeanUtils 反射拷贝——字段拼错要在编译期现形）。 */
    public ResumeTaskPO toPo() {
        ResumeTaskPO po = new ResumeTaskPO();
        po.setTaskKey(taskKey);
        po.setTenantId(tenantId);
        po.setApprovalId(approvalId);
        po.setDraftId(draftId);
        po.setPausedRunId(pausedRunId);
        po.setResumeRunId(resumeRunId);
        po.setSessionId(sessionId);
        po.setStatus(status.name());
        po.setAttemptNo(attemptNo);
        po.setMaxAttempts(maxAttempts);
        po.setVersion(version);
        po.setNextAttemptAt(nextAttemptAt);
        po.setClaimedAt(claimedAt);
        po.setFinishedAt(finishedAt);
        po.setLastErrorCode(lastErrorCode);
        po.setLastErrorSummary(lastErrorSummary);
        po.setTraceId(traceId);
        po.setCreatedAt(createdAt);
        po.setUpdatedAt(updatedAt);
        return po;
    }

    /** 持久化轴 → 领域轴（库面出现非法值时由本件构造期抛，不静默当成某一态）。 */
    public static ResumeTaskRecord of(ResumeTaskPO po) {
        if (po == null) {
            throw new IllegalArgumentException("RS_REJECT_PO_NULL: 回读无行时禁构造领域轴");
        }
        return new ResumeTaskRecord(po.getTaskKey(), po.getTenantId(), po.getApprovalId(),
                po.getDraftId(), po.getPausedRunId(), po.getResumeRunId(), po.getSessionId(),
                ResumeTaskStatus.of(po.getStatus()), nvl(po.getAttemptNo()), nvl(po.getMaxAttempts()),
                nvl(po.getVersion()), po.getNextAttemptAt(), po.getClaimedAt(), po.getFinishedAt(),
                po.getLastErrorCode(), po.getLastErrorSummary(), po.getTraceId(),
                po.getCreatedAt(), po.getUpdatedAt());
    }

    private static int nvl(Integer value) {
        return value == null ? -1 : value;
    }

    /** 机读串（供审计矩阵与日志；<b>零原文</b>，只出封闭码与序号）。 */
    public String machineCode() {
        return "RS|" + status.name() + "|try=" + attemptNo + "/" + maxAttempts
                + "|ver=" + version
                + "|err=" + (lastErrorCode.isEmpty() ? "-" : lastErrorCode)
                + "|resume=" + resumeRunId;
    }
}
