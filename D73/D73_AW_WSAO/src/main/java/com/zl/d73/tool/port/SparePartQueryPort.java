package com.zl.d73.tool.port;

import com.zl.d73.tool.ToolCallContext;
import com.zl.d73.tool.port.DataUnavailableException;
import com.zl.d73.tool.port.model.SparePartQueryArgs;
import com.zl.d73.tool.port.model.SparePartView;

import java.util.List;

/**
 * 备件查询端口（v6：恒 UNAVAILABLE 升级为三档探测——
 * 档①真值（表格轨，TABLE_DERIVED）→ 档②文档证据（三要素 UNKNOWN）→
 * 档③全不可达（仍恒抛 {@link DataUnavailableException}），D-01）。
 *
 * <p>v6 起新增 ctx 重载（权限落点＝文档可见性，D-04）：默认实现委托单参面
 * （存量 Disabled 兜底零破坏）；新适配器覆写双参面，单参面保留为
 * {@code @Tool} 直调兼容——ctx 缺席时带归因候选 fail-closed（KP1/KP3）。</p>
 */
public interface SparePartQueryPort {

    List<SparePartView> querySparePart(SparePartQueryArgs args);

    /** R2/D-04：携带服务端调用上下文的执行面（对齐 ToolPortExecutor 双参范式）。 */
    default List<SparePartView> querySparePart(SparePartQueryArgs args, ToolCallContext ctx) {
        return querySparePart(args);
    }
}
