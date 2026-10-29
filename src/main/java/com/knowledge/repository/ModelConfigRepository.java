package com.knowledge.repository;

import com.knowledge.model.ModelConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ModelConfigRepository extends JpaRepository<ModelConfig, Long> {

    List<ModelConfig> findAllByOrderByCreatedAtDesc();

    List<ModelConfig> findByEnabledTrue();

    Optional<ModelConfig> findByIsDefaultTrue();

    List<ModelConfig> findByVendor(String vendor);

    /** 按模型标识查找已启用配置 */
    Optional<ModelConfig> findFirstByModelIdAndEnabledTrue(String modelId);

    /** 已启用且具备聊天能力的模型（chat/both） */
    @Query("select m from ModelConfig m where m.enabled = true and m.modelType in ('chat','both') order by m.isDefault desc, m.createdAt desc")
    List<ModelConfig> findChatCapableEnabled();

    /** 已启用且配置了 embedding 地址的模型（embedding/both） */
    @Query("select m from ModelConfig m where m.enabled = true and m.modelType in ('embedding','both') " +
           "and m.embeddingApiUrl is not null and m.embeddingApiUrl <> '' order by m.isDefault desc, m.createdAt desc")
    List<ModelConfig> findEmbeddingCapableEnabled();
}
