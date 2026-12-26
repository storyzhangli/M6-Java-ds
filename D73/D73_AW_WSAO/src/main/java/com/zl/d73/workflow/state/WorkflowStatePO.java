package com.zl.d73.workflow.state;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.zl.d73.workflow.state.WorkflowRunState;
import com.zl.d73.workflow.state.WorkflowStateEventPolicy;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * {@code two_workflow_state} 的持久化对象（DEC-01 甲；建表脚本
 * {@code src/main/resources/db/schema-two-workflow-state.sql}；<b>16 字段 ↔ 16 列</b>逐列对账，
 * 由 {@code WorkflowStatePoColumnTest}（SM-7）现算核验）。
 *
 * <p><b>与 {@code TwoWorkflowRunPO} 的分工</b>：后者是<b>只追加的轨迹台账</b>（无
 * {@code updatedAt}、无状态推进能力），本类是<b>当前位状态行</b>（允许且必须被 CAS 改写）。
 * 一张表不能同时承担两种写语义——若在本表上再要求只追加，则并发推进无处表达；
 * 反之在台账表加 {@code version} 则等于允许改写历史（DEC-01 乙 被否的原因）。</p>
 *
 * <p><b>刻意不用 MyBatis-Plus 的 {@code @Version} 注解</b>（DEC-05 甲）：本代的冲突判定必须由
 * 调用方可观测的<b>返回值</b>表达——{@code advanceCas} 判负即返 {@code false}（不抛码），
 * 调用方据此抛自家语义码（约定名 {@code WF_STATE_CAS_CONFLICT}），并要能拿到「影响行数」
 * 做前后对账；本代仓储层不自建该异常码，避免「层内抛码／层外判负」两套口径并存
 * （实测锚点：SM-5 与 SM-B-6 均按 {@code false} 断言）。
 * 插件式 {@code OptimisticLockerInnerInterceptor} 会把判定藏在框架返回值里，且需要新增
 * MyBatis 拦截器配置面（本仓 pom 在册面无该拦截器，扫描件 §2）。乐观锁条件显式写在
 * {@code WHERE run_id = ? AND version = ?}，可被 SM-5 与 boot 臂直接观测。</p>
 *
 * <p><b>零凭据列／零 Prompt 列</b>（DEC-08 实质读法、R6）：本类没有任何 token／口令／口令摘要
 * 字段，也没有 prompt／question／answer 文本槽位；{@code errorSummary} 是唯一自由文本列，
 * 入列前必须过 {@link WorkflowStateEventPolicy#sanitizeSummary}。</p>
 *
 * <p><b>身份只有明文标识</b>：{@code tenantId}/{@code userId} 来自服务端 {@code AuthContext}，
 * 与 {@code ChatSessionPO.sessionId}、{@code TwoTicketDraftPO.draftId} 真名对齐（DEC-04 甲 的
 * 关联列要求），不使用跨代禁词 {@code actor_user_id}。</p>
 *
 * @author  项目迭代（工作流状态机与合法转换）
 */
@Data
@NoArgsConstructor
@TableName("two_workflow_state")
public class WorkflowStatePO {

    /** 自增代理主键，仅库内定位用，禁外显。 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 状态行标识：{@code WFS-} + 32 hex；与 {@code two_workflow_run.run_id} 同轴不同表。 */
    private String runId;

    /** 租户，来自服务端 AuthContext，禁自报。 */
    private String tenantId;

    /** 用户，同上。 */
    private String userId;

    /** 会话关联（真名对齐 {@code ChatSessionPO.sessionId}）；无会话写<b>空串</b>。 */
    private String sessionId;

    /** 工单草稿关联（真名对齐 {@code TwoTicketDraftPO.draftId}）；无草稿写<b>空串</b>。 */
    private String draftId;

    /** {@link WorkflowRunState} 枚举名（8 值封闭）。 */
    private String state;

    /** {@code WorkflowNode} 枚举名（8 值封闭）；与 {@link #stepSeq} 双列互检（DEC-04 甲）。 */
    private String currentNode;

    /** 步序号，{@code >=1} 且严格递增；自环臂靠它区分「推进」与「重放」。 */
    private Integer stepSeq;

    /** 乐观锁版本，初值 0，每次 CAS ＋1（DEC-05 甲）。 */
    private Integer version;

    /** 幂等事件键 {@code WS-} + 32 hex；同键重放返回 {@code reused}（DEC-06 甲）。 */
    private String lastEventKey;

    /** {@code WorkflowFailureCode} 枚举名；无失败写<b>空串</b>（禁「无」/NA）。 */
    private String errorCode;

    /** 脱敏＋截断后的错误摘要，恒 ≤ 512；<b>禁 Prompt 原文</b>（R6）。 */
    private String errorSummary;

    /** 与工具台账 21 列 {@code trace_id} 同轴，供图↔台账↔状态三轨互检。 */
    private String traceId;

    /** 建行时刻（调用方时钟，入参注入，可重放）。 */
    private LocalDateTime startedAt;

    /** 末次推进时刻；本表允许改写（与只追加的 {@code two_workflow_run} 的关键区别）。 */
    private LocalDateTime updatedAt;
}
