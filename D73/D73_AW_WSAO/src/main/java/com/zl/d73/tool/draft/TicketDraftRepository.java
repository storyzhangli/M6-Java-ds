package com.zl.d73.tool.draft;

import com.zl.d73.tool.draft.TicketDraftDecision;
import com.zl.d73.tool.draft.TicketDraftExpiryPolicy;
import com.zl.d73.tool.draft.TicketDraftIdempotencyPolicy;
import com.zl.d73.tool.draft.TicketDraftStatus;
import com.zl.d73.tool.draft.TwoTicketDraftPO;
import com.zl.d73.tool.port.DataUnavailableException;

/**
 * 工单草稿仓储端口（任务书 §7.1 N4； 扩为四法，见 §11 A8/A8b）。
 *
 * <p><b>D51 原口径</b>：「三法封闭，且刻意没有第四法」（{@code findByKey} /
 * {@code insertReturningExisting} / {@code countByKey}）——不存在任何 {@code update*}/
 * {@code delete*} 形态，是任务书 D51 §5.2 I3/I4 的结构化落法：范围声明写进注释会被
 * 下一个人加个 update 破功，所以接口面本身即边界。</p>
 *
 * <p><b> 改判（D-01 已批）</b>：需求①引入人工审批流转后，「恒 PENDING_APPROVAL」不再
 * 成立，端口按最小必要原则<b>只开一个窄方法</b> {@link #updateStatusIfPending}：
 * WHERE 前置条件硬编码 {@code status='PENDING_APPROVAL'}（CAS），Java 层无任何自由
 * SET 面——目标态仅允许 APPROVED/REJECTED，非待审行为不可达。依旧不存在
 * {@code delete*}/{@code saveOrUpdate}/{@code removeById}；{@code EXPIRED} 是视图态，
 * 由 {@link TicketDraftExpiryPolicy} 现算，任何实现落库 EXPIRED 即违 I6。</p>
 *
 * <p>同理，本接口<b>不继承</b> {@code com.baomidou.mybatisplus.extension.repository.Repository}
 * 一类自带 {@code remove/update} 面的基类——继承即白送违令方法。</p>
 *
 * <p>并发正确性的落点在库层唯一键 {@code uk_two_ticket_draft_key}（建草稿面）与
 * {@link #updateStatusIfPending} 的影响行数（审批 CAS 面，任务书 §5.2）。</p>
 */
public interface TicketDraftRepository {

    /**
     * 按幂等键回读。
     *
     * @return 命中行；<b>无行返回 {@code null}</b>（「不存在」是合法业务态，禁抛异常、
     *         禁返回一条造出来的空壳行）
     */
    TwoTicketDraftPO findByKey(String idempotencyKey);

    /**
     * 幂等插入（任务书 §3.1 修正形态）：
     * {@code check → insert → catch DuplicateKeyException → read-back → 返回同一份}。
     *
     * <p>与既有先例 {@code MybatisPromptTemplateVersionRepository#archive} 的关键差异：
     * 那边是「归档失败可忽略」（{@code catch → ignored}），这边是「调用方必须拿到标识」，
     * 所以撞键后<b>必须回读</b>；回读为空时禁返回 {@code null}、禁伪装 reused，
     * 而是抛 {@code DataUnavailableException} 交 service 落
     * {@code TOOL_DATA_UNAVAILABLE}（任务书 §6.3 表末行）。</p>
     *
     * @param po 待插入行，{@code idempotencyKey}/{@code draftId} 必须已由
     *           {@link TicketDraftIdempotencyPolicy} 计算完成
     * @return 放行态决策件：本次新建 {@code reused=false}；同键已存在 {@code reused=true}
     *         且 {@code draftId} 为库中既有行的标识
     * @throws DataUnavailableException 撞键后回读为空
     */
    TicketDraftDecision insertReturningExisting(TwoTicketDraftPO po);

    /**
     * 同键行数（并发族与对账断言面）。
     *
     * <p>存在意义：任务书 §9.2 否决线 3 明令「断言只写没有异常抛出而不查库计数 → 无法证伪
     * 生成了 3 行但返回了第 1 行」。本方法就是那条「查库计数」的合法入口，
     * 期望值恒为 0 或 1（唯一约束在位时不可能 ≥2）。</p>
     */
    long countByKey(String idempotencyKey);

    /**
     * CAS 状态流转（ 唯一新增写面，任务书 §5.2/§11 A8）：
     * {@code UPDATE two_ticket_draft SET status=target WHERE draft_id=? AND tenant_id=?
     * AND status='PENDING_APPROVAL'}。
     *
     * <p>影响行数即抢审胜负：1=本次裁决生效；0=已被他人裁决或态非待审（业务冲突，
     * 由服务层映射 4095 ALREADY_DECIDED 语义位）。{@code updated_at} 由库层
     * {@code ON UPDATE CURRENT_TIMESTAMP(6)} 自动推进（D51 DDL 注 3 的预留恰在本代触发，
     * Java 层禁再显式 SET，保持单一权威）。</p>
     *
     * @param target 仅允许 {@code APPROVED}/{@code REJECTED}；传 PENDING_APPROVAL/EXPIRED
     *               即编程错误，构造入口抛
     */
    int updateStatusIfPending(String draftId, String tenantId, TicketDraftStatus target);
}
