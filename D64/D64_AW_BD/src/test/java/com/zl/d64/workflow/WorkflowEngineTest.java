package com.zl.d64.workflow;

import com.zl.d64.workflow.contract.WorkflowContracts;
import com.zl.d64.workflow.model.WorkflowFailureCode;
import com.zl.d64.workflow.model.WorkflowNode;
import com.zl.d64.workflow.model.WorkflowStage;
import com.zl.d64.workflow.model.WorkflowVerdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代次归属：新增测试类（任务书 §5.2 WF-3 族／S93–S101；判据＝§15-13「链路不变量可被违例反证」）。
 *
 * <p><b>口径</b>：引擎是纯函数（DEC-01 甲），节点内动作由 {@link WorkflowEngine.NodeDecider}
 * 桩件给出，因此本族只证<b>链路基形</b>——收口、步序、越界拒绝，不证业务行为
 * （业务行为由在册 R1/R2/N/V5 族负责，本代未改其语义）。桩件返回的每个阶段态与失败码
 * 都必须先过 {@code WorkflowContracts} 的集合闸，故"合法桩件"本身也是契约表的一次消费。</p>
 *
 * <p><b>不用 Mockito</b>：桩件是显式 lambda，返回值可穷举；避免"空返回制造假绿"
 * （项目规则 §5 第 4 条）。</p>
 */
@DisplayName("D64 WF-3a｜引擎链路不变量 I1–I4（S93–S101，9 例）")
class WorkflowEngineTest {

