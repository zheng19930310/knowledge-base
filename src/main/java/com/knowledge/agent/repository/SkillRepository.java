package com.knowledge.agent.repository;

import com.knowledge.agent.model.Skill;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Skill 数据访问接口
 */
@Repository
public interface SkillRepository extends JpaRepository<Skill, Long> {

    /**
     * 根据名称查找 Skill
     */
    Optional<Skill> findByName(String name);

    /**
     * 根据名称列表查找已启用的 Skills
     */
    List<Skill> findByNameInAndEnabledTrue(List<String> names);

    /**
     * 查找所有已启用的 Skills，按创建时间降序
     */
    List<Skill> findAllByEnabledTrueOrderByCreatedAtDesc();

    /**
     * 分页查找所有 Skills，支持搜索和过滤
     */
    Page<Skill> findAll(Pageable pageable);

    /**
     * 根据来源过滤 Skills
     */
    List<Skill> findBySourceAndEnabledTrue(String source);

    /**
     * 检查 Skill 是否存在
     */
    boolean existsByName(String name);
}
