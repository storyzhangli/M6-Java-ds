package com.zl.d72.tool.port.model;

/**
 * 工单视图（契约齐备、数据面未建——D2/UNAVAILABLE；字段对齐
 * EquipmentTicketCandidate 候选面（F10），持久化后  接真值）。
 */
public record TicketView(
        String ticketId,
        String deviceIdentifier,
        String faultCode,
        String category,
        String statusNote,
        String updatedAt
) {
}
