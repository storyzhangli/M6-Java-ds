package com.zl.d68.workflow.failure;

/**
 * 恢复判定理由（D68 第三权威轴，封闭机读码；<b>不是</b>失败码）。
 *
 * <p><b>为什么单开一轴</b>：需求要「验证达到重试上限后终止」，而「上限已尽」与
 * 「上游失败」在失败码轴上是同一枚（都写 {@code TOOL_UPSTREAM_ERROR} 之类）。
 * 若把它们并进 {@code WorkflowFailureCode}，就要扩枚（DEC-05 甲 禁止，且会污染
 * 响应／台账／审计三处的对外码一致性判据）。本件把「<b>为什么做这个处置</b>」独立成轴，
 * 只进恢复台账与测试断言，<b>永不</b>进对外响应——对外仍只见既有 18 枚失败码。</p>
 *
 * <p><b>判定序即本枚举声明序</b>（{@code RecoveryPolicy} 必须按此顺序短路，
 * {@code RecoveryPolicyTableTest} 用全组合穷举验证「首个命中理由」的确定性）：
 * 先看节点声明（{@link #BLOCKED_BY_RETRYABLE_ON}），再看节点自身可重放性，
 * 再看已执行前缀的写副作用，再看次数上限，最后看链预算。
 * 顺序颠倒会改变可观测结果——例如把上限闸放在声明闸之前，
 * 会让一个「本来就禁重试」的节点被记成「重试耗尽」，属于把设计决定伪装成运行事故。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
public enum RecoveryReason {

    /** 本次 run 无失败码：链按既有结论收口，恢复层不介入判定。 */
    NO_FAILURE(1),

    /** 五闸全过，允许一次链级重驱。 */
    REDRIVE_ALLOWED(2),

    /** 第 1 闸：失败节点的契约 {@code Repeatability.retryableOn()} 不含本次失败种类。 */
    BLOCKED_BY_RETRYABLE_ON(3),

    /** 第 1.5 闸：失败码无法映射到在册 {@code ToolFailureKind}（映射表外的码一律视为不可重驱）。 */
    BLOCKED_BY_KIND_UNMAPPED(4),

    /** 第 2 闸：失败节点自身 {@code replaySafe=false}（重入即多落一行，属伪造轨迹）。 */
    BLOCKED_BY_NODE_REPLAY_UNSAFE(5),

    /** 第 3 闸：失败节点<b>之前</b>已执行过不可重放节点（典型为 {@code CONTEXT_LOAD} 写 PENDING 轮次）。 */
    BLOCKED_BY_WRITE_PREFIX(6),

    /** 第 4 闸：链重驱次数已达 {@code LoopGuard} 上限（需求所说「达到重试上限后终止」）。 */
    BLOCKED_BY_ATTEMPT_CAP(7),

    /** 第 5 闸：链预算（墙钟）已尽——落 {@code WorkflowRunState#EXPIRED} 而非 {@code FAILED}。 */
    BLOCKED_BY_CHAIN_BUDGET(8),

    /** 检索为空族：不重驱，以受控产出收口（在册 {@code MainlineOutcome#REFUSED_NO_EVIDENCE} 同轴）。 */
    FALLBACK_BY_EMPTY_EVIDENCE(9),

    /** 业务冲突族：不重驱，转人工（证据互斥禁择一洗白；幂等冲突同键不同载荷）。 */
    DEFER_BY_BUSINESS_CONFLICT(10);

    /** 理由枚数（封闭集，测试以此对账）。 */
    public static final int WIDTH = 10;

    /** 本轴是否为「放行重驱」类（仅 {@link #REDRIVE_ALLOWED} 与 {@link #NO_FAILURE} 两枚）。 */
    private static final int NON_BLOCKING_SEQ_CEILING = 2;

    private final int seq;

    RecoveryReason(int seq) {
        this.seq = seq;
    }

    /** 机器码即枚举名。 */
    public String code() {
        return name();
    }

    public int seq() {
        return seq;
    }

    /** 是否为拒绝重驱的闸（用于台账列 {@code blocked} 的派生，禁在别处再判一次）。 */
    public boolean blocking() {
        return seq > NON_BLOCKING_SEQ_CEILING;
    }
}
