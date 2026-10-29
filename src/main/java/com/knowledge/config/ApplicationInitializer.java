package com.knowledge.config;

import com.knowledge.model.ModelConfig;
import com.knowledge.repository.ModelConfigRepository;
import com.knowledge.service.QdrantService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ApplicationInitializer implements CommandLineRunner {
    
    private final QdrantService qdrantService;
    private final ModelConfigRepository modelConfigRepository;
    private final QianwenConfig qianwenConfig;
    
    @Override
    public void run(String... args) throws Exception {
        log.info("Initializing application...");
        
        // 输出JVM内存信息
        Runtime runtime = Runtime.getRuntime();
        long maxMemory = runtime.maxMemory();
        long totalMemory = runtime.totalMemory();
        long freeMemory = runtime.freeMemory();
        
        log.info("=== JVM Memory Info ===");
        log.info("Max Memory: {} MB", maxMemory / (1024 * 1024));
        log.info("Total Memory: {} MB", totalMemory / (1024 * 1024));
        log.info("Free Memory: {} MB", freeMemory / (1024 * 1024));
        log.info("Used Memory: {} MB", (totalMemory - freeMemory) / (1024 * 1024));
        log.info("=======================");
        
        // 初始化默认模型配置（若 H2 中无任何模型）
        try {
            seedDefaultModels();
        } catch (Exception e) {
            log.error("Failed to seed default model configs: {}", e.getMessage());
        }
        
        // Create Qdrant collection if not exists
        try {
            if (qdrantService.isInitialized()) {
                qdrantService.createCollection();
                log.info("Qdrant collection initialized");
            } else {
                log.warn("Qdrant client not initialized, skipping collection creation");
            }
        } catch (Exception e) {
            log.error("Failed to initialize Qdrant collection: {}", e.getMessage());
            log.warn("Application will continue without Qdrant features");
        }
        
        log.info("Application initialization completed");
    }

    /**
     * 若数据库中没有模型配置，播种阿里千问（默认）与 DeepSeek 两条，持久化到 H2。
     */
    private void seedDefaultModels() {
        if (modelConfigRepository.count() > 0) {
            return;
        }

        // 阿里千问：取自 application.yml 的 qianwen 配置，作为默认模型
        ModelConfig qwen = new ModelConfig();
        qwen.setModelName("阿里通义千问");
        qwen.setVendor("阿里通义");
        qwen.setModelType("both");
        qwen.setModelId(qianwenConfig.getModel());
        qwen.setApiUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        qwen.setChatApiUrl(qianwenConfig.getChatApiUrl());
        qwen.setEmbeddingApiUrl(qianwenConfig.getEmbeddingApiUrl());
        qwen.setApiKey(qianwenConfig.getApiKey());
        qwen.setTimeout(qianwenConfig.getTimeout());
        qwen.setEnabled(true);
        qwen.setIsDefault(true);
        qwen.setDescription("默认聊天与嵌入模型（来自 application.yml）");
        modelConfigRepository.save(qwen);

        // DeepSeek：仅聊天；密钥从环境变量读取，无则留空供前端补全
        ModelConfig deepseek = new ModelConfig();
        deepseek.setModelName("DeepSeek");
        deepseek.setVendor("DeepSeek");
        deepseek.setModelType("chat");
        deepseek.setModelId("deepseek-chat");
        deepseek.setApiUrl("https://api.deepseek.com/v1");
        deepseek.setChatApiUrl("https://api.deepseek.com/v1/chat/completions");
        deepseek.setEmbeddingApiUrl(null);
        String dsKey = System.getenv("DEEPSEEK_API_KEY");
        deepseek.setApiKey(dsKey != null ? dsKey : "");
        deepseek.setTimeout(30000);
        deepseek.setEnabled(true);
        deepseek.setIsDefault(false);
        deepseek.setDescription("DeepSeek 聊天模型，请在前端补全 API 密钥后使用");
        modelConfigRepository.save(deepseek);

        log.info("Seeded default model configs: {} (default) and DeepSeek", qwen.getModelId());
    }
}
