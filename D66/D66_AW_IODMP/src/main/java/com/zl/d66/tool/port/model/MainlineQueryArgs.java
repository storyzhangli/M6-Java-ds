package com.zl.d66.tool.port.model;

/**
 * 主链台账查询入参（DEC-13 乙 第 9 枚工具 {@code query_workflow_mainline}）。
 *
 * <p><b>为什么只有 {@code runId} 必填</b>：本视图是"按链取回证据"，链的唯一在册标识就是
 * {@code run_id}（{@code MainlineStepPO#getRunId}，且库层以
 * {@code uk_two_mainline_step_run_seq} 保证一条链内步序不重）。
 * {@code sessionId} 与 {@code limit} 都只是<b>对账参数</b>：前者用于交叉核对调用方所声称的会话
 * 与账上会话是否一致（不一致即整组丢弃，见适配器注释），后者是返回截断位。
 * 二者一律<b>不参与鉴权判定</b>——身份轴唯一来自服务端 {@code ToolCallContext}（KP1），
 * 把会话号当鉴权轴会造成"知道别人的 sessionId 就能读别人的链"，这是本枚工具最容易被写错的点。</p>
 *
 * @param runId     链标识（必填，模型侧提供，仅作为查账键）
 * @param sessionId 可选对账位：与账上 {@code session_id} 不一致时返回空视图
 * @param limit     可选截断位：{@code null} 或越界时取在册上限
 * @author D66 项目迭代（确定性主流程实现）
 */
public record MainlineQueryArgs(String runId, String sessionId, Integer limit) {
}
