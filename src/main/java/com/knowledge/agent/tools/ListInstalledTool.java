package com.knowledge.agent.tools;

import com.knowledge.agent.AgentTool;
import lombok.extern.slf4j.Slf4j;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * 列出所有已安装程序工具
 */
@Slf4j
public class ListInstalledTool implements AgentTool {

    @Override
    public String getName() {
        return "list_installed";
    }

    @Override
    public String getDescription() {
        return "列出当前电脑上所有已安装的程序。无需参数。返回程序名称列表。";
    }

    @Override
    public String execute(String args) {
        log.info("Listing all installed programs");
        
        try {
            ProcessBuilder pb = new ProcessBuilder("cmd", "/c", "winget", "list");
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
            
            // 过滤掉表头和空行，只保留程序列表
            String[] lines = result.split("\n");
            StringBuilder programList = new StringBuilder();
            int count = 0;
            boolean headerSkipped = false;
            
            for (String line : lines) {
                // 跳过表头（包含 "Name" 和 "Id" 的行）
                if (!headerSkipped && (line.contains("Name") && line.contains("Id"))) {
                    headerSkipped = true;
                    continue;
                }
                // 跳过空行和分隔线
                if (line.trim().isEmpty() || line.trim().matches("-+")) {
                    continue;
                }
                // 跳过最后的提示行
                if (line.contains("个") && line.contains("程序")) {
                    continue;
                }
                
                programList.append(line.trim()).append("\n");
                count++;
            }
            
            if (count == 0) {
                return "未检测到已安装程序，或 winget 命令执行失败。\n原始输出：\n" + result;
            }
            
            return "当前电脑已安装 " + count + " 个程序：\n" + programList.toString();
            
        } catch (Exception e) {
            log.error("List installed failed: {}", e.getMessage());
            return "错误：列出已安装程序失败 - " + e.getMessage();
        }
    }
}
