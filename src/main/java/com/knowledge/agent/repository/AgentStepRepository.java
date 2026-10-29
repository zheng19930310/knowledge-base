package com.knowledge.agent.repository;

import com.knowledge.agent.model.AgentStep;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AgentStepRepository extends JpaRepository<AgentStep, Long> {
    List<AgentStep> findBySessionIdOrderByStepOrderAsc(String sessionId);
}
