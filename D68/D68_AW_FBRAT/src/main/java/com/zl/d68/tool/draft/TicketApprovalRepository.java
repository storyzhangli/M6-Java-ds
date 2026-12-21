package com.zl.d68.tool.draft;

import com.zl.d68.tool.draft.TwoTicketApprovalPO;

/**
 * 审批记录仓储端口（任务书 §11 A6；<b>三法封闭，只追加</b>）。
 *
 * <p>刻意仅 {@code insert / findByDraftId / findLatestEffectiveByDraft}，外加
 * {@code findByKey}（幂等重放 read-back 需要，计入只读法）——
 * <b>不存在</b> {@code update*}/{@code delete*}/{@code truncate*}/{@code saveOrUpdate}
 * 任何形态：这是 I5（审计链不可删）的结构化落法，对照 F15③ 旧审计链「带 DELETE」缺陷，
 *  不得复制（任务书 §7.3 T7 反射断言对象即本接口与其实现）。</p>
 *
 * <p>不继承任何自带写面的 MyBatis-Plus 基类（继承即白送违令方法，D51 同型纪律）。</p>
 */
public interface TicketApprovalRepository {

    /**
     * 追加一行审批记录（唯一写方法）。
     *
     * @return 影响行数；实现必须保证 1，异常值按 {@code DataUnavailableException} 上抛
     */
    int insert(TwoTicketApprovalPO po);

    /** 按幂等键回读（重放/撞键 read-back 面；空键即拒，同 D51 防御）。 */
    TwoTicketApprovalPO findByKey(String idempotencyKey);

    /** 按幂等键计数（对账与「重放不产生第二行」断言面，期望 0/1）。 */
    long countByKey(String idempotencyKey);

    /** 某草稿的全部审批记录（租户内，decided_at 升序；审计链视图）。 */
    java.util.List<TwoTicketApprovalPO> findByDraftId(String tenantId, String draftId);

    /** 某草稿当前生效裁决（effective=1 的唯一行；无则 null）。 */
    TwoTicketApprovalPO findLatestEffectiveByDraft(String tenantId, String draftId);
}
