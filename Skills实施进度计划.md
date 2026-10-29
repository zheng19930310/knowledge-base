# Skills 管理系统 - 实施进度计划

## 项目概述

为知识库项目实现 Skills 管理系统，支持自动加载 skill 文件、前端树状选择器、与智能协作联动。本计划按 **Demo 级别** 分阶段实施，确保每步可独立验证。

---

## 阶段划分

### Phase 1: 后端数据层（预计 2-3 小时）
**目标**：建立 Skill 数据存储和基础 CRUD

#### Step 1.1: 创建 Skill 实体
- [ ] 创建 `Skill.java` 实体类
- [ ] 定义字段：id, name, description, version, summary, steps, details, source, enabled, createdAt, updatedAt
- [ ] 添加 JPA 注解和构造函数

**验收标准**：编译通过，H2 数据库自动生成 skills 表

#### Step 1.2: 创建 SkillRepository
- [ ] 创建 `SkillRepository.java` 接口
- [ ] 定义查询方法：findByName, findByNameInAndEnabledTrue, findAllByOrderByCreatedAtDesc
- [ ] 添加 @Repository 注解

**验收标准**：Repository 可注入，基本查询可用

#### Step 1.3: 创建 SkillService
- [ ] 创建 `SkillService.java` 服务类
- [ ] 实现方法：loadEnabledSkills(List<String> names), getAllSkills(), getSkillByName(String name)
- [ ] 添加 @Service 注解和依赖注入

**验收标准**：Service 层可被 Controller 调用

---

### Phase 2: Skill 扫描与解析（预计 3-4 小时）
**目标**：自动扫描 skills 文件夹，解析 MD 文件并同步到数据库

#### Step 2.1: 创建 SkillScanner Service
- [ ] 创建 `SkillScanner.java` 服务类
- [ ] 实现 scanSkills() 方法：递归遍历 skills/ 目录
- [ ] 识别有效 Skill 文件夹（包含三个 MD 文件）
- [ ] 解析 MD 文件内容（读取为字符串）
- [ ] 提取元数据（从 01-功能简介.md 提取名称、版本、描述）

**验收标准**：能正确识别并解析示例 Skill 文件夹

#### Step 2.2: 实现数据库同步逻辑
- [ ] 在 SkillScanner 中实现 syncToDatabase() 方法
- [ ] 对比文件系统与数据库，执行增删改操作
- [ ] 记录扫描日志（新增X个，更新X个，删除X个）

**验收标准**：扫描后数据库中 Skill 记录与文件系统一致

#### Step 2.3: 生成 skills.md 参考模板
- [ ] 在 scanSkills() 末尾调用 generateSkillsMdTemplate()
- [ ] 在 skills/ 根目录生成 skills.md 文件
- [ ] 包含三级文件模板和最佳实践说明

**验收标准**：skills/skills.md 文件存在且内容完整

#### Step 2.4: 创建示例 Skill
- [ ] 创建 `skills/data-analysis/` 文件夹
- [ ] 创建 `01-功能简介.md`（数据分析技能说明）
- [ ] 创建 `02-相关步骤.md`（执行流程）
- [ ] 创建 `03-具体细节和参数要求.md`（API 和参数）
- [ ] 手动触发扫描，验证数据入库

**验收标准**：data-analysis Skill 出现在数据库中

---

### Phase 3: API 接口层（预计 2-3 小时）
**目标**：提供 REST API 供前端调用

#### Step 3.1: 创建 SkillController
- [ ] 创建 `SkillController.java` 控制器
- [ ] 映射路径：@RequestMapping("/api/skills")
- [ ] 添加 @RestController 和依赖注入

**验收标准**：Controller 可被 Spring Boot 识别

#### Step 3.2: 实现 GET /api/skills
- [ ] 实现获取 Skill 列表接口
- [ ] 支持分页参数（page, size）
- [ ] 支持搜索参数（keyword）
- [ ] 支持过滤参数（source, enabled）
- [ ] 返回 Page<Skill> 结构

**验收标准**：curl 测试返回正确的 JSON 列表

