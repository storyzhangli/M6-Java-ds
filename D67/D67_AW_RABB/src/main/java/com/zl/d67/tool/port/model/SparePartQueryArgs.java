package com.zl.d67.tool.port.model;

/**
 * 备件查询入参（v6：deviceModel/partKeyword 改 oneOf XOR，增可选 documentId，
 * 供档①b 历史表格轨与档②语料收窄；白名单以 schema 为唯一约束源，KP10）。
 */
public record SparePartQueryArgs(String deviceModel, String partKeyword, String documentId) {
}
