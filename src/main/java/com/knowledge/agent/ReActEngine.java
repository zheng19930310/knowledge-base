package com.knowledge.agent;

import com.knowledge.agent.model.AgentSession;
import com.knowledge.agent.model.AgentStep;
import com.knowledge.agent.model.ReActStep;
import com.knowledge.agent.model.Skill;
import com.knowledge.agent.repository.AgentSessionRepository;
import com.knowledge.agent.repository.AgentStepRepository;
import com.knowledge.agent.service.SkillService;
import com.knowledge.service.QianwenService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

/**
 * ReAct 推理引擎 - 核心循环逻辑
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReActEngine {

    private final QianwenService qianwenService;
    private final ToolRegistry toolRegistry;
    private final ToolExecutor toolExecutor;
    private final AgentSessionRepository sessionRepository;
    private final AgentStepRepository stepRepository;
    private final SkillService skillService;

    private static final int MAX_STEPS = 10;
    private static final int MAX_CONVERSATION_ROUNDS = 10;
    private static final int KEEP_RECENT_ROUNDS = 3;
    private final Gson gson = new Gson();

    /** 待确认的请求：sessionId -> PendingConfirmation */
    private final Map<String, PendingConfirmation> pendingConfirmations = new ConcurrentHashMap<>();

    private static class PendingConfirmation {
        CountDownLatch latch;
        boolean confirmed;
    }

    // 解析正则
    private static final Pattern THOUGHT_PATTERN = Pattern.compile("Thought:\\s*(.+?)(?=Action:|Final Answer:|$)", Pattern.DOTALL);
    private static final Pattern ACTION_PATTERN = Pattern.compile("Action:\\s*(.+?)(?=Action Input:|$)", Pattern.DOTALL);
    private static final Pattern ACTION_INPUT_PATTERN = Pattern.compile("Action Input:\\s*(.+?)(?=Thought:|Action:|Final Answer:|Observation:|$)", Pattern.DOTALL);
    private static final Pattern FINAL_ANSWER_PATTERN = Pattern.compile("Final Answer:\\s*(.+)", Pattern.DOTALL);

    /**
     * 执行 ReAct 推理循环
     */
    public void execute(String sessionId, String userQuery, String mode, SseEmitter emitter, List<String> skillNames, String model) {

        try {
            // 构建 System Prompt（含 Skills）
            String systemPrompt = buildSystemPromptWithSkills(skillNames);

            // 初始化消息列表
            List<Map<String, String>> messages = new ArrayList<>();
            messages.add(Map.of("role", "system", "content", systemPrompt));
            messages.add(Map.of("role", "user", "content", userQuery));

            int stepOrder = 0;

            // 保存用户消息为 step，以便历史记录中显示
            stepOrder++;
            saveStep(sessionId, stepOrder, "user", userQuery, null, null, null, "completed", 0, null);

            for (int round = 0; round < MAX_STEPS; round++) {

                log.info("ReAct round {} for session {}", round + 1, sessionId);

                // 流式调用 LLM
                StringBuilder llmResponseBuilder = new StringBuilder();
                try {
                    qianwenService.chatStreamWithMessages(messages, chunk -> {
                        llmResponseBuilder.append(chunk);
                        // 流式推送每个文本块到前端
                        try {
                            sendSseEvent(emitter, "stream_chunk", Map.of("text", chunk));
                        } catch (Exception ignored) {}
                    }, model);
                } catch (Exception e) {
                    log.error("LLM call failed at round {}: {}", round + 1, e.getMessage());
                    sendSseEvent(emitter, "error", Map.of("content", "LLM 调用失败: " + e.getMessage()));
                    updateSessionStatus(sessionId, "error");
                    return;
                }

                String llmResponse = llmResponseBuilder.toString();
                log.info("LLM response ({} chars): {}", llmResponse.length(), llmResponse.length() > 100 ? llmResponse.substring(0, 100) + "..." : llmResponse);

                // 解析 LLM 响应
                ReActStep parsedStep = parseResponse(llmResponse);

                // 推送 Thought
                if (parsedStep.getThought() != null && !parsedStep.getThought().isEmpty()) {
                    stepOrder++;
                    AgentStep thoughtStep = saveStep(sessionId, stepOrder, "thought",
                            parsedStep.getThought(), null, null, null, "completed", 0, null);
                    sendSseEvent(emitter, "thought", Map.of(
                            "stepOrder", stepOrder,
                            "content", parsedStep.getThought()
                    ));
                }

                // 检查是否有 Final Answer
                if (parsedStep.getFinalAnswer() != null && !parsedStep.getFinalAnswer().isEmpty()) {
                    String finalAnswer = parsedStep.getFinalAnswer();
                    stepOrder++;
                    saveStep(sessionId, stepOrder, "final",
                            finalAnswer, null, null, null, "completed", 0, null);

                    // 提取图表 JSON 并发送 chart 事件
                    String chartJson = extractChartJson(finalAnswer);
                    if (chartJson != null) {
                        sendSseEvent(emitter, "chart", Map.of(
                                "stepOrder", stepOrder,
                                "chartJson", chartJson
                        ));
                    }

                    // 移除图表标签后的干净内容发送给前端
                    String cleanContent = removeChartJson(finalAnswer);
                    sendSseEvent(emitter, "final", Map.of(
                            "stepOrder", stepOrder,
                            "content", cleanContent,
                            "hasChart", chartJson != null
                    ));

                    // 保存对话历史
                    messages.add(Map.of("role", "assistant", "content", llmResponse));
                    AgentSession currentSession = sessionRepository.findBySessionId(sessionId).orElse(null);
                    if (currentSession != null) {
                        saveConversationHistory(currentSession, messages);
                        currentSession.setConversationRounds(1);
                        sessionRepository.save(currentSession);
                    }

                    sendSseEvent(emitter, "done", Map.of("sessionId", sessionId));
                    updateSessionStatus(sessionId, "completed");
                    updateSessionTotalSteps(sessionId, stepOrder);
                    return;
                }

                // 检查是否有 Action
                if (parsedStep.getAction() != null && !parsedStep.getAction().isEmpty()) {
                    String toolName = parsedStep.getAction().trim();
                    String toolArgs = parsedStep.getActionInput() != null ? parsedStep.getActionInput().trim() : "";

                    // 人工确认模式
                    if ("confirm".equals(mode)) {
                        stepOrder++;
                        saveStep(sessionId, stepOrder, "action",
                                "等待用户确认执行: " + toolName, toolName, toolArgs, null, "pending_confirm", 0, "pending");
                        sendSseEvent(emitter, "confirm", Map.of(
                                "stepOrder", stepOrder,
                                "toolName", toolName,
                                "toolArgs", toolArgs,
                                "message", "即将执行工具: " + toolName + "，参数: " + toolArgs
                        ));

                        // 等待用户确认
                        PendingConfirmation pc = new PendingConfirmation();
                        pc.latch = new CountDownLatch(1);
                        pc.confirmed = false;
                        pendingConfirmations.put(sessionId, pc);

                        updateSessionStatus(sessionId, "waiting_confirm");
                        boolean confirmed = pc.latch.await(5, TimeUnit.MINUTES);
                        pendingConfirmations.remove(sessionId);

                        if (!confirmed) {
                            sendSseEvent(emitter, "command_status", Map.of("stepOrder", stepOrder, "status", "aborted"));
                            sendSseEvent(emitter, "error", Map.of("content", "等待确认超时"));
                            updateSessionStatus(sessionId, "terminated");
                            return;
                        }
                        if (!pc.confirmed) {
                            sendSseEvent(emitter, "command_status", Map.of("stepOrder", stepOrder, "status", "aborted"));
                            saveStep(sessionId, stepOrder, "action",
                                    "用户拒绝执行: " + toolName, toolName, toolArgs, null, "completed", 0, "aborted");
                            sendSseEvent(emitter, "error", Map.of("content", "用户拒绝执行"));
                            updateSessionStatus(sessionId, "terminated");
                            return;
                        }
                    }

                    // 推送 Action
                    stepOrder++;
                    long actionStart = System.currentTimeMillis();
                    saveStep(sessionId, stepOrder, "action",
                            "调用工具: " + toolName, toolName, toolArgs, null, "completed", 0,
                            "confirm".equals(mode) ? "executing" : null);
                    sendSseEvent(emitter, "action", Map.of(
                            "stepOrder", stepOrder,
                            "toolName", toolName,
                            "toolArgs", toolArgs
                    ));

                    // 发送执行中状态
                    if (!"confirm".equals(mode)) {
                        sendSseEvent(emitter, "command_status", Map.of("stepOrder", stepOrder, "status", "executing"));
                    }

                    // 执行工具
                    String toolResult;
                    String cmdStatus;
                    try {
                        toolResult = toolExecutor.execute(toolName, toolArgs);
                        cmdStatus = "completed";
                    } catch (Exception e) {
                        toolResult = "工具执行失败: " + e.getMessage();
                        cmdStatus = "failed";
                    }
                    long actionDuration = System.currentTimeMillis() - actionStart;

                    // 发送命令执行完成状态
                    sendSseEvent(emitter, "command_status", Map.of("stepOrder", stepOrder, "status", cmdStatus));

                    // 推送 Observation
                    stepOrder++;
                    saveStep(sessionId, stepOrder, "observation",
                            toolResult, toolName, toolArgs, toolResult, "completed", actionDuration, null);
                    sendSseEvent(emitter, "observation", Map.of(
                            "stepOrder", stepOrder,
                            "toolName", toolName,
                            "content", toolResult
                    ));

                    // 将 LLM 响应和工具结果追加到消息列表
                    messages.add(Map.of("role", "assistant", "content", llmResponse));
                    messages.add(Map.of("role", "user", "content", "Observation: " + toolResult));

                } else {
                    // 既没有 Action 也没有 Final Answer，让 LLM 重新输出
                    log.warn("No Action or Final Answer found in LLM response, retrying...");
                    messages.add(Map.of("role", "assistant", "content", llmResponse));
                    messages.add(Map.of("role", "user", "content",
                            "你的回答中没有找到 Action 或 Final Answer。请严格按照 Thought/Action/Action Input 或 Final Answer 格式输出。"));
                }
            }

            // 达到最大步数
            sendSseEvent(emitter, "error", Map.of("content", "已达到最大步骤数 " + MAX_STEPS + "，自动终止"));
            updateSessionStatus(sessionId, "error");

        } catch (Exception e) {
            log.error("ReAct engine error: {}", e.getMessage(), e);
            try {
                sendSseEvent(emitter, "error", Map.of("content", "引擎执行出错: " + e.getMessage()));
            } catch (Exception ignored) {}
            updateSessionStatus(sessionId, "error");
        }
    }

    /**
     * 构建 System Prompt
     */
    private String buildSystemPrompt() {
        StringBuilder sb = new StringBuilder();
        sb.append("你是一个多功能智能助手，具备以下核心能力：\n");
        sb.append("1. **Windows 程序管理**：帮助用户检测、安装、卸载、修复 Windows 10 电脑上的程序\n");
        sb.append("2. **知识库管理**：上传文档、列表查询、同步到向量库、移除向量、删除文档\n");
        sb.append("3. **数据分析与可视化**：统计数据、趋势分析、对比分析，并自动生成 ECharts 图表\n");
        sb.append("4. **系统信息查询**：获取系统信息、已安装程序列表等\n\n");
        sb.append(toolRegistry.getToolDescriptions()).append("\n");
        sb.append("你必须严格按照以下格式输出，每轮只输出一个 Thought 和一个 Action（或 Final Answer）：\n\n");
        sb.append("Thought: 分析当前情况，决定下一步做什么\n");
        sb.append("Action: 工具名称\n");
        sb.append("Action Input: 工具参数\n\n");
        sb.append("当你认为任务已完成时，使用以下格式：\n\n");
        sb.append("Thought: 我已经完成了任务\n");
        sb.append("Final Answer: 给用户的最终回答\n\n");
        sb.append("行为约束：\n");
        sb.append("- 安装前先检查是否已安装\n");
        sb.append("- 每次只输出一个 Thought 加一个 Action（或 Final Answer）\n");
        sb.append("- 操作前说明原因，操作后分析结果\n");
        sb.append("- 使用中文回答\n");
        sb.append("- 如果 winget 不可用，可以使用 run_cmd 工具执行其他 Windows 命令来完成任务\n");
        sb.append("- run_cmd 可以执行任意 Windows CMD 命令，如 dir、systeminfo、where、tasklist 等\n");
        sb.append("- 对于需要持续交互的任务，可以使用 terminal_create 创建持久化终端会话\n");
        sb.append("- terminal_send 可以向终端发送命令并读取输出，terminal_read 可以读取终端最新输出\n\n");
        sb.append("图表生成能力：\n");
        sb.append("- 当用户询问统计数据、趋势分析、对比数据时，你可以在 Final Answer 中嵌入图表\n");
        sb.append("- 使用 <CHART_DATA>图表JSON</CHART_DATA> 标签嵌入图表数据，标签内的内容必须是合法的JSON格式\n");
        sb.append("- JSON格式要求：双引号包裹键名和字符串值，不能有末尾多余逗号，不能有注释\n");
        sb.append("- 支持的图表类型：bar(柱状图)、line(折线图)、pie(饼图/环形图)、gauge(仪表盘)\n");
        sb.append("- 柱状图/折线图JSON示例：{\"type\":\"bar\",\"title\":\"标题\",\"xAxis\":[\"类别1\",\"类别2\"],\"series\":[{\"name\":\"系列1\",\"data\":[10,20]}]}\n");
        sb.append("- 饼图JSON示例：{\"type\":\"pie\",\"title\":\"标题\",\"data\":[{\"name\":\"类别1\",\"value\":30},{\"name\":\"类别2\",\"value\":70}]}\n");
        sb.append("- 仪表盘JSON示例：{\"type\":\"gauge\",\"title\":\"标题\",\"value\":75}\n");
        sb.append("- 你可以通过调用 run_cmd 工具执行 curl 命令访问 http://localhost:8080/api/agent/chart-data 获取真实数据\n\n");
        sb.append("自动图表检测规则（强制）：\n");
        sb.append("- 当用户的问题涉及以下关键词时，你必须自动判断并生成一个最合适的统计图表：\n");
        sb.append("  关键词包括：统计、数据、对比、分析、图表、趋势、分布、占比、比例、排名、TOP、数量、汇总、报告\n");
        sb.append("- 即使没有明确要求输出图表，只要问题涉及数据分析/统计/对比，你也必须生成图表\n");
        sb.append("- 图表类型选择规则：\n");
        sb.append("  1. 分类对比（如各分类数量）→ 使用 bar 柱状图\n");
        sb.append("  2. 趋势变化（如时间序列）→ 使用 line 折线图\n");
        sb.append("  3. 占比分布（如百分比构成）→ 使用 pie 饼图\n");
        sb.append("  4. 单一指标评分（如完成率）→ 使用 gauge 仪表盘\n");
        sb.append("- 获取数据方式：调用 run_cmd 执行 curl http://localhost:8080/api/agent/chart-data 获取真实统计数据\n");
        sb.append("- 将获取到的数据整理成合适的图表JSON格式，用 <CHART_DATA>...</CHART_DATA> 标签包裹\n");
        sb.append("HTML 渲染能力：\n");
        sb.append("- 你可以在 Final Answer 中使用 HTML 标签来格式化内容\n");
        sb.append("- 支持常用标签：<b>加粗</b>、<i>斜体</i>、<ul><li>列表</li></ul>、<table>表格</table>、<div style=\"...\">样式</div>\n");
        sb.append("- 支持内联 CSS 样式，如颜色、字体大小、背景色等\n");
        sb.append("- 示例：<div style=\"background:#e8f5e9;padding:10px;border-radius:4px;\">重要提示内容</div>\n");
        return sb.toString();
    }

    /**
     * 构建包含 Skills 的 System Prompt
     * @param skillNames Skill 名称列表
     * @return 增强后的 System Prompt
     */
    private String buildSystemPromptWithSkills(List<String> skillNames) {
        String basePrompt = buildSystemPrompt();
        
        if (skillNames == null || skillNames.isEmpty()) {
            return basePrompt;
        }

        // 加载选中的 Skills
        List<Skill> skills = skillService.loadEnabledSkills(skillNames);
        if (skills.isEmpty()) {
            log.warn("No valid skills found for names: {}", skillNames);
            return basePrompt;
        }

        StringBuilder sb = new StringBuilder(basePrompt);
        sb.append("\n\n## 已启用的 Skills\n\n");
        sb.append("以下 Skills 是你必须严格遵守的专业规范和能力扩展。在执行任务时，请优先参考这些 Skills 中的指导。\n\n");

        for (Skill skill : skills) {
            sb.append("### Skill: ").append(skill.getName()).append("\n\n");
            
            if (skill.getDescription() != null && !skill.getDescription().isEmpty()) {
                sb.append("**描述**: ").append(skill.getDescription()).append("\n\n");
            }
            
            if (skill.getSummary() != null && !skill.getSummary().isEmpty()) {
                sb.append("#### 功能概述\n");
                sb.append(skill.getSummary()).append("\n\n");
            }
            
            if (skill.getSteps() != null && !skill.getSteps().isEmpty()) {
                sb.append("#### 执行步骤\n");
                sb.append(skill.getSteps()).append("\n\n");
            }
            
            if (skill.getDetails() != null && !skill.getDetails().isEmpty()) {
                sb.append("#### 具体细节和参数要求\n");
                sb.append(skill.getDetails()).append("\n\n");
            }
            
            sb.append("---\n\n");
        }

        sb.append("**重要提示**: 你必须严格按照上述 Skills 中定义的规范和步骤执行任务。当用户的问题与某个 Skill 相关时，请优先使用该 Skill 的指导。\n\n");

        String enhancedPrompt = sb.toString();
        log.info("Enhanced system prompt with {} skills, total length: {} chars", skills.size(), enhancedPrompt.length());
        return enhancedPrompt;
    }

    /**
     * 继续对话 - 在同一会话中继续对话，保持上下文
     */
    public void executeContinue(String sessionId, String newMessage, String mode, SseEmitter emitter, List<String> skillNames, String model) {

        try {
            // 获取会话信息
            AgentSession session = sessionRepository.findBySessionId(sessionId)
                    .orElseThrow(() -> new RuntimeException("Session not found: " + sessionId));

            // 加载对话历史（系统提示携带选中的 Skills）
            List<Map<String, String>> messages = loadConversationHistory(session, skillNames);

            // 检查是否需要压缩
            int rounds = session.getConversationRounds() != null ? session.getConversationRounds() : 0;
            if (rounds >= MAX_CONVERSATION_ROUNDS) {
                log.info("Conversation rounds {} >= {}, auto compressing", rounds, MAX_CONVERSATION_ROUNDS);
                compressConversation(sessionId);
                // 重新加载压缩后的历史
                session = sessionRepository.findBySessionId(sessionId)
                        .orElseThrow(() -> new RuntimeException("Session not found: " + sessionId));
                messages = loadConversationHistory(session, skillNames);
            }

            // 添加新的用户消息
            messages.add(Map.of("role", "user", "content", newMessage));

            // 更新对话轮数
            session.setConversationRounds(rounds + 1);
            sessionRepository.save(session);

            int stepOrder = session.getTotalSteps() != null ? session.getTotalSteps() : 0;

            // 保存用户消息为 step，以便历史记录中显示
            stepOrder++;
            saveStep(sessionId, stepOrder, "user", newMessage, null, null, null, "completed", 0, null);

            // 执行 ReAct 循环
            for (int round = 0; round < MAX_STEPS; round++) {

                log.info("ReAct continue round {} for session {}", round + 1, sessionId);

                // 流式调用 LLM
                StringBuilder llmResponseBuilder = new StringBuilder();
                try {
                    qianwenService.chatStreamWithMessages(messages, chunk -> {
                        llmResponseBuilder.append(chunk);
                        try {
                            sendSseEvent(emitter, "stream_chunk", Map.of("text", chunk));
                        } catch (Exception ignored) {}
                    }, model);
                } catch (Exception e) {
                    log.error("LLM call failed at round {}: {}", round + 1, e.getMessage());
                    sendSseEvent(emitter, "error", Map.of("content", "LLM 调用失败: " + e.getMessage()));
                    updateSessionStatus(sessionId, "error");
                    return;
                }

                String llmResponse = llmResponseBuilder.toString();
                ReActStep parsedStep = parseResponse(llmResponse);

                // 推送 Thought
                if (parsedStep.getThought() != null && !parsedStep.getThought().isEmpty()) {
                    stepOrder++;
                    saveStep(sessionId, stepOrder, "thought",
                            parsedStep.getThought(), null, null, null, "completed", 0, null);
                    sendSseEvent(emitter, "thought", Map.of(
                            "stepOrder", stepOrder,
                            "content", parsedStep.getThought()
                    ));
                }

                // 检查 Final Answer
                if (parsedStep.getFinalAnswer() != null && !parsedStep.getFinalAnswer().isEmpty()) {
                    String finalAnswer = parsedStep.getFinalAnswer();
                    stepOrder++;
                    saveStep(sessionId, stepOrder, "final",
                            finalAnswer, null, null, null, "completed", 0, null);

                    // 提取图表 JSON 并发送 chart 事件
                    String chartJson = extractChartJson(finalAnswer);
                    if (chartJson != null) {
                        sendSseEvent(emitter, "chart", Map.of(
                                "stepOrder", stepOrder,
                                "chartJson", chartJson
                        ));
                    }

                    // 移除图表标签后的干净内容发送给前端
                    String cleanContent = removeChartJson(finalAnswer);
                    sendSseEvent(emitter, "final", Map.of(
                            "stepOrder", stepOrder,
                            "content", cleanContent,
                            "hasChart", chartJson != null
                    ));

                    // 保存对话历史
                    messages.add(Map.of("role", "assistant", "content", llmResponse));
                    saveConversationHistory(session, messages);

                    sendSseEvent(emitter, "done", Map.of("sessionId", sessionId));
                    updateSessionStatus(sessionId, "completed");
                    updateSessionTotalSteps(sessionId, stepOrder);
                    return;
                }

                // 检查 Action
                if (parsedStep.getAction() != null && !parsedStep.getAction().isEmpty()) {
                    String toolName = parsedStep.getAction().trim();
                    String toolArgs = parsedStep.getActionInput() != null ? parsedStep.getActionInput().trim() : "";

                    // 人工确认模式
                    if ("confirm".equals(mode)) {
                        stepOrder++;
                        saveStep(sessionId, stepOrder, "action",
                                "等待用户确认执行: " + toolName, toolName, toolArgs, null, "pending_confirm", 0, "pending");
                        sendSseEvent(emitter, "confirm", Map.of(
                                "stepOrder", stepOrder,
                                "toolName", toolName,
                                "toolArgs", toolArgs,
                                "message", "即将执行工具: " + toolName + "，参数: " + toolArgs
                        ));

                        PendingConfirmation pc = new PendingConfirmation();
                        pc.latch = new CountDownLatch(1);
                        pc.confirmed = false;
                        pendingConfirmations.put(sessionId, pc);

                        updateSessionStatus(sessionId, "waiting_confirm");
                        boolean confirmed = pc.latch.await(5, TimeUnit.MINUTES);
                        pendingConfirmations.remove(sessionId);

                        if (!confirmed) {
                            sendSseEvent(emitter, "command_status", Map.of("stepOrder", stepOrder, "status", "aborted"));
                            sendSseEvent(emitter, "error", Map.of("content", "等待确认超时"));
                            updateSessionStatus(sessionId, "terminated");
                            return;
                        }
                        if (!pc.confirmed) {
                            sendSseEvent(emitter, "command_status", Map.of("stepOrder", stepOrder, "status", "aborted"));
                            saveStep(sessionId, stepOrder, "action",
                                    "用户拒绝执行: " + toolName, toolName, toolArgs, null, "completed", 0, "aborted");
                            sendSseEvent(emitter, "error", Map.of("content", "用户拒绝执行"));
                            updateSessionStatus(sessionId, "terminated");
                            return;
                        }
                    }

                    stepOrder++;
                    long actionStart = System.currentTimeMillis();
                    saveStep(sessionId, stepOrder, "action",
                            "调用工具: " + toolName, toolName, toolArgs, null, "completed", 0,
                            "confirm".equals(mode) ? "executing" : null);
                    sendSseEvent(emitter, "action", Map.of(
                            "stepOrder", stepOrder,
                            "toolName", toolName,
                            "toolArgs", toolArgs
                    ));

                    // 发送执行中状态
                    if (!"confirm".equals(mode)) {
                        sendSseEvent(emitter, "command_status", Map.of("stepOrder", stepOrder, "status", "executing"));
                    }

                    String toolResult;
                    String cmdStatus;
                    try {
                        toolResult = toolExecutor.execute(toolName, toolArgs);
                        cmdStatus = "completed";
                    } catch (Exception e) {
                        toolResult = "工具执行失败: " + e.getMessage();
                        cmdStatus = "failed";
                    }
                    long actionDuration = System.currentTimeMillis() - actionStart;

                    // 发送命令完成状态
                    sendSseEvent(emitter, "command_status", Map.of("stepOrder", stepOrder, "status", cmdStatus));

                    stepOrder++;
                    saveStep(sessionId, stepOrder, "observation",
                            toolResult, toolName, toolArgs, toolResult, "completed", actionDuration, null);
                    sendSseEvent(emitter, "observation", Map.of(
                            "stepOrder", stepOrder,
                            "toolName", toolName,
                            "content", toolResult
                    ));

                    messages.add(Map.of("role", "assistant", "content", llmResponse));
                    messages.add(Map.of("role", "user", "content", "Observation: " + toolResult));
                } else {
                    messages.add(Map.of("role", "assistant", "content", llmResponse));
                    messages.add(Map.of("role", "user", "content",
                            "你的回答中没有找到 Action 或 Final Answer。请严格按照 Thought/Action/Action Input 或 Final Answer 格式输出。"));
                }
            }

            sendSseEvent(emitter, "error", Map.of("content", "已达到最大步骤数 " + MAX_STEPS + "，自动终止"));
            updateSessionStatus(sessionId, "error");

        } catch (Exception e) {
            log.error("ReAct engine continue error: {}", e.getMessage(), e);
            try {
                sendSseEvent(emitter, "error", Map.of("content", "引擎执行出错: " + e.getMessage()));
            } catch (Exception ignored) {}
            updateSessionStatus(sessionId, "error");
        }
    }

    /**
     * 加载对话历史
     */
    private List<Map<String, String>> loadConversationHistory(AgentSession session, List<String> skillNames) {
        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", buildSystemPromptWithSkills(skillNames)));

        // 如果有压缩摘要，先添加摘要
        if (session.getCompressedSummary() != null && !session.getCompressedSummary().isEmpty()) {
            messages.add(Map.of("role", "user", "content",
                    "[之前的对话摘要]: " + session.getCompressedSummary()));
            messages.add(Map.of("role", "assistant", "content", "好的，我已了解之前的对话内容，请继续。"));
        }

        // 加载完整对话历史
        if (session.getConversationHistory() != null && !session.getConversationHistory().isEmpty()) {
            try {
                List<Map<String, String>> history = gson.fromJson(session.getConversationHistory(),
                        new TypeToken<List<Map<String, String>>>(){}.getType());
                if (history != null) {
                    messages.addAll(history);
                }
            } catch (Exception e) {
                log.error("Failed to parse conversation history: {}", e.getMessage());
            }
        }

        return messages;
    }

    /**
     * 保存对话历史
     */
    private void saveConversationHistory(AgentSession session, List<Map<String, String>> messages) {
        // 只保存非 system 消息
        List<Map<String, String>> toSave = new ArrayList<>();
        for (Map<String, String> msg : messages) {
            if (!"system".equals(msg.get("role")) && !msg.get("content").startsWith("[之前的对话摘要]")) {
                toSave.add(msg);
            }
        }
        session.setConversationHistory(gson.toJson(toSave));
        sessionRepository.save(session);
    }

    /**
     * 用户确认执行
     */
    public void confirmAction(String sessionId) {
        PendingConfirmation pc = pendingConfirmations.get(sessionId);
        if (pc != null) {
            pc.confirmed = true;
            pc.latch.countDown();
        }
    }

    /**
     * 用户拒绝执行
     */
    public void rejectAction(String sessionId) {
        PendingConfirmation pc = pendingConfirmations.get(sessionId);
        if (pc != null) {
            pc.confirmed = false;
            pc.latch.countDown();
        }
    }

    /**
     * 压缩对话内容 - 保留最近几轮，之前的用摘要替代
     */
    public Map<String, Object> compressConversation(String sessionId) {
        Map<String, Object> result = new HashMap<>();

        try {
            AgentSession session = sessionRepository.findBySessionId(sessionId)
                    .orElseThrow(() -> new RuntimeException("Session not found: " + sessionId));

            if (session.getConversationHistory() == null || session.getConversationHistory().isEmpty()) {
                result.put("success", false);
                result.put("message", "没有可压缩的对话内容");
                return result;
            }

            List<Map<String, String>> history = gson.fromJson(session.getConversationHistory(),
                    new TypeToken<List<Map<String, String>>>(){}.getType());

            if (history == null || history.size() <= KEEP_RECENT_ROUNDS * 2) {
                result.put("success", false);
                result.put("message", "对话内容较短，无需压缩");
                return result;
            }

            // 计算原始 token 估算
            int originalChars = history.stream().mapToInt(m -> m.get("content").length()).sum();

            // 分离要压缩的和要保留的
            List<Map<String, String>> toCompress = history.subList(0, history.size() - KEEP_RECENT_ROUNDS * 2);
            List<Map<String, String>> toKeep = history.subList(history.size() - KEEP_RECENT_ROUNDS * 2, history.size());

            // 生成摘要
            StringBuilder compressContent = new StringBuilder();
            for (Map<String, String> msg : toCompress) {
                compressContent.append(msg.get("role")).append(": ").append(msg.get("content")).append("\n");
            }

            String summary = generateSummary(compressContent.toString());

            // 合并已有的摘要
            String existingSummary = session.getCompressedSummary();
            if (existingSummary != null && !existingSummary.isEmpty()) {
                summary = existingSummary + "\n" + summary;
            }

            // 更新会话
            session.setCompressedSummary(summary);
            session.setConversationHistory(gson.toJson(toKeep));
            sessionRepository.save(session);

            int compressedChars = toKeep.stream().mapToInt(m -> m.get("content").length()).sum();
            int savedChars = originalChars - compressedChars;

            result.put("success", true);
            result.put("message", "压缩成功");
            result.put("originalChars", originalChars);
            result.put("compressedChars", compressedChars);
            result.put("savedChars", savedChars);
            result.put("summary", summary);

            log.info("Conversation compressed for session {}: {} -> {} chars", sessionId, originalChars, compressedChars);

        } catch (Exception e) {
            log.error("Failed to compress conversation: {}", e.getMessage());
            result.put("success", false);
            result.put("message", "压缩失败: " + e.getMessage());
        }

        return result;
    }

    /**
     * 生成对话摘要
     */
    private String generateSummary(String content) {
        try {
            List<Map<String, String>> messages = new ArrayList<>();
            messages.add(Map.of("role", "system", "content",
                    "你是一个对话摘要生成器。请将以下对话内容压缩为简洁的摘要，保留关键信息（用户的问题、执行的操作、得到的结果）。摘要不超过 500 字。"));
            messages.add(Map.of("role", "user", "content", "请压缩以下对话内容：\n" + content));

            return qianwenService.chatWithMessages(messages);
        } catch (Exception e) {
            log.error("Failed to generate summary: {}", e.getMessage());
            // 如果 LLM 调用失败，返回简单截断
            if (content.length() > 500) {
                return content.substring(0, 500) + "...";
            }
            return content;
        }
    }

    /**
     * 解析 LLM 响应
     */
    private ReActStep parseResponse(String response) {
        ReActStep step = new ReActStep();

        // 提取 Thought
        Matcher thoughtMatcher = THOUGHT_PATTERN.matcher(response);
        if (thoughtMatcher.find()) {
            step.setThought(thoughtMatcher.group(1).trim());
        }

        // 提取 Final Answer
        Matcher finalMatcher = FINAL_ANSWER_PATTERN.matcher(response);
        if (finalMatcher.find()) {
            step.setFinalAnswer(finalMatcher.group(1).trim());
            return step;
        }

        // 提取 Action
        Matcher actionMatcher = ACTION_PATTERN.matcher(response);
        if (actionMatcher.find()) {
            step.setAction(actionMatcher.group(1).trim());
        }

        // 提取 Action Input
        Matcher inputMatcher = ACTION_INPUT_PATTERN.matcher(response);
        if (inputMatcher.find()) {
            step.setActionInput(inputMatcher.group(1).trim());
        }

        return step;
    }

    /**
     * 保存步骤到数据库
     */
    private AgentStep saveStep(String sessionId, int stepOrder, String type, String content,
                                String toolName, String toolArgs, String toolResult,
                                String status, long durationMs, String commandStatus) {
        AgentStep step = new AgentStep();
        step.setSessionId(sessionId);
        step.setStepOrder(stepOrder);
        step.setType(type);
        step.setContent(content);
        step.setToolName(toolName);
        step.setToolArgs(toolArgs);
        step.setToolResult(toolResult);
        step.setStatus(status);
        step.setDurationMs(durationMs);
        step.setCommandStatus(commandStatus);
        return stepRepository.save(step);
    }

    /**
     * 发送 SSE 事件
     */
    private void sendSseEvent(SseEmitter emitter, String eventName, Map<String, Object> data) {
        try {
            emitter.send(SseEmitter.event()
                    .name(eventName)
                    .data(data));
        } catch (IOException e) {
            log.error("Failed to send SSE event {}: {}", eventName, e.getMessage());
        }
    }

    /**
     * 从 Final Answer 中提取图表 JSON
     * 格式：<CHART_DATA>{...}</CHART_DATA>
     */
    private String extractChartJson(String content) {
        if (content == null) return null;
        Pattern chartPattern = Pattern.compile("<CHART_DATA>(.+?)</CHART_DATA>", Pattern.DOTALL);
        Matcher matcher = chartPattern.matcher(content);
        if (matcher.find()) {
            return matcher.group(1).trim();
        }
        return null;
    }

    /**
     * 从 Final Answer 中移除图表标签，保留纯文本内容
     */
    private String removeChartJson(String content) {
        if (content == null) return null;
        return content.replaceAll("<CHART_DATA>.+?</CHART_DATA>", "").trim();
    }

    /**
     * 更新会话状态
     */
    private void updateSessionStatus(String sessionId, String status) {
        sessionRepository.findBySessionId(sessionId).ifPresent(session -> {
            session.setStatus(status);
            sessionRepository.save(session);
        });
    }

    /**
     * 更新会话总步骤数
     */
    private void updateSessionTotalSteps(String sessionId, int totalSteps) {
        sessionRepository.findBySessionId(sessionId).ifPresent(session -> {
            session.setTotalSteps(totalSteps);
            sessionRepository.save(session);
        });
    }
}
