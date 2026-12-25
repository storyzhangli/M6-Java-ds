package com.zl.d72.workflow.route;

import com.zl.d72.workflow.model.WorkflowFailureCode;
import com.zl.d72.workflow.route.RouteBranch;
import com.zl.d72.workflow.route.RouteGate;
import com.zl.d72.workflow.route.RoutePrincipal;

/**
 * 分支准入预判（DEC-07 甲：<b>路由层判一次，工具层再判一次，两层都判</b>）。
 *
 * <p><b>为什么要预判</b>：需求 R4 要的是"未授权分支会被拦截"。若只在工具层拦（在册 G3 门），
 * 路由层的结论仍然是"这条消息交给工单查询办"，账面上看分支被派出去了——
 * 排障时无法区分"没路由到"和"路由到了但被门挡"。预判让拒绝发生在派单之前，
 * 于是 {@code RT-4} 可以断言<b>执行体调用计数＝0</b>（与 {@code query_ticket} 既有 D-05 断言同型）。</p>
 *
 * <p><b>预判不是替代</b>：本类<b>不调用</b> {@code AccessGuard}（那会引入异常流与容器依赖），
 * 而是消费 {@link RoutePrincipal} 里从 {@code AuthContext} 原样搬运的布尔事实，
 * 映射到与工具层<b>同一批在册拒绝码</b>（{@link RouteGate#denialCode()}）。
 * 真实拦截权威始终是工具层 G3——本类给不出任何工具层给不出的放行，
 * 它只能给出"必然会被拒"的提前判定（{@code RT-M} 族用双跑对账钉死这一点）。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public final class RouteAuthorization {

    /** 准入结论：放行，或携在册失败码拒绝。 */
    public record Verdict(boolean allowed, WorkflowFailureCode failureCode) {

        static Verdict allow() {
            return new Verdict(true, null);
        }

        static Verdict deny(WorkflowFailureCode code) {
            return new Verdict(false, code);
        }
    }

    /**
     * 判准入。
     *
     * @param branch    主名分支（{@link RouteBranch#CLARIFY} 恒放行——它不碰执行体）
     * @param principal 身份投影
     */
    public Verdict authorize(RouteBranch branch, RoutePrincipal principal) {
        RouteGate gate = branch.gate();
        return switch (gate) {
            case NONE -> Verdict.allow();
            case CONTEXT -> principal.present() ? Verdict.allow() : Verdict.deny(gate.denialCode());
            case SCOPE -> !principal.present()
                    ? Verdict.deny(RouteGate.CONTEXT.denialCode())
                    : (principal.deviceScopeOpen() ? Verdict.allow() : Verdict.deny(gate.denialCode()));
            case ROLE -> !principal.present()
                    ? Verdict.deny(RouteGate.CONTEXT.denialCode())
                    : (principal.admin() ? Verdict.allow() : Verdict.deny(gate.denialCode()));
            case WRITE -> !principal.present()
                    ? Verdict.deny(RouteGate.CONTEXT.denialCode())
                    : (principal.writeAdmitted() ? Verdict.allow() : Verdict.deny(gate.denialCode()));
        };
    }

    /**
     * 拒绝码是否确在 {@link WorkflowFailureCode} 在册集内（供 {@code RT-1} 单点核验"零扩枚举"）。
     */
    public boolean denialCodeOnAxis(RouteGate gate) {
        WorkflowFailureCode code = gate.denialCode();
        return code == null || RouteGate.isOnAxisFailureCode(code.name());
    }
}
