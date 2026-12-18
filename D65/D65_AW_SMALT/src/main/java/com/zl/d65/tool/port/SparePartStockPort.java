package com.zl.d65.tool.port;

import com.zl.d65.tool.ToolCallContext;
import com.zl.d65.tool.port.model.SparePartStockView;
import com.zl.d65.tool.port.model.SpareStockArgs;

import java.util.List;

/**
 * 备件库存详情端口（净新增第 6 枚工具 get_spare_part_stock 的执行面，§7.1）。
 *
 * <p>ctx 必需（权限落点＝文档可见性，D-04）：identity 只来自服务端构造的
 * {@link ToolCallContext}（KP1，模型不可注入）；越权抛既有
 * {@code RetrievalException(AUTH_FORBIDDEN)} 由 service default 分支映射
 * TOOL_DENIED_SCOPE——本端口实现零权限码、不改 service 鉴权分支（D-14）。</p>
 */
public interface SparePartStockPort {

    List<SparePartStockView> getSparePartStock(SpareStockArgs args, ToolCallContext ctx);
}
