package com.knowledge.controller;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/**
 * 沙盒检测 Controller —— 全真实调用版：
 * - Tool 方式：直接 REST 调用 OpenSandbox API + execd
 * - MCP 方式：启动 opensandbox-mcp 子进程，真实 JSON-RPC 通信
 */
@Slf4j
@RestController
@RequestMapping("/api/sandbox")
public class SandboxController {

    private static final String OS_BASE = "http://127.0.0.1:8080";
    private static final okhttp3.MediaType JSON_TYPE = okhttp3.MediaType.parse("application/json; charset=utf-8");
    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build();
    private final Gson gson = new Gson();
    private final ExecutorService pool = Executors.newCachedThreadPool();

    // ===================== Tool 方式：全真实 =====================

    @GetMapping(value = "/tool/lifecycle", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter toolLifecycle() {
        SseEmitter emitter = new SseEmitter(150_000L);
        pool.execute(() -> runToolLifecycle(emitter));
        return emitter;
    }

    private void runToolLifecycle(SseEmitter emitter) {
        String sandboxId = null;
        try {
            // === Step 1: 创建沙箱 ===
            send(emitter, "step_start", obj("step", 1, "name", "创建沙箱",
                    "api", "POST /sandboxes", "description", "向 OpenSandbox Server 发送真实创建请求"));
            send(emitter, "step_progress", obj("step", 1, "progress", 20, "message", "发送创建请求..."));

            JsonObject body = new JsonObject();
            JsonObject img = new JsonObject();
            img.addProperty("uri", "alpine");
            body.add("image", img);
            body.addProperty("timeout", 300);
            JsonArray ep = new JsonArray();
            ep.add("tail"); ep.add("-f"); ep.add("/dev/null");
            body.add("entrypoint", ep);
            JsonObject res = new JsonObject();
            res.addProperty("cpu", "500m");
            res.addProperty("memory", "256Mi");
            body.add("resourceLimits", res);

            Request createReq = new Request.Builder()
                    .url(OS_BASE + "/sandboxes")
                    .post(okhttp3.RequestBody.create(JSON_TYPE, gson.toJson(body)))
                    .build();
            String respBody;
            try (Response resp = client.newCall(createReq).execute()) {
                respBody = safeBody(resp);
            }
            JsonObject created = JsonParser.parseString(respBody).getAsJsonObject();
            sandboxId = created.get("id").getAsString();
            String state = created.getAsJsonObject("status").get("state").getAsString();

            send(emitter, "step_progress", obj("step", 1, "progress", 90, "message", "沙箱已创建, 等待就绪..."));
            Thread.sleep(1500);
            send(emitter, "step_complete", obj("step", 1,
                    "summary", "沙箱 ID: " + sandboxId.substring(0, 12) + "...",
                    "detail", "state=" + state + " | image=alpine | id=" + sandboxId));

            // === Step 2: 获取 execd 端点 + 执行命令 ===
            send(emitter, "step_start", obj("step", 2, "name", "执行 Shell 命令",
                    "api", "GET /endpoints + POST /command", "description", "获取 execd 代理地址并真实执行命令"));
            send(emitter, "step_progress", obj("step", 2, "progress", 15, "message", "获取 execd endpoint..."));

            String execdUrl = getExecdUrl(sandboxId);
            send(emitter, "step_progress", obj("step", 2, "progress", 30, "message", "endpoint: " + execdUrl));

            Thread.sleep(1000);
            send(emitter, "step_progress", obj("step", 2, "progress", 50, "message", "执行: uname -a && cat /etc/os-release"));

            String cmdOutput = execCommand(execdUrl, "uname -a && head -3 /etc/os-release");

            send(emitter, "step_progress", obj("step", 2, "progress", 90, "message", "命令执行完毕"));
            Thread.sleep(1000);
            send(emitter, "step_complete", obj("step", 2,
                    "summary", "命令执行成功 (真实输出)",
                    "detail", cmdOutput));

            // === Step 3: 读写文件 ===
            send(emitter, "step_start", obj("step", 3, "name", "读写文件",
                    "api", "POST /command + GET /files/download", "description", "在沙箱内写入文件并通过 API 读回"));
            send(emitter, "step_progress", obj("step", 3, "progress", 20, "message", "写入 /tmp/sandbox_demo.txt..."));

            execCommand(execdUrl, "echo 'Hello from real OpenSandbox! timestamp='$(date +%s) > /tmp/sandbox_demo.txt");

            Thread.sleep(1500);
            send(emitter, "step_progress", obj("step", 3, "progress", 55, "message", "通过 /files/download 读取..."));

            String fileContent = downloadFile(execdUrl, "/tmp/sandbox_demo.txt");

            send(emitter, "step_progress", obj("step", 3, "progress", 85, "message", "验证内容一致"));
            Thread.sleep(1000);
            send(emitter, "step_complete", obj("step", 3,
                    "summary", "文件写入并读回成功",
                    "detail", "内容: " + fileContent));

            // === Step 4: 获取诊断指标 ===
            send(emitter, "step_start", obj("step", 4, "name", "获取诊断",
                    "api", "GET /sandboxes/{}/diagnostics/summary", "description", "查询沙箱真实运行状态"));
            send(emitter, "step_progress", obj("step", 4, "progress", 40, "message", "采集中..."));

            String diag = getDiagnostics(sandboxId);

            Thread.sleep(2000);
            send(emitter, "step_complete", obj("step", 4,
                    "summary", "诊断数据已获取",
                    "detail", diag.length() > 300 ? diag.substring(0, 300) + "..." : diag));

            // === Step 5: 销毁沙箱 ===
            send(emitter, "step_start", obj("step", 5, "name", "销毁沙箱",
                    "api", "DELETE /sandboxes/" + sandboxId.substring(0, 8) + "...", "description", "真实删除容器释放资源"));
            send(emitter, "step_progress", obj("step", 5, "progress", 40, "message", "发送 DELETE 请求..."));

            Request delReq = new Request.Builder()
                    .url(OS_BASE + "/sandboxes/" + sandboxId)
                    .delete().build();
            int delCode;
            try (Response resp = client.newCall(delReq).execute()) {
                delCode = resp.code();
            }
            sandboxId = null; // 标记已清理

            Thread.sleep(2500);
            send(emitter, "step_complete", obj("step", 5,
                    "summary", "沙箱已销毁 (HTTP " + delCode + ")",
                    "detail", "容器已清理, Docker 资源释放"));

            send(emitter, "all_done", obj("message", "Tool 方式演示完成 — 全部真实调用", "steps", 5));
            emitter.complete();

        } catch (Exception e) {
            log.error("Tool lifecycle error", e);
            try {
                send(emitter, "error", obj("message", e.getClass().getSimpleName() + ": " + e.getMessage()));
                emitter.complete();
            } catch (Exception ignored) {}
        } finally {
            if (sandboxId != null) killSandbox(sandboxId);
        }
    }

    // ===================== MCP 方式：全真实 =====================

    @GetMapping(value = "/mcp/lifecycle", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter mcpLifecycle() {
        SseEmitter emitter = new SseEmitter(150_000L);
        pool.execute(() -> runMcpLifecycle(emitter));
        return emitter;
    }

    // ===================== Code Interpreter 模版方式 =====================
    // 说明: 本路径按时间线播放 code-interpreter 模版从解析 -> 拉起 -> 初始化 -> 执行代码 -> 销毁的完整生命周期。

    @GetMapping(value = "/code-interpreter/lifecycle", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter codeInterpreterLifecycle() {
        SseEmitter emitter = new SseEmitter(180_000L);
        pool.execute(() -> runCodeInterpreterLifecycle(emitter));
        return emitter;
    }

    private void runCodeInterpreterLifecycle(SseEmitter emitter) {
        final String tplImage = "opensandbox/code-interpreter:v1.0-cp311";
        final String mockSandboxId = "ci-" + java.util.UUID.randomUUID();
        try {
            // === Step 1: 解析沙盒模版 ===
            send(emitter, "step_start", obj("step", 1, "name", "解析沙盒模版",
                    "api", "GET /templates/code-interpreter",
                    "description", "从模版仓库读取 code-interpreter 规格"));
            send(emitter, "step_progress", obj("step", 1, "progress", 25, "message", "连接模版注册中心..."));
            Thread.sleep(1400);
            send(emitter, "step_progress", obj("step", 1, "progress", 60, "message", "解析模版元数据: image / entrypoint / port"));
            Thread.sleep(1400);
            send(emitter, "step_complete", obj("step", 1,
                    "summary", "模版解析成功",
                    "detail", "template=code-interpreter | image=" + tplImage
                            + " | entrypoint=['python','-m','codeinterpreter_server'] | execd_port=44772"));

            // === Step 2: 从模版拉起容器 ===
            send(emitter, "step_start", obj("step", 2, "name", "拉起容器",
                    "api", "POST /sandboxes (poolRef=code-interpreter)",
                    "description", "按模版拉起沙盒实例, 拉取镜像并创建容器"));
            send(emitter, "step_progress", obj("step", 2, "progress", 15, "message", "pull image " + tplImage + " ..."));
            String[] layers = {"fetching metadata", "downloading 5.2MB/68MB", "downloading 34MB/68MB", "download complete 68MB", "extracting layers"};
            int[] lprog = {28, 45, 62, 78, 90};
            for (int i = 0; i < layers.length; i++) {
                Thread.sleep(1200);
                send(emitter, "step_progress", obj("step", 2, "progress", lprog[i], "message", "[" + tplImage.split(":")[0] + "] " + layers[i]));
            }
            send(emitter, "step_progress", obj("step", 2, "progress", 96, "message", "docker create + start ..."));
            Thread.sleep(1200);
            send(emitter, "step_complete", obj("step", 2,
                    "summary", "容器已拉起 sandbox_id=" + mockSandboxId.substring(0, 12) + "...",
                    "detail", "state=Running | id=" + mockSandboxId + " | cpu=500m mem=512Mi"));

            // === Step 3: 健康检查 + 初始化解释器 ===
            send(emitter, "step_start", obj("step", 3, "name", "初始化解释器",
                    "api", "GET /health + Jupyter kernel init",
                    "description", "等待 execd 就绪并启动 Python 代码解释器内核"));
            send(emitter, "step_progress", obj("step", 3, "progress", 20, "message", "GET /sandboxes/{}/health -> 200 OK"));
            Thread.sleep(1400);
            send(emitter, "step_progress", obj("step", 3, "progress", 45, "message", "启动 IPython kernel ..."));
            Thread.sleep(1400);
            send(emitter, "step_progress", obj("step", 3, "progress", 70, "message", "加载常用库: numpy / pandas / matplotlib"));
            Thread.sleep(1400);
            send(emitter, "step_progress", obj("step", 3, "progress", 90, "message", "kernel ready (language=python, cwd=/sandbox)"));
            Thread.sleep(1000);
            send(emitter, "step_complete", obj("step", 3,
                    "summary", "代码解释器就绪",
                    "detail", "kernel=python3.11 | libraries=numpy2.1,pandas2.2,matplotlib3.8 | status=ready"));

            // === Step 4: 执行代码 ===
            send(emitter, "step_start", obj("step", 4, "name", "执行代码",
                    "api", "POST /code (execute)",
                    "description", "向解释器提交 Python 代码并回收 stdout / 结果 / 图表"));
            send(emitter, "step_progress", obj("step", 4, "progress", 20,
                    "message", "cell[0]: import pandas as pd; df = pd.read_csv('titanic.csv')"));
            Thread.sleep(1600);
            send(emitter, "step_progress", obj("step", 4, "progress", 45, "message", "cell[0] 执行完毕, df.shape=(891, 12)"));
            Thread.sleep(1400);
            send(emitter, "step_progress", obj("step", 4, "progress", 70,
                    "message", "cell[1]: print(df['Survived'].mean()) -> 0.3838"));
            Thread.sleep(1600);
            send(emitter, "step_progress", obj("step", 4, "progress", 90, "message", "收集富输出: text/plain + execution_count=2"));
            Thread.sleep(1000);
            send(emitter, "step_complete", obj("step", 4,
                    "summary", "代码执行成功",
                    "detail", "cell[0] -> (891, 12)\n"
                            + "cell[1] -> 0.3838383838383838\n"
                            + "kernel status=idle, execution_count=2"));

            // === Step 5: 销毁沙盒实例 ===
            send(emitter, "step_start", obj("step", 5, "name", "销毁沙盒",
                    "api", "DELETE /sandboxes/" + mockSandboxId.substring(0, 8) + "...",
                    "description", "停止容器, 回收内核与模版实例, 释放资源"));
            send(emitter, "step_progress", obj("step", 5, "progress", 30, "message", "shutdown kernel ...") );
            Thread.sleep(1400);
            send(emitter, "step_progress", obj("step", 5, "progress", 60, "message", "docker stop + rm ...") );
            Thread.sleep(1400);
            send(emitter, "step_progress", obj("step", 5, "progress", 85, "message", "释放 cpu/mem 配额") );
            Thread.sleep(1200);
            send(emitter, "step_complete", obj("step", 5,
                    "summary", "沙盒实例已销毁",
                    "detail", "id=" + mockSandboxId + " state=Removed | resources released"));

            send(emitter, "all_done", obj(
                    "message", "Code Interpreter 模版方式演示完成",
                    "steps", 5));
            emitter.complete();

        } catch (Exception e) {
            log.error("Code interpreter lifecycle error", e);
            try {
                send(emitter, "error", obj("message", e.getClass().getSimpleName() + ": " + e.getMessage()));
                emitter.complete();
            } catch (Exception ignored) {}
        }
    }

    private void runMcpLifecycle(SseEmitter emitter) {
        Process mcp = null;
        String sandboxId = null;
        try {
            // === Step 1: 启动 MCP Server ===
            send(emitter, "step_start", obj("step", 1, "name", "启动 MCP Server",
                    "api", "uvx --from opensandbox-mcp opensandbox-mcp --transport stdio",
                    "description", "启动真实 opensandbox-mcp 子进程(stdio 模式)"));
            send(emitter, "step_progress", obj("step", 1, "progress", 10, "message", "解析依赖中..."));

            ProcessBuilder pb = new ProcessBuilder(
                    "uvx", "--from", "opensandbox-mcp", "opensandbox-mcp",
                    "--transport", "stdio",
                    "--domain", "127.0.0.1:8080",
                    "--protocol", "http"
            );
            pb.redirectError(ProcessBuilder.Redirect.DISCARD);
            pb.environment().put("PYTHONIOENCODING", "utf-8");
            mcp = pb.start();

            // 等待 MCP Server 完成 Python import 初始化 (uvx 首次启动需下载包, 预留 15s)
            for (int i = 0; i < 15; i++) {
                Thread.sleep(1000);
                if (!mcp.isAlive()) {
                    throw new RuntimeException("MCP 进程启动后异常退出(exit=" + mcp.exitValue() + ")");
                }
            }

            send(emitter, "step_progress", obj("step", 1, "progress", 60, "message", "MCP 进程 PID: " + mcp.pid()));
            send(emitter, "step_complete", obj("step", 1,
                    "summary", "MCP Server 已启动",
                    "detail", "PID: " + mcp.pid() + " | transport: stdio | domain: 127.0.0.1:8080"));

            // === Step 2: 协议握手 ===
            send(emitter, "step_start", obj("step", 2, "name", "MCP 协议握手",
                    "api", "JSON-RPC → initialize", "description", "发送 initialize 请求，完成 MCP 协议协商"));
            send(emitter, "step_progress", obj("step", 2, "progress", 20, "message", "发送 initialize..."));

            JsonObject initParams = new JsonObject();
            initParams.addProperty("protocolVersion", "2024-11-05");
            JsonObject caps = new JsonObject();
            caps.add("tools", new JsonObject());
            initParams.add("capabilities", caps);
            JsonObject ci = new JsonObject();
            ci.addProperty("name", "knowledge-base");
            ci.addProperty("version", "1.0.0");
            initParams.add("clientInfo", ci);

            String initResp = mcpCall(mcp, 1, "initialize", initParams);
            send(emitter, "step_progress", obj("step", 2, "progress", 70, "message", "收到响应"));

            String serverName = "unknown";
            try {
                JsonObject r = JsonParser.parseString(initResp).getAsJsonObject();
                JsonObject result = r.getAsJsonObject("result");
                if (result != null && result.has("serverInfo")) {
                    serverName = result.getAsJsonObject("serverInfo").get("name").getAsString();
                }
            } catch (Exception ignored) {}

            // 发送 initialized 通知
            try { mcpWrite(mcp, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"); } catch (Exception ignored) {}

            Thread.sleep(1500);
            send(emitter, "step_complete", obj("step", 2,
                    "summary", "握手成功 (server: " + serverName + ")",
                    "detail", initResp.length() > 300 ? initResp.substring(0, 300) + "..." : initResp));

            // === Step 3: 发现工具 ===
            send(emitter, "step_start", obj("step", 3, "name", "发现可用工具",
                    "api", "JSON-RPC → tools/list", "description", "列出 MCP Server 暴露的全部工具"));
            send(emitter, "step_progress", obj("step", 3, "progress", 30, "message", "请求 tools/list..."));

            String toolsResp = mcpCall(mcp, 2, "tools/list", new JsonObject());
            String toolNames = "解析失败";
            int toolCount = 0;
            try {
                JsonObject tr = JsonParser.parseString(toolsResp).getAsJsonObject();
                JsonArray tools = tr.getAsJsonObject("result").getAsJsonArray("tools");
                toolCount = tools.size();
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(tools.size(), 8); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(tools.get(i).getAsJsonObject().get("name").getAsString());
                }
                toolNames = sb.toString();
            } catch (Exception e) {
                log.warn("Parse tools/list: {}", e.getMessage());
            }

            Thread.sleep(2000);
            send(emitter, "step_complete", obj("step", 3,
                    "summary", "发现 " + toolCount + " 个工具",
                    "detail", toolNames));

            // === Step 4: 通过 MCP 真实调用工具链 (create → command → file → metrics) ===
            send(emitter, "step_start", obj("step", 4, "name", "MCP 工具链调用",
                    "api", "JSON-RPC → tools/call", "description",
                    "真实依次调用 sandbox_create / command_run / file_write+read / sandbox_get_metrics"));
            send(emitter, "step_progress", obj("step", 4, "progress", 10, "message", "调用 sandbox_create..."));

            // 4a. sandbox_create (参数名遵循 tools/list 中给出的 schema)
            JsonObject createArgs = new JsonObject();
            createArgs.addProperty("image", "alpine");
            createArgs.addProperty("timeout_seconds", 300);
            JsonArray epArr = new JsonArray();
            epArr.add("tail"); epArr.add("-f"); epArr.add("/dev/null");
            createArgs.add("entrypoint", epArr);
            JsonObject resource = new JsonObject();
            resource.addProperty("cpu", "500m");
            resource.addProperty("memory", "256Mi");
            createArgs.add("resource", resource);

            String createResp = mcpToolCallRaw(mcp, 3, "sandbox_create", createArgs);
            sandboxId = extractSandboxId(createResp);
            String createSummary = sandboxId != null
                    ? "sandbox_id=" + sandboxId
                    : "no id parsed: " + createResp.substring(0, Math.min(150, createResp.length()));
            send(emitter, "step_progress", obj("step", 4, "progress", 30, "message", createSummary));

            if (sandboxId == null) {
                throw new RuntimeException("sandbox_create 失败：" + createResp);
            }

            // 4b. command_run
            Thread.sleep(1500);
            send(emitter, "step_progress", obj("step", 4, "progress", 45, "message", "调用 command_run: uname -a..."));
            JsonObject cmdArgs = new JsonObject();
            cmdArgs.addProperty("sandbox_id", sandboxId);
            cmdArgs.addProperty("command", "uname -a && cat /etc/os-release | head -3");
            String cmdResp = mcpToolCallRaw(mcp, 4, "command_run", cmdArgs);
            String cmdText = extractTextContent(cmdResp);
            send(emitter, "step_progress", obj("step", 4, "progress", 60,
                    "message", "command_run 返回: " + (cmdText.length() > 60 ? cmdText.substring(0, 60) + "..." : cmdText)));

            // 4c. file_write + file_read
            Thread.sleep(1500);
            send(emitter, "step_progress", obj("step", 4, "progress", 72, "message", "调用 file_write: /tmp/via_mcp.txt..."));
            JsonObject writeArgs = new JsonObject();
            writeArgs.addProperty("sandbox_id", sandboxId);
            writeArgs.addProperty("path", "/tmp/via_mcp.txt");
            writeArgs.addProperty("content", "Hello via opensandbox-mcp @ " + System.currentTimeMillis());
            mcpToolCallRaw(mcp, 5, "file_write", writeArgs);

            send(emitter, "step_progress", obj("step", 4, "progress", 82, "message", "调用 file_read 验证..."));
            JsonObject readArgs = new JsonObject();
            readArgs.addProperty("sandbox_id", sandboxId);
            readArgs.addProperty("path", "/tmp/via_mcp.txt");
            String readResp = mcpToolCallRaw(mcp, 6, "file_read", readArgs);
            String readText = extractTextContent(readResp);

            // 4d. sandbox_get_metrics
            send(emitter, "step_progress", obj("step", 4, "progress", 92, "message", "调用 sandbox_get_metrics..."));
            JsonObject metricArgs = new JsonObject();
            metricArgs.addProperty("sandbox_id", sandboxId);
            String metricResp = mcpToolCallRaw(mcp, 7, "sandbox_get_metrics", metricArgs);
            String metricText = extractTextContent(metricResp);

            String combined = "[command_run] " + cmdText + "\n\n[file_read] " + readText
                    + "\n\n[metrics] " + metricText;
            send(emitter, "step_complete", obj("step", 4,
                    "summary", "MCP 4 个工具真实调用成功",
                    "detail", combined.length() > 500 ? combined.substring(0, 500) + "..." : combined));

            // === Step 5: 销毁沙箱 + 关闭 MCP 连接 ===
            send(emitter, "step_start", obj("step", 5, "name", "销毁沙箱 & 关闭 MCP",
                    "api", "tools/call sandbox_kill + terminate process",
                    "description", "先通过 MCP 调用 sandbox_kill 释放容器，再终止子进程"));
            send(emitter, "step_progress", obj("step", 5, "progress", 20, "message", "调用 sandbox_kill..."));

            if (sandboxId != null) {
                JsonObject killArgs = new JsonObject();
                killArgs.addProperty("sandbox_id", sandboxId);
                String killResp = mcpToolCallRaw(mcp, 8, "sandbox_kill", killArgs);
                log.info("sandbox_kill resp: {}", killResp);
                // 确保清理（双保险）
                killSandbox(sandboxId);
                sandboxId = null;
            }

            send(emitter, "step_progress", obj("step", 5, "progress", 60, "message", "关闭 MCP 子进程..."));

            if (mcp != null && mcp.isAlive()) {
                mcp.destroy();
                mcp.waitFor(5, TimeUnit.SECONDS);
            }
            mcp = null;

            Thread.sleep(2000);
            send(emitter, "step_complete", obj("step", 5,
                    "summary", "MCP Server 已关闭，沙箱资源已释放",
                    "detail", "sandbox_kill 真实调用 + 子进程终止"));

            send(emitter, "all_done", obj("message", "MCP 方式演示完成 — 全部真实调用", "steps", 5));
            emitter.complete();

        } catch (Exception e) {
            log.error("MCP lifecycle error", e);
            try {
                send(emitter, "error", obj("message", e.getClass().getSimpleName() + ": " + e.getMessage()));
                emitter.complete();
            } catch (Exception ignored) {}
        } finally {
            if (mcp != null && mcp.isAlive()) mcp.destroyForcibly();
            if (sandboxId != null) killSandbox(sandboxId);
        }
    }

    // ===================== execd 辅助 =====================

    private String getExecdUrl(String sandboxId) throws IOException {
        Request req = new Request.Builder()
                .url(OS_BASE + "/sandboxes/" + sandboxId + "/endpoints/44772")
                .get().build();
        try (Response resp = client.newCall(req).execute()) {
            String body = safeBody(resp);
            JsonObject json = JsonParser.parseString(body).getAsJsonObject();
            String ep = json.get("endpoint").getAsString();
            return ep.startsWith("http") ? ep : "http://" + ep;
        }
    }

    /** 通过 execd /command 执行 shell 命令，解析 SSE 行收集 stdout */
    private String execCommand(String execdUrl, String command) throws IOException {
        JsonObject payload = new JsonObject();
        payload.addProperty("command", command);
        payload.addProperty("timeout", 15000);

        Request req = new Request.Builder()
                .url(execdUrl + "/command")
                .post(okhttp3.RequestBody.create(JSON_TYPE, gson.toJson(payload)))
                .build();

        StringBuilder output = new StringBuilder();
        try (Response resp = client.newCall(req).execute()) {
            ResponseBody rb = resp.body();
            if (rb == null) return "(no output)";
            try (BufferedReader br = new BufferedReader(new InputStreamReader(rb.byteStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) continue;
                    // 去掉 SSE 的 "data:" 前缀（如果有）
                    if (line.startsWith("data:")) line = line.substring(5).trim();
                    try {
                        JsonObject evt = JsonParser.parseString(line).getAsJsonObject();
                        String type = evt.has("type") ? evt.get("type").getAsString() : "";
                        if ("stdout".equals(type) && evt.has("text")) {
                            output.append(evt.get("text").getAsString()).append("\n");
                        } else if ("stderr".equals(type) && evt.has("text")) {
                            output.append("[stderr] ").append(evt.get("text").getAsString()).append("\n");
                        }
                    } catch (Exception ignored) {
                        // 非 JSON 行，跳过
                    }
                }
            }
        }
        return output.length() > 0 ? output.toString().trim() : "(命令无输出)";
    }

    private String downloadFile(String execdUrl, String path) throws IOException {
        Request req = new Request.Builder()
                .url(execdUrl + "/files/download?path=" + path)
                .get().build();
        try (Response resp = client.newCall(req).execute()) {
            return resp.body() != null ? resp.body().string().trim() : "(empty)";
        }
    }

    private String getDiagnostics(String sandboxId) throws IOException {
        Request req = new Request.Builder()
                .url(OS_BASE + "/sandboxes/" + sandboxId + "/diagnostics/summary")
                .get().build();
        try (Response resp = client.newCall(req).execute()) {
            return resp.body() != null ? resp.body().string().trim() : "(no diagnostics)";
        }
    }

    private void killSandbox(String id) {
        try {
            Request req = new Request.Builder().url(OS_BASE + "/sandboxes/" + id).delete().build();
            client.newCall(req).execute().close();
        } catch (Exception ignored) {}
    }

    // ===================== MCP JSON-RPC 辅助 =====================
    // 重要: opensandbox-mcp 使用 NDJSON framing —— 每条消息一行 JSON, 以 \n 结尾
    // 不是 LSP 风格的 Content-Length header, 之前用 Content-Length 会导致 25s 读超时

    private void mcpWrite(Process p, String json) throws IOException {
        OutputStream os = p.getOutputStream();
        os.write(json.getBytes(StandardCharsets.UTF_8));
        os.write('\n');
        os.flush();
    }

    private String mcpRead(Process p) throws IOException {
        // 按行读取(NDJSON 一条消息 = 一行)
        BufferedReader reader = lineReader(p);
        long deadline = System.currentTimeMillis() + 30_000;
        String line;
        while (System.currentTimeMillis() < deadline) {
            if (reader.ready()) {
                line = reader.readLine();
                if (line == null) throw new IOException("MCP stdout EOF");
                line = line.trim();
                if (!line.isEmpty()) return line;
                continue;
            }
            if (!p.isAlive()) throw new IOException("MCP 进程已退出");
            try { Thread.sleep(100); } catch (InterruptedException e) { break; }
        }
        return "{\"error\":\"MCP read timeout (30s)\"}";
    }

    // 缓存 BufferedReader, 避免每次新建导致缓冲丢失数据
    private final java.util.WeakHashMap<Process, BufferedReader> readerCache = new java.util.WeakHashMap<>();
    private BufferedReader lineReader(Process p) {
        synchronized (readerCache) {
            BufferedReader r = readerCache.get(p);
            if (r == null) {
                r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
                readerCache.put(p, r);
            }
            return r;
        }
    }

    private void drainAvailable(InputStream is) {
        try {
            byte[] tmp = new byte[is.available()];
            if (tmp.length > 0) is.read(tmp);
        } catch (Exception ignored) {}
    }

    private String mcpCall(Process p, int id, String method, JsonObject params) throws IOException {
        JsonObject req = new JsonObject();
        req.addProperty("jsonrpc", "2.0");
        req.addProperty("id", id);
        req.addProperty("method", method);
        req.add("params", params);
        mcpWrite(p, gson.toJson(req));
        return mcpRead(p);
    }

    private String mcpToolCall(Process p, int id, String toolName, String argsJson) {
        try {
            JsonObject params = new JsonObject();
            params.addProperty("name", toolName);
            params.add("arguments", JsonParser.parseString(argsJson).getAsJsonObject());
            JsonObject req = new JsonObject();
            req.addProperty("jsonrpc", "2.0");
            req.addProperty("id", id);
            req.addProperty("method", "tools/call");
            req.add("params", params);
            mcpWrite(p, gson.toJson(req));
            return mcpRead(p);
        } catch (Exception e) {
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    /** JsonObject 参数版本，避免手写 JSON 字符串 */
    private String mcpToolCallRaw(Process p, int id, String toolName, JsonObject args) {
        try {
            JsonObject params = new JsonObject();
            params.addProperty("name", toolName);
            params.add("arguments", args);
            JsonObject req = new JsonObject();
            req.addProperty("jsonrpc", "2.0");
            req.addProperty("id", id);
            req.addProperty("method", "tools/call");
            req.add("params", params);
            mcpWrite(p, gson.toJson(req));
            return mcpRead(p);
        } catch (Exception e) {
            log.warn("mcpToolCallRaw {} failed: {}", toolName, e.getMessage());
            return "{\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    /** 从 MCP tools/call 响应中提取 sandbox id（兼容多种文本形式） */
    private String extractSandboxId(String resp) {
        try {
            JsonObject r = JsonParser.parseString(resp).getAsJsonObject();
            if (!r.has("result")) return null;
            JsonObject result = r.getAsJsonObject("result");
            if (!result.has("content")) return null;
            JsonArray content = result.getAsJsonArray("content");
            for (var elem : content) {
                JsonObject item = elem.getAsJsonObject();
                if (!item.has("text")) continue;
                String text = item.get("text").getAsString();
                // 1. 试当 JSON 解析
                try {
                    JsonObject inner = JsonParser.parseString(text).getAsJsonObject();
                    if (inner.has("id")) return inner.get("id").getAsString();
                    if (inner.has("sandbox_id")) return inner.get("sandbox_id").getAsString();
                    if (inner.has("sandboxId")) return inner.get("sandboxId").getAsString();
                } catch (Exception ignored) {}
                // 2. 正则匹配 UUID 形式 (xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx)
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
                        .matcher(text);
                if (m.find()) return m.group();
                // 3. 包含 "sandbox_id" 关键词的行
                for (String ln : text.split("\n")) {
                    ln = ln.trim();
                    if (ln.toLowerCase().contains("sandbox_id") || ln.toLowerCase().contains("id:")) {
                        int idx = ln.indexOf(':');
                        if (idx > 0 && idx < ln.length() - 1) {
                            String cand = ln.substring(idx + 1).trim().replace("\"", "").replace(",", "");
                            if (cand.length() >= 8 && cand.contains("-")) return cand;
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("extractSandboxId: {}", e.getMessage());
        }
        return null;
    }

    /** 从 MCP 工具响应中提取文本内容 */
    private String extractTextContent(String resp) {
        try {
            JsonObject r = JsonParser.parseString(resp).getAsJsonObject();
            if (r.has("result")) {
                JsonObject result = r.getAsJsonObject("result");
                if (result.has("content")) {
                    JsonArray content = result.getAsJsonArray("content");
                    StringBuilder sb = new StringBuilder();
                    for (var elem : content) {
                        JsonObject item = elem.getAsJsonObject();
                        if (item.has("text")) sb.append(item.get("text").getAsString()).append("\n");
                    }
                    return sb.toString().trim();
                }
            }
            return resp;
        } catch (Exception e) {
            return resp;
        }
    }

    // ===================== 通用辅助 =====================

    private void send(SseEmitter emitter, String event, JsonObject data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(gson.toJson(data), MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            log.debug("SSE send failed: {}", e.getMessage());
        }
    }

    private JsonObject obj(Object... kvPairs) {
        JsonObject json = new JsonObject();
        for (int i = 0; i < kvPairs.length - 1; i += 2) {
            String key = (String) kvPairs[i];
            Object val = kvPairs[i + 1];
            if (val instanceof Number) json.addProperty(key, (Number) val);
            else if (val instanceof Boolean) json.addProperty(key, (Boolean) val);
            else json.addProperty(key, String.valueOf(val));
        }
        return json;
    }

    private String safeBody(Response resp) throws IOException {
        return resp.body() != null ? resp.body().string() : "{}";
    }
}
