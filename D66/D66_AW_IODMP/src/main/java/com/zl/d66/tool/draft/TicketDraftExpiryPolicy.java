package com.zl.d66.tool.draft;

import com.zl.d66.tool.draft.TicketDraftStatus;

import java.time.Instant;

/**
 * 草稿审批过期的派生判定件（任务书 §5.3，A3；纯静态、零状态写、零 DDL）。
 *
 * <p>表无 {@code expires_at} 列（F12）→ 过期不落库，deadline 一律由
 * {@code created_at + ttl} 现算。三方法一律 {@code Instant now} 入参
 * （对齐 F17 {@code isUsableForEvidence(now, …)} 范式），<b>方法体内禁
 * {@code Instant.now()}</b>（§13 死路 5：真实时钟使 T8 边界不可重放）。</p>
 *
 * <p>单一权威：deadline 只在 {@link #deadlineOf} 计算一次，禁在别处重复
 * {@code createdAt.plusMillis}（任务书 §5.3 括注）。</p>
 */
public final class TicketDraftExpiryPolicy {

    /** 默认 TTL：24 h（app.tool.ticket-approval-ttl-millis，任务书 §5.3）。 */
    public static final long TTL_DEFAULT_MILLIS = 86_400_000L;

    /** TTL 合法下界：1 h。越界＝启动失败（禁静默回落，对齐 ticketDraftWindowMillis 校验风格）。 */
    public static final long TTL_MIN_MILLIS = 3_600_000L;

    /** TTL 合法上界：7 d。 */
    public static final long TTL_MAX_MILLIS = 604_800_000L;

    private TicketDraftExpiryPolicy() {
        throw new AssertionError("静态判定件禁实例化");
    }

    /** deadline 计算（单一权威）。 */
    public static Instant deadlineOf(Instant createdAt, long ttlMillis) {
        if (createdAt == null) {
            throw new IllegalArgumentException("deadlineOf 缺 created_at（TTL 基准不得凭空补造）");
        }
        return createdAt.plusMillis(ttlMillis);
    }

    /**
     * 审批可行性：仅 {@code stored == PENDING_APPROVAL} 且 {@code now <= deadline} 时可审。
     *
     * <p>边界口径（T8 断言基准）：{@code now == deadline} <b>可审</b>（闭区间），
     * {@code now == deadline + 1ms} 不可审。终态（APPROVED/REJECTED）恒不可再审；
     * EXPIRED 是视图态、不会作为 stored 出现在判定入口，防御性返回 false。</p>
     */
    public static boolean approvable(TicketDraftStatus stored, Instant now,
                                     Instant createdAt, long ttlMillis) {
        if (stored != TicketDraftStatus.PENDING_APPROVAL || now == null) {
            return false;
        }
        return !now.isAfter(deadlineOf(createdAt, ttlMillis));
    }

    /**
     * 视图态派生：PENDING 且已过期 → 显示 EXPIRED；其余原样返回。
     *
     * <p><b>写侧永不使用本方法的结果入库</b>（I6；§6.3 表第 5 行「禁写库为 EXPIRED」）。
     * 列表/详情响应须同时携带 stored（库内值）与本结果与 deadline 三字段（§5.3）。</p>
     */
    public static TicketDraftStatus viewStatusOf(TicketDraftStatus stored, Instant now,
                                                 Instant createdAt, long ttlMillis) {
        if (stored == TicketDraftStatus.PENDING_APPROVAL && now != null
                && now.isAfter(deadlineOf(createdAt, ttlMillis))) {
            return TicketDraftStatus.EXPIRED;
        }
        return stored;
    }
}
