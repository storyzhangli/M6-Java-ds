package com.zl.d70.workflow.failure;

import com.zl.d70.workflow.failure.RecoveryContext;
import com.zl.d70.workflow.failure.RecoveryDecision;
import com.zl.d70.workflow.mainline.MainlineRequest;
import com.zl.d70.workflow.mainline.MainlineResult;
import com.zl.d70.workflow.mainline.MainlineStepRecord;
import com.zl.d70.workflow.mainline.WorkflowMainline;
import com.zl.d70.workflow.model.WorkflowFailureCode;
import com.zl.d70.workflow.model.WorkflowNode;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 链尝试台账行（一次 run 一行；{@code two_workflow_recovery} 的内存形制）。
 *
 * <p><b>为什么必须有这张表（任务书 §1.6 G2）</b>：链级重驱每次都是<b>新 {@code runId}</b>
 * （{@code MainlineRequest.newRunId()}），而既有四张链路表全部以 {@code run_id} 为轴——
 * 跨 run 的「这条链已经试过几次」在库面上无处可查，内存计数器又随 run 结束即失效。
 * 没有这张表，「达到重试上限后终止」只能是一句注释。</p>
 *
 * <p><b>零原文纪律</b>：本行不含 Prompt、模型响应、工具载荷、节点路径串。
 * 输入侧只留 {@link #executedNodes}（长度事实）与 {@link #failedNode}（枚举名），
 * 与 {@code RouteDecisionPO} 连命中锚词都不落库是同一取向。</p>
 *
 * <p><b>只追加</b>：无 {@code version}、无 {@code updated_at}。改写重驱历史等于伪造执行轨迹
 * （{@code two_workflow_run} 的建表注释已把这条纪律写明：轨迹重放＝伪造）。</p>
 *
 * @param chainId           链标识（{@code WFC-}＋32 位十六进制）
 * @param runId             本次 run 标识（{@code WFS-}＋32 位十六进制）
 * @param tenantId          租户（服务端投影；空值归一为 {@link WorkflowMainline#UNATTRIBUTED}）
 * @param attemptNo         链内尝试序号，从 1 起且严格递增
 * @param source            失败源名；无失败写空串（对齐 {@code failure_code} 空串合法纪律）
 * @param failureCode       末次失败码名；无失败写空串
 * @param failedNode        失败节点名；无失败写空串
 * @param disposition       处置名（4 值封闭）
 * @param reason            判定理由名（10 值封闭）
 * @param closingState      本 run 在工作流状态轴的落点（在册 8 值之一）
 * @param executedNodes     本次 run 实际执行节点数
 * @param budgetRemainedMs  判定时的链剩余预算（毫秒，可为 0）
 * @param decidedAt         判定时刻（调用方时钟注入，禁组件内取系统时钟）
 * @author 项目迭代（失败分支、重试与终止）
 */
public record ChainAttemptRecord(String chainId,
                                 String runId,
                                 String tenantId,
                                 int attemptNo,
                                 String source,
                                 String failureCode,
                                 String failedNode,
                                 String disposition,
                                 String reason,
                                 String closingState,
                                 int executedNodes,
                                 long budgetRemainedMs,
                                 LocalDateTime decidedAt) {

    /** 空值占位（与 {@code MybatisRouteDecisionRepository.NO_FAILURE} 同口径：空串，禁「无」/NA）。 */
    public static final String NONE = "";

    /** 由判定结论与上下文派生一行（唯一构造便捷口，禁调用方手拼字符串轴）。 */
    public static ChainAttemptRecord of(RecoveryContext ctx, RecoveryDecision decision,
                                        String rawTenantId, LocalDateTime decidedAt) {
        Objects.requireNonNull(ctx, "ctx 不可为 null");
        Objects.requireNonNull(decision, "decision 不可为 null");
        WorkflowFailureCode code = decision.failureCode();
        WorkflowNode failedNode = ctx.failedNode();
        return new ChainAttemptRecord(decision.chainId(), decision.runId(), identity(rawTenantId),
                decision.attemptNo(),
                decision.source() == null ? NONE : decision.source().name(),
                code == null ? NONE : code.name(),
                failedNode == null ? NONE : failedNode.name(),
                decision.disposition().name(), decision.reason().name(),
                decision.closingState().code(),
                ctx.executedCount(), Math.max(0L, ctx.chainBudgetRemainedMillis()), decidedAt);
    }

    /** 身份列归一（复用主链在册哨兵，禁在本层另立第二个「未归因」写法）。 */
    public static String identity(String raw) {
        if (raw == null || raw.isBlank()) {
            return WorkflowMainline.UNATTRIBUTED;
        }
        return raw.trim();
    }

    /** 从链上已执行节点序列派生「执行了几个节点」（图与台账互检用）。 */
    public static int countExecuted(List<WorkflowNode> executedNodes) {
        return executedNodes == null ? 0 : executedNodes.size();
    }

    /** 首跑 runId 便捷推导（入口侧 trace 轴与本表 run_id 的对账锚）。 */
    public static String firstRunIdOf(MainlineResult result) {
        return Objects.requireNonNull(result, "result 不可为 null").runId();
    }

    /** 失败步投影（控制器与测试共用，避免两处各写一份「取最后失败步」）。 */
    public static MainlineStepRecord lastFailedStepOf(MainlineResult result) {
        List<MainlineStepRecord> failed = result.failedSteps();
        return failed.isEmpty() ? null : failed.get(failed.size() - 1);
    }

    /** 与 {@link MainlineRequest#newRunId()} 同族的形态校验（run 轴必须是 {@code WFS-}＋32hex）。 */
    public static boolean isRunIdForm(String runId) {
        return runId != null && runId.startsWith("WFS-") && runId.length() == 36;
    }
}
