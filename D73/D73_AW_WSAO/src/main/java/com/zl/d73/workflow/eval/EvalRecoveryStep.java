package com.zl.d73.workflow.eval;

import com.zl.d73.workflow.eval.EvalIds;
import com.zl.d73.workflow.failure.FailureSource;
import com.zl.d73.workflow.failure.RecoveryContext;
import com.zl.d73.workflow.failure.RecoveryDisposition;
import com.zl.d73.workflow.model.WorkflowFailureCode;
import com.zl.d73.workflow.model.WorkflowNode;
import com.zl.d73.workflow.state.WorkflowRunState;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 失败恢复轴的样例输入与预期（对齐在册 {@code RecoveryContext}／{@code RecoveryDecision}）。
 *
 * <p><b>本代不复算恢复判定</b>：处置结论一律由 {@code RecoveryPolicy.standard().decide(ctx)}
 * 现给（DEC-04 甲）。本件只负责把数据集里的六条事实轴还原成在册上下文，
 * 并保存"这一例应当得到什么处置"的预期。这样做的直接收益是：一旦前代策略表被改动，
 * 首轮结果会立刻翻面，而不是被本包的复刻逻辑悄悄吸收掉。</p>
 *
 * <p><b>四类失败源的覆盖纪律</b>（需求原话："对检索为空、工具失败、模型超时与业务冲突定义
 * 可恢复和终止状态"）：{@link #expectedSource()} 让每例显式声明它落在哪一源上，
 * 装载侧据此核对"声明源＝策略现算源"——这比只比对最终处置更能定位改动位置
 * （源变了而处置恰好没变的情况，只比处置是看不出来的）。</p>
 *
 * @param seedCaseId            标识种子（样例标识）
 * @param failureCode           失败码（{@link WorkflowFailureCode} 名；空串＝本轮无失败）
 * @param failedNode            失败节点（{@link WorkflowNode} 名；{@code failureCode} 为空时必须为空）
 * @param executedNodes         已执行节点序（{@link WorkflowNode} 名列表；含失败节点）
 * @param attemptNo             本轮次（{@code >= LoopGuard.FIRST_ATTEMPT}）
 * @param budgetRemainedMillis  链墙钟剩余预算（可为 0 或负数，用于覆盖预算闸）
 * @param expectedSource        预期失败源（{@link FailureSource} 名；无失败时传空串）
 * @param expectedDisposition   预期处置（{@link RecoveryDisposition} 名）
 * @param expectedClosingState  预期收口执行态（{@link WorkflowRunState} 名）
 * @param expectedReason        预期判定码（在册 {@code RecoveryReason} 名）
 * @param expectedRedrive       预期是否允许链级重驱
 * @author 项目迭代（工作流评测集与业务成功标准）
 */
public record EvalRecoveryStep(String seedCaseId,
                               String failureCode,
                               String failedNode,
                               List<String> executedNodes,
                               int attemptNo,
                               long budgetRemainedMillis,
                               String expectedSource,
                               String expectedDisposition,
                               String expectedClosingState,
                               String expectedReason,
                               boolean expectedRedrive) {

    /** 本轴字段位数（结构测试与交付物同源引用）。 */
    public static final int AXIS_WIDTH = 11;

    public EvalRecoveryStep {
        Objects.requireNonNull(seedCaseId, "seedCaseId");
        executedNodes = executedNodes == null ? List.of() : List.copyOf(executedNodes);
        failureCode = trimToEmpty(failureCode);
        failedNode = trimToEmpty(failedNode);
        expectedSource = trimToEmpty(expectedSource);
        expectedDisposition = requireText(expectedDisposition, "expectedDisposition");
        expectedClosingState = requireText(expectedClosingState, "expectedClosingState");
        expectedReason = requireText(expectedReason, "expectedReason");
        if (failureCode.isEmpty() != failedNode.isEmpty()) {
            throw new IllegalArgumentException("WF_EVAL_RECOVERY_AXIS_MISMATCH: 失败码与失败节点必须同时给出或同时为空"
                    + "（实 code=" + failureCode + ", node=" + failedNode + "）");
        }
        if (!failureCode.isEmpty()) {
            WorkflowFailureCode.valueOf(failureCode);
            WorkflowNode.valueOf(failedNode);
            FailureSource.valueOf(requireText(expectedSource, "expectedSource"));
            if (!executedNodes.contains(failedNode)) {
                throw new IllegalArgumentException("WF_EVAL_RECOVERY_NODE_UNEXECUTED: " + failedNode
                        + " 不在已执行序 " + executedNodes + " 内（在册上下文本身就会拒这种轴组合）");
            }
        }
        for (String node : executedNodes) {
            WorkflowNode.valueOf(node);
        }
        RecoveryDisposition.valueOf(expectedDisposition);
        WorkflowRunState.valueOf(expectedClosingState);
        com.zl.d73.workflow.failure.RecoveryReason.valueOf(expectedReason);
        if (attemptNo < com.zl.d73.workflow.failure.LoopGuard.FIRST_ATTEMPT) {
            throw new IllegalArgumentException("WF_EVAL_RECOVERY_ATTEMPT: attemptNo=" + attemptNo
                    + " 低于在册首轮次 " + com.zl.d73.workflow.failure.LoopGuard.FIRST_ATTEMPT);
        }
    }

    /** 还原为在册判定上下文（唯一出口）。 */
    public RecoveryContext toContext() {
        List<WorkflowNode> executed = new ArrayList<>(executedNodes.size());
        for (String node : executedNodes) {
            executed.add(WorkflowNode.valueOf(node));
        }
        if (failureCode.isEmpty()) {
            return RecoveryContext.noFailure(EvalIds.chainId(seedCaseId), EvalIds.runId(seedCaseId),
                    attemptNo, executed, budgetRemainedMillis);
        }
        return new RecoveryContext(EvalIds.chainId(seedCaseId), EvalIds.runId(seedCaseId), attemptNo,
                WorkflowFailureCode.valueOf(failureCode), WorkflowNode.valueOf(failedNode),
                executed, budgetRemainedMillis);
    }

    public FailureSource expectedSourceEnum() {
        return expectedSource.isEmpty() ? null : FailureSource.valueOf(expectedSource);
    }

    public RecoveryDisposition expectedDispositionEnum() {
        return RecoveryDisposition.valueOf(expectedDisposition);
    }

    public WorkflowRunState expectedClosingStateEnum() {
        return WorkflowRunState.valueOf(expectedClosingState);
    }

    /** 本例是否声明了失败（用于分桶：正常收口与失败收口的判据不同）。 */
    public boolean carriesFailure() {
        return !failureCode.isEmpty();
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private static String requireText(String value, String axis) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("WF_EVAL_RECOVERY_AXIS_BLANK: 恢复轴 " + axis + " 不可为空");
        }
        return value.trim();
    }
}
