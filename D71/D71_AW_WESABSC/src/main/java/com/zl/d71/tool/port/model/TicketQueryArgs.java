package com.zl.d71.tool.port.model;

/**
 * 工单查询入参（deviceIdentifier 与 faultCode 二选一，XOR；category 枚举 6 值）。
 */
public record TicketQueryArgs(String deviceIdentifier, String faultCode, String category) {
}
