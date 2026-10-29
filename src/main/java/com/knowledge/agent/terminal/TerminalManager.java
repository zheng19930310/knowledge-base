package com.knowledge.agent.terminal;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 终端会话管理器 - 管理多个持久化终端会话
 */
@Slf4j
@Component
public class TerminalManager {

    private final Map<String, TerminalSession> sessions = new ConcurrentHashMap<>();

    /**
     * 创建新的终端会话
     * @return 会话 ID
     */
    public String createSession() {
        String sessionId = "term_" + UUID.randomUUID().toString().substring(0, 8);
        try {
            TerminalSession session = new TerminalSession(sessionId);
            sessions.put(sessionId, session);
            log.info("Terminal session created: {}", sessionId);
            return sessionId;
        } catch (IOException e) {
            log.error("Failed to create terminal session: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 获取终端会话
     * @param sessionId 会话 ID
     * @return 终端会话，如果不存在返回 null
     */
    public TerminalSession getSession(String sessionId) {
        return sessions.get(sessionId);
    }

    /**
     * 关闭终端会话
     * @param sessionId 会话 ID
     */
    public void closeSession(String sessionId) {
        TerminalSession session = sessions.remove(sessionId);
        if (session != null) {
            session.close();
            log.info("Terminal session closed: {}", sessionId);
        }
    }

    /**
     * 关闭所有终端会话
     */
    @PreDestroy
    public void closeAll() {
        log.info("Closing all terminal sessions...");
        sessions.values().forEach(TerminalSession::close);
        sessions.clear();
    }

    /**
     * 获取活跃会话数量
     */
    public int getActiveSessionCount() {
        return sessions.size();
    }
}
