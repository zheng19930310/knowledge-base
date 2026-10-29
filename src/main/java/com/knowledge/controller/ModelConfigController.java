package com.knowledge.controller;

import com.knowledge.model.ModelConfig;
import com.knowledge.repository.ModelConfigRepository;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Slf4j
@RestController
@RequestMapping("/api/model")
@RequiredArgsConstructor
public class ModelConfigController {

    private final ModelConfigRepository modelConfigRepository;
    private final Gson gson = new Gson();

    /**
     * 获取所有模型列表
     */
    @GetMapping("/list")
    public ResponseEntity<List<ModelConfig>> listModels() {
        return ResponseEntity.ok(modelConfigRepository.findAllByOrderByCreatedAtDesc());
    }

    /**
     * 获取单个模型详情
     */
    @GetMapping("/{id}")
    public ResponseEntity<ModelConfig> getModel(@PathVariable Long id) {
        ModelConfig config = modelConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Model not found: " + id));
        return ResponseEntity.ok(config);
    }

    /**
     * 新增模型配置
     */
    @PostMapping
    public ResponseEntity<ModelConfig> createModel(@org.springframework.web.bind.annotation.RequestBody ModelConfig config) {
        // 如果是默认，取消其他默认
        if (Boolean.TRUE.equals(config.getIsDefault())) {
            clearDefault();
        }
        ModelConfig saved = modelConfigRepository.save(config);
        log.info("Model config created: {} ({})", saved.getModelName(), saved.getVendor());
        return ResponseEntity.ok(saved);
    }

    /**
     * 更新模型配置
     */
    @PutMapping("/{id}")
    public ResponseEntity<ModelConfig> updateModel(@PathVariable Long id, @org.springframework.web.bind.annotation.RequestBody ModelConfig config) {
        ModelConfig existing = modelConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Model not found: " + id));

        // 更新字段
        existing.setModelName(config.getModelName());
        existing.setVendor(config.getVendor());
        existing.setModelType(config.getModelType());
        existing.setModelId(config.getModelId());
        existing.setApiUrl(config.getApiUrl());
        existing.setChatApiUrl(config.getChatApiUrl());
        existing.setEmbeddingApiUrl(config.getEmbeddingApiUrl());
        if (config.getApiKey() != null && !config.getApiKey().isEmpty() && !config.getApiKey().contains("****")) {
            existing.setApiKey(config.getApiKey());
        }
        existing.setEnabled(config.getEnabled());
        existing.setMaxPromptLength(config.getMaxPromptLength());
        existing.setMaxReplyLength(config.getMaxReplyLength());
        existing.setMaxConversationLength(config.getMaxConversationLength());
        existing.setMaxTaskTime(config.getMaxTaskTime());
        existing.setErrorRetryCount(config.getErrorRetryCount());
        existing.setTimeout(config.getTimeout());
        existing.setTemperature(config.getTemperature());
        existing.setDescription(config.getDescription());

        // 如果设为默认，取消其他默认
        if (Boolean.TRUE.equals(config.getIsDefault())) {
            clearDefault();
            existing.setIsDefault(true);
        }

        ModelConfig saved = modelConfigRepository.save(existing);
        log.info("Model config updated: {} ({})", saved.getModelName(), saved.getVendor());
        return ResponseEntity.ok(saved);
    }

    /**
     * 删除模型配置
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> deleteModel(@PathVariable Long id) {
        modelConfigRepository.deleteById(id);
        log.info("Model config deleted: {}", id);
        return ResponseEntity.ok(Map.of("success", true));
    }

    /**
     * 切换启用/禁用状态
     */
    @PostMapping("/{id}/toggle")
    public ResponseEntity<ModelConfig> toggleModel(@PathVariable Long id) {
        ModelConfig config = modelConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Model not found: " + id));
        config.setEnabled(!config.getEnabled());
        modelConfigRepository.save(config);
        log.info("Model {} toggled to: {}", config.getModelName(), config.getEnabled());
        return ResponseEntity.ok(config);
    }

    /**
     * 设为默认模型
     */
    @PostMapping("/{id}/set-default")
    public ResponseEntity<ModelConfig> setDefault(@PathVariable Long id) {
        ModelConfig config = modelConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Model not found: " + id));
        clearDefault();
        config.setIsDefault(true);
        modelConfigRepository.save(config);
        log.info("Model {} set as default", config.getModelName());
        return ResponseEntity.ok(config);
    }