#### Step 3.3: 实现 GET /api/skills/{name}
- [ ] 实现获取 Skill 详情接口
- [ ] 返回完整的 Skill 对象（含 summary, steps, details）
- [ ] 处理 Skill 不存在的异常（404）

**验收标准**：curl 测试返回指定 Skill 的完整内容

#### Step 3.4: 实现 POST /api/skills/scan
- [ ] 实现手动触发扫描接口
- [ ] 调用 SkillScanner.scanSkills()
- [ ] 返回扫描结果统计（added, updated, removed）

**验收标准**：POST 请求后数据库中 Skill 列表更新

#### Step 3.5: 实现 PUT /api/skills/{name}/enable 和 /disable
- [ ] 实现启用/禁用 Skill 接口
- [ ] 更新 enabled 字段
- [ ] 返回操作结果

**验收标准**：Skill 启用状态可切换

---

### Phase 4: ReActEngine 集成（预计 2-3 小时）
**目标**：将选中的 Skill 注入到 System Prompt

#### Step 4.1: 修改 AgentController
- [ ] 在 runAgent() 方法中接收 skills 参数
- [ ] 在 continueChat() 方法中接收 skills 参数
- [ ] 将 skills 参数传递给 ReActEngine

**验收标准**：Controller 能正确解析 skills 参数

#### Step 4.2: 修改 ReActEngine.execute()
- [ ] 增加 List<String> skillNames 参数
- [ ] 调用 SkillService.loadEnabledSkills(skillNames)
- [ ] 调用 buildSystemPromptWithSkills() 生成增强 Prompt
- [ ] 使用增强后的 Prompt 初始化 messages

**验收标准**：execute() 能接收并处理 skillNames

#### Step 4.3: 修改 ReActEngine.executeContinue()
- [ ] 同样增加 skillNames 参数
- [ ] 复用相同的 Skill 加载和 Prompt 构建逻辑

**验收标准**：继续对话时也能应用 Skill

#### Step 4.4: 实现 buildSystemPromptWithSkills()
- [ ] 在 ReActEngine 中新增私有方法
- [ ] 拼接 basePrompt + Skill 内容
- [ ] 格式：## 已启用的 Skills → ### Skill: {name} → summary/steps/details

**验收标准**：生成的 System Prompt 包含 Skill 内容（可通过日志验证）

---

### Phase 5: 前端 UI 层（预计 3-4 小时）
**目标**：实现树状复选框和交互逻辑

#### Step 5.1: 修改 agent.html 布局
- [ ] 在左侧边栏新增"Skill 选择"面板
- [ ] 添加搜索输入框
- [ ] 添加树状容器 div#skillTree
- [ ] 添加全选/取消全选按钮

**验收标准**：页面渲染出 Skill 选择区域

#### Step 5.2: 创建 skill-tree.css
- [ ] 定义 .skill-tree 容器样式
- [ ] 定义 .skill-group 分组样式
- [ ] 定义 .skill-item 单个 Skill 样式
- [ ] 定义选中/未选中/Hover 状态
- [ ] 定义折叠/展开图标

**验收标准**：静态 HTML 测试显示正确的树状结构

#### Step 5.3: 实现 loadSkillList() 函数
- [ ] 在 agent.js 中新增全局变量 selectedSkills (Set)
- [ ] 实现异步加载 Skill 列表
- [ ] 调用 GET /api/skills?enabled=true
- [ ] 存储到 allSkills 数组

**验收标准**：控制台打印出加载的 Skill 列表

#### Step 5.4: 实现 renderSkillTree() 函数
- [ ] 按 source 分组（built-in / user-upload）
- [ ] 动态生成 HTML 结构
- [ ] 绑定 checkbox 点击事件
- [ ] 更新 selectedSkills 集合

**验收标准**：页面显示可交互的树状复选框

#### Step 5.5: 实现 selectAllSkills() 和 deselectAllSkills()
- [ ] 全选：遍历所有 checkbox 设为 checked
- [ ] 取消全选：遍历所有 checkbox 设为 unchecked
- [ ] 同步更新 selectedSkills 集合

**验收标准**：按钮点击后所有选项同步变化

