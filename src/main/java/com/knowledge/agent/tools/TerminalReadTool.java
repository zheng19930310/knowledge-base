package com.knowledge.agent.tools;

import com.knowledge.agent.AgentTool;
import com.knowledge.agent.terminal.TerminalManager;
import com.knowledge.agent.terminal.TerminalSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 读取持久化终端输出工具
 */
@Slf4j
@RequiredArgsConstructor
public class TerminalReadTool implements AgentTool {

    private final TerminalManager terminalManager;

    @Override
    public String getName() {
        return "terminal_read";
    }

    @Override
    public String getDescription() {
        return "读取持久化终端会话的最新输出（不发送命令）。参数为会话 ID，例如 \"term_abc123\"。";
    }

    @Override
    public String execute(String args) {
        if (args == null || args.trim().isEmpty()) {
            return "错误：请提供终端会话 ID 作为参数";
        }

        String sessionId = args.trim();
        TerminalSession session = terminalManager.getSession(sessionId);
        if (session == null) {
            return "错误：未找到终端会话 '" + sessionId + "'";
        }

        try {
            String output = session.readOutput();
            if (output.isEmpty()) {
                return "终端 '" + sessionId + "' 暂无新输出";
            }
            return "终端 '" + sessionId + "' 最新输出:\n" + output;
        } catch (Exception e) {
            log.error("Failed to read terminal output {}: {}", sessionId, e.getMessage());
            return "错误：读取输出失败 - " + e.getMessage();
        }
    }
}
