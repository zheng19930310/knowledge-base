# 智能协作 - Skill 关联需求文档

## 1. 功能概述

在知识库项目的**智能协作（Agent）**页面中，增加 **Skill 选择与联动机制**，允许用户在对话前选择一个或多个预定义的 Skill 技能包。选中的 Skill 将被注入到 Agent 的 System Prompt 中，指导 LLM 按照特定领域的规范和步骤执行任务，从而提升回答的专业性和准确性。

## 2. 核心需求

### 2.1 UI 交互设计

#### 2.1.1 Skill 选择器位置

在智能协作页面（agent.html）的**对话输入框上方**或**左侧边栏**增加 Skill 选择区域：

- **位置选项 A**：输入框上方横向排列（适合少量 Skill）
- **位置选项 B**：左侧边栏独立面板（推荐，适合大量 Skill，不占用对话空间）

**推荐布局**：左侧边栏新增"Skill 选择"面板，位于"历史记录"面板下方或作为独立标签页。

#### 2.1.2 树状复选框组件

采用**树状结构**展示 Skill 列表，支持以下特性：

1. **分组显示**：
   - 📦 内置 Skills（built-in）
   - 📁 用户上传 Skills（user-upload）

2. **折叠/展开**：
   - 每个分组可独立折叠/展开
   - 默认展开"内置 Skills"，折叠"用户上传 Skills"

3. **复选框交互**：
   - 每个 Skill 前有 checkbox，支持多选
   - 点击 Skill 名称也可切换选中状态
   - 支持"全选/取消全选"快捷操作

4. **Skill 信息展示**：
   - Skill 名称（必填）
   - 简短描述（可选，hover 显示完整描述）
   - 版本号（可选，如 v1.0.0）
   - 启用状态标识（绿色圆点表示已启用，灰色表示已禁用）

5. **搜索过滤**：
   - 顶部提供搜索框，支持按名称或描述关键词过滤
   - 实时过滤，无需点击搜索按钮

#### 2.1.3 视觉样式

- **未选中状态**：灰色边框，白色背景
- **选中状态**：蓝色边框（#3498db），浅蓝背景（#eaf4fd）
- **Hover 效果**：边框加深，轻微阴影
- **禁用状态**：灰色半透明，不可点击

### 2.2 数据流转逻辑

#### 2.2.1 前端 → 后端

当用户发送消息时，前端将选中的 Skill 列表传递给后端：

**新对话（POST /api/agent/run）**：
```
POST /api/agent/run?question=xxx&mode=auto&skills=data-analysis,code-review
```

**继续对话（POST /api/agent/continue）**：
```
POST /api/agent/continue?sessionId=xxx&message=xxx&mode=auto&skills=data-analysis,code-review
```

**参数说明**：
- `skills`（string, optional）：逗号分隔的 Skill 名称列表，如 `data-analysis,code-review`
- 如果未选择任何 Skill，该参数为空或不传

#### 2.2.2 后端处理流程

1. **ReActEngine.execute() / executeContinue()** 接收 `skills` 参数
2. **SkillService.loadSkills(List<String> skillNames)** 从数据库加载对应 Skill 的完整内容
3. **buildSystemPromptWithSkills(String basePrompt, List<Skill> skills)** 将 Skill 内容注入到 System Prompt
4. LLM 根据增强后的 System Prompt 生成回复

#### 2.2.3 Skill 内容注入格式

在 System Prompt 末尾追加以下内容：

```markdown
## 已启用的 Skills

以下是你当前需要遵循的 Skill 规范，请严格按照这些规范执行任务：

### Skill: {skill-name} ({version})

{summary}

#### 执行步骤
{steps}

#### 技术细节
{details}

---

（重复上述结构，为每个选中的 Skill 生成一段）
```

### 2.3 Skill 联动效果

#### 2.3.1 无 Skill 选择

- Agent 使用默认的 System Prompt
- LLM 自由发挥，无特定领域约束

#### 2.3.2 选择单个 Skill

- Agent 加载该 Skill 的三级内容（功能简介、相关步骤、具体细节）
- LLM 严格按照 Skill 的步骤和参数要求执行
- 示例：选择 `data-analysis` Skill 后，LLM 会优先调用 chart-data API 并生成图表

#### 2.3.3 选择多个 Skill

- Agent 按顺序加载所有选中的 Skill
- LLM 综合多个 Skill 的规范，优先满足冲突规则中的最新 Skill
- 示例：同时选择 `data-analysis` 和 `code-review`，LLM 会在数据分析后自动进行代码审查

