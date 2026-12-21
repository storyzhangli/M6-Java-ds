package com.zl.d68.workflow.failure;

import com.zl.d68.workflow.contract.WorkflowNodeContract;
import com.zl.d68.workflow.mainline.MainlineOutcome;
import com.zl.d68.workflow.mainline.MainlinePhase;
import com.zl.d68.workflow.mainline.MainlineRequest;
import com.zl.d68.workflow.mainline.MainlineResult;
import com.zl.d68.workflow.mainline.MainlineState;
import com.zl.d68.workflow.mainline.MainlineStepRecord;
import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.model.WorkflowNode;
import com.zl.d68.workflow.model.WorkflowStage;
import com.zl.d68.workflow.model.WorkflowVerdict;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static com.zl.d68.workflow.model.WorkflowNode.APPROVAL;
import static com.zl.d68.workflow.model.WorkflowNode.AUDIT;
import static com.zl.d68.workflow.model.WorkflowNode.AUTHZ;
import static com.zl.d68.workflow.model.WorkflowNode.CLASSIFY;
import static com.zl.d68.workflow.model.WorkflowNode.CONTEXT_LOAD;
import static com.zl.d68.workflow.model.WorkflowNode.EMIT;
import static com.zl.d68.workflow.model.WorkflowNode.RETRIEVE;
import static com.zl.d68.workflow.model.WorkflowNode.RISK_GATE;

