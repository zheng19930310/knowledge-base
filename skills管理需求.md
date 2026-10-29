# Skills 管理需求文档

## 1. 功能概述

为知识库项目的智能协作（Agent）功能增加 **Skills 管理系统**，支持自动加载、管理和应用 Skill 技能包。Skill 是预定义的专家能力模块，包含功能说明、执行步骤和参数规范，可被 Agent 在对话中调用以增强特定领域的处理能力。

## 2. 核心需求

### 2.1 Skill 文件结构

Skill 文件采用 **Markdown (.md)** 格式，存储在 `skills/` 目录下，采用三级文件夹结构：

```
skills/
├── <skill-name>/              # Skill 名称（英文小写+连字符）
│   ├── 01-功能简介.md          # 第一级：功能概述、适用场景
│   ├── 02-相关步骤.md          # 第二级：执行流程、调用顺序
│   └── 03-具体细节和参数要求.md # 第三级：API接口、参数定义、示例
└── skills.md                  # 自动生成：Skill 参考模板
```

**三级文件内容规范**：

#### 01-功能简介.md
- Skill 名称和版本
- 功能描述（100-200字）
- 适用场景列表
- 依赖条件（如需联网、需特定工具等）

#### 02-相关步骤.md
- 执行流程图或步骤列表
- 前置条件检查
- 核心处理逻辑
- 后置处理（结果整理、错误处理）

#### 03-具体细节和参数要求.md
- API 接口定义（如有）
- 输入参数表（名称、类型、必填、说明）
- 输出格式规范
- 示例代码/调用示例
- 注意事项和边界条件

### 2.2 自动加载机制

系统启动时自动扫描以下路径的 skills 文件夹：

1. **项目内置 Skills**：`{project-root}/skills/`
2. **用户上传 Skills**：`{user-upload-dir}/skills/`（相对磁盘路径，可配置）

**扫描规则**：
- 递归遍历所有子目录
- 识别包含 `01-功能简介.md`、`02-相关步骤.md`、`03-具体细节和参数要求.md` 的文件夹为有效 Skill
- 解析 MD 文件内容，提取元数据（名称、描述、版本等）
- 将 Skill 信息持久化到数据库（H2）

### 2.3 skills.md 参考模板生成

在 `skills/` 根目录下自动生成 `skills.md` 文件，作为后续 Skill 创建的参考模板，内容包括：

```markdown
# Skill 开发指南

## 快速开始

1. 在 `skills/` 目录下创建新文件夹，命名格式：`<skill-name>`（英文小写+连字符）
2. 在新文件夹中创建以下三个文件：
   - `01-功能简介.md`
   - `02-相关步骤.md`
   - `03-具体细节和参数要求.md`

## 文件模板

### 01-功能简介.md 模板

```markdown
# {Skill名称}

## 版本
v1.0.0

## 功能描述
{简要描述Skill的核心功能，100-200字}

## 适用场景
- 场景1
- 场景2

## 依赖条件
- 条件1
- 条件2
```

### 02-相关步骤.md 模板

```markdown
# {Skill名称} - 执行步骤

## 前置条件
- 条件1
- 条件2

## 执行流程
1. 步骤1
2. 步骤2
3. 步骤3

## 后置处理
- 结果整理
- 错误处理
```

### 03-具体细节和参数要求.md 模板

```markdown
# {Skill名称} - 技术细节

## API接口（如有）
- 接口1: `{method} {url}`

## 输入参数

| 参数名 | 类型 | 必填 | 说明 |
|--------|------|------|------|
| param1 | string | 是 | 参数说明 |

## 输出格式
{JSON/文本格式说明}

## 示例
{调用示例代码}

## 注意事项
- 注意1
- 注意2
```

## 最佳实践

1. **命名规范**：Skill 文件夹名使用英文小写+连字符，如 `data-analysis`
2. **版本管理**：在 `01-功能简介.md` 中明确标注版本号
3. **示例完整**：在 `03-具体细节和参数要求.md` 中提供完整的调用示例
4. **依赖声明**：明确列出所有外部依赖（API、工具、库等）
```

### 2.4 Skill 数据存储

使用 H2 数据库存储 Skill 元数据，新增 `Skill` 实体：

```java
@Entity
@Table(name = "skills")
public class Skill {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    
    @Column(nullable = false, unique = true)
    private String name;           // Skill名称（文件夹名）
    
    @Column(length = 500)
    private String description;    // 功能描述
    
    @Column(length = 50)
    private String version;        // 版本号
    
    @Column(columnDefinition = "TEXT")
    private String summary;        // 01-功能简介.md 完整内容
    
    @Column(columnDefinition = "TEXT")
    private String steps;          // 02-相关步骤.md 完整内容
    
    @Column(columnDefinition = "TEXT")
    private String details;        // 03-具体细节和参数要求.md 完整内容
    
    @Column(nullable = false)
    private String source;         // 来源：built-in（内置）或 user-upload（用户上传）
    
    @Column(nullable = false)
    private Boolean enabled;       // 是否启用
    
    @Column(nullable = false)
    private LocalDateTime createdAt;
    
    @Column(nullable = false)
    private LocalDateTime updatedAt;
}
```

