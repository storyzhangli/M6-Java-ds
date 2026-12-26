package com.zl.d73.tool.adapter;

import com.zl.d73.equipment.EquipmentFacts;
import com.zl.d73.tool.port.EquipmentQueryPort;
import com.zl.d73.tool.port.model.EquipmentQueryArgs;
import com.zl.d73.tool.port.model.EquipmentStatusView;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;
import java.util.function.Supplier;

/**
 * 设备状态适配器——SESSION_SCOPED（F09 无台账主数据，H4 禁编造）。
 *
 * <p>只读回显服务端会话内已确认的 {@link EquipmentFacts}（由供应商函数注入，
 * 本迭代默认无会话存储 → 恒空 → TOOL_EMPTY）。deviceId/deviceModel 与会话事实
 * 精确匹配才出视图；租户/设备轴的拒绝判定在 {@code ToolInvokeService} G3 门
 * （委托 PermissionScope 代数，F06），此处零权限逻辑。</p>
 */
public class SessionScopedEquipmentAdapter implements EquipmentQueryPort {

    private final Supplier<EquipmentFacts> sessionFacts;

    public SessionScopedEquipmentAdapter(Supplier<EquipmentFacts> sessionFacts) {
        this.sessionFacts = sessionFacts;
    }

    /** 默认装配：无会话事实源（EMPTY 诚实口径，不伪装主数据存在）。 */
    public static SessionScopedEquipmentAdapter empty() {
        return new SessionScopedEquipmentAdapter(() -> null);
    }

    @Override
    public List<EquipmentStatusView> lookupEquipmentStatus(EquipmentQueryArgs args) {
        EquipmentFacts facts = sessionFacts.get();
        if (facts == null || !facts.hasDeviceIdentity()) {
            return List.of();
        }
        boolean deviceIdMatch = args.deviceId() != null
                && args.deviceId().equals(facts.deviceIdentifier());
        boolean modelMatch = args.deviceModel() != null
                && args.deviceModel().equals(facts.deviceModel());
        if (!deviceIdMatch && !modelMatch) {
            return List.of();
        }
        if (args.faultCode() != null && !args.faultCode().equals(facts.faultCode())) {
            return List.of();
        }
        return List.of(new EquipmentStatusView(
                facts.deviceIdentifier(), facts.deviceModel(), facts.deviceType(),
                facts.faultCode(), facts.currentState(), facts.onset(), facts.frequency(),
                facts.highRiskMentioned(),
                facts.observedSymptoms() == null ? List.of() : List.copyOf(facts.observedSymptoms())));
    }

    @Tool(name = "get_device_status",
            description = "查询设备当前运行状态。仅回显服务端会话内已确认的设备事实（型号/标识/故障码/观测症状），本阶段无设备台账主数据源。何时用：用户询问某台设备现状且会话内已出现该设备标识。何时不该用：需要历史趋势、跨租户设备、或工单/备件信息时。")
    public List<EquipmentStatusView> lookupEquipmentStatusTool(
            @ToolParam(required = false, description = "设备唯一标识（精确单设备）。只允许字母数字与 . _ : - 安全字符集，最长 128。") String deviceId,
            @ToolParam(required = false, description = "设备型号（与 deviceId 二选一）。允许字母数字、空格、点、下划线、连字符，最长 64。") String deviceModel,
            @ToolParam(required = false, description = "可选故障码过滤。大写字母数字与 . _ -，最长 32。") String faultCode) {
        return lookupEquipmentStatus(new EquipmentQueryArgs(deviceId, deviceModel, faultCode));
    }
}
