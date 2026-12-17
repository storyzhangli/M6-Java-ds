package com.zl.d64.workflow;

import com.zl.d64.workflow.model.WorkflowNode;
import com.zl.d64.workflow.model.WorkflowVerdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 代次归属：新增测试类（任务书 §5.2 WF-1 族／S60–S83；判据＝§15-11「拓扑闭合且图与转移表双轨一致」）。
 *
 * <p><b>本族证什么</b>：工作流图是<b>设计件</b>而非运行件（DEC-01 甲），所以它的正确性只能靠
 * 结构闭合自证——节点集全枚、边不越界、无自环、仅终态无出边、每点可达终态、
 * 转移表对每个 verdict 都有去向、且去向全部落在边集内。{@code mermaid()} 的每条边也必须
 * 与 {@code EDGES} 一一对应，杜绝「文档一张图、代码一张图」。</p>
 *
 * <p><b>不证什么</b>：本族不断言任何真实业务行为（那属在册 R1/R2/N 族，已另行回归），
 * 也不断言节点内部实现——那是 {@code WorkflowNodeContract} 的权威位点声明的职责（WF-2 族）。</p>
 */
@DisplayName("D64 WF-1｜工作流拓扑闭合与图↔转移表双轨（S60–S83，24 例）")
class WorkflowDefinitionTest {

    // ==== S60–S62 基线常量 ====

    @Test
    @DisplayName("S60 入口恒 AUTHZ（鉴权前置，不存在免鉴权轨）")
    void entryIsAuthz() {
        assertEquals(WorkflowNode.AUTHZ, WorkflowDefinition.ENTRY);
        assertEquals(1, WorkflowDefinition.ENTRY.position());
    }

    @Test
    @DisplayName("S61 终态恒 AUDIT（审计收口，非 EMIT／非 APPROVAL）")
    void terminalIsAudit() {
        assertEquals(WorkflowNode.AUDIT, WorkflowDefinition.TERMINAL);
        assertEquals(8, WorkflowDefinition.TERMINAL.position());
        assertTrue(WorkflowDefinition.isTerminal(WorkflowDefinition.TERMINAL));
    }

    @Test
    @DisplayName("S62 NODES＝枚举全枚且位次 1..8 连续升序")
    void nodesAreFullAndOrdered() {
        assertEquals(WorkflowNode.values().length, WorkflowDefinition.NODES.size());
        List<Integer> positions = new ArrayList<>();
        for (WorkflowNode n : WorkflowDefinition.NODES) {
            positions.add(n.position());
        }
        assertEquals(Arrays.asList(1, 2, 3, 4, 5, 6, 7, 8), positions);
        for (WorkflowNode n : WorkflowNode.values()) {
            assertEquals(n.name(), n.code(), "机器码必须即枚举名（全仓同形纪律）");
        }
    }

    // ==== S63–S66 EDGES 形状 ====

    @Test
    @DisplayName("S63 EDGES 键集恰等节点集（无缺无余）")
    void edgeKeysEqualNodes() {
        Set<String> nodes = new TreeSet<>();
        for (WorkflowNode n : WorkflowDefinition.NODES) {
            nodes.add(n.name());
        }
        Set<String> keys = new TreeSet<>();
        for (WorkflowNode n : WorkflowDefinition.EDGES.keySet()) {
            keys.add(n.name());
        }
        assertEquals(nodes, keys);
        assertEquals(WorkflowNode.values().length, WorkflowDefinition.EDGES.size());
    }

    @Test
    @DisplayName("S64 每条边的两端都在册（零幽灵节点）")
    void edgeValuesWithinNodes() {
        Set<WorkflowNode> universe = EnumSet.allOf(WorkflowNode.class);
        for (Map.Entry<WorkflowNode, Set<WorkflowNode>> e : WorkflowDefinition.EDGES.entrySet()) {
            assertTrue(universe.containsAll(e.getValue()), "越界后继：" + e.getKey() + "→" + e.getValue());
        }
    }

    @Test
    @DisplayName("S65 无自环（I1「每节点至多一次」的结构前提）")
    void noSelfLoop() {
        for (Map.Entry<WorkflowNode, Set<WorkflowNode>> e : WorkflowDefinition.EDGES.entrySet()) {
            assertFalse(e.getValue().contains(e.getKey()), "自环：" + e.getKey());
        }
    }

