package com.zl.d70.workflow.failure;

import com.zl.d70.workflow.failure.LoopGuard;
import com.zl.d70.workflow.failure.RecoveryReason;
import com.zl.d70.workflow.model.WorkflowFailureCode;
import com.zl.d70.workflow.model.WorkflowNode;

import java.util.List;
import java.util.Objects;

/**
 * 恢复判定的输入（一次 run 结束后的事实快照，纯数据、零判定）。
 *
 * <p><b>字段为什么只到「节点名＋码＋序」这个粒度</b>：判定所需的全部权威都在
 * {@code WorkflowContracts}（节点四要素）与 {@link LoopGuard}（预算常量）里，
 * 本件只负责把「这一轮实际发生了什么」递进去。若在此携带模型响应原文、Prompt 或工具载荷，
 * 恢复台账就会变成用户文本的第二副本（DEC-07 甲 的零凭据／零原文纪律，
 * 与前代派发投影表「连命中锚词都不落库」是同一取向）。</p>
 *
 * <p><b>{@code executedNodes} 是写副作用闸的唯一证据源</b>：判定「失败节点之前有没有跑过
 * 不可重放节点」不能靠猜，必须看实际执行序。该序直接取
 * {@code MainlineResult#nodeSequence()}（由引擎逐步 append，与 {@code WorkflowEngine.Step#index()}
 * 同轴），因此本件的构造点天然是「事实的投影」而非「调用方的自述」。</p>
 *
 * @param chainId                   链标识（{@code WFC-}＋32 位十六进制），同一用户请求的多次 run 共享
 * @param runId                     本次 run 标识（{@code WFS-}＋32 位十六进制）
 * @param attemptNo                 本 run 在链内的序号，从 1 起（1＝首跑，2＝第一次重驱）
 * @param failureCode               末次失败码；{@code null}＝本轮无失败（走 {@link RecoveryReason#NO_FAILURE}）
 * @param failedNode                产出该失败码的节点；{@code failureCode} 非空时不可为 null
 * @param executedNodes             本次 run 实际执行过的节点序（含失败节点与审计节点）
 * @param chainBudgetRemainedMillis 链墙钟剩余预算（毫秒），由 {@code LoopGuard#CHAIN_DEADLINE_MILLIS} 减已耗时派生
 * @author 项目迭代（失败分支、重试与终止）
 */
public record RecoveryContext(String chainId,
                              String runId,
                              int attemptNo,
                              WorkflowFailureCode failureCode,
                              WorkflowNode failedNode,
                              List<WorkflowNode> executedNodes,
                              long chainBudgetRemainedMillis) {

    public RecoveryContext {
        executedNodes = executedNodes == null ? List.of() : List.copyOf(executedNodes);
        Objects.requireNonNull(chainId, "chainId 不可为 null");
        Objects.requireNonNull(runId, "runId 不可为 null");
        if (chainId.isBlank() || runId.isBlank()) {
            throw new IllegalArgumentException("WF_RC_REJECT_BLANK: chainId/runId 不可为空白");
        }
        if (attemptNo < LoopGuard.FIRST_ATTEMPT) {
            throw new IllegalArgumentException("WF_RC_REJECT_ATTEMPT: attemptNo 必须 >= "
                    + LoopGuard.FIRST_ATTEMPT + "（实=" + attemptNo + "）");
        }
        if (failureCode != null && failedNode == null) {
            throw new IllegalArgumentException("WF_RC_REJECT_NODE_MISSING: 有失败码必须给出失败节点，"
                    + "否则节点契约闸无从判定（code=" + failureCode + "）");
        }
        if (failureCode != null && !executedNodes.contains(failedNode)) {
            throw new IllegalArgumentException("WF_RC_REJECT_NODE_NOT_EXECUTED: " + failedNode
                    + " 不在本次实际执行序 " + executedNodes + " 内（判定不能引用没跑过的节点）");
        }
    }

    /** 无失败快捷构造（链正常收口时用，禁调用方自己造 {@code null} 组合）。 */
    public static RecoveryContext noFailure(String chainId, String runId, int attemptNo,
                                           List<WorkflowNode> executedNodes,
                                           long chainBudgetRemainedMillis) {
        return new RecoveryContext(chainId, runId, attemptNo, null, null, executedNodes,
                chainBudgetRemainedMillis);
    }

    /** 是否失败态（本件唯一的布尔派生点，禁在策略外再判 {@code failureCode != null}）。 */
    public boolean failed() {
        return failureCode != null;
    }

    /** 失败节点在已执行序中的位次（从 0 起；无失败返回 -1）。 */
    public int failedIndex() {
        return failedNode == null ? -1 : executedNodes.indexOf(failedNode);
    }

    /** 失败节点之前的节点（写副作用闸的作用域；含空表）。 */
    public List<WorkflowNode> prefixBeforeFailure() {
        int index = failedIndex();
        if (index <= 0) {
            return List.of();
        }
        return List.copyOf(executedNodes.subList(0, index));
    }

    /** 已执行节点数（进恢复台账的 {@code executed_nodes} 列，零节点名原文）。 */
    public int executedCount() {
        return executedNodes.size();
    }

    /** 投影面：只有轴值，禁含任何文本（与 {@code MainlineRequest#toString()} 同一纪律）。 */
    @Override
    public String toString() {
        return "RecoveryContext{chain=" + chainId + ", run=" + runId + ", attempt=" + attemptNo
                + ", failureCode=" + (failureCode == null ? "" : failureCode.name())
                + ", failedNode=" + (failedNode == null ? "" : failedNode.name())
                + ", executed=" + executedNodes.size()
                + ", budgetRemainedMs=" + chainBudgetRemainedMillis + "}";
    }
}
