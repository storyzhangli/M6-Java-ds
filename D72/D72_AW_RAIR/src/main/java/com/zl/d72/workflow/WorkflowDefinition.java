package com.zl.d72.workflow;

import com.zl.d72.workflow.model.WorkflowNode;
import com.zl.d72.workflow.model.WorkflowVerdict;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 工作流拓扑定义（节点序＋后继集＋转移表；本代交付物①的机读源）。
 *
 * <p><b>定位</b>：本件是"链路允许怎么走"的唯一权威。它与
 * {@code com.zl.d72.workflow.contract.WorkflowContracts}（"每个节点是什么"）分离，
 * 理由与既有 {@code ToolCatalog}（契约）／{@code ToolInvokeService}（执行）分离同构：
 * 拓扑与节点契约的变更影响面不同，合在一件会让"改一条边"看起来像"改一个节点"。</p>
 *
 * <p><b>零模型决策（任务书 §3 BR-1）</b>：{@link #next(WorkflowNode, WorkflowVerdict)}
 * 是纯查表函数。模型可以影响某个节点<b>内部</b>的 verdict（N4/N6），
 * 但"下一节点是谁"只由这张代码常量表决定；不存在任何"由模型输出决定跳转"的入口。
 * 该不变量由 {@code WorkflowEngineTest} 的 WF-3 族用全组合枚举穷举断言。</p>
 *
 * <p><b>拓扑依据（实测链路，非设想）</b>：
 * {@code EquipmentChatService#chatLocked:87-112} 给出真实推进序——
 * L88 历史读取 → L90-93 分类三件 → L95-96 模板解析 → L98 prepare（写）→
 * L102 澄清分流（该分支零模型调用，标记 {@code deterministic-equipment-rules}）→
 * L112 检索开关。因此 {@link WorkflowNode#CLASSIFY} 前置于
 * {@link WorkflowNode#CONTEXT_LOAD}，而澄清轨在 CONTEXT_LOAD <b>之后</b>才落到 EMIT。</p>
 */
public final class WorkflowDefinition {

    /** 入口节点（鉴权先于一切业务读，与 {@code TicketApprovalController:76} 同纪律）。 */
    public static final WorkflowNode ENTRY = WorkflowNode.AUTHZ;

    /** 在册节点序（＝{@link WorkflowNode} 声明序＝position 升序）。 */
    public static final List<WorkflowNode> NODES = Arrays.stream(WorkflowNode.values())
            .sorted(java.util.Comparator.comparingInt(WorkflowNode::position))
            .toList();

    /** 唯一终态节点：每条合法 run 必须且只能以它收口（审计先于返回，fail-closed）。 */
    public static final WorkflowNode TERMINAL = WorkflowNode.AUDIT;

    /** 节点 → 允许的直接后继集（不含自身，禁自环）。 */
    public static final Map<WorkflowNode, Set<WorkflowNode>> EDGES = buildEdges();

    /** (节点, 结论) → 下一节点；键闭合＝每个在册节点 × 全部 6 枚结论都有去向。 */
    public static final Map<WorkflowNode, Map<WorkflowVerdict, WorkflowNode>> TRANSITIONS =
            buildTransitions();

    private WorkflowDefinition() {
    }

    private static Map<WorkflowNode, Set<WorkflowNode>> buildEdges() {
        Map<WorkflowNode, Set<WorkflowNode>> m = new LinkedHashMap<>();
        m.put(WorkflowNode.AUTHZ, EnumSet.of(WorkflowNode.CLASSIFY, WorkflowNode.AUDIT));
        m.put(WorkflowNode.CLASSIFY, EnumSet.of(WorkflowNode.CONTEXT_LOAD, WorkflowNode.AUDIT));
        m.put(WorkflowNode.CONTEXT_LOAD, EnumSet.of(WorkflowNode.RETRIEVE, WorkflowNode.EMIT,
                WorkflowNode.AUDIT));
        m.put(WorkflowNode.RETRIEVE, EnumSet.of(WorkflowNode.RISK_GATE, WorkflowNode.EMIT,
                WorkflowNode.AUDIT));
        m.put(WorkflowNode.RISK_GATE, EnumSet.of(WorkflowNode.EMIT, WorkflowNode.AUDIT));
        m.put(WorkflowNode.EMIT, EnumSet.of(WorkflowNode.APPROVAL, WorkflowNode.AUDIT));
        m.put(WorkflowNode.APPROVAL, EnumSet.of(WorkflowNode.AUDIT));
        m.put(WorkflowNode.AUDIT, Collections.emptySet());
        return freeze(m);
    }

    private static Map<WorkflowNode, Map<WorkflowVerdict, WorkflowNode>> buildTransitions() {
        Map<WorkflowNode, Map<WorkflowVerdict, WorkflowNode>> m = new LinkedHashMap<>();

        // N1 鉴权：过闸进分类；任何越权直接跳审计（不进业务读，与 requireAdmin 前置同纪律）
        m.put(WorkflowNode.AUTHZ, Map.of(
                WorkflowVerdict.ANSWER, WorkflowNode.CLASSIFY,
                WorkflowVerdict.CLARIFY, WorkflowNode.CLASSIFY,
                WorkflowVerdict.CONFLICT, WorkflowNode.CLASSIFY,
                WorkflowVerdict.DEFER_TO_HUMAN, WorkflowNode.CLASSIFY,
                WorkflowVerdict.REFUSE, WorkflowNode.AUDIT,
                WorkflowVerdict.DENIED, WorkflowNode.AUDIT));

        // N2 分类：澄清判定只是"记下来"，仍要过装载落轮次（实测 L98 在 L102 之前）
        m.put(WorkflowNode.CLASSIFY, Map.of(
                WorkflowVerdict.ANSWER, WorkflowNode.CONTEXT_LOAD,
                WorkflowVerdict.CLARIFY, WorkflowNode.CONTEXT_LOAD,
                WorkflowVerdict.DEFER_TO_HUMAN, WorkflowNode.CONTEXT_LOAD,
                WorkflowVerdict.CONFLICT, WorkflowNode.CONTEXT_LOAD,
                WorkflowVerdict.REFUSE, WorkflowNode.AUDIT,
                WorkflowVerdict.DENIED, WorkflowNode.AUDIT));

        // N3 装载：需要澄清 → 直接进 EMIT（该轨零模型调用）；否则进检索
        m.put(WorkflowNode.CONTEXT_LOAD, Map.of(
                WorkflowVerdict.CLARIFY, WorkflowNode.EMIT,
                WorkflowVerdict.ANSWER, WorkflowNode.RETRIEVE,
                WorkflowVerdict.DEFER_TO_HUMAN, WorkflowNode.RETRIEVE,
                WorkflowVerdict.CONFLICT, WorkflowNode.RETRIEVE,
                WorkflowVerdict.REFUSE, WorkflowNode.AUDIT,
                WorkflowVerdict.DENIED, WorkflowNode.AUDIT));

        // N4 检索：证据充分才进风险闸；无证据／冲突／转人工由 EMIT 出受控返回
        m.put(WorkflowNode.RETRIEVE, Map.of(
                WorkflowVerdict.ANSWER, WorkflowNode.RISK_GATE,
                WorkflowVerdict.DEFER_TO_HUMAN, WorkflowNode.RISK_GATE,
                WorkflowVerdict.REFUSE, WorkflowNode.EMIT,
                WorkflowVerdict.CONFLICT, WorkflowNode.EMIT,
                WorkflowVerdict.CLARIFY, WorkflowNode.EMIT,
                WorkflowVerdict.DENIED, WorkflowNode.AUDIT));

        // N5 风险闸：放行才进产出；越权直收审计（不在 EMIT 里"尽量给个答案"）
        m.put(WorkflowNode.RISK_GATE, Map.of(
                WorkflowVerdict.ANSWER, WorkflowNode.EMIT,
                WorkflowVerdict.DEFER_TO_HUMAN, WorkflowNode.EMIT,
                WorkflowVerdict.CLARIFY, WorkflowNode.EMIT,
                WorkflowVerdict.CONFLICT, WorkflowNode.EMIT,
                WorkflowVerdict.REFUSE, WorkflowNode.EMIT,
                WorkflowVerdict.DENIED, WorkflowNode.AUDIT));

        // N6 产出：写了草稿才需要人工审批；其余（回答／澄清／受控拒答）直接收口
        m.put(WorkflowNode.EMIT, Map.of(
                WorkflowVerdict.DEFER_TO_HUMAN, WorkflowNode.APPROVAL,
                WorkflowVerdict.ANSWER, WorkflowNode.AUDIT,
                WorkflowVerdict.CLARIFY, WorkflowNode.AUDIT,
                WorkflowVerdict.REFUSE, WorkflowNode.AUDIT,
                WorkflowVerdict.CONFLICT, WorkflowNode.AUDIT,
                WorkflowVerdict.DENIED, WorkflowNode.AUDIT));

        // N7 审批：无论批准／驳回／过期／越权，一律收口审计（终态无出边，对齐 TicketDraftStatus 纪律）
        m.put(WorkflowNode.APPROVAL, allTo(WorkflowNode.AUDIT));

        // N8 审计：终态，无出边；任何结论在此都不再改变拓扑（重入即链路违例）
        m.put(WorkflowNode.AUDIT, Collections.emptyMap());

        return freezeTransitions(m);
    }

    private static Map<WorkflowVerdict, WorkflowNode> allTo(WorkflowNode target) {
        Map<WorkflowVerdict, WorkflowNode> m = new EnumMap<>(WorkflowVerdict.class);
        for (WorkflowVerdict v : WorkflowVerdict.values()) {
            m.put(v, target);
        }
        return Collections.unmodifiableMap(m);
    }

    private static Map<WorkflowNode, Set<WorkflowNode>> freeze(Map<WorkflowNode, Set<WorkflowNode>> src) {
        Map<WorkflowNode, Set<WorkflowNode>> m = new EnumMap<>(WorkflowNode.class);
        src.forEach((k, v) -> m.put(k, Collections.unmodifiableSet(v)));
        return Collections.unmodifiableMap(m);
    }

    private static Map<WorkflowNode, Map<WorkflowVerdict, WorkflowNode>> freezeTransitions(
            Map<WorkflowNode, Map<WorkflowVerdict, WorkflowNode>> src) {
        Map<WorkflowNode, Map<WorkflowVerdict, WorkflowNode>> m = new EnumMap<>(WorkflowNode.class);
        for (Map.Entry<WorkflowNode, Map<WorkflowVerdict, WorkflowNode>> e : src.entrySet()) {
            // 显式传 keyType：new EnumMap<>(空 Map) 无法推断枚举类型，会抛 IllegalArgumentException
            Map<WorkflowVerdict, WorkflowNode> copy = new EnumMap<>(WorkflowVerdict.class);
            copy.putAll(e.getValue());
            m.put(e.getKey(), Collections.unmodifiableMap(copy));
        }
        return Collections.unmodifiableMap(m);
    }

    /** 查表取下一节点；缺项即抛（禁"未知就往下走一步"的降级放行）。 */
    public static WorkflowNode next(WorkflowNode node, WorkflowVerdict verdict) {
        Map<WorkflowVerdict, WorkflowNode> by = TRANSITIONS.get(node);
        WorkflowVerdict v = verdict == null ? WorkflowVerdict.DENIED : verdict;
        WorkflowNode target = by == null ? null : by.get(v);
        if (target == null) {
            throw new IllegalStateException("WF_ROUTE_UNREGISTERED: " + node + "/" + v
                    + "（未知跳转一律收口为 DENIED 并交审计，禁静默放行）");
        }
        if (!EDGES.get(node).contains(target)) {
            throw new IllegalStateException("WF_ROUTE_OFF_EDGES: " + node + "/" + v + " -> " + target);
        }
        return target;
    }

    /** 是否终态节点。 */
    public static boolean isTerminal(WorkflowNode node) {
        return EDGES.get(node).isEmpty();
    }

    /** 后继集（只读）。 */
    public static Set<WorkflowNode> successors(WorkflowNode node) {
        return EDGES.get(node);
    }

    /**
     * 自校验（装配期与测试期共用，禁只在测试里跑）。
     *
     * <p>五项闭合：① 节点集＝枚举全枚；② EDGES 键集＝节点集，值集不自环、无越界节点；
     * ③ 仅 {@link #TERMINAL} 出边为空；④ 每个节点都能抵达终态；
     * ⑤ TRANSITIONS 每节点恰覆盖 {@link WorkflowVerdict} 全 6 枚（除终态），
     * 且每个去向都在 EDGES 内。</p>
     */
    public static void assertClosed() {
        if (NODES.size() != WorkflowNode.values().length || EDGES.size() != NODES.size()) {
            throw new IllegalStateException("WF_DEF_NODE_MISMATCH: nodes=" + NODES.size()
                    + " edges=" + EDGES.size() + " enum=" + WorkflowNode.values().length);
        }
        for (WorkflowNode n : NODES) {
            Set<WorkflowNode> succ = EDGES.get(n);
            if (succ == null) {
                throw new IllegalStateException("WF_DEF_EDGE_MISSING: " + n);
            }
            if (succ.contains(n)) {
                throw new IllegalStateException("WF_DEF_SELF_LOOP: " + n);
            }
            if (succ.isEmpty() != (n == TERMINAL)) {
                throw new IllegalStateException("WF_DEF_TERMINAL_FORM: 仅 AUDIT 可无出边，实=" + n);
            }
            Map<WorkflowVerdict, WorkflowNode> by = TRANSITIONS.get(n);
            int expected = (n == TERMINAL) ? 0 : WorkflowVerdict.values().length;
            if (by.size() != expected) {
                throw new IllegalStateException("WF_DEF_ROUTE_COVERAGE: " + n + " 应有 " + expected
                        + " 条去向，实=" + by.size());
            }
            for (Map.Entry<WorkflowVerdict, WorkflowNode> e : by.entrySet()) {
                if (!succ.contains(e.getValue())) {
                    throw new IllegalStateException("WF_DEF_ROUTE_OFF_EDGES: " + n + "/" + e.getKey());
                }
            }
        }
        for (WorkflowNode n : NODES) {
            if (!canReach(n, TERMINAL, EnumSet.noneOf(WorkflowNode.class))) {
                throw new IllegalStateException("WF_DEF_UNREACHABLE_TERMINAL: " + n);
            }
        }
        for (WorkflowVerdict v : WorkflowVerdict.values()) {
            if (v.authorityType() == null || v.authorityConstant() == null) {
                throw new IllegalStateException("WF_DEF_VERDIT_AUTHORITY_BLANK: " + v);
            }
        }
    }

    private static boolean canReach(WorkflowNode from, WorkflowNode target, Set<WorkflowNode> seen) {
        if (from == target) {
            return true;
        }
        if (!seen.add(from)) {
            return false;
        }
        for (WorkflowNode s : EDGES.get(from)) {
            if (canReach(s, target, seen)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Mermaid 图（仅 {@code graph TD}；节点文本用英文半角双引号，零 HTML 标签）。
     *
     * <p>该串是交付物①的机读源：与 {@link #EDGES} 由同一次常量表渲染，
     * 禁在文档里另手写一份连线清单（双源必漂移）。EDGES↔图的双轨互检见
     * {@code WorkflowGraphEdgesCrossCheckTest}。</p>
     */
    public static String mermaid() {
        StringBuilder sb = new StringBuilder("graph TD\n");
        for (WorkflowNode n : NODES) {
            sb.append("    Q").append(n.position()).append("[\"")
                    .append("N").append(n.position()).append(' ').append(n.description())
                    .append("\"]\n");
        }
        for (WorkflowNode n : NODES) {
            for (WorkflowNode s : EDGES.get(n)) {
                sb.append("    Q").append(n.position()).append(" --> Q").append(s.position())
                        .append("\n");
            }
        }
        return sb.toString();
    }
}