#### 2.3.4 Skill 冲突处理

当多个 Skill 的规则冲突时，采用以下策略：

1. **最后选中优先**：用户最后选中的 Skill 优先级最高
2. **内置优先于用户上传**：同名 Skill，内置版本优先
3. **显式声明覆盖隐式**：Skill 中明确声明"必须执行"的规则优先于建议性规则

### 2.4 状态持久化

#### 2.4.1 会话级持久化

- 用户选择的 Skill 列表保存在当前会话的 `AgentSession.selectedSkills` 字段（TEXT 类型，JSON 数组）
- 继续对话时，自动恢复上次选择的 Skill 列表
- 新建对话时，清空 Skill 选择（或保留，根据产品决策）

#### 2.4.2 用户级持久化（可选扩展）

- 将用户偏好的 Skill 列表保存到用户配置表
- 下次登录时自动恢复偏好设置

## 3. 数据库设计

### 3.1 AgentSession 实体增强

```java
@Entity
@Table(name = "agent_sessions")
public class AgentSession {
    // ... 现有字段 ...
    
    @Column(columnDefinition = "TEXT")
    private String selectedSkills;  // JSON 数组，如 ["data-analysis", "code-review"]
    
    // ... getter/setter ...
}
```

### 3.2 Skill 实体（已在 skills管理需求.md 中定义）

参考 `skills管理需求.md` 第 2.4 节。

## 4. API 接口扩展

### 4.1 启动 Agent 时传递 Skill 列表

**POST /api/agent/run**

**新增请求参数**：
- `skills` (string, optional): 逗号分隔的 Skill 名称列表

**示例**：
```
POST /api/agent/run?question=分析系统性能&mode=auto&skills=data-analysis,performance-tuning
```

### 4.2 继续对话时传递 Skill 列表

**POST /api/agent/continue**

**新增请求参数**：
- `skills` (string, optional): 逗号分隔的 Skill 名称列表（可选，如果不传则使用会话中保存的列表）

**示例**：
```
POST /api/agent/continue?sessionId=xxx&message=进一步优化&mode=auto&skills=data-analysis
```

### 4.3 获取会话的 Skill 选择

**GET /api/agent/history/{sessionId}/skills**

返回指定会话当前选中的 Skill 列表。

**响应示例**：
```json
{
  "sessionId": "xxx",
  "selectedSkills": ["data-analysis", "code-review"]
}
```

### 4.4 更新会话的 Skill 选择

**PUT /api/agent/history/{sessionId}/skills**

更新指定会话的 Skill 选择（用于中途添加/移除 Skill）。

**请求体**：
```json
{
  "selectedSkills": ["data-analysis", "new-skill"]
}
```

## 5. 前端实现要点

### 5.1 HTML 结构（agent.html）

在左侧边栏新增 Skill 选择面板：

```html
<div class="agent-sidebar-panel">
    <h3>Skill 选择</h3>
    <div class="skill-search">
        <input type="text" id="skillSearchInput" placeholder="搜索 Skill...">
    </div>
    <div class="skill-tree" id="skillTree">
        <!-- 动态生成的树状复选框 -->
    </div>
    <div class="skill-actions">
        <button onclick="selectAllSkills()">全选</button>
        <button onclick="deselectAllSkills()">取消全选</button>
    </div>
</div>
```

### 5.2 JavaScript 逻辑（agent.js）

#### 5.2.1 全局变量

```javascript
let selectedSkills = new Set();  // 当前选中的 Skill 名称集合
let allSkills = [];              // 所有可用的 Skill 列表
```

#### 5.2.2 加载 Skill 列表

```javascript
async function loadSkillList() {
    const response = await fetch(API_BASE + '/skills?enabled=true');
    const data = await response.json();
    allSkills = data.content;
    renderSkillTree(allSkills);
}
```

#### 5.2.3 渲染树状复选框

```javascript
function renderSkillTree(skills) {
    const container = document.getElementById('skillTree');
    container.innerHTML = '';
    
    // 按来源分组
    const builtIn = skills.filter(s => s.source === 'built-in');
    const userUpload = skills.filter(s => s.source === 'user-upload');
    
    // 渲染内置 Skills
    if (builtIn.length > 0) {
        const group = createSkillGroup('📦 内置 Skills', builtIn);
        container.appendChild(group);
    }
    
    // 渲染用户上传 Skills
    if (userUpload.length > 0) {
        const group = createSkillGroup('📁 用户上传 Skills', userUpload);
        container.appendChild(group);
    }
}
```

