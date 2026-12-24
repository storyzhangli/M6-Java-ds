package com.zl.d71.tool.port.model;

import java.util.List;

/**
 * 设备事实来源视图（D-02）：一次只读回读的端口入参视图。
 *
 * <p>sessionId=本次实际取数的会话（聚合读时为服务端选定的 owner 最新会话）；
 * ownerId=归属人（只来自服务端身份，非模型可控，KP1）；
 * userMessages=该会话内的历史用户消息原文（设备事实唯一载体，§3）。</p>
 */
public record EquipmentFactSource(String sessionId, String ownerId, List<String> userMessages) {

    public boolean hasMessages() {
        return userMessages != null && !userMessages.isEmpty();
    }
}
