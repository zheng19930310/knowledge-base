package com.knowledge.agent;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 工具执行器 - 根据工具名称查找并执行工具
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ToolExecutor {

    private final ToolRegistry toolRegistry;

    /**
     * 执行指定工具
     * @param toolName 工具名称
     * @param args 工具参数
     * @return 执行结果
     */
    public String execute(String toolName, String args) {
        AgentTool tool = toolRegistry.getTool(toolName);
        if (tool == null) {
            log.warn("Tool not found: {}", toolName);
            return "错误：未找到工具 '" + toolName + "'。可用工具：" + toolRegistry.getToolNames();
        }

        log.info("Executing tool: {} with args: {}", toolName, args);
        try {
            String result = tool.execute(args);
            log.info("Tool {} result: {}", toolName, result.length() > 200 ? result.substring(0, 200) + "..." : result);
            return result;
        } catch (Exception e) {
            log.error("Tool {} execution failed: {}", toolName, e.getMessage());
            return "错误：工具 '" + toolName + "' 执行失败 - " + e.getMessage();
        }
    }
}
