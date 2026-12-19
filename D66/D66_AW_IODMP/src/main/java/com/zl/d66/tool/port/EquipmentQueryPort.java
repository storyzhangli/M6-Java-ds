package com.zl.d66.tool.port;

import com.zl.d66.tool.ToolCallContext;
import com.zl.d66.tool.port.DataUnavailableException;
import com.zl.d66.tool.port.model.EquipmentQueryArgs;
import com.zl.d66.tool.port.model.EquipmentStatusView;

import java.util.List;

/**
 * 设备状态查询端口（起 SESSION_DERIVED：会话历史重算，无台账主数据——F09/F10/D-02）。
 *
 * <p>实现只允许回显服务端会话内 {@code EquipmentFacts}；无事实返回空列表（EMPTY），
 * 数据面缺失抛 {@link DataUnavailableException}（禁编造，H4）。
 * 签名与任务书 §6.1 逐字一致；D-04 增 ctx 重载（catalog v2 同步）。</p>
 */
public interface EquipmentQueryPort {

    List<EquipmentStatusView> lookupEquipmentStatus(EquipmentQueryArgs args);

    /**
     * D-04 新增重载（catalog v2 同步说明）：携带服务端调用上下文
     * （actorUserId 权威身份，KP1）。默认委托单参面保持 D45 兼容（H2 门禁面零变更）；
     * 权限/拒绝映射仍只在 ToolInvokeService G3，端口实现内零权限码（H5）。
     */
    default List<EquipmentStatusView> lookupEquipmentStatus(EquipmentQueryArgs args,
                                                            ToolCallContext ctx) {
        return lookupEquipmentStatus(args);
    }
}