/**
 * 恢复层测试夹具（合成节点契约＋合成 run 结果，供策略穷举与故障注入共用）。
 *
 * <p><b>为什么测试要自带契约表</b>：{@code RecoveryPolicy} 的第 1／2／3 闸读的是
 * {@code WorkflowContracts} 的在册声明，而在册八行的 {@code retryableOn} 只有
 * {@code RETRIEVE}（3 种）与 {@code EMIT}（2 种）、{@code APPROVAL}（1 种）非空——
 * 用真表无法构造「节点声明可重驱但前缀有写侧」这类组合，五闸中只有第 1 闸会被逼到。
 * 本夹具因此按<b>单节点</b>注入契约（{@link #contractTable}），
 * 使每个闸都能被单独证伪；同时在册表行为另由
 * {@code RecoveryPolicyTableTest#productionContractsNeverAuthorizeRedrive} 单独钉死，
 * 两者互不替代。</p>
 *
 * <p><b>夹具不仿造业务语义</b>：合成的只有<b>轴值</b>（枚举名、节点序、整数计数），
 * 无任何 Prompt／响应文本——与生产台账的零原文纪律同形，避免测试件成为原文的第二落点。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
final class RecoveryTestFixtures {

    /** 在册八节点的完整序（图与契约共用，禁在测试里另排一份顺序）。 */
    static final List<WorkflowNode> FULL_PATH = List.of(AUTHZ, CLASSIFY, CONTEXT_LOAD, RETRIEVE,
            RISK_GATE, EMIT, APPROVAL, AUDIT);

    /** 只到检索节点的短序（瞬态故障最常发生的位置）。 */
    static final List<WorkflowNode> PATH_TO_RETRIEVE = List.of(AUTHZ, CLASSIFY, CONTEXT_LOAD, RETRIEVE);

    /** 不含 CONTEXT_LOAD 的序（用来构造「前缀无写副作用」的可重驱场景）。 */
    static final List<WorkflowNode> READ_ONLY_PREFIX = List.of(AUTHZ, CLASSIFY, RETRIEVE);

    private RecoveryTestFixtures() {
    }

    // ---------- 合成契约 ----------

    /** 可重放节点（默认无任何失败种类被声明为可重试＝在册最严口径）。 */
    static WorkflowNodeContract replayable(WorkflowNode node) {
        return contract(node, true, EnumSet.noneOf(com.zl.d68.tool.ToolFailureKind.class));
    }

    /** 不可重放节点（重入即多落一行，如 CONTEXT_LOAD／AUDIT）。 */
    static WorkflowNodeContract writeBack(WorkflowNode node) {
        return contract(node, false, EnumSet.noneOf(com.zl.d68.tool.ToolFailureKind.class));
    }

    /** 可重放且声明了可重试种类的节点。 */
    static WorkflowNodeContract replayableOn(WorkflowNode node,
                                             com.zl.d68.tool.ToolFailureKind... kinds) {
        return contract(node, true, EnumSet.copyOf(List.of(kinds)));
    }

    private static WorkflowNodeContract contract(WorkflowNode node, boolean replaySafe,
                                                 Set<com.zl.d68.tool.ToolFailureKind> retryableOn) {
        return new WorkflowNodeContract(node, node.name() + "（合成）",
                "com.zl.d68.workflow.failure.RecoveryTestFixtures#contract",
                List.of(String.class), List.of("probe"), String.class,
                Set.of(WorkflowStage.ANSWERED),
                Set.copyOf(EnumSet.allOf(WorkflowFailureCode.class)),
                new WorkflowNodeContract.Repeatability(replaySafe, List.of(), retryableOn,
                        "测试合成契约：只为单独证伪 RecoveryPolicy 的某一闸而存在，"
                                + "不构成第二权威（生产装配恒走 WorkflowContracts::of）"));
    }

    /**
     * 按节点注入的契约查找函数；未登记的节点退化为「可重放且零声明」契约。
     *
     * <p>退化方向是<b>收紧</b>（空 {@code retryableOn} 意味着第 1 闸直接挡），
     * 因此测试漏登记只会让「不该放行」的用例继续不放行，不会造出假绿。</p>
     */
    static Function<WorkflowNode, WorkflowNodeContract> contractTable(
            Map<WorkflowNode, WorkflowNodeContract> table) {
        Map<WorkflowNode, WorkflowNodeContract> copy = new LinkedHashMap<>(table);
        return node -> copy.getOrDefault(node, replayable(node));
    }

    /** 单节点覆盖的便捷构造（多数用例只需要改一枚节点的声明）。 */
    static Function<WorkflowNode, WorkflowNodeContract> single(WorkflowNode node,
                                                               WorkflowNodeContract contract) {
        return contractTable(Map.of(node, contract));
    }

    // ---------- 合成 run 结果 ----------

    /** 一次正常收口的 run（末步无失败码）。 */
    static MainlineResult okRun(String runId, List<WorkflowNode> executed) {
        return run(runId, executed, null, null, WorkflowStage.ANSWERED);
    }

    /** 一次在第 {@code failNode} 处失败的 run。 */
    static MainlineResult failingRun(String runId, List<WorkflowNode> executed, WorkflowNode failNode,
                                     WorkflowFailureCode code, WorkflowStage failStage) {
        return run(runId, executed, failNode, code, failStage);
    }

    private static MainlineResult run(String runId, List<WorkflowNode> executed, WorkflowNode failNode,
                                      WorkflowFailureCode code, WorkflowStage failStage) {
        MainlineRequest request = request(runId);
        List<MainlineStepRecord> steps = new ArrayList<>(executed.size());
        int index = 0;
        for (WorkflowNode node : executed) {
            boolean failed = failNode != null && node == failNode;
            steps.add(new MainlineStepRecord(index, node, MainlinePhase.of(node),
                    failed ? failStage : WorkflowStage.ANSWERED,
                    failed ? WorkflowVerdict.REFUSE : WorkflowVerdict.ANSWER,
                    failed ? code : null, failed ? 1 : 0, 5L));
            index++;
        }
        MainlineStepRecord last = steps.get(steps.size() - 1);
        return new MainlineResult(runId, steps, List.of(MainlinePhase.of(executed.get(0)),
                MainlinePhase.of(last.node())),
                last.failed() ? MainlineOutcome.UPSTREAM_UNAVAILABLE : MainlineOutcome.ANSWERED,
                last.verdict(), last.stage(), last.failureCode(), true,
                MainlineState.start(request));
    }

    /** 入口形制的请求（runId 由调用方给定，便于断言重驱后的 runId 轴）。 */
    static MainlineRequest request(String runId) {
        return new MainlineRequest(runId, "two-fixture-tenant", "two-fixture-user", "two-fixture-owner",
                "two-fixture-session", runId, "equipment", "设备异响如何处理", List.of(), true, false);
    }

    /** 判定上下文（链标识＋首跑 runId＋失败事实）。 */
    static RecoveryContext context(String chainId, String runId, int attemptNo,
                                   WorkflowFailureCode code, WorkflowNode failNode,
                                   List<WorkflowNode> executed, long budgetRemainedMillis) {
        return new RecoveryContext(chainId, runId, attemptNo, code, failNode, executed,
                budgetRemainedMillis);
    }
}