    /**
     * 获取当前默认模型
     */
    @GetMapping("/default")
    public ResponseEntity<ModelConfig> getDefaultModel() {
        return modelConfigRepository.findByIsDefaultTrue()
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * 测试模型连接（使用当前表单值，无需先保存）
     * 供编辑/新增对话框的"测试连接"按钮调用，直接用请求体里的 apiKey / chatApiUrl / modelId 发起探测，
     * 不读写数据库，避免误测到旧的已保存密钥导致 401。
     */
    @PostMapping("/test")
    public ResponseEntity<Map<String, Object>> testConnectionWithBody(
            @org.springframework.web.bind.annotation.RequestBody ModelConfig config) {
        String apiKey = config.getApiKey();
        // 若密钥被掩码（含 ****）或为空，说明用户没重新输入，回退到已保存的记录
        if ((apiKey == null || apiKey.isEmpty() || apiKey.contains("****")) && config.getId() != null) {
            ModelConfig saved = modelConfigRepository.findById(config.getId()).orElse(null);
            if (saved != null) apiKey = saved.getApiKey();
        }
        return ResponseEntity.ok(probe(config.getChatApiUrl(), config.getApiUrl(), config.getModelId(), apiKey));
    }

    /**
     * 测试模型连接（针对已保存的记录）
     */
    @PostMapping("/{id}/test")
    public ResponseEntity<Map<String, Object>> testConnection(@PathVariable Long id) {
        ModelConfig config = modelConfigRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Model not found: " + id));

        Map<String, Object> result = probe(config.getChatApiUrl(), config.getApiUrl(), config.getModelId(), config.getApiKey());

        // 更新统计
        config.setTotalCalls(config.getTotalCalls() + 1);
        config.setLastCallTime(LocalDateTime.now());
        if (!Boolean.TRUE.equals(result.get("success"))) {
            config.setErrorCount(config.getErrorCount() + 1);
        }
        modelConfigRepository.save(config);

        return ResponseEntity.ok(result);
    }

    /**
     * 实际的连接探测逻辑，供上面两个端点复用。
     */
    private Map<String, Object> probe(String chatApiUrl, String apiUrl, String modelId, String apiKey) {
        Map<String, Object> result = new HashMap<>();
        long startTime = System.currentTimeMillis();

        try {
            OkHttpClient client = new OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .build();

            // 构建简单测试请求
            JsonObject requestBody = new JsonObject();
            requestBody.addProperty("model", modelId);
            requestBody.addProperty("max_tokens", 10);

            com.google.gson.JsonArray messages = new com.google.gson.JsonArray();
            JsonObject msg = new JsonObject();
            msg.addProperty("role", "user");
            msg.addProperty("content", "Hi");
            messages.add(msg);
            requestBody.add("messages", messages);

            String url = chatApiUrl;
            if (url == null || url.isEmpty()) {
                url = apiUrl + "/chat/completions";
            }

            Request request = new Request.Builder()
                    .url(url)
                    .post(okhttp3.RequestBody.create(gson.toJson(requestBody), MediaType.parse("application/json")))
                    .addHeader("Authorization", "Bearer " + apiKey)
                    .addHeader("Content-Type", "application/json")
                    .build();

            try (Response response = client.newCall(request).execute()) {
                long elapsed = System.currentTimeMillis() - startTime;
                result.put("success", response.isSuccessful());
                result.put("statusCode", response.code());
                result.put("responseTime", elapsed);

                if (response.isSuccessful() && response.body() != null) {
                    String body = response.body().string();
                    JsonObject json = JsonParser.parseString(body).getAsJsonObject();
                    if (json.has("choices") && json.getAsJsonArray("choices").size() > 0) {
                        result.put("message", "连接成功！模型响应正常");
                    } else if (json.has("error")) {
                        result.put("success", false);
                        result.put("message", "API返回错误: " + json.get("error").toString());
                    } else {
                        result.put("message", "连接成功，但响应格式异常");
                    }
                } else {
                    String errorBody = response.body() != null ? response.body().string() : "No response";
                    result.put("message", "请求失败: " + response.code() + " - " + errorBody.substring(0, Math.min(200, errorBody.length())));
                }
            }

        } catch (Exception e) {
            long elapsed = System.currentTimeMillis() - startTime;
            result.put("success", false);
            result.put("responseTime", elapsed);
            result.put("message", "连接失败: " + e.getMessage());
        }

        return result;
    }

    /**
     * 获取模型使用统计
     */
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getStats() {
        List<ModelConfig> all = modelConfigRepository.findAll();
        Map<String, Object> stats = new HashMap<>();
        stats.put("totalModels", all.size());
        stats.put("enabledModels", all.stream().filter(c -> Boolean.TRUE.equals(c.getEnabled())).count());
        stats.put("totalCalls", all.stream().mapToLong(c -> c.getTotalCalls() != null ? c.getTotalCalls() : 0).sum());
        stats.put("totalErrors", all.stream().mapToLong(c -> c.getErrorCount() != null ? c.getErrorCount() : 0).sum());

        // 按厂家分组统计
        Map<String, Long> vendorCounts = new HashMap<>();
        for (ModelConfig c : all) {
            vendorCounts.merge(c.getVendor(), 1L, Long::sum);
        }
        stats.put("vendorDistribution", vendorCounts);

        return ResponseEntity.ok(stats);
    }

    /**
     * 取消所有默认设置
     */
    private void clearDefault() {
        modelConfigRepository.findByIsDefaultTrue().ifPresent(existing -> {
            existing.setIsDefault(false);
            modelConfigRepository.save(existing);
        });
    }
}