    @Test
    @DisplayName("S66 仅 AUDIT 出边为空，其余 7 节点出边非空")
    void onlyTerminalHasNoOutgoing() {
        for (WorkflowNode n : WorkflowDefinition.NODES) {
            if (n == WorkflowNode.AUDIT) {
                assertTrue(WorkflowDefinition.successors(n).isEmpty(), "AUDIT 必须有终态形制");
            } else {
                assertFalse(WorkflowDefinition.successors(n).isEmpty(), n + " 非终态却有空出边");
            }
        }
    }

    // ==== S67–S69 可达性与转移覆盖 ====

    @Test
    @DisplayName("S67 每节点都能抵达 AUDIT（独立 DFS 复算，不复用 assertClosed）")
    void everyNodeReachesTerminal() {
        for (WorkflowNode n : WorkflowDefinition.NODES) {
            assertTrue(canReach(n, WorkflowNode.AUDIT, EnumSet.noneOf(WorkflowNode.class)),
                    n + " 无法抵达终态，链路会悬空");
        }
    }

    @Test
    @DisplayName("S68 TRANSITIONS：非终态节点恰覆 6 枚 verdict，AUDIT 恰 0 条")
    void transitionsCoverAllVerdicts() {
        int verdicts = WorkflowVerdict.values().length;
        assertEquals(6, verdicts, "裁决集枚数基线＝6（交付物③口径）");
        for (WorkflowNode n : WorkflowDefinition.NODES) {
            Map<WorkflowVerdict, WorkflowNode> by = WorkflowDefinition.TRANSITIONS.get(n);
            int expected = (n == WorkflowNode.AUDIT) ? 0 : verdicts;
            assertEquals(expected, by.size(), n + " 转移数与裁决集不匹配");
            if (n != WorkflowNode.AUDIT) {
                Set<String> names = new TreeSet<>();
                for (WorkflowVerdict v : by.keySet()) {
                    names.add(v.name());
                }
                Set<String> all = new TreeSet<>();
                for (WorkflowVerdict v : WorkflowVerdict.values()) {
                    all.add(v.name());
                }
                assertEquals(all, names, n + " 的裁决键集必须等于全枚集");
            }
        }
    }

    @Test
    @DisplayName("S69 每个转移去向都在该节点 EDGES 内（转移表不得越过边集）")
    void transitionTargetsSubsetOfEdges() {
        for (Map.Entry<WorkflowNode, Map<WorkflowVerdict, WorkflowNode>> e
                : WorkflowDefinition.TRANSITIONS.entrySet()) {
            Set<WorkflowNode> succ = WorkflowDefinition.EDGES.get(e.getKey());
            for (Map.Entry<WorkflowVerdict, WorkflowNode> r : e.getValue().entrySet()) {
                assertTrue(succ.contains(r.getValue()),
                        "越界去向：" + e.getKey() + "/" + r.getKey() + "→" + r.getValue());
            }
        }
    }

    @Test
    @DisplayName("S70 双轨反向核对：7 个非终态节点的每条出边都至少被一个 verdict 使用")
    void edgesAreAllRoutable() {
        for (WorkflowNode n : WorkflowDefinition.NODES) {
            if (n == WorkflowNode.AUDIT) {
                continue;
            }
            Set<WorkflowNode> used = new TreeSet<>(WorkflowDefinition.TRANSITIONS.get(n).values());
            for (WorkflowNode s : WorkflowDefinition.EDGES.get(n)) {
                assertTrue(used.contains(s), n + "→" + s + " 存在于 EDGES 但无任何 verdict 触发");
            }
        }
    }

    // ==== S71–S75 路由函数 ====

    @Test
    @DisplayName("S71 assertClosed() 现跑不抛（设计件自检与测试同源）")
    void assertClosedPasses() {
        WorkflowDefinition.assertClosed();
    }

