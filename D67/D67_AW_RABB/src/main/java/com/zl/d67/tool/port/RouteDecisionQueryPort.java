package com.zl.d67.tool.port;

import com.zl.d67.tool.ToolCallContext;
import com.zl.d67.tool.port.model.RouteDecisionQueryArgs;
import com.zl.d67.tool.port.model.RouteDecisionView;

import java.util.List;

/**
 * 分支决策台账查询端口（D67 DEC-10 乙 净新增第 10 枚工具 {@code query_route_decision}，
 * 对应本代路由层的只读投影）。
 *
 * <p><b>与第 9 枚 {@code query_workflow_mainline} 的分工</b>：第 9 枚读<b>链内</b>逐节点步序
 * （一次 run 走了哪几步），本枚读<b>链前</b>那一层的分支判定（这句话被判给谁办、第几档、
 * 有没有派发）。两枚都以 {@code trace_id} 同轴对齐，合起来才构成
 * "判定 → 执行"的完整账面链路；缺本枚时，澄清轨与拒绝轨在账上是<b>不可见的</b>——
 * 因为它们根本不产生 run，第 9 枚按 runId 查不到任何东西。这正是 DEC-10 乙 的实用价值，
 * 不是"多一枚工具凑数"。</p>
 *
 * <p>返回恒为单枚视图（{@code maxResultItems=1}）：同 trace 只允许一条判定（库面唯一键），
 * "查询结果"就是那一行。端口方法体不得抛业务码——越权与身份缺失一律经
 * {@code RetrievalException(AUTH_*)} 上抛，由 {@code ToolInvokeService} 单点映射
 * （H5 判定权威单点，禁适配器自造拒绝码）。</p>
 *
 * @author  项目迭代（路由与业务分支）
 */
public interface RouteDecisionQueryPort {

    /**
     * 按追踪轴读取分支判定行。
     *
     * @param args 入参（{@code traceId} 必填）
     * @param ctx  服务端上下文（租户硬边界来源；{@code null} 表示无身份轴可核，见类注释）
     * @return 单元素列表（未登记亦返回一枚 {@code found=false} 的视图，禁返回空列表——
     *         空列表会被 service 判成 {@code TOOL_EMPTY}，与"这条请求压根没判"混为一谈）
     */
    List<RouteDecisionView> queryRouteDecision(RouteDecisionQueryArgs args, ToolCallContext ctx);
}
