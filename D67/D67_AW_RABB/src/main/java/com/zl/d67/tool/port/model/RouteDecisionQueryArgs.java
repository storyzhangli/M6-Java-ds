package com.zl.d67.tool.port.model;

/**
 * 分支决策台账查询入参（D67 DEC-10 乙 第 10 枚工具 {@code query_route_decision}）。
 *
 * <p><b>为什么查键是 {@code traceId} 而不是 {@code decisionId}</b>：本代台账的库面唯一键是
 * {@code uk_two_route_decision_trace}（一次请求一条判定），{@code trace_id} 同时是
 * 工具台账 21 列、{@code two_mainline_step} 与路由台账<b>三轨共有的对齐轴</b>——
 * 排障时的自然入口是"这次请求被路由到哪了"，手里有的就是 trace。
 * {@code decisionId} 是行标识，读侧由 {@code RouteDecisionRepository#findByDecisionId}
 * 供内部与 boot 臂用，<b>不</b>开进工具入参面（多一枚可查键就多一种"绕过对齐轴"的用法）。</p>
 *
 * <p><b>{@code sessionId} 仍是对账位、不是鉴权轴</b>（沿用第 9 枚的在册纪律）：
 * 身份唯一来源是服务端 {@code ToolCallContext}。把会话号当鉴权轴会造出
 * "知道别人的 sessionId 就能读别人的判定"，这是本枚最容易被写错的点。</p>
 *
 * @param traceId   追踪轴标识（必填，仅作为查账键）
 * @param sessionId 可选对账位：与账上 {@code session_id} 不一致时返回未命中视图
 * @author  项目迭代（路由与业务分支）
 */
public record RouteDecisionQueryArgs(String traceId, String sessionId) {
}
