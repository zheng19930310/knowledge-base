package com.knowledge.agent.tools;

import com.knowledge.agent.AgentTool;
import lombok.extern.slf4j.Slf4j;

/**
 * 获取系统信息工具
 */
@Slf4j
public class GetSystemInfoTool implements AgentTool {

    @Override
    public String getName() {
        return "get_system_info";
    }

    @Override
    public String getDescription() {
        return "获取当前电脑的系统信息，包括操作系统版本、CPU型号、内存大小、主机名。无需参数。";
    }

    @Override
    public String execute(String args) {
        StringBuilder result = new StringBuilder();
        
        // 操作系统信息
        result.append("操作系统: ").append(System.getProperty("os.name")).append("\n");
        result.append("系统版本: ").append(System.getProperty("os.version")).append("\n");
        result.append("系统架构: ").append(System.getProperty("os.arch")).append("\n");
        
        // CPU 信息
        result.append("CPU 型号: ").append(System.getenv("PROCESSOR_IDENTIFIER")).append("\n");
        result.append("CPU 核心数: ").append(Runtime.getRuntime().availableProcessors()).append("\n");
        
        // 内存信息
        long totalMemory = Runtime.getRuntime().maxMemory();
        long freeMemory = Runtime.getRuntime().freeMemory();
        result.append("JVM 最大内存: ").append(formatBytes(totalMemory)).append("\n");
        result.append("JVM 可用内存: ").append(formatBytes(freeMemory)).append("\n");
        
        // 主机名
        try {
            String hostname = java.net.InetAddress.getLocalHost().getHostName();
            result.append("主机名: ").append(hostname).append("\n");
        } catch (Exception e) {
            result.append("主机名: 获取失败\n");
        }
        
        // 用户名
        result.append("当前用户: ").append(System.getProperty("user.name")).append("\n");
        
        return result.toString();
    }
    
    private String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.1f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
