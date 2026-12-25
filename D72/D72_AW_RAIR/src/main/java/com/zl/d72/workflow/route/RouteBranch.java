package com.zl.d72.workflow.route;

import com.zl.d72.workflow.model.WorkflowVerdict;
import com.zl.d72.workflow.route.RouteCatalogBindings;
import com.zl.d72.workflow.route.RouteGate;

import java.util.List;

/**
 * 业务分支封闭枚举（主题件，DEC-03 甲：<b>5 值＝4 枚业务分支＋1 枚澄清兜底</b>）。
 *
 * <p><b>分支轴 ≠ 节点轴</b>（这是本代最重要的一条边界，也是 DEC-01 甲 把分支层放在主链之前的原因）：
 * {@code WorkflowNode}（8 值）描述"一条链内部执行到哪一步"，本枚举描述"这句话该交给谁办"。
 * 若把分支塞进节点枚举，等于让 N2 {@code CLASSIFY} 一个节点承担多义，
 * 会同时击穿 D64 的 15 条边集与 D66 的六枚链长常量（{@code CHAIN_HAPPY=7} 等）。
 * 因此本枚举<b>不引用</b> {@code WorkflowNode}，只在 {@code RT-M} 族做"出口→主链入参"的换算对账。</p>
 *
 * <p><b>每枚分支自带四件在册事实</b>：准入闸（{@link RouteGate}）、放行后的裁决
 * （{@link WorkflowVerdict}，同样取在册枚值）、绑定工具名（权威在 {@code tool-catalog.json}，
 * 由 {@link RouteCatalogBindings} 单源映射并在 {@code RT-1} 现算对账）、是否可执行
 * （{@link #isExecutable()}＝澄清轨恒 {@code false}，这条布尔是"低置信零执行体"的结构保证）。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public enum RouteBranch {

    /** 知识问答：故障原因／处置方法／手册内容，走检索轨。 */
    KNOWLEDGE_QA("知识问答", RouteGate.CONTEXT, WorkflowVerdict.ANSWER),

    /** 设备状态：在线情况、运行参数、读数，走作用域读面。 */
    DEVICE_STATUS("设备状态", RouteGate.SCOPE, WorkflowVerdict.ANSWER),

    /** 工单查询：进度、单号、审批状态——在册 {@code query_ticket} 需 ADMIN，故档位为 ROLE。 */
    TICKET_QUERY("工单查询", RouteGate.ROLE, WorkflowVerdict.ANSWER),

    /** 工单草稿：报修／建单意图，写面，放行后由主链草稿轨承接（裁决取 DEFER_TO_HUMAN＝待审批）。 */
    TICKET_DRAFT("工单草稿", RouteGate.WRITE, WorkflowVerdict.DEFER_TO_HUMAN),

    /** 澄清兜底：低置信或零命中时唯一合法去向，<b>不绑定任何执行体</b>。 */
    CLARIFY("澄清兜底", RouteGate.NONE, WorkflowVerdict.CLARIFY);

    /** 业务分支（不含兜底轨）的在册顺序单源——测试与交付物①都读这里，禁各自列一份。 */
    public static final List<RouteBranch> BUSINESS_BRANCHES = List.of(
            KNOWLEDGE_QA, DEVICE_STATUS, TICKET_QUERY, TICKET_DRAFT);

    /** 全枚（含兜底）的在册顺序单源。 */
    public static final List<RouteBranch> ALL_BRANCHES = List.of(
            KNOWLEDGE_QA, DEVICE_STATUS, TICKET_QUERY, TICKET_DRAFT, CLARIFY);

    private final String label;
    private final RouteGate gate;
    private final WorkflowVerdict verdictOnAllow;

    RouteBranch(String label, RouteGate gate, WorkflowVerdict verdictOnAllow) {
        this.label = label;
        this.gate = gate;
        this.verdictOnAllow = verdictOnAllow;
    }

    public String label() {
        return label;
    }

    public RouteGate gate() {
        return gate;
    }

    /** 准入通过后的对外裁决（在册枚值，本代零新增裁决语义）。 */
    public WorkflowVerdict verdictOnAllow() {
        return verdictOnAllow;
    }

    /** 本枚是否可以派发执行体：只有 {@link #CLARIFY} 为 {@code false}。 */
    public boolean isExecutable() {
        return this != CLARIFY;
    }

    /** 按枚举名解析（越界即抛，供台账读侧与工具入参复用，禁静默兜底成 CLARIFY）。 */
    public static RouteBranch of(String name) {
        for (RouteBranch branch : ALL_BRANCHES) {
            if (branch.name().equals(name)) {
                return branch;
            }
        }
        throw new IllegalArgumentException("RT_BRANCH_OFF_AXIS: 分支码不在 RouteBranch 在册集内（实="
                + name + "）");
    }
}
