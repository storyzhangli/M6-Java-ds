package com.zl.d68.workflow.failure;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * {@code two_workflow_recovery} 的持久化对象（DEC-07 甲 建表；建表脚本
 * {@code src/main/resources/db/schema-two-workflow-recovery.sql}；<b>14 字段 ↔ 14 列</b>（自增主键＋13 业务列），
 * 由 FR-7 逐列现算对账）。
 *
 * <p><b>每列显式 {@code @TableField}</b>：沿用 D66 DEC-08 甲／D67 判定表同一纪律，
 * 不靠驼峰→下划线推定，列名拼错由对账测试现扫 DDL 直接报错而非静默错位。</p>
 *
 * <p><b>本表是本仓第一张「链轴」表</b>：既有三张链路表都以 {@code run_id} 为唯一轴，
 * 只能回答「这一次跑成什么样」；重驱一次就是一个新 runId，于是「这条链一共试了几次」
 * 在库面上不可查（任务书 §1.6 G2）。本表以 {@code (chain_id, attempt_no)} 为唯一键补上这条轴，
 * 同时保持与 {@code two_workflow_run}／{@code two_mainline_step}／{@code two_workflow_state}
 * 的 {@code run_id} 对账能力。</p>
 *
 * <p><b>零凭据、零原文</b>：没有 token／口令／摘要列，也没有 Prompt 与响应文本列——
 * 输入侧只有 {@link #executedNodes} 一个长度事实。恢复台账的用途是「为什么停」，
 * 不是「用户说了什么」。</p>
 *
 * <p><b>只追加</b>：无 {@code version}、无 {@code updated_at}，任何路径禁 UPDATE／DELETE
 * （夹具清理走测试侧显式 SQL＋留痕）。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
@Data
@NoArgsConstructor
@TableName("two_workflow_recovery")
public class ChainAttemptPO {

    /** 自增代理主键，仅库内定位用，禁外显。 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 链标识，形如 {@code WFC-}＋32 位十六进制；同一用户请求的多次 run 共享一枚。 */
    @TableField("chain_id")
    private String chainId;

    /** 本次 run 标识（{@code WFS-}＋32 位十六进制），与三张既有链路表同轴。 */
    @TableField("run_id")
    private String runId;

    /** 租户，服务端投影；身份缺失写 {@code UNATTRIBUTED} 哨兵（与主链落账同值，禁自报）。 */
    @TableField("tenant_id")
    private String tenantId;

    /** 链内尝试序号，从 1 起；与 {@link #chainId} 组成唯一键（同链同序号禁两行）。 */
    @TableField("attempt_no")
    private Integer attemptNo;

    /** {@code FailureSource} 枚举名（4 值封闭）；无失败写<b>空串</b>。 */
    @TableField("source_code")
    private String sourceCode;

    /** {@code WorkflowFailureCode} 枚举名（18 值，本代零扩枚）；无失败写<b>空串</b>。 */
    @TableField("failure_code")
    private String failureCode;

    /** {@code WorkflowNode} 枚举名（8 值封闭）；无失败写<b>空串</b>。 */
    @TableField("failed_node")
    private String failedNode;

    /** {@code RecoveryDisposition} 枚举名（4 值封闭）。 */
    @TableField("disposition_code")
    private String dispositionCode;

    /** {@code RecoveryReason} 枚举名（10 值封闭）；本列是「为什么停」的唯一机读答案。 */
    @TableField("reason_code")
    private String reasonCode;

    /** {@code WorkflowRunState} 枚举名（8 值封闭，零扩枚）；本 run 在状态轴的落点。 */
    @TableField("closing_state")
    private String closingState;

    /** 本次 run 实际执行节点数（与 {@code two_workflow_run.node_count} 可互检）。 */
    @TableField("executed_nodes")
    private Integer executedNodes;

    /** 判定时的链剩余预算（毫秒，非负）。 */
    @TableField("budget_remained_ms")
    private Long budgetRemainedMs;

    /** 判定时刻（调用方时钟注入，禁组件内取系统时钟）。 */
    @TableField("decided_at")
    private LocalDateTime decidedAt;
}
