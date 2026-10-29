package com.knowledge.agent.tools;

import com.knowledge.agent.AgentTool;
import com.knowledge.agent.terminal.TerminalManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 创建持久化终端会话工具
 */
@Slf4j
@RequiredArgsConstructor
public class TerminalCreateTool implements AgentTool {

    private final TerminalManager terminalManager;

    @Override
    public String getName() {
        return "terminal_create";
    }

    @Override
    public String getDescription() {
        return "创建一个新的持久化终端会话。无需参数。返回会话 ID，后续可使用 terminal_send 和 terminal_read 与该终端交互。";
    }

    @Override
    public String execute(String args) {
        String sessionId = terminalManager.createSession();
        if (sessionId != null) {
            return "终端会话创建成功，会话 ID: " + sessionId + "\n现在可以使用 terminal_send 发送命令，使用 terminal_read 读取输出。";
        } else {
            return "错误：创建终端会话失败";
        }
    }
}