## 3. API 接口设计

### 3.1 获取 Skill 列表

**GET /api/skills**

返回所有已加载的 Skill 列表（支持分页、搜索、过滤）。

**请求参数**：
- `page` (int, optional): 页码，默认 1
- `size` (int, optional): 每页数量，默认 20
- `keyword` (string, optional): 搜索关键词（匹配名称或描述）
- `source` (string, optional): 过滤来源（built-in / user-upload）
- `enabled` (boolean, optional): 过滤启用状态

**响应示例**：
```json
{
  "content": [
    {
      "id": 1,
      "name": "data-analysis",
      "description": "数据分析与可视化技能",
      "version": "v1.0.0",
      "source": "built-in",
      "enabled": true,
      "createdAt": "2026-08-17T22:00:00"
    }
  ],
  "totalElements": 1,
  "totalPages": 1,
  "currentPage": 1
}
```

### 3.2 获取 Skill 详情

**GET /api/skills/{name}**

返回指定 Skill 的完整内容（包括三级 MD 文件内容）。

**路径参数**：
- `name` (string): Skill 名称

**响应示例**：
```json
{
  "id": 1,
  "name": "data-analysis",
  "description": "数据分析与可视化技能",
  "version": "v1.0.0",
  "summary": "...",
  "steps": "...",
  "details": "...",
  "source": "built-in",
  "enabled": true,
  "createdAt": "2026-08-17T22:00:00",
  "updatedAt": "2026-08-17T22:00:00"
}
```

### 3.3 重新扫描 Skills

**POST /api/skills/scan**

触发手动重新扫描 skills 文件夹，更新数据库中的 Skill 列表。

**响应示例**：
```json
{
  "success": true,
  "message": "扫描完成，发现 5 个 Skill",
  "added": 2,
  "updated": 1,
  "removed": 0
}
```

### 3.4 启用/禁用 Skill

**PUT /api/skills/{name}/enable**  
**PUT /api/skills/{name}/disable**

控制 Skill 的启用状态。

## 4. 前端交互设计

### 4.1 Skill 选择器 UI

在智能协作页面（agent.html）的对话输入框前增加 **树状复选框组件**：

- 显示所有已启用的 Skill 列表
- 支持多选（checkbox）
- 支持折叠/展开（按来源分组：内置 Skills / 用户上传 Skills）
- 显示 Skill 名称和简短描述
- 默认不选中任何 Skill

### 4.2 Skill 应用逻辑

当用户选择 Skill 后发送消息时：

1. 前端将选中的 Skill 名称列表传递给后端（通过 POST /api/agent/run 或 /api/agent/continue 的参数）
2. 后端 ReActEngine 加载对应 Skill 的内容（从数据库读取三级 MD 文件）
3. 将 Skill 内容注入到 System Prompt 中，指导 LLM 按照 Skill 规范执行
4. LLM 根据 Skill 的步骤和参数要求生成回复或调用工具

## 5. 技术实现要点

### 5.1 后端

- **SkillScanner Service**：负责扫描文件夹、解析 MD 文件、同步数据库
- **SkillRepository**：JPA Repository，提供 CRUD 操作
- **SkillService**：业务逻辑层，封装 Skill 加载、查询、启用/禁用等操作
- **ReActEngine 增强**：在 `buildSystemPrompt()` 中动态注入选中的 Skill 内容

### 5.2 前端

- **Tree Checkbox Component**：纯 JS/CSS 实现的树状复选框，无需额外依赖
- **Skill Selection State**：全局变量保存当前选中的 Skill 列表
- **API Integration**：调用 /api/skills 获取列表，传递 skillNames 参数到 Agent 接口

## 6. 扩展点

1. **Skill 版本管理**：支持同一 Skill 的多版本并存
2. **Skill 依赖关系**：Skill 之间可声明依赖（如 Skill A 依赖 Skill B）
3. **Skill 市场**：支持从远程仓库下载第三方 Skill
4. **Skill 测试框架**：提供 Skill 单元测试和集成测试工具

## 7. 验收标准

- [ ] 系统启动时自动扫描 `skills/` 目录并加载所有有效 Skill
- [ ] 自动生成 `skills.md` 参考模板
- [ ] GET /api/skills 接口返回正确的 Skill 列表
- [ ] GET /api/skills/{name} 接口返回完整的 Skill 内容
- [ ] 前端 agent.html 显示树状复选框，支持多选
- [ ] 选择 Skill 后发送消息，LLM 能正确应用 Skill 规范
- [ ] 支持用户上传第三方 Skill（放置到配置的目录即可自动识别）
