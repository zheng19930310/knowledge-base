package com.knowledge.agent;

import com.knowledge.agent.tools.CheckInstalledTool;
import com.knowledge.agent.tools.GetSystemInfoTool;
import com.knowledge.agent.tools.ListInstalledTool;
import com.knowledge.agent.tools.RunCmdTool;
import com.knowledge.agent.tools.TerminalCreateTool;
import com.knowledge.agent.tools.TerminalSendTool;
import com.knowledge.agent.tools.TerminalReadTool;
import com.knowledge.agent.terminal.TerminalManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.util.HashMap;
import java.util.Map;

/**
 * 工具注册中心 - 管理所有可用工具
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ToolRegistry {

    private final Map<String, AgentTool> tools = new HashMap<>();
    private final TerminalManager terminalManager;

    @PostConstruct
    public void init() {
        // 注册核心工具
        register(new GetSystemInfoTool());
        register(new CheckInstalledTool());
        register(new ListInstalledTool());
        register(new RunCmdTool());
        // 注册持久化终端工具
        register(new TerminalCreateTool(terminalManager));
        register(new TerminalSendTool(terminalManager));
        register(new TerminalReadTool(terminalManager));
        log.info("ToolRegistry initialized with {} tools: {}", tools.size(), tools.keySet());
    }

    private void register(AgentTool tool) {
        tools.put(tool.getName(), tool);
    }

    /**
     * 根据名称获取工具
     */
    public AgentTool getTool(String name) {
        return tools.get(name);
    }

    /**
     * 获取所有工具的描述（用于 System Prompt）
     */
    public String getToolDescriptions() {
        StringBuilder sb = new StringBuilder();
        sb.append("可用工具列表：\n");
        for (AgentTool tool : tools.values()) {
            sb.append("- ").append(tool.getName()).append(": ").append(tool.getDescription()).append("\n");
        }
        return sb.toString();
    }

    /**
     * 获取所有工具名称列表
     */
    public java.util.Set<String> getToolNames() {
        return tools.keySet();
    }
}
