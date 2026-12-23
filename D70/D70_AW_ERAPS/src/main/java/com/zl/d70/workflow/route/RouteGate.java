package com.zl.d70.workflow.route;

import com.zl.d70.workflow.model.WorkflowFailureCode;
import com.zl.d70.workflow.route.RouteBranch;
import com.zl.d70.workflow.route.RouteDecision;

import java.util.Objects;

/**
 * 分支准入闸（DEC-03 甲／DEC-07 甲）。
 *
 * <p><b>本枚举不实现鉴权，只声明"某枚分支需要哪一档准入"</b>。判定权威始终在
 * {@code com.zl.d70.access.AccessGuard}（{@code require()}／{@code requireAdmin()}）
 * 与 {@code ToolInvokeService} 的 G3 门（{@code ToolInvokeService.java:31} 的
 * 「G1 参数 → G2 风险 → G3 权限 → G4 副作用＋预算」在册闸序）。路由层提前判一次，
 * 是为了让"未授权分支"在<b>派单之前</b>就被挡住——工具层那一次复判一次都没有被绕开，
 * 两层都判、结论必须一致（{@code RT-4} 与 {@code RT-M} 族互检）。</p>
 *
 * <p><b>拒绝码零新增（DEC-08 甲口径的延伸）</b>：每档准入都映射到
 * {@link WorkflowFailureCode} 的<b>在册枚值</b>，本代不扩枚举、不新造
 * {@code ROUTE_DENIED_*} 族。这样台账、状态轴、工具面三处读到的失败语义是同一套词，
 * 排障时不需要先问"这是路由层还是工具层的码"。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public enum RouteGate {

    /** 无准入要求（仅 {@link RouteBranch#CLARIFY} 使用——澄清不碰任何执行体）。 */
    NONE(null),

    /** 身份在场闸：等价 {@code AccessGuard#require()}，缺席→{@code TOOL_DENIED_CONTEXT}。 */
    CONTEXT(WorkflowFailureCode.TOOL_DENIED_CONTEXT),

    /** 数据作用域闸：等价设备作用域非空或 {@code AccessPolicyService#SENTINEL}（ALL）。 */
    SCOPE(WorkflowFailureCode.TOOL_DENIED_SCOPE),

    /** 角色闸：等价 {@code AccessGuard#requireAdmin()}，非 ADMIN→{@code TOOL_DENIED_ROLE}。 */
    ROLE(WorkflowFailureCode.TOOL_DENIED_ROLE),

    /** 写面闸：等价 {@code ToolCatalog#WRITE_ALLOWED_TOOLS} 三闸合取，未放行→{@code TOOL_SIDE_EFFECT_FORBIDDEN}。 */
    WRITE(WorkflowFailureCode.TOOL_SIDE_EFFECT_FORBIDDEN);

    private final WorkflowFailureCode denialCode;

    RouteGate(WorkflowFailureCode denialCode) {
        this.denialCode = denialCode;
    }

    /**
     * 本档拒绝时使用的在册失败码；{@link #NONE} 返回 {@code null}（结构性保证：
     * 无闸档位不可能产生拒绝，若调用方拿到 null 却判成拒绝，{@link RouteDecision} 构造自检会当场抛）。
     */
    public WorkflowFailureCode denialCode() {
        return denialCode;
    }

    /** 是否需要身份在场才可能通过（供 {@code RT-4} 断言「无身份 ⇒ 只有澄清轨可走」）。 */
    public boolean requiresIdentity() {
        return this != NONE;
    }

    /** 拒绝码是否确实在 {@link WorkflowFailureCode} 在册集内（防有人日后加档却自造码）。 */
    public static boolean isOnAxisFailureCode(String codeName) {
        Objects.requireNonNull(codeName, "codeName");
        for (WorkflowFailureCode value : WorkflowFailureCode.values()) {
            if (value.name().equals(codeName)) {
                return true;
            }
        }
        return false;
    }
}
