package com.zl.d66.tool.adapter;

import com.zl.d66.tool.port.DataUnavailableException;
import com.zl.d66.tool.port.TicketQueryPort;
import com.zl.d66.tool.port.model.TicketQueryArgs;
import com.zl.d66.tool.port.model.TicketView;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;

/**
 * 工单查询恒不可用适配器（F14 {@code DisabledOcrTablePort} 同构范式）。
 *
 * <p>工单数据面在本仓不存在（F09/C7：无表、无仓储、候选 record 无持久化）——
 * 恒抛 {@link DataUnavailableException} → UNSUPPORTED/TOOL_DATA_UNAVAILABLE；
 * 禁返 OK/EMPTY（G-2），禁为演示造样例（H4）。契约与视图保留（D2 裁决）。
 * 类名含 Disabled、包在 tool 白名单内，不触碰 e2e/rerank 主码。</p>
 */
public class DisabledTicketQueryAdapter implements TicketQueryPort {

    @Override
    public List<TicketView> queryTicket(TicketQueryArgs args) {
        throw new DataUnavailableException(
                "工单数据面未建立：本仓无 t_ticket 表/仓储，候选工单未持久化（F09/F10）");
    }

    @Tool(name = "query_ticket",
            description = "查询设备故障工单。当前阶段工单数据面未建立（本仓仅有对话候选工单 record，无持久化工单表），结构化工单查询未实现——数据源可达性为 UNAVAILABLE，正常调用返回 TOOL_DATA_UNAVAILABLE 而非空结果。何时用：用户询问某设备是否已有工单/处理进度（预期得到'数据面未建立'的诚实回答）。何时不该用：需要创建或修改工单时（写面被结构性禁止）。")
    public List<TicketView> queryTicketTool(
            @ToolParam(required = false, description = "设备标识（与 faultCode 二选一）。安全字符集，最长 128。") String deviceIdentifier,
            @ToolParam(required = false, description = "故障码（与 deviceIdentifier 二选一）。大写字母数字与 . _ -，最长 32。") String faultCode,
            @ToolParam(required = false, description = "可选工单类别，取值域=TicketCategory 实测 6 值。") String category) {
        return queryTicket(new TicketQueryArgs(deviceIdentifier, faultCode, category));
    }
}
