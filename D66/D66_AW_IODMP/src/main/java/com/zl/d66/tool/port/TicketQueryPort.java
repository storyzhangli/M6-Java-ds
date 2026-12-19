package com.zl.d66.tool.port;

import com.zl.d66.tool.port.DataUnavailableException;
import com.zl.d66.tool.port.model.TicketQueryArgs;
import com.zl.d66.tool.port.model.TicketView;

import java.util.List;

/**
 * 工单查询端口（UNAVAILABLE——无持久化工单表，F09/C7）。
 *
 * <p>本迭代实现 {@code DisabledTicketQueryAdapter} 恒抛
 * {@link DataUnavailableException}（F14 仓内既有范式）。</p>
 */
public interface TicketQueryPort {

    List<TicketView> queryTicket(TicketQueryArgs args);
}
