package com.zl.d73.workflow.failure;

import com.zl.d73.workflow.failure.FailureSource;
import com.zl.d73.workflow.failure.RecoveryDecision;
import com.zl.d73.workflow.failure.RecoveryReason;
import com.zl.d73.workflow.state.WorkflowRunState;

/**
 * 恢复处置（ 第二权威轴，封闭 4 值）。
 *
 * <p><b>与失败码轴的分工</b>：{@link WorkflowFailureCode}（18 枚）回答「哪一步为什么失败」，
 * {@link FailureSource}（4 枚）回答「这类失败属于哪一族」，本件回答<b>「链接下来怎么做」</b>。
 * 三轴分开是 DEC-05 甲 的直接后果：如果把「可重驱」写成失败码上的一个布尔，
 * 同一枚码在工具面（{@code ToolRetryPolicy} 已允许 1..3 次）与工作流面就会给出互相矛盾的答案，
 * 而工作流面的正确答案往往确实是「不重驱」——因为重驱的代价是整链重放。</p>
 *
 * <p><b>终态映射零扩枚</b>：{@link #closingState()} 的取值只能落在
 * {@link WorkflowRunState} 在册 8 值内（{@code RecoveryStructureTest} 断言），
 * 本代不新增「重试耗尽」这类状态（DEC-04 甲／DEC-05 甲）。
 * 「重驱次数用尽」这件事由 {@link RecoveryReason}＃{@code BLOCKED_ATTEMPT_CAP}
 * ＋既有 {@code FAILED} 态共同表达，而不是靠第四枚终态。</p>
 *
 * @author 项目迭代（失败分支、重试与终止）
 */
public enum RecoveryDisposition {

    /**
     * 链级重驱：以<b>新 {@code runId}</b>、同一 {@code chainId} 再跑一次主链（DEC-02 甲／DEC-13 甲）。
     *
     * <p>不做节点就地重试的原因写在 {@code WorkflowEngine} 的 I1：
     * {@code visited} 集合使任何节点重入直接抛 {@code WF_INVARIANT_NODE_REENTRY}；
     * 而 {@code CONTEXT_LOAD} 的节点契约也自证「唯一的合法重跑方式是新建一次 run，禁就地重试」。
     * 本处置是四枚中<b>唯一不产生终态</b>的一枚。</p>
     */
    RETRY_REDRIVE(1, "链级重驱（新 runId，同 chainId）", true, WorkflowRunState.RUNNING),

    /**
     * 以既有产出收口：正常回答、受控拒答（零命中）、以及「不再重驱但结论已可外显」的臂。
     *
     * <p>归入本处置的条件是链已经给出了对外结论，只是它不是理想答案。
     * 状态轴的落点是 {@code SUCCEEDED}——这不是把拒答洗成成功：
     * {@code SUCCEEDED} 的在册语义是「AUDIT 步完成，正常收口」，
     * 对外结论仍由 {@code MainlineOutcome}/{@code WorkflowVerdict} 表达，两轴互不遮蔽
     * （沿用 {@code WorkflowEngine.RunResult#businessStep()} 立下的同一纪律）。</p>
     */
    CLOSE_WITH_ANSWER(2, "以既有产出收口", false, WorkflowRunState.SUCCEEDED),

    /**
     * 转人工：业务冲突族（证据互斥、幂等冲突、草稿过期、审计不可用）的唯一合法出口。
     *
     * <p>链状态轴落 {@code SUCCEEDED}（本轮请求已按受控方式处理并审计），
     * 结论轴由既有 {@code WorkflowVerdict.DEFER_TO_HUMAN}／
     * {@code MainlineOutcome.APPROVAL_PENDING} 承载。本代<b>不</b>在本件里推进审批状态机
     * （人工批准的唯一权威仍是 {@code TicketApprovalService}，DEC-01 甲）。</p>
     */
    DEFER_TO_HUMAN(3, "转人工收口", false, WorkflowRunState.SUCCEEDED),

    /**
     * 失败终止：不可恢复，或重试预算/链预算已尽。
     *
     * <p>{@link #closingState()} 的缺省值是 {@code FAILED}（节点失败、携带 error_code）；
     * 当 {@link RecoveryReason} 为 {@code BLOCKED_BY_CHAIN_BUDGET} 时，
     * {@code RecoveryPolicy} 会把落点改写成 {@code EXPIRED}（在册语义「执行超时」，DEC-04 甲）。
     * 这一改写发生在 {@link RecoveryDecision} 上，本枚举不自持分叉——
     * 否则「处置→状态」就有了两处定义。</p>
     */
    TERMINATE(4, "失败终止", false, WorkflowRunState.FAILED);

    /** 处置枚数（四枚封闭，禁扩）。 */
    public static final int WIDTH = 4;

    private final int seq;

    private final String description;

    private final boolean chainContinues;

    private final WorkflowRunState closingState;

    RecoveryDisposition(int seq, String description, boolean chainContinues, WorkflowRunState closingState) {
        this.seq = seq;
        this.description = description;
        this.chainContinues = chainContinues;
        this.closingState = closingState;
    }

    /** 机器码即枚举名。 */
    public String code() {
        return name();
    }

    public int seq() {
        return seq;
    }

    public String description() {
        return description;
    }

    /** 链是否继续推进（唯一为 {@code true} 的一枚是 {@link #RETRY_REDRIVE}）。 */
    public boolean chainContinues() {
        return chainContinues;
    }

    /**
     * 收口时在工作流状态轴上应当落的态（{@link #RETRY_REDRIVE} 给 {@code RUNNING}，
     * 表示「本 run 结束但链未结束」）。
     */
    public WorkflowRunState closingState() {
        return closingState;
    }

    /** 终态型处置（会结束整条链的三枚）。 */
    public boolean closesChain() {
        return !chainContinues;
    }
}
