package com.knowledge.agent.model;

import jakarta.persistence.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "agent_step")
public class AgentStep {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String sessionId;

    @Column(nullable = false)
    private Integer stepOrder;

    @Column(nullable = false)
    private String type; // "thought", "action", "observation", "final", "error"

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column
    private String toolName;

    @Column(columnDefinition = "TEXT")
    private String toolArgs;

    @Column(columnDefinition = "TEXT")
    private String toolResult;

    @Column(nullable = false)
    private String status; // "completed", "failed", "pending_confirm"

    /** 命令执行状态: pending, executing, completed, failed, aborted */
    @Column
    private String commandStatus;

    @Column
    private Long durationMs;

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;
}
