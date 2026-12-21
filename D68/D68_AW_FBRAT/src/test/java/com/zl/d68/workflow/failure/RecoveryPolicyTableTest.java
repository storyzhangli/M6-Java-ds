package com.zl.d68.workflow.failure;

import com.zl.d68.tool.ToolFailureKind;
import com.zl.d68.workflow.WorkflowDefinition;
import com.zl.d68.workflow.contract.WorkflowNodeContract;
import com.zl.d68.workflow.model.WorkflowFailureCode;
import com.zl.d68.workflow.model.WorkflowNode;
import com.zl.d68.workflow.model.WorkflowStage;
import com.zl.d68.workflow.state.WorkflowRunState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RP 族｜恢复策略判定序全表（当日交付物②「恢复策略」的可执行判据）。
 *
 * <p><b>本类最重要的一条是 RP-05</b>：它用<b>在册</b>契约表（{@code WorkflowContracts::of}）
 * 对 8 节点 × 18 失败码全组合穷举，断言<b>没有任何一格</b>会得到 {@code RETRY_REDRIVE}。
 * 这不是缺陷，而是本代必须外显的结论——在册声明下，N1／N2 的 {@code retryableOn} 为空集，
 * 而 N4 之后的前缀必然包含不可重放的 {@code CONTEXT_LOAD}（DEC-12 甲 恒不重驱）。
 * 于是「链级重驱」这一机制在<b>当前生产链上永远不会被触发</b>，它的正确性只能由
 * 合成契约（RP-06～RP-13）逐闸证明，而生产面由 RP-05 钉住「确实不会重驱」。
 * 把这两件事分开写清楚，比伪造一个「生产也会重驱」的假绿更有价值（D69 议题见 §16）。</p>
 *
 * @author D68 项目迭代（失败分支、重试与终止）
 */
@DisplayName("RP 族｜RecoveryPolicy 判定序与全表闭合")
class RecoveryPolicyTableTest {

    private static final String CHAIN = "WFC-0123456789abcdef0123456789abcdef";

    private static final String RUN = "WFS-0123456789abcdef0123456789abcdef";

    private final RecoveryPolicy production = RecoveryPolicy.standard();

    @Test
    @DisplayName("RP-01 无失败即收口，恢复层不介入（CLOSE_WITH_ANSWER／NO_FAILURE／SUCCEEDED）")
    void noFailureClosesWithoutRedrive() {
        RecoveryDecision d = production.decide(RecoveryContext.noFailure(CHAIN, RUN, 1,
                RecoveryTestFixtures.FULL_PATH, 1000L));
        assertEquals(RecoveryDisposition.CLOSE_WITH_ANSWER, d.disposition());
        assertEquals(RecoveryReason.NO_FAILURE, d.reason());
        assertEquals(WorkflowRunState.SUCCEEDED, d.closingState());
        assertFalse(d.permitsRedrive());
        assertFalse(d.retryStopped());
    }

