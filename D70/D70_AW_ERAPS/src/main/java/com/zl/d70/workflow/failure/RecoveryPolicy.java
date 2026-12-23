package com.zl.d70.workflow.failure;

import com.zl.d70.tool.ToolFailureClassifier;
import com.zl.d70.tool.ToolFailureKind;
import com.zl.d70.tool.ToolSideEffect;
import com.zl.d70.workflow.contract.WorkflowContracts;
import com.zl.d70.workflow.contract.WorkflowNodeContract;
import com.zl.d70.workflow.failure.FailureSource;
import com.zl.d70.workflow.failure.LoopGuard;
import com.zl.d70.workflow.failure.RecoveryContext;
import com.zl.d70.workflow.failure.RecoveryDecision;
import com.zl.d70.workflow.failure.RecoveryDisposition;
import com.zl.d70.workflow.failure.RecoveryReason;
import com.zl.d70.workflow.model.WorkflowFailureCode;
import com.zl.d70.workflow.model.WorkflowNode;
import com.zl.d70.workflow.state.WorkflowRunState;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * 恢复策略（当日交付物②「恢复策略」的可执行形态；纯函数，零 Spring、零库读写）。
 *
 * <p><b>它解决的是本仓的一个既成事实（任务书 §1.6 G1）</b>：
 * {@code WorkflowNodeContract.Repeatability.retryableOn} 从 D64 起就在八行契约里逐节点声明
 * 「哪些失败种类允许自动重试」，但全仓 {@code main} 侧<b>没有任何一处消费它</b>
 * （现扫命中仅声明处、注释、构造器与一处测试）。本件是第一个消费点：
 * 判定序第 1 闸直接读契约集合，因此「检索为空不重驱」「越权不重驱」「写侧不重驱」
 * 不再是注释，而是可被故障注入逼出来的行为。</p>
 *
 * <p><b>三段交集，不新增判据（DEC-06 甲）</b>：一枚失败能否触发链级重驱，等于
 * {@code FailureSource}（族） ∩ {@code Repeatability.retryableOn}（节点声明）
 * ∩ {@code ToolFailureClassifier.isRetryable}（在册矩阵） ∩ 前缀无写副作用 ∩ 预算与上限。
 * 本件不写「某码可直接重试」这类白名单——那会成为第四处重试口径。</p>
 *
 * <p><b>节点副作用档的投影规则（必须外显，否则是本件最大的误读点）</b>：
 * 工具面的 {@code ToolSideEffect} 描述的是<b>一次工具调用</b>的副作用，
 * 而工作流节点不等同一次调用。本件按节点契约的 {@code replaySafe} 做保守投影：
 * {@code replaySafe=true → REMOTE_READ}（在册矩阵里 {@code UPSTREAM_ERROR} 对远程读<b>不放行</b>，
 * 于是产出轴失败在链上更难重驱，方向是收紧）；{@code replaySafe=false → DB_WRITE}
 * （矩阵里 {@code DB_WRITE} 恒不放行，与在册 I1 硬禁同值）。
 * 投影只做单向收紧，绝不放宽——这是本件与在册矩阵之间的兼容声明。</p>
 *
 * <p><b>可测性</b>：契约取用器 {@code contracts} 可注入（缺省＝{@link WorkflowContracts#of}）。
 * 注入点只为让单测能构造「合成节点契约」以穷举五闸，不构成第二权威——
 * 生产装配路径永远走 {@link #standard()}，缺省取用器即在册表。</p>
 *
 * @author 项目迭代（失败分支、重试与终止）
 */
public final class RecoveryPolicy {

    /** 判定闸数（五闸＋两族前置，供测试与文档对账）。 */
    public static final int GATE_COUNT = 5;

    /** 失败码 → 在册失败种类的封闭映射表（表外一律视为「不可映射」，即不可重驱）。 */
    private static final Map<WorkflowFailureCode, ToolFailureKind> CODE_TO_KIND = buildCodeToKind();

    private final Function<WorkflowNode, WorkflowNodeContract> contracts;

    private final int redriveCap;

    /** 生产装配唯一入口（在册契约表＋在册上限）。 */
    public static RecoveryPolicy standard() {
        return new RecoveryPolicy(WorkflowContracts::of, LoopGuard.CHAIN_REDRIVE_CAP);
    }

    public RecoveryPolicy(Function<WorkflowNode, WorkflowNodeContract> contracts, int redriveCap) {
        this.contracts = Objects.requireNonNull(contracts, "contracts 不可为 null");
        LoopGuard.validateCap(redriveCap);
        this.redriveCap = redriveCap;
        FailureSource.assertPartitioned();
    }

    private static Map<WorkflowFailureCode, ToolFailureKind> buildCodeToKind() {
        Map<WorkflowFailureCode, ToolFailureKind> m = new EnumMap<>(WorkflowFailureCode.class);
        // 只映射「瞬态故障」语义的三枚；其余 15 枚留在表外（表外＝不可重驱，fail-closed）。
        // TOOL_DATA_UNAVAILABLE 刻意<b>不</b>入表：它属 EVIDENCE_EMPTY 族，在族闸处即收口
        // （数据源不可读＝本轮无据可依，按在册受控拒答处置，不用重复外呼掩盖缺数据）。
        m.put(WorkflowFailureCode.TOOL_UPSTREAM_ERROR, ToolFailureKind.UPSTREAM_ERROR);
        m.put(WorkflowFailureCode.TOOL_TIMEOUT, ToolFailureKind.TIMEOUT);
        m.put(WorkflowFailureCode.MODEL_TIMEOUT, ToolFailureKind.TIMEOUT);
        return Collections.unmodifiableMap(m);
    }

    public int redriveCap() {
        return redriveCap;
    }

    /** 在册映射表大小（测试以此钉死「只有三枚码具备瞬态语义」）。 */
    public static int mappedCodeCount() {
        return CODE_TO_KIND.size();
    }

    /** 失败码 → 在册失败种类（表外返回空，禁在此造新种类）。 */
    public static Optional<ToolFailureKind> kindOf(WorkflowFailureCode code) {
        return code == null ? Optional.empty() : Optional.ofNullable(CODE_TO_KIND.get(code));
    }

    /**
     * 判定一次恢复处置。
     *
     * @param ctx 本轮事实快照（非空）
     * @return 结论（自校验件，三轴关系在构造期已闭合）
     */
    public RecoveryDecision decide(RecoveryContext ctx) {
        Objects.requireNonNull(ctx, "ctx 不可为 null");
        int upperBound = LoopGuard.chainStepUpperBound(redriveCap);

        if (!ctx.failed()) {
            return close(ctx, null, null, RecoveryDisposition.CLOSE_WITH_ANSWER,
                    RecoveryReason.NO_FAILURE, WorkflowRunState.SUCCEEDED, upperBound);
        }
        FailureSource source = FailureSource.of(ctx.failureCode());
        switch (source) {
            case EVIDENCE_EMPTY:
                // 空结果是确定性判定而非瞬态故障：重驱只会重复外呼，不会变出证据（在册受控拒答同轴）
                return close(ctx, source, ctx.failureCode(), RecoveryDisposition.CLOSE_WITH_ANSWER,
                        RecoveryReason.FALLBACK_BY_EMPTY_EVIDENCE, WorkflowRunState.SUCCEEDED, upperBound);
            case BUSINESS_CONFLICT:
                // 冲突类再跑一次不会让冲突消失：证据互斥禁择一洗白、幂等冲突同键不同载荷即 409
                return close(ctx, source, ctx.failureCode(), RecoveryDisposition.DEFER_TO_HUMAN,
                        RecoveryReason.DEFER_BY_BUSINESS_CONFLICT, WorkflowRunState.SUCCEEDED, upperBound);
            case TOOL_FAILURE:
            case MODEL_TIMEOUT:
            default:
                return decideTransient(ctx, source, upperBound);
        }
    }

    /** 瞬态族（工具失败／模型超时）的五闸判定。 */
    private RecoveryDecision decideTransient(RecoveryContext ctx, FailureSource source, int upperBound) {
        WorkflowNode failedNode = ctx.failedNode();
        WorkflowNodeContract contract = contracts.apply(failedNode);
        if (contract == null) {
            throw new IllegalStateException("WF_POLICY_CONTRACT_MISSING: " + failedNode
                    + " 取不到节点契约（在册表缺行即装配事故，禁降级放行）");
        }
        WorkflowNodeContract.Repeatability repeatability = contract.repeatability();

        // 闸 0：失败种类可映射性
        Optional<ToolFailureKind> kind = kindOf(ctx.failureCode());
        if (kind.isEmpty()) {
            return terminate(ctx, source, RecoveryReason.BLOCKED_BY_KIND_UNMAPPED, upperBound);
        }
        // 闸 1：节点契约声明（G1 的落点——retryableOn 在此第一次真正被执行）
        if (!repeatability.retryableOn().contains(kind.get())) {
            return terminate(ctx, source, RecoveryReason.BLOCKED_BY_RETRYABLE_ON, upperBound);
        }
        // 闸 2：节点自身可重放性 ＋ 在册矩阵（投影只收紧不放宽，见类注释）
        ToolSideEffect projected = repeatability.replaySafe()
                ? ToolSideEffect.REMOTE_READ : ToolSideEffect.DB_WRITE;
        if (!repeatability.replaySafe()) {
            return terminate(ctx, source, RecoveryReason.BLOCKED_BY_NODE_REPLAY_UNSAFE, upperBound);
        }
        if (!ToolFailureClassifier.isRetryable(projected, kind.get())) {
            return terminate(ctx, source, RecoveryReason.BLOCKED_BY_RETRYABLE_ON, upperBound);
        }
        // 闸 3：失败之前已执行过不可重放节点（典型＝CONTEXT_LOAD 已落 PENDING 轮次，重驱必多落一条）
        for (WorkflowNode prefix : ctx.prefixBeforeFailure()) {
            WorkflowNodeContract passed = contracts.apply(prefix);
            if (passed == null) {
                throw new IllegalStateException("WF_POLICY_CONTRACT_MISSING: 前缀节点 " + prefix
                        + " 取不到契约");
            }
            if (!passed.repeatability().replaySafe()) {
                return terminate(ctx, source, RecoveryReason.BLOCKED_BY_WRITE_PREFIX, upperBound);
            }
        }
        // 闸 4：重驱上限（需求「达到重试上限后终止」的直接执行点）
        if (LoopGuard.redriveExhausted(ctx.attemptNo(), redriveCap)) {
            return terminate(ctx, source, RecoveryReason.BLOCKED_BY_ATTEMPT_CAP, upperBound);
        }
        // 闸 5：链墙钟预算
        if (ctx.chainBudgetRemainedMillis() <= 0L) {
            return close(ctx, source, ctx.failureCode(), RecoveryDisposition.TERMINATE,
                    RecoveryReason.BLOCKED_BY_CHAIN_BUDGET, WorkflowRunState.EXPIRED, upperBound);
        }
        return new RecoveryDecision(ctx.chainId(), ctx.runId(), ctx.attemptNo(), source,
                ctx.failureCode(), RecoveryDisposition.RETRY_REDRIVE, RecoveryReason.REDRIVE_ALLOWED,
                WorkflowRunState.RUNNING, redriveCap, upperBound);
    }

    private RecoveryDecision terminate(RecoveryContext ctx, FailureSource source, RecoveryReason reason,
                                       int upperBound) {
        return close(ctx, source, ctx.failureCode(), RecoveryDisposition.TERMINATE, reason,
                WorkflowRunState.FAILED, upperBound);
    }

    private RecoveryDecision close(RecoveryContext ctx, FailureSource source, WorkflowFailureCode code,
                                   RecoveryDisposition disposition, RecoveryReason reason,
                                   WorkflowRunState state, int upperBound) {
        return new RecoveryDecision(ctx.chainId(), ctx.runId(), ctx.attemptNo(), source, code,
                disposition, reason, state, redriveCap, upperBound);
    }
}
