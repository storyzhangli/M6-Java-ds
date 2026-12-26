package com.zl.d73.tool.draft;

import com.zl.d73.tool.draft.TicketDraftIdempotencyPolicy;

/**
 * 一次工单草稿建键/落库的决策快照（任务书 §7.1 N2、§3.4 决策件范式）。
 *
 * <p>范式来源：{@code ToolBudgetDecision}（D50 落地件，10 组件 record）。两条纪律原样复刻：</p>
 * <ol>
 * <li><b>不可变</b>：判定即快照，后续回读/命中不回改已出栈的视图；</li>
 * <li><b>拒绝态必须指明命中的闸</b>：{@code admitted=false} 且 {@code gate=NONE} 视为
 * 「谎报判定」，构造期直接抛（禁让调用方拿到一个不知道被谁拒了的对象）。</li>
 * </ol>
 *
 * <p><b>与预算决策件的差异（须记进 ADR 第 5 节）</b>：预算闸的拒绝是「同一请求本可成功，
 * 但因用量越界被挡」，故要外显三轴用量；幂等闸的拒绝是「这个业务事实不允许成为一份草稿」，
 * 是语义判定而非用量判定，故只外显闸名与草稿标识，<b>禁</b>把键明文/正文进视图（KP6 同源）。</p>
 *
 * @param admitted       是否放行（建键成功且落库面判定完成）
 * @param gate           命中闸名（{@link TicketDraftIdempotencyPolicy}#GATE_*；放行时为 {@code NONE}）
 * @param draftId        草稿对外标识（{@code DR-} + 32 hex；拒绝态为 {@code null}）
 * @param reused         是否命中既有草稿（{@code true}＝同键已存在，走 read-back；
 *                       {@code false}＝本次新建。<b>幂等命中非失败</b>，故 {@code reused=true}
 *                       时 {@code admitted} 仍为 {@code true}——任务书 §6.3：重复不是错误）
 * @param identityScoped 键是否含服务端身份轴（本轮写面恒 {@code true}；{@code false}
 *                       只可能来自「退化为两要素建键」的违令路径，构造期禁造）
 * @param keyPrefix      键前缀（外显用，与 {@code CAND-} 区分；禁空）
 */
public record TicketDraftDecision(
        boolean admitted,
        String gate,
        String draftId,
        boolean reused,
        boolean identityScoped,
        String keyPrefix
) {

    /**
     * 构造期不变量（任务书 §3.4：拒绝态必须指明命中的闸）。
     *
     * <p>三条断言逐一封死三类假话：</p>
     * <ul>
     * <li>拒绝但闸名为 {@code NONE} → 被谁拒的都不知道；</li>
     * <li>放行但闸名不是 {@code NONE} → 状态自相矛盾；</li>
     * <li>放行且无身份轴 → 即 §6.2-1 明令禁止的「两要素退化键」；</li>
     * <li>命中（{@code reused=true}）却无 {@code draftId} → 调用方拿到成功但没有标识，
     *     正是 任务书 §3.1 要求 read-back 的原因（照抄 prompt 版本回填的
     *     {@code catch → ignored} 即为此缺陷形态）。</li>
     * </ul>
     */
    public TicketDraftDecision {
        if (!admitted && TicketDraftIdempotencyPolicy.GATE_NONE.equals(gate)) {
            throw new IllegalArgumentException("拒绝判定必须指明命中的闸（禁 gate=NONE 的拒绝态）");
        }
        if (admitted && !TicketDraftIdempotencyPolicy.GATE_NONE.equals(gate)) {
            throw new IllegalArgumentException("放行判定的闸名必须为 NONE（实测=" + gate + "）");
        }
        if (admitted && !identityScoped) {
            throw new IllegalArgumentException("写面放行必须含服务端身份轴（禁退化为设备+窗口两要素建键）");
        }
        if (admitted && (draftId == null || draftId.isBlank())) {
            throw new IllegalArgumentException("放行判定必须携带 draftId（回读为空时禁放行）");
        }
        if (reused && (draftId == null || draftId.isBlank())) {
            throw new IllegalArgumentException("幂等命中必须回读同一 draftId（禁 reused 而标识为空）");
        }
        if (admitted && (keyPrefix == null || keyPrefix.isBlank())) {
            throw new IllegalArgumentException("放行判定必须外显键前缀（与 CAND- 区分）");
        }
    }

    /** 放行（本次新建）。 */
    public static TicketDraftDecision created(String draftId, String keyPrefix) {
        return new TicketDraftDecision(true, TicketDraftIdempotencyPolicy.GATE_NONE, draftId,
                false, true, keyPrefix);
    }

    /**
     * 放行（键已成立，<b>created/reused 终判待仓储</b>）。
     *
     * <p>{@code TicketDraftIdempotencyPolicy.evaluate} 只能断定「这个业务事实可以建键」，
     * 不能断定「库里还没有它」——后者是库层唯一键的结论。故本工厂用 {@code reused=false}
     * 表达「尚未判定」而非「判定为新建」，避免把端口层的乐观值当成事实。
     * 适配器必须再读仓储返回的决策件，禁复用本件的 {@code reused} 位。</p>
     */
    public static TicketDraftDecision keyBuilt(String draftId, String keyPrefix) {
        return new TicketDraftDecision(true, TicketDraftIdempotencyPolicy.GATE_NONE, draftId,
                false, true, keyPrefix);
    }

    /** 放行（同键命中既有草稿——非失败，返回同一标识）。 */
    public static TicketDraftDecision reused(String draftId, String keyPrefix) {
        return new TicketDraftDecision(true, TicketDraftIdempotencyPolicy.GATE_NONE, draftId,
                true, true, keyPrefix);
    }

    /** 拒绝（必须指明闸名；闸名非法即抛）。 */
    public static TicketDraftDecision rejected(String gate, String keyPrefix, String ignoredDetail) {
        if (gate == null || gate.isBlank()
                || TicketDraftIdempotencyPolicy.GATE_NONE.equals(gate)) {
            throw new IllegalArgumentException("拒绝判定必须指明命中的闸（禁 gate=NONE 的拒绝态）");
        }
        // 拒绝态无草稿标识、无身份轴可言（身份轴正是被拒原因之一），keyPrefix 仅在前缀已定时带上
        return new TicketDraftDecision(false, gate, null, false, false, keyPrefix);
    }

    /** 台账/日志共用的拒绝描述（既有码表语义，禁新码；细节值由适配器日志承载）。 */
    public String denyMessage() {
        return switch (gate) {
            case TicketDraftIdempotencyPolicy.GATE_IDENTITY ->
                    "缺少服务端可信身份（写面比读面更严，禁退化为设备+窗口两要素建键）";
            case TicketDraftIdempotencyPolicy.GATE_WINDOW ->
                    "故障窗口配置越界（合法 60000..86400000 ms，越界即启动失败，禁静默回落）";
            case TicketDraftIdempotencyPolicy.GATE_ARGS ->
                    "业务键轴缺失或字符集/长度越界（缺 faultOccurredAt 禁取 now() 补位）";
            default -> "建键判定异常（闸名未登记：" + gate + "）";
        };
    }
}