    @ParameterizedTest(name = "{0} -> 空检索族")
    @EnumSource(WorkflowFailureCode.class)
    @DisplayName("RP-02 每枚在册码都有唯一处置（全 18 枚穷举，禁未覆盖码走到默认分支）")
    void everyCodeYieldsExactlyOneDisposition(WorkflowFailureCode code) {
        WorkflowNode node = nodeOwning(code);
        RecoveryDecision d = production.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1, code, node,
                RecoveryTestFixtures.FULL_PATH, 1000L));
        assertEquals(FailureSource.of(code), d.source(), code + " 的源必须与分区表一致");
        assertEquals(code, d.failureCode());
        assertFalse(d.permitsRedrive(), "在册契约下不得放行重驱（与 RP-05 同判据）");
        assertTrue(d.closingState().terminal() || d.closingState() == WorkflowRunState.RUNNING,
                code + " 的落点必须是在册 8 态之一");
        if (d.reason().blocking()) {
            assertTrue(d.disposition().closesChain(), code + " 拒绝类理由必须收口");
        }
    }

    @Test
    @DisplayName("RP-03 检索为空族三枚一律以受控产出收口，不重驱也不终止")
    void emptyEvidenceClosesWithAnswer() {
        for (WorkflowFailureCode code : FailureSource.EVIDENCE_EMPTY.codes()) {
            RecoveryDecision d = production.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1, code,
                    nodeOwning(code), RecoveryTestFixtures.FULL_PATH, 1000L));
            assertEquals(RecoveryDisposition.CLOSE_WITH_ANSWER, d.disposition(), code + " 处置漂移");
            assertEquals(RecoveryReason.FALLBACK_BY_EMPTY_EVIDENCE, d.reason(), code + " 理由漂移");
            assertEquals(WorkflowRunState.SUCCEEDED, d.closingState());
        }
    }

    @Test
    @DisplayName("RP-04 业务冲突族五枚一律转人工（再跑一次不会让冲突消失）")
    void businessConflictDefersToHuman() {
        for (WorkflowFailureCode code : FailureSource.BUSINESS_CONFLICT.codes()) {
            RecoveryDecision d = production.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1, code,
                    nodeOwning(code), RecoveryTestFixtures.FULL_PATH, 1000L));
            assertEquals(RecoveryDisposition.DEFER_TO_HUMAN, d.disposition(), code + " 处置漂移");
            assertEquals(RecoveryReason.DEFER_BY_BUSINESS_CONFLICT, d.reason(), code + " 理由漂移");
            assertFalse(d.retryStopped(), "转人工不是失败终止（对外无 5xx 语义）");
        }
    }

    @Test
    @DisplayName("RP-05 在册契约全组合（8 节点×18 码）无一次重驱被放行——本代的核心事实")
    void productionContractsNeverAuthorizeRedrive() {
        List<String> redriven = new ArrayList<>();
        int cells = 0;
        for (WorkflowNode node : WorkflowDefinition.NODES) {
            for (WorkflowFailureCode code : WorkflowFailureCode.values()) {
                cells++;
                RecoveryDecision d = production.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1,
                        code, node, RecoveryTestFixtures.FULL_PATH, 1000L));
                if (d.disposition() == RecoveryDisposition.RETRY_REDRIVE) {
                    redriven.add(node + "/" + code);
                }
            }
        }
        assertEquals(WorkflowDefinition.NODES.size() * WorkflowFailureCode.values().length, cells);
        assertEquals(List.of(), redriven,
                "在册声明下出现重驱即说明契约表被改动或本判据失效；当前在册事实是 N1/N2 空声明"
                        + "且 N4 之后前缀含不可重放的 CONTEXT_LOAD");
    }

    @Test
    @DisplayName("RP-06 合成契约五闸全过：唯一会得到 RETRY_REDRIVE 的形状")
    void syntheticContractAllowsRedrive() {
        RecoveryPolicy policy = new RecoveryPolicy(
                RecoveryTestFixtures.single(WorkflowNode.RETRIEVE, retrieveContract()), 1);
        RecoveryDecision d = policy.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1,
                WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE,
                RecoveryTestFixtures.READ_ONLY_PREFIX, 1000L));
        assertEquals(RecoveryDisposition.RETRY_REDRIVE, d.disposition());
        assertEquals(RecoveryReason.REDRIVE_ALLOWED, d.reason());
        assertEquals(WorkflowRunState.RUNNING, d.closingState(), "重驱轮不得落终态");
        assertEquals(ToolFailureKind.TIMEOUT, RecoveryPolicy.kindOf(
                WorkflowFailureCode.TOOL_TIMEOUT).orElseThrow());
        assertEquals("RETRY_REDRIVE|REDRIVE_ALLOWED|RUNNING", d.machineCode());
    }

    @Test
    @DisplayName("RP-07 第 4 闸：尝试号达上限即终止（需求「达到重试上限后终止」的直接证据）")
    void attemptCapTerminates() {
        RecoveryPolicy policy = redriveCapablePolicy(1);
        RecoveryDecision d = policy.decide(RecoveryTestFixtures.context(CHAIN, RUN, 2,
                WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE,
                RecoveryTestFixtures.READ_ONLY_PREFIX, 1000L));
        assertEquals(RecoveryDisposition.TERMINATE, d.disposition());
        assertEquals(RecoveryReason.BLOCKED_BY_ATTEMPT_CAP, d.reason());
        assertEquals(WorkflowRunState.FAILED, d.closingState());
    }

    @Test
    @DisplayName("RP-08 第 5 闸：预算耗尽落 EXPIRED 而非 FAILED（DEC-04 甲 的两态分工）")
    void chainBudgetTerminatesAsExpired() {
        RecoveryPolicy policy = redriveCapablePolicy(2);
        RecoveryDecision d = policy.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1,
                WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE,
                RecoveryTestFixtures.READ_ONLY_PREFIX, 0L));
        assertEquals(RecoveryDisposition.TERMINATE, d.disposition());
        assertEquals(RecoveryReason.BLOCKED_BY_CHAIN_BUDGET, d.reason());
        assertEquals(WorkflowRunState.EXPIRED, d.closingState());
        // 负值同样按耗尽处置（时钟回拨不得被当成「还有余量」）
        assertEquals(WorkflowRunState.EXPIRED, policy.decide(RecoveryTestFixtures.context(CHAIN, RUN,
                1, WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE,
                RecoveryTestFixtures.READ_ONLY_PREFIX, -5L)).closingState());
    }

    @Test
    @DisplayName("RP-09 第 2 闸：失败节点自身不可重放即终止（重入＝多落一行）")
    void nonReplayableNodeBlocks() {
        RecoveryPolicy policy = new RecoveryPolicy(RecoveryTestFixtures.single(WorkflowNode.AUDIT,
                RecoveryTestFixtures.writeBack(WorkflowNode.AUDIT)), 1);
        RecoveryDecision d = policy.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1,
                WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.AUDIT,
                RecoveryTestFixtures.FULL_PATH, 1000L));
        // AUDIT 契约未声明 retryableOn，先被第 1 闸挡下——本例同时证明闸序：声明闸在可重放闸之前
        assertEquals(RecoveryReason.BLOCKED_BY_RETRYABLE_ON, d.reason());
        // 单独构造「声明可重放但节点不可重放」的形状以逼出第 2 闸
        RecoveryPolicy second = new RecoveryPolicy(RecoveryTestFixtures.single(WorkflowNode.AUDIT,
                declaredUnreplayable(WorkflowNode.AUDIT)), 1);
        RecoveryDecision d2 = second.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1,
                WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.AUDIT,
                List.of(WorkflowNode.AUDIT), 1000L));
        assertEquals(RecoveryDisposition.TERMINATE, d2.disposition());
        assertEquals(RecoveryReason.BLOCKED_BY_NODE_REPLAY_UNSAFE, d2.reason());
    }

    @Test
    @DisplayName("RP-10 第 3 闸：前缀含不可重放节点即终止（CONTEXT_LOAD 已落轮次）")
    void writePrefixBlocks() {
        Map<WorkflowNode, WorkflowNodeContract> table = new LinkedHashMap<>();
        table.put(WorkflowNode.RETRIEVE, retrieveContract());
        table.put(WorkflowNode.CONTEXT_LOAD, RecoveryTestFixtures.writeBack(WorkflowNode.CONTEXT_LOAD));
        RecoveryPolicy policy = new RecoveryPolicy(RecoveryTestFixtures.contractTable(table), 1);
        RecoveryDecision d = policy.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1,
                WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE,
                RecoveryTestFixtures.PATH_TO_RETRIEVE, 1000L));
        assertEquals(RecoveryDisposition.TERMINATE, d.disposition());
        assertEquals(RecoveryReason.BLOCKED_BY_WRITE_PREFIX, d.reason());
        assertEquals(WorkflowRunState.FAILED, d.closingState());
    }

    @Test
    @DisplayName("RP-11 第 1.5 闸：映射表外的码即便节点声明可重放也终止")
    void unmappedCodeBlocks() {
        RecoveryPolicy policy = redriveCapablePolicy(1);
        RecoveryDecision d = policy.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1,
                WorkflowFailureCode.TOOL_ARGS_INVALID, WorkflowNode.RETRIEVE,
                RecoveryTestFixtures.READ_ONLY_PREFIX, 1000L));
        assertEquals(RecoveryDisposition.TERMINATE, d.disposition());
        assertEquals(RecoveryReason.BLOCKED_BY_KIND_UNMAPPED, d.reason());
        assertEquals(WorkflowRunState.FAILED, d.closingState());
    }

    @Test
    @DisplayName("RP-12 闸序证据：声明闸优先于上限闸（不把「本就禁重试」伪装成「重试耗尽」）")
    void declarationGatePrecedesCapGate() {
        Map<WorkflowNode, WorkflowNodeContract> table = new LinkedHashMap<>();
        table.put(WorkflowNode.RETRIEVE, RecoveryTestFixtures.replayable(WorkflowNode.RETRIEVE));
        table.put(WorkflowNode.CONTEXT_LOAD, RecoveryTestFixtures.writeBack(WorkflowNode.CONTEXT_LOAD));
        RecoveryPolicy policy = new RecoveryPolicy(RecoveryTestFixtures.contractTable(table), 1);
        RecoveryDecision d = policy.decide(RecoveryTestFixtures.context(CHAIN, RUN, 9,
                WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE,
                RecoveryTestFixtures.PATH_TO_RETRIEVE, 1000L));
        assertEquals(RecoveryReason.BLOCKED_BY_RETRYABLE_ON, d.reason(),
                "attempt=9 已超上限，但声明闸在前，必须先报「节点本就不允许重试」");
    }

    @Test
    @DisplayName("RP-13 在册矩阵收紧方向：UPSTREAM_ERROR 对远程读不放行，TIMEOUT 放行")
    void matrixProjectionOnlyTightens() {
        RecoveryPolicy timeoutPolicy = redriveCapablePolicy(1);
        assertEquals(RecoveryDisposition.RETRY_REDRIVE, timeoutPolicy.decide(
                RecoveryTestFixtures.context(CHAIN, RUN, 1, WorkflowFailureCode.TOOL_TIMEOUT,
                        WorkflowNode.RETRIEVE, RecoveryTestFixtures.READ_ONLY_PREFIX, 1000L))
                .disposition());
        Map<WorkflowNode, WorkflowNodeContract> table = new LinkedHashMap<>();
        table.put(WorkflowNode.RETRIEVE, RecoveryTestFixtures.replayableOn(WorkflowNode.RETRIEVE,
                ToolFailureKind.UPSTREAM_ERROR));
        RecoveryPolicy upstreamPolicy = new RecoveryPolicy(
                RecoveryTestFixtures.contractTable(table), 1);
        RecoveryDecision d = upstreamPolicy.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1,
                WorkflowFailureCode.TOOL_UPSTREAM_ERROR, WorkflowNode.RETRIEVE,
                RecoveryTestFixtures.READ_ONLY_PREFIX, 1000L));
        assertEquals(RecoveryDisposition.TERMINATE, d.disposition(),
                "在册 isRetryable(REMOTE_READ, UPSTREAM_ERROR) 为假，投影只收紧不放宽");
        assertEquals(RecoveryReason.BLOCKED_BY_RETRYABLE_ON, d.reason());
    }

    @Test
    @DisplayName("RP-14 装配闸：重驱上限越界或契约取用器为 null 即装配失败")
    void policyAssemblyGuards() {
        assertThrows(IllegalArgumentException.class,
                () -> new RecoveryPolicy(RecoveryTestFixtures.contractTable(Map.of()), 3));
        assertThrows(NullPointerException.class,
                () -> new RecoveryPolicy(null, 1));
        assertEquals(LoopGuard.CHAIN_REDRIVE_CAP, RecoveryPolicy.standard().redriveCap());
        assertEquals(RecoveryPolicy.GATE_COUNT, 5, "五闸在册（族前置另计，见类注释）");
        assertEquals(3, RecoveryPolicy.mappedCodeCount(),
                "具备瞬态语义的失败码在册 3 枚（TOOL_DATA_UNAVAILABLE 属空检索族，刻意不入表）");
    }

    @Test
    @DisplayName("RP-15 契约缺行即抛，不降级放行（fail-closed）")
    void missingContractRowThrows() {
        RecoveryPolicy policy = new RecoveryPolicy(node -> null, 1);
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> policy.decide(RecoveryTestFixtures.context(CHAIN, RUN, 1,
                        WorkflowFailureCode.TOOL_TIMEOUT, WorkflowNode.RETRIEVE,
                        RecoveryTestFixtures.READ_ONLY_PREFIX, 1000L)));
        assertTrue(ex.getMessage().startsWith("WF_POLICY_CONTRACT_MISSING"), "实=" + ex.getMessage());
    }

    // ---------- 夹具 ----------

    /** 能走完全程的五闸策略（RETRIEVE 声明 TIMEOUT 可重驱，前缀只含可重放节点）。 */
    private static RecoveryPolicy redriveCapablePolicy(int cap) {
        Map<WorkflowNode, WorkflowNodeContract> table = new LinkedHashMap<>();
        table.put(WorkflowNode.RETRIEVE, retrieveContract());
        return new RecoveryPolicy(RecoveryTestFixtures.contractTable(table), cap);
    }

    private static WorkflowNodeContract retrieveContract() {
        return RecoveryTestFixtures.replayableOn(WorkflowNode.RETRIEVE, ToolFailureKind.TIMEOUT);
    }

    /** 声明可重驱但节点不可重放的形状（只为逼出第 2 闸而存在）。 */
    private static WorkflowNodeContract declaredUnreplayable(WorkflowNode node) {
        return new WorkflowNodeContract(node, node.name() + "（合成不可重放）",
                "com.zl.d68.workflow.failure.RecoveryPolicyTableTest#declaredUnreplayable",
                List.of(String.class), List.of("probe"), String.class,
                java.util.Set.of(WorkflowStage.ANSWERED),
                java.util.Set.of(WorkflowFailureCode.TOOL_TIMEOUT),
                new WorkflowNodeContract.Repeatability(false, List.of(),
                        java.util.Set.of(ToolFailureKind.TIMEOUT),
                        "合成形状：声明允许重试但节点不可重放，用来单独证伪第 2 闸"));
    }

    /** 按在册契约表找「能产出该码」的节点（找不到则退回 ENTRY，仅为构造上下文）。 */
    private static WorkflowNode nodeOwning(WorkflowFailureCode code) {
        for (WorkflowNode node : WorkflowDefinition.NODES) {
            if (com.zl.d68.workflow.contract.WorkflowContracts.of(node).allows(code)) {
                return node;
            }
        }
        return WorkflowDefinition.ENTRY;
    }
}
