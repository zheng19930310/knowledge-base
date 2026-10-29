package com.knowledge.controller;

import com.knowledge.agent.ReActEngine;
import com.knowledge.agent.model.AgentSession;
import com.knowledge.agent.model.AgentStep;
import com.knowledge.agent.repository.AgentSessionRepository;
import com.knowledge.agent.repository.AgentStepRepository;
import com.knowledge.model.ChatHistory;
import com.knowledge.repository.ChatHistoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Agent REST API 控制器
 */
@Slf4j
@RestController
@RequestMapping("/api/agent")
@RequiredArgsConstructor
public class AgentController {

    private final ReActEngine reActEngine;
    private final AgentSessionRepository sessionRepository;
    private final AgentStepRepository stepRepository;
    private final ChatHistoryRepository chatHistoryRepository;

    /**
     * 启动 Agent 任务
     */
    @PostMapping("/run")
    public ResponseEntity<Map<String, String>> runAgent(
            @RequestParam String question,
            @RequestParam(defaultValue = "auto") String mode,
            @RequestParam(required = false) String skills) {

        String sessionId = UUID.randomUUID().toString();

        // 创建会话记录
        AgentSession session = new AgentSession();
        session.setSessionId(sessionId);
        session.setUserQuery(question);
        session.setMode(mode);
        session.setStatus("running");
        sessionRepository.save(session);

        log.info("Agent session created: {}, question: {}, mode: {}, skills: {}", sessionId, question, mode, skills);

        return ResponseEntity.ok(Map.of("sessionId", sessionId));
    }

    /**
     * SSE 流式推送步骤
     */
    @GetMapping(value = "/stream/{sessionId}", produces = "text/event-stream")
    public SseEmitter streamSteps(@PathVariable String sessionId,
                                  @RequestParam(required = false) String skills,
                                  @RequestParam(required = false) String model) {
        SseEmitter emitter = new SseEmitter(5 * 60 * 1000L); // 5 分钟超时

        // 获取会话信息
        AgentSession session = sessionRepository.findBySessionId(sessionId)
                .orElseThrow(() -> new RuntimeException("Session not found: " + sessionId));

        // 在后台线程中执行 ReAct 引擎
        new Thread(() -> {
            try {
                // 解析 skills 参数（逗号分隔，去空白与空项）
                List<String> skillNames = parseSkills(skills);
                if (skillNames != null) {
                    log.info("Using skills: {}", skillNames);
                }
                reActEngine.execute(sessionId, session.getUserQuery(), session.getMode(), emitter, skillNames, model);
            } catch (Exception e) {
                log.error("ReAct engine execution failed: {}", e.getMessage());
                try {
                    emitter.send(SseEmitter.event()
                            .name("error")
                            .data(Map.of("content", "执行失败: " + e.getMessage())));
                } catch (Exception ignored) {}
            } finally {
                emitter.complete();
            }
        }).start();

        // 超时和错误回调
        emitter.onTimeout(() -> log.info("SSE connection timeout for session: {}", sessionId));
        emitter.onError(e -> log.error("SSE connection error for session: {}", sessionId, e));

        return emitter;
    }

    /**
     * 历史记录列表
     */
    @GetMapping("/history")
    public ResponseEntity<List<AgentSession>> getHistory() {
        return ResponseEntity.ok(sessionRepository.findAllByOrderByCreatedAtDesc());
    }

    /**
     * 历史记录详情
     */
    @GetMapping("/history/{sessionId}")
    public ResponseEntity<List<AgentStep>> getHistoryDetail(@PathVariable String sessionId) {
        return ResponseEntity.ok(stepRepository.findBySessionIdOrderByStepOrderAsc(sessionId));
    }

