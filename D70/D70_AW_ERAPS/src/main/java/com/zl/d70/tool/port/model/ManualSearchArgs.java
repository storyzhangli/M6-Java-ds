package com.zl.d70.tool.port.model;

/**
 * 手册检索入参（白名单 record；query 必填，其余可选）。
 */
public record ManualSearchArgs(String query, String documentId, String section, Integer topK) {
}
