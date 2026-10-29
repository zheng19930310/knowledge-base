package com.knowledge.service;

import com.knowledge.config.QianwenConfig;
import com.knowledge.model.ModelConfig;
import com.knowledge.repository.ModelConfigRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 模型路由服务：从 H2 中的 ModelConfig 解析出实际调用的 Provider（API 地址 + 密钥 + 模型标识等）。
 * 千问与 DeepSeek 均按 OpenAI 兼容协议调用；找不到可用配置时回退到 application.yml 的 QianwenConfig。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ModelRouterService {

    private final ModelConfigRepository modelConfigRepository;
    private final QianwenConfig qianwenConfig;

    /**
     * 一次模型调用所需的连接参数。configId 为 null 时代表使用配置文件回退（不计入统计）。
     */
    public record Provider(
            Long configId,
            String chatApiUrl,
            String apiKey,
            String model,
            Double temperature,
            int timeout,
            String embeddingApiUrl,
            String embeddingModel) {
    }

    /**
     * 解析聊天用 Provider。
     * @param modelId 前端选中的模型标识（modelId）；为空时取默认/首个启用的聊天模型；均无则回退配置
     */
    public Provider resolveChat(String modelId) {
        if (modelId != null && !modelId.trim().isEmpty()) {
            ModelConfig byId = modelConfigRepository.findFirstByModelIdAndEnabledTrue(modelId.trim()).orElse(null);
            if (byId != null) {
                return from(byId);
            }
            log.warn("Chat model '{}' not found among enabled configs, falling back to default", modelId);
        }
        ModelConfig def = modelConfigRepository.findByIsDefaultTrue()
                .filter(m -> Boolean.TRUE.equals(m.getEnabled()))
                .filter(m -> "chat".equals(m.getModelType()) || "both".equals(m.getModelType()))
                .orElse(null);
        if (def != null) {
            return from(def);
        }
        List<ModelConfig> chatCapable = modelConfigRepository.findChatCapableEnabled();
        if (!chatCapable.isEmpty()) {
            return from(chatCapable.get(0));
        }
        return fallback();
    }

    /**
     * 解析 Embedding 用 Provider。
     * ModelConfig 未单独区分 embedding 模型标识，且 DeepSeek 无 embedding 能力，
     * 故按方案假定「embedding 固定用千问」：使用 application.yml 的 QianwenConfig（text-embedding 模型 + 地址 + 密钥）。
     */
    public Provider resolveEmbedding() {
        return fallback();
    }

    private Provider from(ModelConfig c) {
        return new Provider(
                c.getId(),
                firstNonEmpty(c.getChatApiUrl(), c.getApiUrl() != null ? c.getApiUrl() + "/chat/completions" : null),
                c.getApiKey(),
                c.getModelId(),
                c.getTemperature() != null ? c.getTemperature() : 0.7,
                c.getTimeout() != null ? c.getTimeout() : 30000,
                firstNonEmpty(c.getEmbeddingApiUrl(), c.getApiUrl() != null ? c.getApiUrl() + "/embeddings" : null),
                c.getModelId());
    }

    private Provider fallback() {
        return new Provider(
                null,
                qianwenConfig.getChatApiUrl(),
                qianwenConfig.getApiKey(),
                qianwenConfig.getModel(),
                0.7,
                qianwenConfig.getTimeout(),
                qianwenConfig.getEmbeddingApiUrl(),
                qianwenConfig.getEmbeddingModel());
    }

    /**
     * 记录一次真实调用到 H2（调用次数 / 错误次数 / 最后调用时间）。回退配置（configId 为 null）不记录。
     */
    public void recordCall(Long configId, boolean success) {
        if (configId == null) {
            return;
        }
        try {
            modelConfigRepository.findById(configId).ifPresent(c -> {
                c.setTotalCalls((c.getTotalCalls() != null ? c.getTotalCalls() : 0L) + 1);
                if (!success) {
                    c.setErrorCount((c.getErrorCount() != null ? c.getErrorCount() : 0L) + 1);
                }
                c.setLastCallTime(LocalDateTime.now());
                modelConfigRepository.save(c);
            });
        } catch (Exception e) {
            log.warn("Failed to record model call stats for id {}: {}", configId, e.getMessage());
        }
    }

    private static String firstNonEmpty(String a, String b) {
        if (a != null && !a.trim().isEmpty()) return a;
        if (b != null && !b.trim().isEmpty()) return b;
        return null;
    }
}
