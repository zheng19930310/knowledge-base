package com.knowledge.agent.service;

import com.knowledge.agent.model.Skill;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Skill 扫描器服务
 * 自动扫描 skills/ 目录，解析三级 MD 文件结构并同步到数据库
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SkillScanner {

    private final SkillService skillService;

    @Value("${skills.directory:skills}")
    private String skillsDirectory;

    /**
     * 扫描结果统计
     */
    public static class ScanResult {
        public int added = 0;
        public int updated = 0;
        public int removed = 0;
        public int skipped = 0;
        public List<String> errors = new ArrayList<>();

        @Override
        public String toString() {
            return String.format("ScanResult{added=%d, updated=%d, removed=%d, skipped=%d, errors=%d}",
                    added, updated, removed, skipped, errors.size());
        }
    }

    /**
     * 扫描 skills 目录并同步到数据库
     * @return 扫描结果统计
     */
    @Transactional
    public ScanResult scanSkills() {
        log.info("Starting skill scan from directory: {}", skillsDirectory);
        ScanResult result = new ScanResult();

        Path skillsPath = Paths.get(skillsDirectory).toAbsolutePath();
        if (!Files.exists(skillsPath)) {
            log.warn("Skills directory not found: {}", skillsPath);
            return result;
        }

        // 1. 清空数据库中所有 Skills（先删后插策略，确保数据最新）
        skillService.deleteAllSkills();
        log.info("Cleared all skills from database");

        // 2. 扫描文件系统，收集所有有效的 Skill
        Map<String, Skill> fileSkills = new HashMap<>();
        try {
            Files.walkFileTree(skillsPath, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    // 跳过根目录和隐藏目录
                    if (dir.equals(skillsPath) || dir.getFileName().toString().startsWith(".")) {
                        return FileVisitResult.CONTINUE;
                    }

                    // 检查是否是有效的 Skill 目录（包含三个 MD 文件）
                    Skill skill = parseSkillDirectory(dir);
                    if (skill != null) {
                        fileSkills.put(skill.getName(), skill);
                        log.debug("Found valid skill: {}", skill.getName());
                    } else {
                        result.skipped++;
                        log.debug("Skipped invalid skill directory: {}", dir.getFileName());
                    }
                    return FileVisitResult.SKIP_SUBTREE;
                }
            });
        } catch (IOException e) {
            log.error("Error scanning skills directory", e);
            result.errors.add("扫描失败: " + e.getMessage());
        }

        log.info("Found {} valid skills in filesystem", fileSkills.size());

        // 3. 存入完整三级内容（summary/steps/details），供 System Prompt 注入使用
        for (Map.Entry<String, Skill> entry : fileSkills.entrySet()) {
            Skill fileSkill = entry.getValue();
            skillService.saveSkill(fileSkill);
            result.added++;
            log.info("Inserted skill: {}", fileSkill.getName());
        }

        // 4. 生成 skills.md 参考模板
        generateSkillsMdTemplate(skillsPath);

        log.info("Skill scan completed: {}", result);
        return result;
    }

    /**
     * 解析 Skill 目录，提取三级 MD 文件内容
     * @param skillDir Skill 目录路径
     * @return Skill 对象，如果目录无效则返回 null
     */
    private Skill parseSkillDirectory(Path skillDir) {
        String skillName = skillDir.getFileName().toString();

        // 查找三个必需的 MD 文件
        Path summaryFile = skillDir.resolve("01-功能简介.md");
        Path stepsFile = skillDir.resolve("02-相关步骤.md");
        Path detailsFile = skillDir.resolve("03-具体细节和参数要求.md");

        // 检查文件是否存在
        if (!Files.exists(summaryFile) || !Files.exists(stepsFile) || !Files.exists(detailsFile)) {
            return null;
        }

        try {
            // 读取文件内容
            String summary = Files.readString(summaryFile);
            String steps = Files.readString(stepsFile);
            String details = Files.readString(detailsFile);

            log.debug("Read summary file for skill '{}', length: {}", skillName, summary.length());
            log.debug("First 100 chars of summary: {}", summary.substring(0, Math.min(100, summary.length())));

            // 从 summary 中提取元数据
            String description = extractDescription(summary);
            String version = extractVersion(summary);

            log.debug("Extracted description for skill '{}': {}", skillName, 
                description != null && !description.isEmpty() ? description.substring(0, Math.min(50, description.length())) : "EMPTY");

            // 创建 Skill 对象
            return new Skill(
                    skillName,
                    description,
                    version,
                    summary,
                    steps,
                    details,
                    "built-in",
                    true
            );
        } catch (IOException e) {
            log.error("Error reading skill files from: {}", skillDir, e);
            return null;
        }
    }

    /**
     * 从 summary 文本中提取描述（第一个 ## 标题下的内容）
     */
    private String extractDescription(String summary) {
        log.info("Extracting description from summary (length: {})", summary.length());
        log.info("First 200 chars: {}", summary.substring(0, Math.min(200, summary.length())));
        
        // 尝试匹配 ## 功能概述 标题下的内容
        Pattern pattern = Pattern.compile("##\\s*功能概述\\s*\\n([\\s\\S]*?)(?=\\n##|$)");
        Matcher matcher = pattern.matcher(summary);
        if (matcher.find()) {
            String desc = matcher.group(1).trim();
            log.info("Found description via regex: {}", desc.substring(0, Math.min(100, desc.length())));
            return desc;
        }
        
        // 备选方案：查找第一个 ## 标题后的内容
        Pattern altPattern = Pattern.compile("##\\s+\\w+\\s*\\n([\\s\\S]*?)(?=\\n##|$)");
        Matcher altMatcher = altPattern.matcher(summary);
        if (altMatcher.find()) {
            String desc = altMatcher.group(1).trim();
            log.info("Found description via alt pattern: {}", desc.substring(0, Math.min(100, desc.length())));
            return desc;
        }
        
        // 最后备选：返回整个 summary 的前 200 字符
        log.warn("Could not extract description, using fallback");
        return summary.length() > 200 ? summary.substring(0, 200) + "..." : summary;
    }

    /**
     * 从 summary 文本中提取版本号
     */
    private String extractVersion(String summary) {
        Pattern pattern = Pattern.compile("\\*\\*版本\\*\\*:\\s*([\\d.]+)");
        Matcher matcher = pattern.matcher(summary);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return "1.0.0";
    }

    /**
     * 如果文件内容有变化，则更新数据库中的 Skill
     */
    private void updateSkillIfNeeded(Skill dbSkill, Skill fileSkill) {
        boolean needUpdate = false;

        if (!Objects.equals(dbSkill.getSummary(), fileSkill.getSummary())) {
            dbSkill.setSummary(fileSkill.getSummary());
            needUpdate = true;
        }
        if (!Objects.equals(dbSkill.getSteps(), fileSkill.getSteps())) {
            dbSkill.setSteps(fileSkill.getSteps());
            needUpdate = true;
        }
        if (!Objects.equals(dbSkill.getDetails(), fileSkill.getDetails())) {
            dbSkill.setDetails(fileSkill.getDetails());
            needUpdate = true;
        }
        if (!Objects.equals(dbSkill.getDescription(), fileSkill.getDescription())) {
            dbSkill.setDescription(fileSkill.getDescription());
            needUpdate = true;
        }
        if (!Objects.equals(dbSkill.getVersion(), fileSkill.getVersion())) {
            dbSkill.setVersion(fileSkill.getVersion());
            needUpdate = true;
        }

        if (needUpdate) {
            skillService.saveSkill(dbSkill);
            log.info("Updated skill: {}", dbSkill.getName());
        }
    }

    /**
     * 生成 skills.md 参考模板文件
     * @param skillsPath skills 根目录路径
     */
    private void generateSkillsMdTemplate(Path skillsPath) {
        String template = """
                # Skills 参考模板
                
                本文档为 Skill 创建的参考指南。每个 Skill 应放置在 `skills/<skill-name>/` 目录下，并包含以下三个 Markdown 文件。
                
                ## 目录结构
                
                ```
                skills/
                ├── <skill-name>/              # Skill 名称（英文小写+连字符）
                │   ├── 01-功能简介.md          # 第一级：功能概述、适用场景、版本信息
                │   ├── 02-相关步骤.md          # 第二级：执行流程、调用顺序
                │   └── 03-具体细节和参数要求.md # 第三级：API接口、参数定义、示例
                └── skills.md                  # 本文件（自动生成）
                ```
                
                ## 文件模板
                
                ### 01-功能简介.md
                
                ```markdown
                # <Skill 名称>
                
                ## 功能概述
                
                <简短描述该 Skill 的核心功能，1-2 句话>
                
                ## 适用场景
                
                - <场景1>
                - <场景2>
                - <场景3>
                
                ## 版本信息
                
                - **版本**: 1.0.0
                - **作者**: <作者名>
                - **最后更新**: YYYY-MM-DD
                ```
                
                ### 02-相关步骤.md
                
                ```markdown
                # <Skill 名称>执行步骤
                
                ## 步骤流程
                
                ### 步骤 1: <步骤名称>
                
                <详细描述该步骤的操作>
                
                ### 步骤 2: <步骤名称>
                
                <详细描述该步骤的操作>
                
                ### 步骤 3: <步骤名称>
                
                <详细描述该步骤的操作>
                ```
                
                ### 03-具体细节和参数要求.md
                
                ```markdown
                # 具体细节和参数要求
                
                ## API/工具调用规范
                
                <列出可调用的 API 或工具，及其参数说明>
                
                ## 数据格式要求
                
                <描述输入输出数据的格式，如 JSON 结构>
                
                ## 最佳实践
                
                ### 1. <实践点1>
                
                <详细说明>
                
                ### 2. <实践点2>
                
                <详细说明>
                
                ## 错误处理
                
                <描述常见错误及处理方式>
                ```
                
                ## 命名规范
                
                - Skill 目录名：使用英文小写字母和连字符，如 `data-analysis`、`code-review`
                - 文件名：必须严格按照 `01-功能简介.md`、`02-相关步骤.md`、`03-具体细节和参数要求.md` 命名
                - 版本号：遵循语义化版本规范（MAJOR.MINOR.PATCH），如 `1.0.0`
                
                ## 示例 Skill
                
                参考 `skills/data-analysis/` 目录下的完整示例。
                
                ---
                
                *本文档由系统自动生成，最后更新时间：${timestamp}*
                """;

        Path templatePath = skillsPath.resolve("skills.md");
        try {
            String content = template.replace("${timestamp}", 
                    java.time.LocalDateTime.now().toString());
            Files.writeString(templatePath, content);
            log.info("Generated skills.md template at: {}", templatePath);
        } catch (IOException e) {
            log.error("Error generating skills.md template", e);
        }
    }
}
