package com.zl.d69.workflow.resume;

import com.zl.d69.workflow.state.WorkflowStateEventPolicy;

/**
 * 一次「审批成功后承诺的恢复」所需的全部轴（可由恢复任务行单独重建，P1-02 第 10 条）。
 *
 * <p><b>为什么必须能脱离原调用栈重建</b>：重试发生在另一次进程存活期里——扫描器只握有
 * {@code two_approval_resume_task} 的一行。故本记录的每一轴都必须在那张表里有列可回读，
 * 只有 {@link #operatorUserId} 例外：它属于<b>本次执行者</b>的身份，
 * 重试时应由调度方（人工或调度器）<b>自带身份</b>传入，而不是复活当初那位审批人——
 * 否则「谁触发了这次恢复」在审计上就变成伪造。</p>
 *
 * @param tenantId       可信租户（与任务行 {@code tenant_id} 同值，构造期由调用方对账）
 * @param operatorUserId 本次恢复的触发身份（人工或调度器主体，禁自报）
 * @param draftId        工单草稿标识（{@code DR-}＋32hex）
 * @param pausedRunId    挂起 run 标识（只读引用，不被本作业推进）
 * @param resumeRunId    关联状态行标识（恢复落点，{@code WFS-}＋32hex）
 * @param sessionId      会话轴（空串＝无会话）
 * @param approvalId     审批标识（恢复承诺的锚点）
 * @param traceId        观测轴（与任务行 {@code trace_id} 同值，供关联状态行同轴对齐）
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
public record ResumeJob(String tenantId, String operatorUserId, String draftId, String pausedRunId,
                        String resumeRunId, String sessionId, String approvalId, String traceId) {

    /** 轴位数（结构测试现算对账，须与恢复任务表的业务列可覆盖集合一致）。 */
    public static final int AXIS_WIDTH = 8;

    public ResumeJob {
        if (tenantId == null || tenantId.isBlank() || operatorUserId == null
                || operatorUserId.isBlank()) {
            throw new IllegalArgumentException("RS_REJECT_IDENTITY_BLANK: 租户与触发身份不可为空"
                    + "（恢复作业必须可归责，禁匿名推进状态轴）");
        }
        if (approvalId == null || approvalId.isBlank()) {
            throw new IllegalArgumentException("RS_REJECT_APPROVAL_BLANK: 无审批锚点的恢复作业无从对账");
        }
        WorkflowStateEventPolicy.requireValidDraftId(draftId);
        WorkflowStateEventPolicy.requireValidRunId(pausedRunId);
        WorkflowStateEventPolicy.requireValidRunId(resumeRunId);
        WorkflowStateEventPolicy.requireValidSessionId(sessionId == null ? "" : sessionId);
        sessionId = sessionId == null ? "" : sessionId;
        traceId = traceId == null ? "" : traceId;
        if (pausedRunId.equals(resumeRunId)) {
            throw new IllegalArgumentException("RS_REJECT_SELF_RESUME: 挂起行与关联行同键，"
                    + "等于在终态行上原地复活（在册 uk_two_workflow_state_run ＋终态闸必拒）");
        }
    }

    /** 机读串（零原文，只出标识与租户）。 */
    public String machineCode() {
        return "RS-JOB|draft=" + draftId + "|paused=" + pausedRunId + "|resume=" + resumeRunId;
    }
}
