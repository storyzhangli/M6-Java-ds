package com.zl.d73.tool.draft;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.zl.d73.tool.draft.TicketDraftIdempotencyPolicy;
import com.zl.d73.tool.draft.TicketDraftStatus;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * {@code two_ticket_draft} 表持久化对象（任务书 §7.1 N5、§7.4 DDL 逐列对应）。
 *
 * <p>范式对齐既有 {@code prompt.po.PromptTemplateVersionPO}（{@code @TableName} +
 * {@code @TableId(type = IdType.AUTO)} + Lombok {@code @Data}），列名映射依赖主配置
 * {@code mybatis-plus.configuration.map-underscore-to-camel-case=true}（application.yml:62），
 * 故本类<b>不写</b>逐列 {@code @TableField}——少一处声明就少一处漂移面。</p>
 *
 * <p>三条口径注记：</p>
 * <ul>
 * <li>{@link #faultOccurredAt} 是<b>业务时点</b>，来自请求体经 schema 校验后的值；
 *     {@link #createdAt} 是<b>行写入时点</b>，由库层 {@code DEFAULT CURRENT_TIMESTAMP(6)} 生成。
 *     两者禁互相冒充（与备件轮 D-15「行 updated_at 仅审计、禁流入工具视图」同族纪律）；</li>
 * <li>{@link #sourceRef} 允许 {@code null}（＝无来源候选），<b>禁</b>写空串或字面量「无」
 *     （任务书 §7.4 注 3：与 {@code TOOL_EMPTY} 的「可达但零命中」语义混淆）；</li>
 * <li>{@link #idempotencyKey} 与 {@link #draftId} 在本代同值（均由
 *     {@link TicketDraftIdempotencyPolicy} 派生），列独立是为一一映射的外部可查性，
 *     冗余理由与代价见 ADR 第 5 节（任务书 §14 D-08 已批「保留」）。</li>
 * </ul>
 */
@Data
@NoArgsConstructor
@TableName("two_ticket_draft")
public class TwoTicketDraftPO {

    /** 自增主键（对外不暴露，外部一律用 {@link #draftId}）。 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 对外标识，前缀 {@code DR-}；禁与 D48 候选前缀 {@code CAND-} 同形。 */
    private String draftId;

    /** 幂等键全文；写入后不可变，全轮禁 UPDATE 本列（I3）。 */
    private String idempotencyKey;

    /** 服务端可信身份轴（{@code AuthContext.tenantId}）；禁来自请求体自报值。 */
    private String tenantId;

    /** 服务端可信身份轴（{@code AuthContext.userId}）；同上。 */
    private String actorUserId;

    /** 业务键：设备标识；无源禁造码。 */
    private String deviceIdentifier;

    /** 业务键：故障码；无源禁造。 */
    private String faultCode;

    /** {@code floorDiv(epochMillis, windowMillis)} 桶序号，与时区无关（§6.2-2）。 */
    private Long faultWindowBucket;

    /** 恒 {@code PENDING_APPROVAL}；本轮无第二条流转路径（I4）。 */
    private String status;

    /** 草稿正文，源自会话候选或用户明示；禁凭空补造。不参与幂等键（D-05）。 */
    private String symptomSummary;

    /** 来源候选标识（{@code CAND-…}），可空；空值不得写成「无」或空串。 */
    private String sourceRef;

    /** 业务时点＝桶函数唯一入参；禁服务器时钟回填。 */
    private LocalDateTime faultOccurredAt;

    /** 行创建时点，库层默认值生成。 */
    private LocalDateTime createdAt;

    /** 行更新时点，库层默认值生成；本轮无 UPDATE 路径，保留仅为防御未来扩面（D-09）。 */
    private LocalDateTime updatedAt;

    /** 状态列写入值（唯一合法态，禁在调用方拼字面量）。 */
    public static String statusColumnValue() {
        return TicketDraftStatus.PENDING_APPROVAL.name();
    }
}
