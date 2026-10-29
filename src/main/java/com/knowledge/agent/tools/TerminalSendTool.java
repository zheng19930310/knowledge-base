package com.knowledge.agent.tools;

import com.knowledge.agent.AgentTool;
import com.knowledge.agent.terminal.TerminalManager;
import com.knowledge.agent.terminal.TerminalSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 向持久化终端发送命令工具
 */
@Slf4j
@RequiredArgsConstructor
public class TerminalSendTool implements AgentTool {

    private final TerminalManager terminalManager;

    @Override
    public String getName() {
        return "terminal_send";
    }

    @Override
    public String getDescription() {
        return "向持久化终端会话发送命令并读取输出。参数格式：\"会话ID|命令\"，例如 \"term_abc123|dir\"。";
    }

    @Override
    public String execute(String args) {
        if (args == null || !args.contains("|")) {
            return "错误：参数格式不正确，应为 \"会话ID|命令\"";
        }

        String[] parts = args.split("\\|", 2);
        String sessionId = parts[0].trim();
        String command = parts[1].trim();

        TerminalSession session = terminalManager.getSession(sessionId);
        if (session == null) {
            return "错误：未找到终端会话 '" + sessionId + "'，请先使用 terminal_create 创建";
        }

        try {
            String output = session.sendCommand(command);
            return "命令: " + command + "\n输出:\n" + output;
        } catch (Exception e) {
            log.error("Failed to send command to terminal {}: {}", sessionId, e.getMessage());
            return "错误：发送命令失败 - " + e.getMessage();
        }
    }
}