    /** 8 节点全链桩件：EMIT 走 DEFER_TO_HUMAN，故含 APPROVAL。 */
    private static WorkflowEngine.Decision legal(WorkflowNode node) {
        return switch (node) {
            case AUTHZ -> WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
            case CLASSIFY -> WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
            case CONTEXT_LOAD -> WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
            case RETRIEVE -> WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
            case RISK_GATE -> WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
            case EMIT -> WorkflowEngine.Decision.proceed(WorkflowVerdict.DEFER_TO_HUMAN,
                    WorkflowStage.PENDING_APPROVAL);
            case APPROVAL -> WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER,
                    WorkflowStage.APPROVED);
            case AUDIT -> WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER, WorkflowStage.TOOL_OK);
        };
    }

    @Test
    @DisplayName("S93 全链正向：8 步、路径逐字等值、audited=true、终态步为 AUDIT")
    void fullChainRunsAndCloses() {
        WorkflowEngine.RunResult r = WorkflowEngine.run("WFR-ut-full",
                (node, prev, history) -> legal(node));
        assertEquals(8, r.size());
        assertEquals("AUTHZ>CLASSIFY>CONTEXT_LOAD>RETRIEVE>RISK_GATE>EMIT>APPROVAL>AUDIT", r.path());
        assertTrue(r.audited());
        assertEquals(WorkflowNode.AUDIT, r.steps().get(r.size() - 1).node());
        assertEquals(WorkflowStage.APPROVED, r.steps().get(6).decision().stage(),
                "APPROVAL 步的阶段必须透传（终态轴可对账）");
        for (WorkflowEngine.Step s : r.steps()) {
            assertEquals(s.node().position(), s.index() + 1, "步序与位次必须同轴");
            assertEquals(s.node().name(), s.code());
        }
    }

    @Test
    @DisplayName("S94 42 组（节点×裁决）驱动：每条 run 都以 AUDIT 收口")
    void everyRouteReachesAudit() {
        int runs = 0;
        for (WorkflowNode branch : WorkflowNode.values()) {
            if (branch == WorkflowNode.AUDIT) {
                continue;
            }
            for (WorkflowVerdict v : WorkflowVerdict.values()) {
                WorkflowEngine.RunResult r = WorkflowEngine.run("WFR-ut-" + branch + "-" + v,
                        (node, prev, history) -> node == branch
                                ? WorkflowEngine.Decision.proceed(v, pickStage(node, v))
                                : legal(node));
                assertEquals(WorkflowNode.AUDIT, r.steps().get(r.size() - 1).node(),
                        branch + "/" + v + " 未收口，路径=" + r.path());
                assertTrue(r.audited());
                runs++;
            }
        }
        assertEquals(42, runs, "统计口径：非终态节点 7 × 裁决 6");
    }

    @Test
    @DisplayName("S95 I1：全部 42 条 run 的路径零重节点（重入在本拓扑下结构不可达）")
    void noNodeIsVisitedTwice() {
        int runs = 0;
        for (WorkflowNode branch : WorkflowNode.values()) {
            if (branch == WorkflowNode.AUDIT) {
                continue;
            }
            for (WorkflowVerdict v : WorkflowVerdict.values()) {
                WorkflowEngine.RunResult r = WorkflowEngine.run("WFR-ut-i1-" + branch + "-" + v,
                        (node, prev, history) -> node == branch
                                ? WorkflowEngine.Decision.proceed(v, pickStage(node, v))
                                : legal(node));
                Set<WorkflowNode> distinct = new HashSet<>();
                for (WorkflowEngine.Step s : r.steps()) {
                    assertTrue(distinct.add(s.node()), "重入：" + s.node() + " 路径=" + r.path());
                }
                assertEquals(r.size(), distinct.size());
                runs++;
            }
        }
        assertEquals(42, runs);
    }

    @Test
    @DisplayName("S96 桩件返回 null → WF_INVARIANT_DECISION_NULL（禁「没结论也往下走」）")
    void nullDecisionRejected() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> WorkflowEngine.run("WFR-ut-null", (node, prev, history) -> null));
        assertTrue(ex.getMessage().startsWith("WF_INVARIANT_DECISION_NULL"), ex.getMessage());
    }

    @Test
    @DisplayName("S97 I4：阶段态越出该节点契约声明集 → WF_INVARIANT_STAGE_OFF_CONTRACT")
    void stageOffContractRejected() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> WorkflowEngine.run("WFR-ut-stage", (node, prev, history) ->
                        node == WorkflowNode.AUTHZ
                                ? WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER,
                                        WorkflowStage.EXPIRED)
                                : legal(node)));
        assertTrue(ex.getMessage().startsWith("WF_INVARIANT_STAGE_OFF_CONTRACT"), ex.getMessage());
        assertTrue(ex.getMessage().contains("AUTHZ"), ex.getMessage());
    }

    @Test
    @DisplayName("S98 I4：失败码越出该节点失败集 → WF_INVARIANT_CODE_OFF_CONTRACT")
    void codeOffContractRejected() {
        assertFalseInAuthz();
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> WorkflowEngine.run("WFR-ut-code", (node, prev, history) ->
                        node == WorkflowNode.AUTHZ
                                ? WorkflowEngine.Decision.failed(WorkflowVerdict.REFUSE,
                                        WorkflowStage.DENIED, WorkflowFailureCode.APPROVAL_TICKET_EXPIRED)
                                : legal(node)));
        assertTrue(ex.getMessage().startsWith("WF_INVARIANT_CODE_OFF_CONTRACT"), ex.getMessage());
    }

    private static void assertFalseInAuthz() {
        assertTrue(!WorkflowContracts.of(WorkflowNode.AUTHZ)
                .allows(WorkflowFailureCode.APPROVAL_TICKET_EXPIRED), "前置：该码不在 AUTHZ 集内");
    }

    @Test
    @DisplayName("S99 裁决缺失 → WF_INVARIANT_VERDICT_NULL（引擎侧另有一道闸）")
    void nullVerdictRejected() {
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> WorkflowEngine.run("WFR-ut-verdict", (node, prev, history) ->
                        new WorkflowEngine.Decision(null, WorkflowStage.TOOL_OK, null)));
        assertTrue(ex.getMessage().startsWith("WF_INVARIANT_VERDICT_NULL"), ex.getMessage());
    }

    @Test
    @DisplayName("S100 失败类决策必须带码 → WF_DECISION_CODE_MISSING")
    void failedDecisionRequiresCode() {
        NullPointerException ex = assertThrows(NullPointerException.class,
                () -> WorkflowEngine.Decision.failed(WorkflowVerdict.DENIED,
                        WorkflowStage.DENIED, null));
        assertTrue(String.valueOf(ex.getMessage()).contains("WF_DECISION_CODE_MISSING"),
                String.valueOf(ex.getMessage()));
        assertTrue(WorkflowEngine.Decision.proceed(WorkflowVerdict.ANSWER,
                WorkflowStage.TOOL_OK).failed() == false);
    }

    @Test
    @DisplayName("S101 最短收口轨：AUTHZ 直接 DENIED → 2 步即 AUDIT（无业务读发生）")
    void shortestDeniedRoute() {
        WorkflowEngine.RunResult r = WorkflowEngine.run("WFR-ut-short",
                (node, prev, history) -> node == WorkflowNode.AUTHZ
                        ? WorkflowEngine.Decision.failed(WorkflowVerdict.DENIED,
                                WorkflowStage.DENIED, WorkflowFailureCode.TOOL_DENIED_ROLE)
                        : legal(node));
        assertEquals(2, r.size());
        assertEquals("AUTHZ>AUDIT", r.path());
        // 业务轴与收口轴分离（本轮实测纠偏）：AUDIT 步的 verdict 恒为记账结论 ANSWER，
        // 业务结论必须从 businessVerdict() 取，否则拒绝链会被记成放行（交付物②§6、③§4）
        assertEquals(WorkflowVerdict.DENIED, r.businessVerdict(), "业务结论＝越权拒绝");
        assertEquals(WorkflowVerdict.ANSWER, r.finalVerdict(), "收口结论＝审计入账成功");
        assertEquals(WorkflowFailureCode.TOOL_DENIED_ROLE, r.businessFailureCode());
        assertTrue(r.businessVerdict().requiresZeroModelCall(),
                "DENIED 属零模型调用结论（交付物③口径）");
        assertEquals(WorkflowStage.TOOL_OK, r.finalStage());
        List<WorkflowNode> asNodes = new ArrayList<>();
        for (WorkflowEngine.Step s : r.steps()) {
            asNodes.add(s.node());
        }
        assertTrue(WorkflowEngine.isLegalPrefix(asNodes));
    }

    /** 取该节点声明集内、与该裁决不冲突的一个阶段态（桩件合法性来源仍是契约表）。 */
    private static WorkflowStage pickStage(WorkflowNode node, WorkflowVerdict verdict) {
        Set<WorkflowStage> stages = WorkflowContracts.of(node).legalStages();
        for (WorkflowStage s : stages) {
            if (verdict == WorkflowVerdict.DENIED && !s.terminal() && s != WorkflowStage.DENIED) {
                continue;
            }
            return s;
        }
        return stages.iterator().next();
    }
}
