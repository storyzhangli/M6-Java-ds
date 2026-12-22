package com.zl.d69.tool.draft;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * {@code two_ticket_approval} 表持久化对象（任务书 §7.2，A5；18 列逐列对应 DDL）。
 *
 * <p>范式对齐 {@code TwoTicketDraftPO}（{@code @TableName} + {@code @TableId(AUTO)} +
 * {@code @Data}，列名映射走主配置 map-underscore-to-camel-case，<b>不写</b>逐列
 * {@code @TableField}——§13 死路 14）。</p>
 *
 * <p><b>只追加载体</b>（I5）：本表任何路径禁 UPDATE/DELETE；{@code effective}/{@code
 * expiredAtApply} 在 INSERT 时即定终值（判定先于落行的实现顺序差异在 §11 回填申报，
 * 与任务书「先审计后 CAS」的同事务不变量等价，理由见类注释 {@code MybatisTicketApprovalRepository}）。</p>
 */
@Data
@NoArgsConstructor
@TableName("two_ticket_approval")
public class TwoTicketApprovalPO {

    /** 自增主键（对外不暴露，外部一律用 {@link #approvalId}）。 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 对外标识：{@code AP-} + sha256 前 32，由幂等键派生（与键同值，§7.2 注）。 */
    private String approvalId;

    /** 审批幂等键；服务端构造；写入后不可变。uk_two_ticket_approval_key 管同人重放（I4）。 */
    private String idempotencyKey;

    /** 被裁决草稿，前缀 {@code DR-}。 */
    private String draftId;

    /** 服务端 AuthContext.tenantId，禁自报。 */
    private String tenantId;

    /** 服务端 AuthContext.userId，禁自报。 */
    private String approverUserId;

    /** 恒 {@code ADMIN}（唯一合法审批角色， 不引入 REVIEWER）。 */
    private String approverRole;

    /** {@code APPROVED | REJECTED}。 */
    private String decision;

    /** 驳回必填；批准可空串。存原文（DB 侧），JSONL 载体只存摘要（D-06）。 */
    private String comment;

    /** 裁决读取到的草稿态（status_before 快照，§7.2）。 */
    private String statusBefore;

    /** 本次试图写入的目标态（decision 同值快照，显式留痕）。 */
    private String statusAfter;

    /** 1=CAS 抢赢生效；0=抢败/已裁决/过期未生效（D-03 拍板：败方也落行）。 */
    private Boolean effective;

    /** 1=发起时已超 TTL（§6.3 第 5 行）。 */
    private Boolean expiredAtApply;

    /** 判定所用 TTL 毫秒快照（可重放，§7.2）。 */
    private Long ttlMillis;

    /** TTL 基准快照（读回的草稿 created_at）。 */
    private LocalDateTime draftCreatedAt;

    /** 裁决时刻（服务端 Clock 字段派生，测试注入固定时钟；§5.3）。 */
    private LocalDateTime decidedAt;

    /** 观测轴（仅日志关联，禁作幂等/去重轴——§13 死路 15）。 */
    private String traceId;

    /** 观测轴（同上）。 */
    private String requestId;
}
