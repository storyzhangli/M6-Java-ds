package com.zl.d64.tool.port.model;

/**
 * 设备状态查询入参（白名单 record，H6：禁无约束 Map 作核心入参）。
 *
 * <p>deviceId 与 deviceModel 二选一（oneOf，XOR 语义）；faultCode 可选过滤。</p>
 */
public record EquipmentQueryArgs(String deviceId, String deviceModel, String faultCode) {
}
