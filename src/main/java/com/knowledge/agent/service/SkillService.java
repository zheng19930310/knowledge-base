package com.knowledge.agent.service;

import com.knowledge.agent.model.Skill;
import com.knowledge.agent.repository.SkillRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Skill 业务逻辑服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SkillService {

    private final SkillRepository skillRepository;

    /**
     * 根据名称列表加载已启用的 Skills
     * @param names Skill 名称列表
     * @return 已启用的 Skill 列表
     */
    public List<Skill> loadEnabledSkills(List<String> names) {
        if (names == null || names.isEmpty()) {
            return List.of();
        }
        List<Skill> skills = skillRepository.findByNameInAndEnabledTrue(names);
        log.info("Loaded {} enabled skills: {}", skills.size(), names);
        return skills;
    }

    /**
     * 获取所有 Skills（分页）
     * @param page 页码（从0开始）
     * @param size 每页大小
     * @return 分页结果
     */
    public Page<Skill> getAllSkills(int page, int size) {
        PageRequest pageRequest = PageRequest.of(page, size);
        return skillRepository.findAll(pageRequest);
    }

    /**
     * 获取所有已启用的 Skills
     * @return Skill 列表
     */
    public List<Skill> getAllEnabledSkills() {
        return skillRepository.findAllByEnabledTrueOrderByCreatedAtDesc();
    }

    /**
     * 根据名称获取 Skill 详情
     * @param name Skill 名称
     * @return Optional<Skill>
     */
    public Optional<Skill> getSkillByName(String name) {
        return skillRepository.findByName(name);
    }

    /**
     * 保存或更新 Skill
     * @param skill Skill 对象
     * @return 保存后的 Skill
     */
    @Transactional
    public Skill saveSkill(Skill skill) {
        log.info("Saving skill: {}", skill.getName());
        return skillRepository.save(skill);
    }

    /**
     * 批量保存 Skills
     * @param skills Skill 列表
     * @return 保存后的 Skill 列表
     */
    @Transactional
    public List<Skill> saveAllSkills(List<Skill> skills) {
        log.info("Saving {} skills", skills.size());
        return skillRepository.saveAll(skills);
    }

    /**
     * 删除 Skill
     * @param name Skill 名称
     */
    @Transactional
    public void deleteSkillByName(String name) {
        Optional<Skill> skill = skillRepository.findByName(name);
        if (skill.isPresent()) {
            skillRepository.delete(skill.get());
            log.info("Deleted skill: {}", name);
        } else {
            log.warn("Skill not found for deletion: {}", name);
        }
    }

    /**
     * 删除所有 Skills
     */
    @Transactional
    public void deleteAllSkills() {
        skillRepository.deleteAllInBatch();
        skillRepository.flush();
        log.info("Deleted all skills");
    }

    /**
     * 启用/禁用 Skill
     * @param name Skill 名称
     * @param enabled 是否启用
     */
    @Transactional
    public void updateSkillEnabled(String name, boolean enabled) {
        Optional<Skill> skill = skillRepository.findByName(name);
        if (skill.isPresent()) {
            skill.get().setEnabled(enabled);
            skillRepository.save(skill.get());
            log.info("Skill {} {}", name, enabled ? "enabled" : "disabled");
        } else {
            log.warn("Skill not found for enable/disable: {}", name);
        }
    }

    /**
     * 检查 Skill 是否存在
     * @param name Skill 名称
     * @return 是否存在
     */
    public boolean existsByName(String name) {
        return skillRepository.existsByName(name);
    }

    /**
     * 根据来源获取 Skills
     * @param source 来源（built-in 或 user-upload）
     * @return Skill 列表
     */
    public List<Skill> getSkillsBySource(String source) {
        return skillRepository.findBySourceAndEnabledTrue(source);
    }
}
