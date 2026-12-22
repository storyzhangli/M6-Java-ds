package com.zl.d69.workflow.resume;

import java.time.LocalDateTime;

/**
 * 审批写入<b>之前</b>的只读探询口（P1-01 第 5、6 条的落点）。
 *
 * <p><b>为什么需要这一层</b>：R1 把权限／幂等／时效判定全权委托给在册
 * {@code TicketApprovalService#approve}，于是任何一次调用——哪怕草稿不存在、哪怕这条
 * 执行根本没挂在审批位上——都会<b>先落一行审批记录</b>（注定不生效的败方路径也落
 * {@code effective=false} 行，见 D-03 回溯设计）。R2 任务书的验收口径已改为
 * 「非法状态下审批写操作调用次数为 0」，因此必须有一个<b>只读</b>的前置探询口，
 * 让服务在触到写路径之前就完成判定。</p>
 *
 * <p><b>本口只读，且零权威</b>：它不解释规则、不做决策（决策仍在
 * {@code ApprovalFlowPolicy}），只把「草稿可见性轴」与「该幂等键是否已有裁决」
 * 两件事从库里取回来。跨租户一律返 {@code null}（与在册 {@code approve} 的
 * 「不存在与跨租户同型同码 D-05」口径一致，禁泄露他租户字段值）。</p>
 *
 * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
 */
public interface ApprovalPreflightReader {

    /**
     * 读草稿的绑定轴（只读，不可见即 {@code null}）。
     *
     * @param tenantId 可信租户（必须与草稿行同值，否则视为不可见）
     * @param draftId  草稿标识
     */
    DraftAxis findVisibleDraft(String tenantId, String draftId);

    /**
     * 读该幂等键上的历史裁决（只读，无历史即 {@code null}）。
     *
     * <p>在册 {@code TicketApprovalRepository#findByKey} 只按键检索（键本身内嵌租户轴），
     * 本口额外要求<b>租户二次对账</b>：回读行的 {@code tenant_id} 与入参不符即视为无历史并返
     * {@code null}——否则一次跨租户的键碰撞就能替别人「已经裁过」，把恢复判成重复（T15）。</p>
     *
     * @param tenantId       可信租户
     * @param idempotencyKey 由在册 {@code TicketApprovalIdempotencyPolicy#keyOf} 现算的键
     */
    ApprovalAxis findApprovalByKey(String tenantId, String idempotencyKey);

    /**
     * 草稿绑定轴（用于把「审批对象」与「挂起执行」绑到同一条链上，P1-01 第 4 条）。
     *
     * @param tenantId    草稿所属租户
     * @param actorUserId 草稿创建人（与挂起 run 的 {@code user_id} 对账）
     * @param statusRaw   草稿库内态原文（逐字，交 {@code TicketDraftStatus} 解析，禁本口自解释）
     * @param createdAt   草稿创建时刻（时效轴来源之一）
     * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
     */
    record DraftAxis(String tenantId, String actorUserId, String statusRaw, LocalDateTime createdAt) {

        /** 轴位数（结构测试现算对账）。 */
        public static final int AXIS_WIDTH = 4;

        public DraftAxis {
            if (tenantId == null || tenantId.isBlank()) {
                throw new IllegalArgumentException("RS_REJECT_TENANT_BLANK: 草稿轴必须带租户，"
                        + "无租户的可见性判定等于跨租户放行");
            }
            statusRaw = statusRaw == null ? "" : statusRaw;
            actorUserId = actorUserId == null ? "" : actorUserId;
        }
    }

    /**
     * 历史裁决轴。
     *
     * @param approvalId      审批标识
     * @param decision        裁决原文（APPROVED／REJECTED）
     * @param effective       是否生效
     * @param expiredAtApply  裁决时是否已过期
     * @author 项目迭代（R2：审批前置校验、恢复可靠性与异常收口）
     */
    record ApprovalAxis(String approvalId, String decision, boolean effective,
                        boolean expiredAtApply) {

        /** 轴位数（结构测试现算对账）。 */
        public static final int AXIS_WIDTH = 4;

        public ApprovalAxis {
            if (approvalId == null || approvalId.isBlank()) {
                throw new IllegalArgumentException("RS_REJECT_APPROVAL_BLANK: 有历史行则必有审批标识");
            }
            decision = decision == null ? "" : decision;
        }

        /** 该历史裁决是否已终结本次审批（生效或已裁过，均不得再写一次）。 */
        public boolean decided() {
            return effective || !decision.isEmpty();
        }
    }
}
