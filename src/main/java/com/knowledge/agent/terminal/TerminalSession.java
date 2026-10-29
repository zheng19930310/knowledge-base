package com.knowledge.agent.terminal;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.io.*;
import java.util.concurrent.TimeUnit;

/**
 * 持久化终端会话 - 管理一个持续的 cmd 进程
 * 支持通过 stdin 发送命令，通过 stdout 读取输出
 */
@Slf4j
public class TerminalSession {

    @Getter
    private final String sessionId;
    private final Process process;
    private final BufferedWriter writer;
    private final BufferedReader reader;
    private final StringBuilder outputBuffer;
    private boolean closed;

    public TerminalSession(String sessionId) throws IOException {
        this.sessionId = sessionId;
        this.outputBuffer = new StringBuilder();
        this.closed = false;

        // 启动持久的 cmd 进程
        ProcessBuilder pb = new ProcessBuilder("cmd");
        pb.redirectErrorStream(true);
        this.process = pb.start();

        this.writer = new BufferedWriter(new OutputStreamWriter(process.getOutputStream()));
        this.reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
    }

    /**
     * 发送命令并读取输出
     * @param command 要执行的命令
     * @return 命令执行后的输出
     */
    public synchronized String sendCommand(String command) throws IOException {
        if (closed) {
            return "错误：终端会话已关闭";
        }

        log.info("Terminal {} sending command: {}", sessionId, command);

        // 写入命令
        writer.write(command);
        writer.newLine();
        writer.flush();

        // 等待并读取输出
        StringBuilder result = new StringBuilder();
        long startTime = System.currentTimeMillis();
        long timeout = 60000; // 60秒超时

        try {
            while (System.currentTimeMillis() - startTime < timeout) {
                if (reader.ready()) {
                    String line = reader.readLine();
                    if (line != null) {
                        result.append(line).append("\n");
                        outputBuffer.append(line).append("\n");
                    } else {
                        break;
                    }
                } else {
                    Thread.sleep(100);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        String output = result.toString();
        if (output.length() > 5000) {
            output = output.substring(0, 5000) + "\n...（输出过长，已截断）";
        }

        log.info("Terminal {} command output: {} chars", sessionId, output.length());
        return output;
    }

    /**
     * 读取最新输出（不发送命令）
     * @return 缓冲区中的最新输出
     */
    public synchronized String readOutput() {
        if (closed) {
            return "错误：终端会话已关闭";
        }

        // 尝试读取任何可用输出
        StringBuilder result = new StringBuilder();
        try {
            while (reader.ready()) {
                String line = reader.readLine();
                if (line != null) {
                    result.append(line).append("\n");
                    outputBuffer.append(line).append("\n");
                }
            }
        } catch (IOException e) {
            log.error("Failed to read terminal output: {}", e.getMessage());
        }

        String output = result.toString();
        if (output.isEmpty()) {
            // 返回缓冲区最后的内容
            String bufferStr = outputBuffer.toString();
            if (bufferStr.length() > 2000) {
                return bufferStr.substring(bufferStr.length() - 2000);
            }
            return bufferStr;
        }

        if (output.length() > 5000) {
            output = output.substring(0, 5000) + "\n...（输出过长，已截断）";
        }

        return output;
    }

    /**
     * 关闭终端会话
     */
    public synchronized void close() {
        if (!closed) {
            closed = true;
            try {
                writer.write("exit");
                writer.newLine();
                writer.flush();
            } catch (IOException e) {
                log.error("Failed to send exit command: {}", e.getMessage());
            }

            try {
                if (!process.waitFor(5, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }

            try {
                writer.close();
                reader.close();
            } catch (IOException e) {
                log.error("Failed to close streams: {}", e.getMessage());
            }

            log.info("Terminal {} closed", sessionId);
        }
    }

    public boolean isClosed() {
        return closed;
    }
}
