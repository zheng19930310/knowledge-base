package com.knowledge.controller;

import com.knowledge.agent.model.Skill;
import com.knowledge.agent.service.SkillScanner;
import com.knowledge.agent.service.SkillService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Skill 管理 REST API 控制器
 */
@Slf4j
@RestController
@RequestMapping("/api/skills")
@RequiredArgsConstructor
public class SkillController {

    private final SkillService skillService;
    private final SkillScanner skillScanner;

    /**
     * 获取所有 Skills（分页）
     * GET /api/skills?page=0&size=20&keyword=data&source=built-in&enabled=true
     */
    @GetMapping
    public ResponseEntity<Map<String, Object>> getAllSkills(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) Boolean enabled) {

        Page<Skill> skillPage = skillService.getAllSkills(page, size);

        // TODO: 添加 keyword、source、enabled 过滤逻辑（简化版暂不实现）

        Map<String, Object> result = new HashMap<>();
        result.put("content", skillPage.getContent());
        result.put("totalElements", skillPage.getTotalElements());
        result.put("totalPages", skillPage.getTotalPages());
        result.put("currentPage", skillPage.getNumber());
        result.put("pageSize", skillPage.getSize());

        return ResponseEntity.ok(result);
    }

    /**
     * 获取所有已启用的 Skills（不分页，用于前端选择器）
     * GET /api/skills/enabled
     */
    @GetMapping("/enabled")
    public ResponseEntity<List<Skill>> getEnabledSkills() {
        List<Skill> skills = skillService.getAllEnabledSkills();
        return ResponseEntity.ok(skills);
    }

    /**
     * 根据名称获取 Skill 详情
     * GET /api/skills/{name}
     */
    @GetMapping("/{name}")
    public ResponseEntity<Map<String, Object>> getSkillByName(@PathVariable String name) {
        Optional<Skill> skillOpt = skillService.getSkillByName(name);

        if (skillOpt.isEmpty()) {
            Map<String, Object> error = new HashMap<>();
            error.put("error", "Skill not found: " + name);
            return ResponseEntity.notFound().build();
        }

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("skill", skillOpt.get());

        return ResponseEntity.ok(result);
    }

    /**
     * 手动触发扫描
     * POST /api/skills/scan
     */
    @PostMapping("/scan")
    public ResponseEntity<Map<String, Object>> scanSkills() {
        log.info("Manual skill scan triggered");
        SkillScanner.ScanResult result = skillScanner.scanSkills();

        Map<String, Object> response = new HashMap<>();
        response.put("success", true);
        response.put("result", Map.of(
                "added", result.added,
                "updated", result.updated,
                "removed", result.removed,
                "skipped", result.skipped,
                "errors", result.errors
        ));

        return ResponseEntity.ok(response);
    }

    /**
     * 启用 Skill
     * PUT /api/skills/{name}/enable
     */
    @PutMapping("/{name}/enable")
    public ResponseEntity<Map<String, Object>> enableSkill(@PathVariable String name) {
        skillService.updateSkillEnabled(name, true);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "Skill enabled: " + name);

        return ResponseEntity.ok(result);
    }

    /**
     * 禁用 Skill
     * PUT /api/skills/{name}/disable
     */
    @PutMapping("/{name}/disable")
    public ResponseEntity<Map<String, Object>> disableSkill(@PathVariable String name) {
        skillService.updateSkillEnabled(name, false);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "Skill disabled: " + name);

        return ResponseEntity.ok(result);
    }

    /**
     * 删除 Skill
     * DELETE /api/skills/{name}
     */
    @DeleteMapping("/{name}")
    public ResponseEntity<Map<String, Object>> deleteSkill(@PathVariable String name) {
        skillService.deleteSkillByName(name);

        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("message", "Skill deleted: " + name);

        return ResponseEntity.ok(result);
    }
}
