package com.knowledge.agent.tools;

import com.knowledge.agent.AgentTool;
import lombok.extern.slf4j.Slf4j;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 执行 CMD 命令工具 - 允许 Agent 执行 Windows 命令并读取输出
 * 这是"白盒"能力的核心，让 Agent 可以自行验证和执行任务
 */
@Slf4j
public class RunCmdTool implements AgentTool {

    // 危险命令黑名单
    private static final List<String> DANGEROUS_COMMANDS = Arrays.asList(
            "format", "del ", "delete ", "rd ", "rmdir ", "rm ",
            "shutdown", "restart", "taskkill", "net user", "net localgroup",
            "reg delete", "fsutil", "diskpart", "cipher", "takeown", "icacls"
    );

    @Override
    public String getName() {
        return "run_cmd";
    }

    @Override
    public String getDescription() {
        return "执行 Windows CMD 命令并返回输出结果。参数为要执行的命令（如 \"dir\"、\"systeminfo\"、\"where git\"、\"winget list\" 等）。" +
                "可用于检测程序、查看系统信息、验证安装状态等。命令执行超时 30 秒。" +
                "注意：禁止执行格式化、删除文件、关机等危险操作。";
    }

    @Override
    public String execute(String args) {
        if (args == null || args.trim().isEmpty()) {
            return "错误：请提供要执行的命令作为参数";
        }

        String command = args.trim();

        // 安全检查
        String lowerCmd = command.toLowerCase();
        for (String dangerous : DANGEROUS_COMMANDS) {
            if (lowerCmd.contains(dangerous)) {
                return "错误：禁止执行危险命令 '" + command + "'。该命令可能破坏系统或数据。";
            }
        }

        log.info("Executing cmd command: {}", command);

        try {
            ProcessBuilder pb = new ProcessBuilder("cmd", "/c", command);
            pb.redirectErrorStream(true);
            Process process = pb.start();

            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                }
            }

            boolean finished = process.waitFor(30, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return "错误：命令执行超时（30秒）: " + command;
            }

            int exitCode = process.exitValue();
            String result = output.toString();

            if (result.isEmpty()) {
                return "命令执行成功（退出码: " + exitCode + "），但无输出内容";
            }

            // 限制输出长度
            if (result.length() > 3000) {
                result = result.substring(0, 3000) + "\n...（输出过长，已截断）";
            }

            return "命令: " + command + "\n退出码: " + exitCode + "\n输出:\n" + result;

        } catch (Exception e) {
            log.error("CMD execution failed: {}", e.getMessage());
            return "错误：命令执行失败 - " + e.getMessage();
        }
    }
}
