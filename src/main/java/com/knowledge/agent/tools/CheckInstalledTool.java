package com.knowledge.agent.tools;

import com.knowledge.agent.AgentTool;
import lombok.extern.slf4j.Slf4j;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * 检测程序是否已安装工具
 */
@Slf4j
public class CheckInstalledTool implements AgentTool {

    @Override
    public String getName() {
        return "check_installed";
    }

    @Override
    public String getDescription() {
        return "检测某个程序是否已安装。参数为程序名称（如 \"Git\"、\"Visual Studio Code\"）。返回已安装（含版本号）或未安装。";
    }

    @Override
    public String execute(String args) {
        if (args == null || args.trim().isEmpty()) {
            return "错误：请提供程序名称作为参数";
        }
        
        String programName = args.trim();
        log.info("Checking if program is installed: {}", programName);
        
        try {
            // 使用 winget list 查询
            ProcessBuilder pb = new ProcessBuilder("cmd", "/c", "winget", "list", "--name", programName);
            pb.redirectErrorStream(true);
            Process process = pb.start();
            
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                }
            }
            
            boolean finished = process.waitFor(60, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return "错误：命令执行超时";
            }
            
            String result = output.toString();
            
            // 检查是否找到程序
            if (result.contains("找不到") || result.contains("No installed package") || 
                result.trim().isEmpty() || result.contains("没有安装")) {
                return "程序 '" + programName + "' 未安装";
            }
            
            // 解析输出版本信息
            String[] lines = result.split("\n");
            StringBuilder matched = new StringBuilder();
            for (String line : lines) {
                if (line.toLowerCase().contains(programName.toLowerCase())) {
                    matched.append(line.trim()).append("\n");
                }
            }
            
            if (matched.length() > 0) {
                return "程序 '" + programName + "' 已安装：\n" + matched.toString();
            } else {
                return "程序 '" + programName + "' 未安装（winget 未找到匹配项）";
            }
            
        } catch (Exception e) {
            log.error("Check installed failed: {}", e.getMessage());
            return "错误：检测程序安装状态失败 - " + e.getMessage();
        }
    }
}