    @Test
    @DisplayName("S72 next() 对 7×6＝42 个非终态组合都返回在册后继")
    void nextAlwaysResolvesForNonTerminal() {
        int pairs = 0;
        for (WorkflowNode n : WorkflowDefinition.NODES) {
            if (n == WorkflowNode.AUDIT) {
                continue; // 终态由 S73 单独取负
            }
            Set<WorkflowNode> succ = WorkflowDefinition.EDGES.get(n);
            for (WorkflowVerdict v : WorkflowVerdict.values()) {
                WorkflowNode target = WorkflowDefinition.next(n, v);
                assertTrue(succ.contains(target), n + "/" + v + " → " + target + " 越界");
                pairs++;
            }
        }
        assertEquals(42, pairs, "统计口径：非终态节点 7 × 裁决 6");
    }

    @Test
    @DisplayName("S73 从 AUDIT 再走一步必抛 WF_ROUTE_UNREGISTERED（终态无出边＝禁重入）")
    void nextFromTerminalThrows() {
        for (WorkflowVerdict v : WorkflowVerdict.values()) {
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> WorkflowDefinition.next(WorkflowNode.AUDIT, v));
            assertTrue(ex.getMessage().startsWith("WF_ROUTE_UNREGISTERED"), ex.getMessage());
        }
    }

    @Test
    @DisplayName("S74 verdict 为 null 时收口为 DENIED（fail-closed，禁「未知就往下走」）")
    void nullVerdictFallsBackToDenied() {
        assertEquals(WorkflowDefinition.next(WorkflowNode.AUTHZ, WorkflowVerdict.DENIED),
                WorkflowDefinition.next(WorkflowNode.AUTHZ, null));
        assertEquals(WorkflowNode.AUDIT, WorkflowDefinition.next(WorkflowNode.AUTHZ, null));
    }

    @Test
    @DisplayName("S75 successors() 与 EDGES 同集，isTerminal() 与空出边等价")
    void successorsAndIsTerminalConsistent() {
        for (WorkflowNode n : WorkflowDefinition.NODES) {
            assertEquals(WorkflowDefinition.EDGES.get(n), WorkflowDefinition.successors(n));
            assertEquals(WorkflowDefinition.EDGES.get(n).isEmpty(), WorkflowDefinition.isTerminal(n));
        }
    }

    // ==== S76–S79 mermaid() 与 EDGES 互检 ====

    @Test
    @DisplayName("S76 mermaid 首行恒 graph TD（仅允许该图型）")
    void mermaidHeader() {
        String m = WorkflowDefinition.mermaid();
        assertTrue(m.startsWith("graph TD"), "Mermaid 只许 graph TD，实首行="
                + m.substring(0, Math.min(24, m.length())));
        assertFalse(m.contains("<"), "禁 HTML 标签");
        assertFalse(m.contains("--x"), "禁非标准连线符号");
    }

    @Test
    @DisplayName("S77 mermaid 节点行＝8 条，编号 Q1..Q8 且标题以 N<位> 起")
    void mermaidNodeLines() {
        List<String> decl = new ArrayList<>();
        for (String line : WorkflowDefinition.mermaid().split("\n")) {
            if (line.contains("[\"")) {
                decl.add(line.trim());
            }
        }
        assertEquals(8, decl.size(), "节点声明行数必须＝在册节点数");
        for (int i = 0; i < 8; i++) {
            assertTrue(decl.get(i).startsWith("Q" + (i + 1) + "[\"N" + (i + 1) + " "),
                    "第 " + (i + 1) + " 行形制不符：" + decl.get(i));
            assertTrue(decl.get(i).endsWith("\"]"), "双引号未闭合：" + decl.get(i));
        }
    }

    @Test
    @DisplayName("S78 mermaid 边集与 EDGES 逐条等值（双轨互检的机读面）")
    void mermaidEdgesEqualEdgeTable() {
        Set<String> fromGraph = new TreeSet<>();
        for (String line : WorkflowDefinition.mermaid().split("\n")) {
            String t = line.trim();
            if (t.contains("-->")) {
                fromGraph.add(t.replace(" ", ""));
            }
        }
        Map<Integer, WorkflowNode> byPos = new java.util.HashMap<>();
        for (WorkflowNode n : WorkflowDefinition.NODES) {
            byPos.put(n.position(), n);
        }
        Set<String> fromTable = new TreeSet<>();
        for (Map.Entry<WorkflowNode, Set<WorkflowNode>> e : WorkflowDefinition.EDGES.entrySet()) {
            for (WorkflowNode s : e.getValue()) {
                fromTable.add("Q" + e.getKey().position() + "-->Q" + s.position());
            }
        }
        assertEquals(fromTable, fromGraph, "图与 EDGES 漂移（边数实=" + fromGraph.size() + "）");
        assertEquals(15, fromTable.size(), "在册边总数基线＝15（逐节点出边 2+2+3+3+2+2+1+0）");
    }

    @Test
    @DisplayName("S79 mermaid 双引号成对且每节点标题唯一")
    void mermaidQuoteBalance() {
        String m = WorkflowDefinition.mermaid();
        long q = m.chars().filter(c -> c == '"').count();
        assertEquals(0, q % 2, "双引号必须成对，实=" + q);
        Set<String> titles = new TreeSet<>();
        for (WorkflowNode n : WorkflowDefinition.NODES) {
            assertTrue(titles.add("N" + n.position() + " " + n.description()),
                    "标题重复：" + n);
        }
        assertEquals(8, titles.size());
    }

    // ==== S80–S83 前缀校验与不可变性 ====

    @Test
    @DisplayName("S80 isLegalPrefix 拒空集／拒非 AUTHZ 开头")
    void prefixRejectsIllegalHead() {
        assertFalse(WorkflowEngine.isLegalPrefix(null));
        assertFalse(WorkflowEngine.isLegalPrefix(List.of()));
        assertFalse(WorkflowEngine.isLegalPrefix(List.of(WorkflowNode.RETRIEVE, WorkflowNode.EMIT)));
    }

    @Test
    @DisplayName("S81 isLegalPrefix 接受在册合法路径（含两条最短收口轨）")
    void prefixAcceptsLegalPaths() {
        assertTrue(WorkflowEngine.isLegalPrefix(List.of(WorkflowNode.AUTHZ, WorkflowNode.AUDIT)));
        assertTrue(WorkflowEngine.isLegalPrefix(List.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY,
                WorkflowNode.AUDIT)));
        assertTrue(WorkflowEngine.isLegalPrefix(List.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY,
                WorkflowNode.CONTEXT_LOAD, WorkflowNode.RETRIEVE, WorkflowNode.RISK_GATE,
                WorkflowNode.EMIT, WorkflowNode.APPROVAL, WorkflowNode.AUDIT)));
    }

    @Test
    @DisplayName("S82 isLegalPrefix 拒跳步（AUTHZ→EMIT 无此边）与拒重入")
    void prefixRejectsJumpAndReentry() {
        assertFalse(WorkflowEngine.isLegalPrefix(List.of(WorkflowNode.AUTHZ, WorkflowNode.EMIT)));
        assertFalse(WorkflowEngine.isLegalPrefix(List.of(WorkflowNode.AUTHZ, WorkflowNode.CLASSIFY,
                WorkflowNode.AUTHZ)));
    }

    @Test
    @DisplayName("S83 拓扑三表对外只读（改动即抛，防装配后被改写）")
    void topologyIsUnmodifiable() {
        assertThrows(UnsupportedOperationException.class,
                () -> WorkflowDefinition.EDGES.put(WorkflowNode.AUTHZ, Collections.emptySet()));
        assertThrows(UnsupportedOperationException.class,
                () -> WorkflowDefinition.TRANSITIONS.remove(WorkflowNode.AUDIT));
        assertThrows(UnsupportedOperationException.class,
                () -> WorkflowDefinition.NODES.add(WorkflowNode.AUDIT));
        assertEquals(EnumSet.of(WorkflowNode.CLASSIFY, WorkflowNode.AUDIT),
                WorkflowDefinition.successors(WorkflowNode.AUTHZ), "AUTHZ 出边基线（改此即图变更）");
        assertThrows(UnsupportedOperationException.class,
                () -> WorkflowDefinition.successors(WorkflowNode.AUTHZ).add(WorkflowNode.EMIT));
    }

    private static boolean canReach(WorkflowNode from, WorkflowNode target, Set<WorkflowNode> seen) {
        if (from == target) {
            return true;
        }
        if (!seen.add(from)) {
            return false;
        }
        for (WorkflowNode s : WorkflowDefinition.EDGES.get(from)) {
            if (canReach(s, target, seen)) {
                return true;
            }
        }
        return false;
    }
}