#### Step 5.6: 修改 sendAgentMessage() 携带 Skill 参数
- [ ] 从 selectedSkills 生成逗号分隔字符串
- [ ] 拼接到 API URL 的 skills 参数
- [ ] 新对话和继续对话都支持

**验收标准**：发送消息时 URL 包含 skills 参数

#### Step 5.7: 实现 Skill 状态持久化
- [ ] 打开覆盖层时恢复上次选择的 Skill
- [ ] 关闭覆盖层时保存当前选择到 sessionStorage
- [ ] 新建对话时清空选择（或保留，根据配置）

**验收标准**：刷新页面后 Skill 选择状态保持

---

### Phase 6: 测试与优化（预计 2-3 小时）
**目标**：端到端测试，修复 Bug，优化体验

#### Step 6.1: 创建测试 Skill
- [ ] 创建 `skills/code-review/` 示例 Skill
- [ ] 填写完整的三级 MD 文件
- [ ] 触发扫描，验证入库

**验收标准**：code-review Skill 可在前端选择

#### Step 6.2: 端到端测试流程
- [ ] 启动应用，访问 http://localhost:8080/agent.html
- [ ] 打开覆盖层，查看 Skill 选择器
- [ ] 选择 data-analysis Skill
- [ ] 发送问题："分析系统安装的程序数量"
- [ ] 观察 LLM 是否调用 chart-data API 并生成图表
- [ ] 查看浏览器控制台和后端日志，验证 Skill 内容注入

**验收标准**：LLM 回复符合 Skill 规范，生成预期图表

#### Step 6.3: 多 Skill 组合测试
- [ ] 同时选择 data-analysis 和 code-review
- [ ] 发送问题，观察 LLM 是否综合两个 Skill
- [ ] 验证 System Prompt 中包含两个 Skill 的内容

**验收标准**：多个 Skill 内容正确注入，无冲突

#### Step 6.4: Bug 修复与优化
- [ ] 修复前端 UI 显示问题
- [ ] 优化 Skill 加载性能（缓存）
- [ ] 添加错误提示（如 Skill 不存在）
- [ ] 完善日志输出

**验收标准**：无明显 Bug，用户体验流畅

---

## 时间估算

| 阶段 | 预计耗时 | 累计耗时 |
|------|---------|---------|
| Phase 1: 后端数据层 | 2-3h | 2-3h |
| Phase 2: Skill 扫描与解析 | 3-4h | 5-7h |
| Phase 3: API 接口层 | 2-3h | 7-10h |
| Phase 4: ReActEngine 集成 | 2-3h | 9-13h |
| Phase 5: 前端 UI 层 | 3-4h | 12-17h |
| Phase 6: 测试与优化 | 2-3h | 14-20h |
| **总计** | **14-20 小时** | - |

---

## 风险与应对

### 风险 1: MD 文件解析复杂
**应对**：初期仅读取为纯文本字符串，不做结构化解析；后续迭代再优化

### 风险 2: 前端树状组件实现困难
**应对**：使用简单的嵌套 div + checkbox，不引入第三方库；CSS 实现折叠效果

### 风险 3: Skill 内容注入导致 Prompt 过长
**应对**：限制最多选择 3 个 Skill；对 Skill 内容进行摘要压缩

### 风险 4: LLM 不遵循 Skill 规范
**应对**：在 System Prompt 中强化指令（"必须严格遵守"）；提供示例引导

---

## Demo 范围界定

**本期实现（Demo）**：
- ✅ 自动扫描内置 skills/ 目录
- ✅ 解析三级 MD 文件结构
- ✅ 基础 CRUD API
- ✅ 前端树状复选框（支持多选）
- ✅ Skill 内容注入到 System Prompt
- ✅ 1-2 个示例 Skill（data-analysis, code-review）

**下期扩展（非本期）**：
- ❌ 用户上传 Skill 目录扫描
- ❌ Skill 版本管理
- ❌ Skill 依赖关系
-  Skill 推荐算法
- ❌ Skill 执行日志
- ❌ Skill A/B 测试

---

## 下一步行动

立即开始 **Phase 1, Step 1.1**：创建 Skill 实体类
