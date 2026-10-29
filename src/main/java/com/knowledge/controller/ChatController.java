package com.knowledge.controller;

import com.knowledge.model.ChatHistory;
import com.knowledge.repository.ChatHistoryRepository;
import com.knowledge.service.ChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
@CrossOrigin
public class ChatController {
    
    private final ChatService chatService;
    private final ChatHistoryRepository chatHistoryRepository;
    
    @PostMapping
    public ResponseEntity<Map<String, Object>> chat(
            @RequestBody Map<String, Object> request) {
        try {
            String question = (String) request.get("question");
            String sessionId = (String) request.getOrDefault("sessionId", UUID.randomUUID().toString());
            Boolean memoryEnabled = (Boolean) request.getOrDefault("memoryEnabled", true);
            
            if (question == null || question.trim().isEmpty()) {
                throw new IllegalArgumentException("Question cannot be empty");
            }
            
            ChatService.ChatResponse response = chatService.chat(question, sessionId, memoryEnabled);
            
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("data", response);
            result.put("sessionId", sessionId);
            
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            Map<String, Object> result = new HashMap<>();
            result.put("success", false);
            result.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(result);
        }
    }
    
    @PostMapping("/clear")
    public ResponseEntity<Map<String, Object>> clearHistory(
            @RequestBody Map<String, String> request) {
        try {
            String sessionId = request.get("sessionId");
            if (sessionId != null) {
                chatService.clearHistory(sessionId);
            }
            
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            Map<String, Object> result = new HashMap<>();
            result.put("success", false);
            result.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(result);
        }
    }
    
    @GetMapping("/history")
    public ResponseEntity<Map<String, Object>> getChatHistory(
            @RequestParam String sessionId) {
        try {
            List<Map<String, Object>> history = chatService.getChatHistoryList(sessionId);
            
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("data", history);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            Map<String, Object> result = new HashMap<>();
            result.put("success", false);
            result.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(result);
        }
    }
    
    @PostMapping("/{id}/feedback")
    public ResponseEntity<Map<String, Object>> submitFeedback(
            @PathVariable Long id,
            @RequestBody Map<String, Boolean> request) {
        try {
            ChatHistory history = chatHistoryRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("聊天记录不存在"));
            
            Boolean thumbsUp = request.get("thumbsUp");
            Boolean thumbsDown = request.get("thumbsDown");
            
            if (thumbsUp != null) {
                history.setThumbsUp(thumbsUp);
                // 点赞时取消踩
                if (thumbsUp) {
                    history.setThumbsDown(false);
                }
            }
            if (thumbsDown != null) {
                history.setThumbsDown(thumbsDown);
                // 踩时取消赞
                if (thumbsDown) {
                    history.setThumbsUp(false);
                }
            }
            
            chatHistoryRepository.save(history);
            
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("thumbsUp", history.getThumbsUp());
            result.put("thumbsDown", history.getThumbsDown());
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            Map<String, Object> result = new HashMap<>();
            result.put("success", false);
            result.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(result);
        }
    }
    
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(
            @RequestParam String question,
            @RequestParam(required = false) String sessionId,
            @RequestParam(defaultValue = "true") boolean memoryEnabled,
            @RequestParam(defaultValue = "") String model) {
        
        if (sessionId == null || sessionId.isEmpty()) {
            sessionId = UUID.randomUUID().toString();
        }
        
        final String finalSessionId = sessionId;
        final String finalModel = model;
        SseEmitter emitter = new SseEmitter(120_000L);
        
        // 异步执行流式聊天
        new Thread(() -> {
            chatService.chatStream(question, finalSessionId, memoryEnabled, emitter, finalModel);
        }).start();
        
        return emitter;
    }
}
