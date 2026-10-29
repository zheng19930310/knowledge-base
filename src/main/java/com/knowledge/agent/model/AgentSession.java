package com.knowledge.agent.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "agent_session")
public class AgentSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String sessionId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String userQuery;

    @Column(nullable = false)
    private String mode; // "auto" or "confirm"

    @Column(nullable = false)
    private String status; // "running", "waiting_confirm", "completed", "terminated", "error"

    @Column
    private Integer totalSteps;

    /** 对话历史 JSON，用于连续对话和压缩 */
    @Column(columnDefinition = "TEXT")
    private String conversationHistory;

    /** 对话轮数 */
    @Column
    private Integer conversationRounds;

    /** 压缩后的摘要 */
    @Column(columnDefinition = "TEXT")
    private String compressedSummary;

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column
    private LocalDateTime updatedAt;
}
