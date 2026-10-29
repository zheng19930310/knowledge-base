package com.knowledge.service;

import com.google.gson.*;
import com.knowledge.config.QianwenConfig;
import com.knowledge.service.ModelRouterService.Provider;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

@Slf4j
@Service
public class QianwenService {

    private final QianwenConfig qianwenConfig;
    private final ModelRouterService modelRouterService;
    private final OkHttpClient httpClient;
    private final Gson gson = new Gson();

    public QianwenService(QianwenConfig qianwenConfig, ModelRouterService modelRouterService) {
        this.qianwenConfig = qianwenConfig;
        this.modelRouterService = modelRouterService;
        this.httpClient = new OkHttpClient.Builder()
            .connectTimeout(qianwenConfig.getTimeout(), TimeUnit.MILLISECONDS)
            .readTimeout(qianwenConfig.getTimeout(), TimeUnit.MILLISECONDS)
            .writeTimeout(qianwenConfig.getTimeout(), TimeUnit.MILLISECONDS)
            .build();
    }

    /** 按 Provider 的超时构建客户端（复用连接池） */
    private OkHttpClient clientFor(Provider p) {
        int t = p.timeout() > 0 ? p.timeout() : qianwenConfig.getTimeout();
        return httpClient.newBuilder()
            .connectTimeout(t, TimeUnit.MILLISECONDS)
            .readTimeout(t, TimeUnit.MILLISECONDS)
            .writeTimeout(t, TimeUnit.MILLISECONDS)
            .build();
    }

