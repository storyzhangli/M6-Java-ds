package com.zl.d64.tool.port;

import com.zl.d64.tool.ToolCallContext;
import com.zl.d64.tool.port.model.TicketDetailArgs;
import com.zl.d64.tool.port.model.TicketDetailView;

import java.util.List;

/**
 * 工单详情端口（净新增第 5 枚工具的数据面，任务书 §7.1）。
 *
 * <p>ctx 必须下传：归属校验依据 {@code ctx.actorUserId}（服务端身份，KP1），
 * 判定本身委托既有同型异常通道（requireOwnedSession 语义——D-04），本端口及实现
 * 零权限码（H4/KP1）。</p>
 */
public interface TicketDetailPort {

    /**
     * 按派生 ticketRef 回读工单候选详情。
     *
     * <p>三态返回（KP3/KP4）：命中本人派生 → 非空列表；合法但不存在（ownerTag 对、
     * 内容哈希无候选）→ 空列表（service→TOOL_EMPTY）；ownerTag 非本人 → 实现抛
     * {@code IllegalArgumentException}，由 service 桥映射 TOOL_DENIED_SCOPE，
     * 与"不存在"数据面同型（items=[]、totalCount=0）。</p>
     */
    List<TicketDetailView> getTicketDetail(TicketDetailArgs args, ToolCallContext ctx);
}
