package com.zl.d71.tool.port;

import com.zl.d71.history.ChatHistoryService;
import com.zl.d71.history.model.ChatSession;
import com.zl.d71.history.model.HistoryMessage;
import com.zl.d71.tool.port.DataUnavailableException;
import com.zl.d71.tool.port.SessionEquipmentFactReader;
import com.zl.d71.tool.port.model.EquipmentFactSource;
import org.springframework.beans.factory.ObjectProvider;

import java.io.IOException;
import java.util.List;

/**
 * 历史会话设备事实读取器（D-02 唯一新增 IO 桥，只读 H1/KP5）。
 *
 * <p>复用既有 {@link ChatHistoryService} 读面（实测 16 个 public 方法，含
 * pageSessions / requireOwnedSession / getContextWindow——任务书 C5 枚举不全，
 * 偏差登记 D-12）：聚合路径 pageSessions(owner) 取 owner 最新会话（跨 owner
 * 结构不可达），显式路径 requireOwnedSession 的"不存在或无权同一异常"即
 * KP3 同型要求，本类零新增权限判定（H5）。历史层不可达 →
 * DataUnavailableException，禁吞成空集（KP4）。</p>
 */
public class HistorySessionEquipmentFactReader implements SessionEquipmentFactReader {

    private final ObjectProvider<ChatHistoryService> historyProvider;

    public HistorySessionEquipmentFactReader(ObjectProvider<ChatHistoryService> historyProvider) {
        this.historyProvider = historyProvider;
    }

    @Override
    public EquipmentFactSource readFacts(String actorUserId, String sessionId) throws IOException {
        if (actorUserId == null || actorUserId.isBlank()) {
            throw new IllegalArgumentException("身份缺失，无法回读会话事实");
        }
        ChatHistoryService history = historyProvider.getIfAvailable();
        if (history == null) {
            throw new DataUnavailableException("聊天历史服务未装配，会话事实层不可达");
        }
        try {
            String sid = sessionId;
            if (sid == null) {
                List<ChatSession> sessions = history.pageSessions(actorUserId, 1, 1).records();
                if (sessions.isEmpty()) {
                    return new EquipmentFactSource(null, actorUserId, List.of()); // 合法空：无会话=无事实
                }
                sid = sessions.get(0).getSessionId();
            } else {
                history.requireOwnedSession(actorUserId, sid); // 不存在/无权：同一异常（KP3 现成实现）
            }
            List<String> userMessages = history.getContextWindow(sid).stream()
                    .filter(m -> ChatHistoryService.ROLE_USER.equals(m.getRole()))
                    .map(HistoryMessage::getContent)
                    .filter(c -> c != null && !c.isBlank())
                    .toList();
            return new EquipmentFactSource(sid, actorUserId, userMessages);
        } catch (DataUnavailableException | IllegalArgumentException e) {
            throw e; // 分码不混用（KP4）：拒绝与不可用各自原样上抛
        } catch (RuntimeException e) {
            throw new DataUnavailableException("历史层不可达：" + e.getClass().getSimpleName());
        }
    }
}