#### 5.2.4 发送消息时携带 Skill 列表

```javascript
async function sendAgentMessage() {
    const input = document.getElementById('agentInput');
    const question = input.value.trim();
    if (!question) return;
    
    const mode = document.querySelector('input[name="agentMode"]:checked').value;
    const skillsParam = Array.from(selectedSkills).join(',');
    
    input.value = '';
    appendAgentUserMessage(question);
    
    try {
        if (currentAgentSessionId) {
            // 继续对话
            const url = API_BASE + '/agent/continue?sessionId=' + currentAgentSessionId 
                      + '&message=' + encodeURIComponent(question) 
                      + '&mode=' + mode
                      + (skillsParam ? '&skills=' + skillsParam : '');
            const response = await fetch(url, { method: 'POST' });
            const data = await response.json();
            connectAgentSSEContinue(currentAgentSessionId, question);
        } else {
            // 新对话
            const url = API_BASE + '/agent/run?question=' + encodeURIComponent(question) 
                      + '&mode=' + mode
                      + (skillsParam ? '&skills=' + skillsParam : '');
            const response = await fetch(url, { method: 'POST' });
            const data = await response.json();
            currentAgentSessionId = data.sessionId;
            connectAgentSSENew(currentAgentSessionId);
        }
    } catch (error) {
        alert('启动失败: ' + error.message);
    }
}
```

## 6. 后端实现要点

### 6.1 ReActEngine 增强

修改 `execute()` 和 `executeContinue()` 方法，接收 `skills` 参数：

```java
public void execute(String sessionId, String userQuery, String mode, List<String> skillNames, SseEmitter emitter) {
    // 加载选中的 Skill
    List<Skill> skills = skillService.loadEnabledSkills(skillNames);
    
    // 构建带 Skill 的 System Prompt
    String systemPrompt = buildSystemPromptWithSkills(buildSystemPrompt(), skills);
    
    // ... 后续逻辑不变 ...
}
```

### 6.2 SkillService 实现

```java
@Service
@RequiredArgsConstructor
public class SkillService {
    private final SkillRepository skillRepository;
    
    public List<Skill> loadEnabledSkills(List<String> skillNames) {
        if (skillNames == null || skillNames.isEmpty()) {
            return Collections.emptyList();
        }
        return skillRepository.findByNameInAndEnabledTrue(skillNames);
    }
}
```

### 6.3 buildSystemPromptWithSkills 方法

```java
private String buildSystemPromptWithSkills(String basePrompt, List<Skill> skills) {
    if (skills == null || skills.isEmpty()) {
        return basePrompt;
    }
    
    StringBuilder sb = new StringBuilder(basePrompt);
    sb.append("\n\n## 已启用的 Skills\n\n");
    sb.append("以下是你当前需要遵循的 Skill 规范，请严格按照这些规范执行任务：\n\n");
    
    for (Skill skill : skills) {
        sb.append("### Skill: ").append(skill.getName()).append(" (").append(skill.getVersion()).append(")\n\n");
        sb.append(skill.getSummary()).append("\n\n");
        sb.append("#### 执行步骤\n").append(skill.getSteps()).append("\n\n");
        sb.append("#### 技术细节\n").append(skill.getDetails()).append("\n\n");
        sb.append("---\n\n");
    }
    
    return sb.toString();
}
```

## 7. 验收标准

- [ ] agent.html 左侧边栏显示 Skill 选择面板
- [ ] 树状复选框正确渲染，支持折叠/展开、多选、搜索
- [ ] 选择 Skill 后发送消息，后端能正确接收 skillNames 参数
- [ ] ReActEngine 将 Skill 内容注入到 System Prompt
- [ ] LLM 根据 Skill 规范生成回复（可通过日志验证 System Prompt 内容）
- [ ] 继续对话时，自动恢复上次选择的 Skill 列表
- [ ] 新建对话时，Skill 选择清空（或根据配置保留）

## 8. 扩展功能（后续迭代）

1. **Skill 预览**：点击 Skill 名称弹出模态框，显示完整内容
2. **Skill 推荐**：根据用户问题自动推荐相关 Skill
3. **Skill 组合模板**：预设常用的 Skill 组合（如"数据分析套餐"）
4. **Skill 执行日志**：记录每次对话使用的 Skill 及效果
5. **Skill A/B 测试**：对比不同 Skill 组合的回答质量
