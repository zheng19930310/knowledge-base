package com.knowledge.agent.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

/**
 * Skill 技能实体
 * 存储从 skills/ 目录扫描的预定义能力模块
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "skill")
public class Skill {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Skill 名称（唯一标识），如 "data-analysis"
     */
    @Column(nullable = false, unique = true)
    private String name;

    /**
     * Skill 描述（简短说明）
     */
    @Column(columnDefinition = "TEXT")
    private String description;

    /**
     * 版本号，如 "1.0.0"
     */
    @Column(length = 20)
    private String version;

    /**
     * 功能简介（从 01-功能简介.md 提取）
     */
    @Column(columnDefinition = "TEXT")
    private String summary;

    /**
     * 执行步骤（从 02-相关步骤.md 提取）
     */
    @Column(columnDefinition = "TEXT")
    private String steps;

    /**
     * 具体细节和参数要求（从 03-具体细节和参数要求.md 提取）
     */
    @Column(columnDefinition = "TEXT")
    private String details;

    /**
     * 来源：built-in（内置）, user-upload（用户上传）
     */
    @Column(nullable = false, length = 20)
    private String source;

    /**
     * 是否启用
     */
    @Column(nullable = false)
    private Boolean enabled;

    /**
     * 创建时间
     */
    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;

    /**
     * 更新时间
     */
    @UpdateTimestamp
    @Column
    private LocalDateTime updatedAt;

    /**
     * 构造函数（不含 id）
     */
    public Skill(String name, String description, String version, String summary, 
                 String steps, String details, String source, Boolean enabled) {
        this.name = name;
        this.description = description;
        this.version = version;
        this.summary = summary;
        this.steps = steps;
        this.details = details;
        this.source = source;
        this.enabled = enabled != null ? enabled : true;
    }
}
