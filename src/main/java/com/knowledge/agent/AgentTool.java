package com.knowledge.agent;

/**
 * Agent 工具接口 - 所有工具必须实现此接口
 */
public interface AgentTool {

    /**
     * 获取工具名称（英文标识符，供 LLM 调用）
     */
    String getName();

    /**
     * 获取工具描述（中文描述，供 LLM 理解工具功能）
     */
    String getDescription();

    /**
     * 执行工具
     * @param args 工具参数（字符串形式）
     * @return 执行结果（字符串形式）
     */
    String execute(String args);
}
