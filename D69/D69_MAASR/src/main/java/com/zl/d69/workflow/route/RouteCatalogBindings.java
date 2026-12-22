package com.zl.d69.workflow.route;

import com.zl.d69.workflow.route.RouteAnchors;
import com.zl.d69.workflow.route.RouteBranch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 分支 → 在册工具名的单源映射（DEC-01 甲／R1 的可机读形态）。
 *
 * <p><b>本表是路由层与工具目录之间唯一的绑定点</b>。交付物①路由表的「绑定工具」列、
 * {@code RT-1} 的结构对账、以及第 10 枚工具 {@code query_route_decision} 的入参域，
 * 全部从这里现算——目的是让"分支名"和"工具名"不可能各自演化出第二套说法。
 * 绑定名必须逐枚存在于 {@code tool-catalog.json}（在册 v9 九枚），
 * 由 {@link #unknownAgainst(Set)} 现算校验，越界即 RT-1 红。</p>
 *
 * <p><b>不做的事</b>：本类不判权限、不算超时、不复制 {@code riskLevel}——
 * 那些都在 catalog 与矩阵里，重复声明就必然漂移（{@code ToolCatalog} 的在册纪律）。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public final class RouteCatalogBindings {

    /** 分支 → 绑定工具名（序＝在册声明序，恒定可重放；{@link RouteBranch#CLARIFY} 恒空表）。 */
    private static final Map<RouteBranch, List<String>> BINDINGS = build();

    private RouteCatalogBindings() {
    }

    private static Map<RouteBranch, List<String>> build() {
        Map<RouteBranch, List<String>> map = new LinkedHashMap<>();
        map.put(RouteBranch.KNOWLEDGE_QA, List.of("search_fault_manual"));
        map.put(RouteBranch.DEVICE_STATUS, List.of("get_device_status"));
        map.put(RouteBranch.TICKET_QUERY, List.of("query_ticket", "get_ticket_detail"));
        map.put(RouteBranch.TICKET_DRAFT, List.of("create_ticket_draft"));
        map.put(RouteBranch.CLARIFY, List.of());
        return Map.copyOf(map);
    }

    /** 某分支绑定的工具名（不可变）。 */
    public static List<String> toolsOf(RouteBranch branch) {
        return BINDINGS.get(branch);
    }

    /** 全部分支绑定到的工具名去重集（声明序稳定，供交付物①现算与守卫比对）。 */
    public static Set<String> boundToolNames() {
        Set<String> names = new LinkedHashSet<>();
        for (RouteBranch branch : RouteBranch.ALL_BRANCHES) {
            names.addAll(toolsOf(branch));
        }
        return Set.copyOf(names);
    }

    /** 路由表在册行数（＝分支枚数，恒 5；证据件与断言同源）。 */
    public static int rowCount() {
        return BINDINGS.size();
    }

    /** 分支声明序视图（交付物①的固定行序单源）。 */
    public static List<RouteBranch> branchOrder() {
        return RouteBranch.ALL_BRANCHES;
    }

    /**
     * 与 catalog 现读名集对账：返回<b>不在册</b>的绑定工具名（空表＝通过）。
     *
     * @param catalogToolNames {@code ToolCatalog#list()} 现算出的名集，禁手填
     */
    public static List<String> unknownAgainst(Set<String> catalogToolNames) {
        List<String> unknown = new ArrayList<>();
        for (String bound : boundToolNames()) {
            if (!catalogToolNames.contains(bound)) {
                unknown.add(bound);
            }
        }
        return List.copyOf(unknown);
    }

    /**
     * 分支 → 绑定工具的 {@code title} 列表（供 {@link RouteAnchors#titleAnchorsMatched(Map)} 做中文锚对账）。
     *
     * @param titleByName 工具名 → catalog 里的 title（现读件）
     */
    public static Map<RouteBranch, List<String>> titles(Map<String, String> titleByName) {
        Map<RouteBranch, List<String>> view = new LinkedHashMap<>();
        for (RouteBranch branch : RouteBranch.ALL_BRANCHES) {
            List<String> titles = new ArrayList<>();
            for (String tool : toolsOf(branch)) {
                titles.add(titleByName.get(tool));
            }
            view.put(branch, List.copyOf(titles));
        }
        return Map.copyOf(view);
    }
}
