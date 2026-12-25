package com.zl.d72.tool.port;

import com.zl.d72.tool.port.DataUnavailableException;
import com.zl.d72.tool.port.model.EquipmentFactSource;

import java.io.IOException;

/**
 * 会话设备事实读取器（ 唯一 IO 抽象，D-02：复用 history 层，禁建表 H1）。
 *
 * <p>语义：按服务端身份回读该 owner 会话内的历史用户消息。
 * actorUserId 只允许来自服务端 AuthContext（KP1）；sessionId=null 表示
 * owner 聚合读（服务端自选最新会话，跨 owner 在结构上不可达）；非空表示
 * 显式会话，必须通过归属校验——不存在与无权统一同型异常（KP3）。</p>
 */
public interface SessionEquipmentFactReader {

    /**
     * @param actorUserId 服务端身份（null/空白=调用方缺陷，抛 IllegalArgumentException）
     * @param sessionId   显式会话 id；null=owner 聚合读
     * @throws IllegalArgumentException 会话不存在或归属不符（同型消息，不泄露存在性）
     * @throws DataUnavailableException 历史层不可达（KP4：禁吞成空集）
     * @throws IOException              底层 IO 失败（适配器桥接为上游错误）
     */
    EquipmentFactSource readFacts(String actorUserId, String sessionId) throws IOException;
}
