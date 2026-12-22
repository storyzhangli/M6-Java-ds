package com.zl.d69.workflow.resume;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * {@code two_approval_resume_task} 的持久化对象（D69 R2／P1-02；建表脚本
 * {@code src/main/resources/db/schema-two-approval-resume-task.sql}；<b>20 字段 ↔ 20 列</b>
 * （自增主键＋19 业务列），列名逐列由测试现扫 DDL 对账，禁驼峰推定）。
 *
 * <p><b>每列显式 {@code @TableField}</b>：沿用 {@code ChainAttemptPO}／D66 DEC-08 甲 同一纪律。</p>
 *
 * <p><b>与 {@code ChainAttemptPO} 的刻意差异（勿当复制粘贴遗漏）</b>：本表<b>允许状态推进</b>，
 * 故有 {@link #version}／{@link #updatedAt}／{@code status} 三列；D68 的链尝试台账
 * 只追加、建行即定稿，无这三列。二者不是同一张表的两种写法，而是「待办」与「流水」两种职责。</p>
 *
 * <p><b>零凭据、零原文</b>：无 token／口令／Prompt／输入正文／响应文本列。唯一文本槽
 * {@link #lastErrorSummary} 必过 {@code WorkflowStateEventPolicy#sanitizeSummary}
 * （其内部先调 {@code requireNoSensitive}，带凭据或 Prompt 字面者直接拒），
 * 失败原因的权威机读位是 {@link #lastErrorCode}。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
@Data
@NoArgsConstructor
@TableName("two_approval_resume_task")
public class ResumeTaskPO {

    /** 自增代理主键，仅库内定位用，禁外显。 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 恢复任务幂等标识（{@code ART-}＋32 位十六进制），由（租户，草稿，审批）确定性现算。 */
    @TableField("task_key")
    private String taskKey;

    /** 服务端可信租户投影，禁自报；夹具行以 {@code two-fixture-} 打头。 */
    @TableField("tenant_id")
    private String tenantId;

    /** 所承诺恢复的审批标识（{@code AP-…}），与 {@code two_ticket_approval.approval_id} 同轴。 */
    @TableField("approval_id")
    private String approvalId;

    /** 工单草稿标识（{@code DR-}＋32hex），与 {@code two_workflow_state.draft_id} 同形制。 */
    @TableField("draft_id")
    private String draftId;

    /** 挂起 run 标识（只读引用：本次等待发生在哪条执行上，本表不推进它）。 */
    @TableField("paused_run_id")
    private String pausedRunId;

    /** 关联状态行标识（恢复实际体现在这条新行上，同 {@code run_id} 形制）。 */
    @TableField("resume_run_id")
    private String resumeRunId;

    /** 会话关联轴（空串＝无会话），供恢复时还原主链会话上下文。 */
    @TableField("session_id")
    private String sessionId;

    /** {@code ResumeTaskStatus} 枚举名（5 值封闭）；「还欠不欠恢复」的唯一机读答案。 */
    @TableField("status")
    private String status;

    /** 已尝试执行次数，从 0 起，每次认领＋1。 */
    @TableField("attempt_no")
    private Integer attemptNo;

    /** 允许尝试上限（建行时快照，运行期禁改写）。 */
    @TableField("max_attempts")
    private Integer maxAttempts;

    /** CAS 版本轴，与 {@link #status} 共同构成认领谓词。 */
    @TableField("version")
    private Integer version;

    /** 下次可尝试时刻；{@code null}＝未排队或已收口。 */
    @TableField("next_attempt_at")
    private LocalDateTime nextAttemptAt;

    /** 本次认领时刻（进程中断留下的 PROCESSING 由 {@code reclaimStale} 按租约回置）。 */
    @TableField("claimed_at")
    private LocalDateTime claimedAt;

    /** 收口时刻（SUCCEEDED／TERMINAL 必填，FAILED 必空——仍可重试）。 */
    @TableField("finished_at")
    private LocalDateTime finishedAt;

    /** 最近一次失败封闭码（{@code AP_FLOW_*}／{@code WF_*}／{@code RS_*}）；成功写<b>空串</b>。 */
    @TableField("last_error_code")
    private String lastErrorCode;

    /** 最近一次失败安全摘要（≤512，禁整段堆栈，必过净化闸）。 */
    @TableField("last_error_summary")
    private String lastErrorSummary;

    /** 观测轴，与 {@code two_workflow_state.trace_id} 可对齐；不落请求体。 */
    @TableField("trace_id")
    private String traceId;

    /** 建行时刻（调用方时钟注入，禁组件内自取系统时间）。 */
    @TableField("created_at")
    private LocalDateTime createdAt;

    /** 最后改写时刻。 */
    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
