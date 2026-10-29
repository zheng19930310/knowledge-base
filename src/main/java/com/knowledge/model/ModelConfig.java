package com.knowledge.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "model_config")
public class ModelConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 模型显示名称 */
    @Column(nullable = false)
    private String modelName;

    /** 厂家：阿里通义/百度文心/OpenAI/DeepSeek/其他 */
    @Column(nullable = false)
    private String vendor;

    /** 模型类型：chat/embedding/both */
    @Column(nullable = false)
    private String modelType;

    /** 模型标识（如 qwen-turbo、gpt-4o） */
    @Column(nullable = false)
    private String modelId;

    /** API 基础地址 */
    @Column
    private String apiUrl;

    /** 聊天 API 完整地址 */
    @Column
    private String chatApiUrl;

    /** Embedding API 地址 */
    @Column
    private String embeddingApiUrl;

    /** API 密钥 */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String apiKey;

    /** 是否启用 */
    @Column(nullable = false)
    private Boolean enabled = true;

    /** 是否为默认模型 */
    @Column(nullable = false)
    private Boolean isDefault = false;

    /** 最大提示词长度 */
    @Column
    private Integer maxPromptLength = 8000;

    /** 最大回复长度 */
    @Column
    private Integer maxReplyLength = 4000;

    /** 最长关联对话轮数 */
    @Column
    private Integer maxConversationLength = 10;

    /** 最长任务时间/秒 */
    @Column
    private Integer maxTaskTime = 300;

    /** 错误重试次数 */
    @Column
    private Integer errorRetryCount = 3;

    /** 请求超时/毫秒 */
    @Column
    private Integer timeout = 30000;

    /** 温度参数 */
    @Column
    private Double temperature = 0.7;

    /** 总调用次数 */
    @Column
    private Long totalCalls = 0L;

    /** 错误次数 */
    @Column
    private Long errorCount = 0L;

    /** 最后调用时间 */
    @Column
    private LocalDateTime lastCallTime;

    /** 模型描述/备注 */
    @Column(columnDefinition = "TEXT")
    private String description;

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column
    private LocalDateTime updatedAt;
}
