package com.zl.d70.tool.port.model;

import java.util.List;

/**
 * 设备状态视图（字段=EquipmentFacts 白名单回显面，F10，无主数据字段）。
 */
public record EquipmentStatusView(
        String deviceId,
        String deviceModel,
        String deviceType,
        String faultCode,
        String currentState,
        String onset,
        String frequency,
        boolean highRiskMentioned,
        List<String> observedSymptoms
) {
}
