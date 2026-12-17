package com.zl.d64.tool.port;

import com.zl.d64.tool.ToolCallContext;
import com.zl.d64.tool.port.model.RiskAssessArgs;
import com.zl.d64.tool.port.model.RiskAssessView;

import java.util.List;

/**
 * 风险声明查询端口（D64 净新增，对应工作流节点 {@code RISK_GATE}）。
 *
 * <p><b>与其余六枚端口的实质差别</b>：那六枚读的是业务数据面（手册／设备／工单／备件），
 * 本枚读的是<b>契约面</b>——它在册与否、什么风险档、写面放没放行。因此它零数据依赖、
 * 零网络、零库表，天然可满足 {@code sideEffect=NONE}，也是本代选定对外暴露的节点
 * （DEC-09 乙：先暴露"无业务逻辑"的那一枚，把扩面风险压到最小）。</p>
 *
 * <p>{@code ctx} 重载与既有端口同形（{@code ToolInvokeService.ToolPortExecutor} 的
 * 双参面需要）：本端口<b>不读</b> ctx 的任何字段做判定，只读 {@code traceId/requestId}
 * 用于把视图与链路轨迹对上账——这点在实现里以"完全不引用 ctx 判定字段"的方式可核验。</p>
 */
public interface RequestRiskPort {

    List<RiskAssessView> assessRequestRisk(RiskAssessArgs args, ToolCallContext ctx);
}