    public float[] getEmbedding(String text) {
        Provider provider = modelRouterService.resolveEmbedding();
        try {
            log.info("Getting embedding for text: {}", text.substring(0, Math.min(50, text.length())));

            // OpenAI 兼容模式 Embedding API 格式
            JsonObject requestBody = new JsonObject();
            requestBody.addProperty("model", provider.embeddingModel());
            requestBody.addProperty("input", text);

            String jsonBody = gson.toJson(requestBody);
            RequestBody body = RequestBody.create(jsonBody, MediaType.parse("application/json"));

            Request request = new Request.Builder()
                .url(provider.embeddingApiUrl())
                .post(body)
                .addHeader("Authorization", "Bearer " + provider.apiKey())
                .addHeader("Content-Type", "application/json")
                .build();

            log.info("Calling embedding API: {}", provider.embeddingApiUrl());

            try (Response response = clientFor(provider).newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    String errorBody = response.body() != null ? response.body().string() : "No response body";
                    log.error("Embedding API call failed with code {}: {}", response.code(), errorBody);
                    throw new RuntimeException("API call failed: " + response.code() + " - " + errorBody);
                }

                String responseBody = response.body().string();
                JsonObject jsonResponse = JsonParser.parseString(responseBody).getAsJsonObject();

                // OpenAI 兼容模式响应格式: data[0].embedding
                JsonArray dataArray = jsonResponse.getAsJsonArray("data");
                JsonArray values = dataArray.get(0).getAsJsonObject()
                    .getAsJsonArray("embedding");

                float[] result = new float[values.size()];
                for (int i = 0; i < values.size(); i++) {
                    result[i] = values.get(i).getAsFloat();
                }
                return result;
            }
        } catch (IOException e) {
            log.error("Failed to get embedding: {}", e.getMessage());
            throw new RuntimeException("Failed to get embedding", e);
        }
    }

    public String chat(String prompt, List<Map<String, String>> history) {
        return chat(prompt, history, null);
    }

    /**
     * 非流式问答（按 modelId 路由到对应厂家；modelId 为空走默认模型）
     */
    public String chat(String prompt, List<Map<String, String>> history, String modelId) {
        Provider provider = modelRouterService.resolveChat(modelId);
        JsonArray messagesArray = new JsonArray();
        if (history != null && !history.isEmpty()) {
            for (Map<String, String> msg : history) {
                JsonObject userMsg = new JsonObject();
                userMsg.addProperty("role", "user");
                userMsg.addProperty("content", msg.get("question"));
                messagesArray.add(userMsg);

                JsonObject assistantMsg = new JsonObject();
                assistantMsg.addProperty("role", "assistant");
                assistantMsg.addProperty("content", msg.get("answer"));
                messagesArray.add(assistantMsg);
            }
        }
        JsonObject currentMsg = new JsonObject();
        currentMsg.addProperty("role", "user");
        currentMsg.addProperty("content", prompt);
        messagesArray.add(currentMsg);

        return executeChat(provider, messagesArray);
    }

    /**
     * 流式聊天 - 接受 OpenAI 格式的 messages 列表（ReAct Agent 用），走默认模型
     */
    public String chatStreamWithMessages(List<Map<String, String>> messages, Consumer<String> onChunk) {
        return chatStreamWithMessages(messages, onChunk, null);
    }

    /**
     * 流式聊天 - 接受 OpenAI 格式的 messages 列表（ReAct Agent 用），按 modelId 路由
     */
    public String chatStreamWithMessages(List<Map<String, String>> messages, Consumer<String> onChunk, String modelId) {
        Provider provider = modelRouterService.resolveChat(modelId);
        return executeChatStream(provider, toOpenAiMessages(messages), onChunk);
    }

    /**
     * 非流式聊天 - 接受 OpenAI 格式的 messages 列表，走默认模型
     */
    public String chatWithMessages(List<Map<String, String>> messages) {
        return chatWithMessages(messages, null);
    }

    /**
     * 非流式聊天 - 接受 OpenAI 格式的 messages 列表，按 modelId 路由
     */
    public String chatWithMessages(List<Map<String, String>> messages, String modelId) {
        Provider provider = modelRouterService.resolveChat(modelId);
        return executeChat(provider, toOpenAiMessages(messages));
    }

    /**
     * SSE 流式聊天（默认模型）
     */
    public String chatStream(String prompt, List<Map<String, String>> history, Consumer<String> onChunk) {
        return chatStream(prompt, history, onChunk, null);
    }

    /**
     * SSE 流式聊天（按 modelId 路由到对应厂家配置）
     * @param modelId 模型标识（如 qwen-plus, deepseek-chat）；为空走默认模型
     */
    public String chatStream(String prompt, List<Map<String, String>> history, Consumer<String> onChunk, String modelId) {
        Provider provider = modelRouterService.resolveChat(modelId);
        JsonArray messagesArray = new JsonArray();
        if (history != null && !history.isEmpty()) {
            for (Map<String, String> msg : history) {
                JsonObject userMsg = new JsonObject();
                userMsg.addProperty("role", "user");
                userMsg.addProperty("content", msg.get("question"));
                messagesArray.add(userMsg);

                JsonObject assistantMsg = new JsonObject();
                assistantMsg.addProperty("role", "assistant");
                assistantMsg.addProperty("content", msg.get("answer"));
                messagesArray.add(assistantMsg);
            }
        }
        JsonObject currentMsg = new JsonObject();
        currentMsg.addProperty("role", "user");
        currentMsg.addProperty("content", prompt);
        messagesArray.add(currentMsg);

        return executeChatStream(provider, messagesArray, onChunk);
    }

    // ================= 内部统一请求实现 =================

    private JsonArray toOpenAiMessages(List<Map<String, String>> messages) {
        JsonArray messagesArray = new JsonArray();
        for (Map<String, String> msg : messages) {
            JsonObject m = new JsonObject();
            m.addProperty("role", msg.get("role"));
            m.addProperty("content", msg.get("content"));
            messagesArray.add(m);
        }
        return messagesArray;
    }

    private JsonObject buildBody(Provider provider, JsonArray messages, boolean stream) {
        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", provider.model());
        requestBody.addProperty("stream", stream);
        if (provider.temperature() != null) {
            requestBody.addProperty("temperature", provider.temperature());
        }
        requestBody.add("messages", messages);
        return requestBody;
    }

    private Request buildRequest(Provider provider, JsonObject body) {
        return new Request.Builder()
            .url(provider.chatApiUrl())
            .post(RequestBody.create(gson.toJson(body), MediaType.parse("application/json")))
            .addHeader("Authorization", "Bearer " + provider.apiKey())
            .addHeader("Content-Type", "application/json")
            .build();
    }

    /** 非流式：解析 choices[0].message.content，并记录调用统计 */
    private String executeChat(Provider provider, JsonArray messages) {
        try {
            Request request = buildRequest(provider, buildBody(provider, messages, false));
            try (Response response = clientFor(provider).newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    String errorBody = response.body() != null ? response.body().string() : "No response body";
                    log.error("Chat API call failed with code {}: {}", response.code(), errorBody);
                    modelRouterService.recordCall(provider.configId(), false);
                    throw new RuntimeException("API call failed: " + response.code() + " - " + errorBody);
                }
                String responseBody = response.body().string();
                modelRouterService.recordCall(provider.configId(), true);
                JsonObject jsonResponse = JsonParser.parseString(responseBody).getAsJsonObject();
                JsonElement contentEl = jsonResponse.getAsJsonArray("choices")
                    .get(0).getAsJsonObject()
                    .getAsJsonObject("message")
                    .get("content");
                return (contentEl == null || contentEl.isJsonNull()) ? "" : contentEl.getAsString();
            }
        } catch (IOException e) {
            log.error("Failed to chat: {}", e.getMessage());
            modelRouterService.recordCall(provider.configId(), false);
            throw new RuntimeException("Failed to chat", e);
        }
    }

    /** 流式：逐块回调，读取 data: ... [DONE]，并记录调用统计 */
    private String executeChatStream(Provider provider, JsonArray messages, Consumer<String> onChunk) {
        try {
            Request request = buildRequest(provider, buildBody(provider, messages, true));
            try (Response response = clientFor(provider).newCall(request).execute()) {
                if (!response.isSuccessful()) {
                    String errorBody = response.body() != null ? response.body().string() : "No response body";
                    log.error("Chat stream API call failed with code {}: {}", response.code(), errorBody);
                    modelRouterService.recordCall(provider.configId(), false);
                    throw new RuntimeException("API call failed: " + response.code() + " - " + errorBody);
                }

                StringBuilder fullContent = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(response.body().byteStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (!line.startsWith("data:")) {
                            continue;
                        }
                        String data = line.substring(5).trim();
                        if ("[DONE]".equals(data)) {
                            break;
                        }
                        if (data.isEmpty()) {
                            continue;
                        }
                        try {
                            JsonObject json = JsonParser.parseString(data).getAsJsonObject();
                            JsonArray choices = json.getAsJsonArray("choices");
                            if (choices != null && choices.size() > 0) {
                                JsonObject delta = choices.get(0).getAsJsonObject().getAsJsonObject("delta");
                                // 推理型模型（如 deepseek reasoning）早期分片 content 为 null，
                                // 文本在 reasoning_content；这里只取真正的回答 content，且必须判空避免异常。
                                if (delta != null && delta.has("content")
                                        && !delta.get("content").isJsonNull()) {
                                    String content = delta.get("content").getAsString();
                                    if (!content.isEmpty()) {
                                        fullContent.append(content);
                                        onChunk.accept(content);
                                    }
                                }
                            }
                        } catch (Exception e) {
                            log.warn("Failed to parse SSE chunk: {}", data);
                        }
                    }
                }
                log.info("Stream chat completed, total length: {}", fullContent.length());
                modelRouterService.recordCall(provider.configId(), true);
                return fullContent.toString();
            }
        } catch (IOException e) {
            log.error("Failed to chat stream: {}", e.getMessage());
            modelRouterService.recordCall(provider.configId(), false);
            throw new RuntimeException("Failed to chat stream", e);
        }
    }
}