    /**
     * 继续对话 - 在同一会话中继续对话
     */
    @PostMapping("/continue")
    public ResponseEntity<Map<String, String>> continueChat(
            @RequestParam String sessionId,
            @RequestParam String message,
            @RequestParam(defaultValue = "") String mode,
            @RequestParam(required = false) String skills) {

        // 获取已有会话
        AgentSession session = sessionRepository.findBySessionId(sessionId)
                .orElseThrow(() -> new RuntimeException("Session not found: " + sessionId));

        // 更新状态为运行中
        session.setStatus("running");
        // 如果传递了新模式，更新会话模式
        if (mode != null && !mode.isEmpty()) {
            session.setMode(mode);
        }
        sessionRepository.save(session);

        log.info("Agent session continue: {}, message: {}, skills: {}", sessionId, message, skills);

        return ResponseEntity.ok(Map.of("sessionId", sessionId));
    }

    /**
     * SSE 流式推送 - 继续对话
     */
    @GetMapping(value = "/stream/continue/{sessionId}", produces = "text/event-stream")
    public SseEmitter streamContinue(@PathVariable String sessionId, @RequestParam String message,
                                     @RequestParam(required = false) String skills,
                                     @RequestParam(required = false) String model) {
        SseEmitter emitter = new SseEmitter(5 * 60 * 1000L);

        AgentSession session = sessionRepository.findBySessionId(sessionId)
                .orElseThrow(() -> new RuntimeException("Session not found: " + sessionId));

        new Thread(() -> {
            try {
                // 解析 skills 参数（逗号分隔，去空白与空项）
                List<String> skillNames = parseSkills(skills);
                if (skillNames != null) {
                    log.info("Using skills for continue: {}", skillNames);
                }
                reActEngine.executeContinue(sessionId, message, session.getMode(), emitter, skillNames, model);
            } catch (Exception e) {
                log.error("ReAct engine continue execution failed: {}", e.getMessage());
                try {
                    emitter.send(SseEmitter.event()
                            .name("error")
                            .data(Map.of("content", "执行失败: " + e.getMessage())));
                } catch (Exception ignored) {}
            } finally {
                emitter.complete();
            }
        }).start();

        emitter.onTimeout(() -> log.info("SSE connection timeout for session: {}", sessionId));
        emitter.onError(e -> log.error("SSE connection error for session: {}", sessionId, e));

        return emitter;
    }

    /**
     * 获取会话的历史消息列表（用于加载历史对话）
     */
    @GetMapping("/history/{sessionId}/messages")
    public ResponseEntity<Map<String, Object>> getHistoryMessages(@PathVariable String sessionId) {
        AgentSession session = sessionRepository.findBySessionId(sessionId)
                .orElseThrow(() -> new RuntimeException("Session not found: " + sessionId));

        List<AgentStep> steps = stepRepository.findBySessionIdOrderByStepOrderAsc(sessionId);

        Map<String, Object> result = new HashMap<>();
        result.put("session", session);
        result.put("steps", steps);
        result.put("conversationRounds", session.getConversationRounds() != null ? session.getConversationRounds() : 0);

        return ResponseEntity.ok(result);
    }

    /**
     * 手动压缩对话
     */
    @PostMapping("/compress/{sessionId}")
    public ResponseEntity<Map<String, Object>> compressConversation(@PathVariable String sessionId) {
        AgentSession session = sessionRepository.findBySessionId(sessionId)
                .orElseThrow(() -> new RuntimeException("Session not found: " + sessionId));

        Map<String, Object> result = reActEngine.compressConversation(sessionId);

        return ResponseEntity.ok(result);
    }

    /**
     * 用户确认执行
     */
    @PostMapping("/confirm/{sessionId}")
    public ResponseEntity<Map<String, Object>> confirmAction(
            @PathVariable String sessionId,
            @RequestBody Map<String, String> body) {

        String action = body.getOrDefault("action", "confirm");

        if ("confirm".equals(action)) {
            reActEngine.confirmAction(sessionId);
            log.info("User confirmed action for session: {}", sessionId);
        } else {
            reActEngine.rejectAction(sessionId);
            log.info("User rejected action for session: {}", sessionId);
        }

        return ResponseEntity.ok(Map.of("success", true, "action", action));
    }

