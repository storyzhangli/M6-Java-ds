package com.zl.d72.workflow.run;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.zl.d72.workflow.run.WorkflowRunRepository;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * {@code two_workflow_run} 的持久化对象（DEC-11 乙；建表脚本
 * {@code src/main/resources/db/schema-two-workflow-run.sql}）。
 *
 * <p><b>代次归属</b>：本代新增，映射本代唯一新表。列名走 MyBatis-Plus 默认下划线→驼峰
 * 映射（同 {@code TwoTicketApprovalPO}，本仓未自定义全局 {@code map-underscore-to-camel-case}，
 * 实测以既有 PO 生效面为准，禁在此另设 {@code @TableField} 造成第二套口径）。</p>
 *
 * <p><b>零凭据列</b>（DEC-03 实质读法）：本类没有任何 token／口令／口令摘要字段，
 * 身份只有 {@code tenantId}/{@code userId} 明文标识。</p>
 *
 * <p><b>只追加</b>：{@code id} 为 AUTO；不存在 {@code updatedAt}。任何调用方禁经
 * {@code BaseMapper} 继承而来的 {@code updateById}/{@code deleteById} 改写本表行
 * （约束点在 {@link WorkflowRunRepository} 接口面，WF-4 族有反射断言）。</p>
 */
@Data
@NoArgsConstructor
@TableName("two_workflow_run")
public class TwoWorkflowRunPO {

    /** 自增主键，仅库内定位用，禁外显。 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 运行标识：{@code WFR-} + 32 hex；夹具行带 {@code two-fixture-} 前缀。 */
    private String runId;

    /** 租户，来自服务端 AuthContext，禁自报。 */
    private String tenantId;

    /** 用户，同上。 */
    private String userId;

    /** 恒 {@code AUTHZ}（{@code WorkflowDefinition.ENTRY}）；显式存列供反向核验。 */
    private String entryNode;

    /** 恒 {@code AUDIT}；I2「审计必须收口」的库面证据。 */
    private String terminalNode;

    /** 节点序串，{@code >} 连接，与 {@code RunResult.path()} 逐字等值。 */
    private String nodePath;

    /** 步数，必须等于 {@link #nodePath} 的分段数。 */
    private Integer nodeCount;

    /** {@code WorkflowVerdict} 枚举名（六值封闭）。 */
    private String verdict;

    /** {@code WorkflowStage} 枚举名（18 值封闭）。 */
    private String finalStage;

    /** {@code WorkflowFailureCode} 枚举名；无失败写<b>空串</b>（禁「无」/NA）。 */
    private String failureCode;

    /** {@code true}=AUDIT 步已落账；引擎未收口即不许写 1。 */
    private Boolean audited;

    /** 与工具台账 21 列 {@code trace_id} 同轴，供图↔台账双轨互检。 */
    private String traceId;

    /** 首步时刻（调用方时钟，入参注入，可重放）。 */
    private LocalDateTime startedAt;

    /** 末步时刻；只追加，禁回填。 */
    private LocalDateTime finishedAt;
}