    /**
     * 终止会话
     */
    @PostMapping("/terminate/{sessionId}")
    public ResponseEntity<Map<String, Object>> terminateSession(@PathVariable String sessionId) {
        AgentSession session = sessionRepository.findBySessionId(sessionId)
                .orElseThrow(() -> new RuntimeException("Session not found: " + sessionId));

        session.setStatus("terminated");
        sessionRepository.save(session);

        // 如果有待确认的请求，拒绝它
        reActEngine.rejectAction(sessionId);

        log.info("Agent session terminated: {}", sessionId);
        return ResponseEntity.ok(Map.of("success", true));
    }

    /**
     * 获取图表数据 - 供 LLM 参考生成统计图
     */
    @GetMapping("/chart-data")
    public ResponseEntity<Map<String, Object>> getChartData() {
        Map<String, Object> result = new HashMap<>();

        // 1. 获取所有问答历史
        List<ChatHistory> allHistory = chatHistoryRepository.findAll();

        // 2. 近 7 天问答统计
        List<String> last7Days = new ArrayList<>();
        List<Integer> questionCounts = new ArrayList<>();
        List<Integer> answerCounts = new ArrayList<>();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("MM-dd");

        for (int i = 6; i >= 0; i--) {
            LocalDate date = LocalDate.now().minusDays(i);
            last7Days.add(date.format(formatter));

            LocalDateTime startOfDay = date.atStartOfDay();
            LocalDateTime endOfDay = date.plusDays(1).atStartOfDay();

            long count = allHistory.stream()
                    .filter(h -> h.getCreateTime() != null
                            && !h.getCreateTime().isBefore(startOfDay)
                            && h.getCreateTime().isBefore(endOfDay))
                    .count();
            questionCounts.add((int) count);
            answerCounts.add((int) count); // 简化处理
        }

        result.put("last7Days", last7Days);
        result.put("questionCounts", questionCounts);
        result.put("answerCounts", answerCounts);

        // 3. 总体统计
        result.put("totalQuestions", allHistory.size());
        result.put("thumbsUpCount", allHistory.stream().filter(h -> Boolean.TRUE.equals(h.getThumbsUp())).count());
        result.put("thumbsDownCount", allHistory.stream().filter(h -> Boolean.TRUE.equals(h.getThumbsDown())).count());

        // 4. 高频问题 TOP7
        Map<String, Long> questionFrequency = allHistory.stream()
                .filter(h -> h.getQuestion() != null && h.getQuestion().length() <= 50)
                .collect(Collectors.groupingBy(ChatHistory::getQuestion, Collectors.counting()));

        List<Map<String, Object>> topQuestions = questionFrequency.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(7)
                .map(e -> {
                    Map<String, Object> item = new HashMap<>();
                    item.put("question", e.getKey().length() > 20 ? e.getKey().substring(0, 20) + "..." : e.getKey());
                    item.put("count", e.getValue());
                    return item;
                })
                .collect(Collectors.toList());

        result.put("topQuestions", topQuestions);

        // 5. Agent 会话统计
        List<AgentSession> agentSessions = sessionRepository.findAll();
        result.put("totalAgentSessions", agentSessions.size());
        result.put("completedSessions", agentSessions.stream().filter(s -> "completed".equals(s.getStatus())).count());
        result.put("errorSessions", agentSessions.stream().filter(s -> "error".equals(s.getStatus())).count());

        return ResponseEntity.ok(result);
    }

    /**
     * 解析逗号分隔的 skills 参数，去除空白与空项；无有效内容时返回 null
     */
    private List<String> parseSkills(String skills) {
        if (skills == null || skills.trim().isEmpty()) {
            return null;
        }
        List<String> names = Arrays.stream(skills.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
        return names.isEmpty() ? null : names;
    }
}
