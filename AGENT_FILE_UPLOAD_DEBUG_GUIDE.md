# Agent 文件上传功能调试指南

## 问题描述

用户反馈：Agent 只输出了结果，没有弹出文件选择窗口。

---

## 排查步骤

### 1. 检查前端检测逻辑

打开浏览器控制台（F12），查看是否有以下日志：

#### ✅ 正常情况（检测到标记）
```
[Agent] Detected file upload trigger (simple format)
[Agent Upload] User selected: report.pdf 512000 bytes
[Agent Upload] Starting upload: report.pdf 512000 bytes
```

####  异常情况（未检测到标记）
- 没有任何 `[Agent] Detected` 日志
- 说明前端没有检测到触发标记

### 2. 检查 Agent 输出格式

从截图看，Agent 输出的是：
```
好的，正在为您准备上传文档...

true

系统已触发文件上传流程...
```

**问题**：Agent 只输出了 "true"（纯文本），而不是完整的 XML 标签 `<TRIGGER_FILE_UPLOAD>true</TRIGGER_FILE_UPLOAD>`。

**原因**：
1. Skill 说明可能没有被正确加载到 System Prompt
2. Agent 没有理解需要输出完整格式

**解决方案**：前端现已支持两种格式（见下方修复）

### 3. 检查 Skills 是否正确加载

在浏览器控制台中执行：
```javascript
console.log('Selected skills:', getSelectedSkillsString());
```

应该输出：`document-management`

如果为空，说明没有勾选 Skill。

---

## 已实施的修复

### 修复 1: 前端支持两种触发格式

**文件**: [agent.js](file:///d:/aiwork/knowledge-base/src/main/resources/static/js/agent.js#L253-L311)

**修改内容**:
```javascript
// 检测文件上传触发标记（支持两种格式）
let shouldTriggerUpload = false;

// 格式 1: 完整 XML 标签（推荐）
if (content.includes('<TRIGGER_FILE_UPLOAD>true</TRIGGER_FILE_UPLOAD>')) {
    console.log('[Agent] Detected file upload trigger (XML format)');
    shouldTriggerUpload = true;
    content = content.replace(/<TRIGGER_FILE_UPLOAD>true<\/TRIGGER_FILE_UPLOAD>/g, '');
}
// 格式 2: 单独的 "true" 行（兼容旧格式）
else if (/^\s*true\s*$/m.test(content)) {
    console.log('[Agent] Detected file upload trigger (simple format)');
    shouldTriggerUpload = true;
    content = content.replace(/^\s*true\s*$/gm, '');
}

if (shouldTriggerUpload) {
    setTimeout(() => {
        triggerAgentFileSelect(); // 自动触发文件选择
    }, 500);
}
```

**效果**：
- ✅ 支持完整 XML 标签：`<TRIGGER_FILE_UPLOAD>true</TRIGGER_FILE_UPLOAD>`
- ✅ 支持简化格式：单独的 "true" 行
- ✅ 自动移除标记，不显示给用户

### 修复 2: 更新 Skill 说明

**文件**: [03-具体细节和参数要求.md](file:///d:/aiwork/knowledge-base/skills/document-management/03-具体细节和参数要求.md#L197-L210)

**新增内容**:
```markdown
**⚠️ 重要提醒**：
- 当需要触发文件上传时，**必须在 Final Answer 中输出完整的 XML 标签**：`<TRIGGER_FILE_UPLOAD>true</TRIGGER_FILE_UPLOAD>`
- **不能只输出 "true" 或其他简化形式**
- 前端会检测这个完整的标记并自动弹出文件选择对话框
```

**效果**：明确告诉 Agent 必须输出完整格式

### 修复 3: 重新扫描 Skills

执行命令：
```powershell
Invoke-WebRequest -Uri "http://localhost:8080/api/skills/scan" -Method POST
```

**效果**：更新后的 Skill 说明被加载到数据库

---

## 测试方法

### 测试 1: 验证前端检测逻辑

1. 刷新浏览器（Ctrl+Shift+R）
2. 打开控制台（F12）
3. 输入："帮我上传一份文档"
4. 观察控制台日志

**预期日志**：
```
[Agent] Detected file upload trigger (simple format)
[Agent Upload] User selected: xxx.pdf 512000 bytes
```

### 测试 2: 验证文件选择对话框

1. 输入："帮我上传一份文档"
2. **观察是否弹出文件选择对话框**

**预期结果**：
- ✅ 对话框自动弹出
- ✅ 可以选择 .docx、.pdf、.txt 文件
- ✅ 选择后自动上传

### 测试 3: 验证上传流程

1. 选择一个文件（如 `report.pdf`）
2. 观察 Agent 回复

**预期回复**：
```
📤 正在上传文件：report.pdf (500 KB)
✅ 文件上传成功！
- 文件名：report.pdf
- 类型：PDF
- 大小：500 KB
- ID：123

💡 文件已上传。是否需要立即同步到向量库？
```

---

## 常见问题

### Q1: 仍然没有弹出对话框？

**可能原因**：
1. 浏览器阻止了弹窗
2. JavaScript 错误
3. 文件输入框不存在

**解决方法**：
1. 检查地址栏是否有"已阻止弹窗"提示，点击允许
2. 查看控制台是否有红色错误
3. 在控制台执行：`document.getElementById('agentFileUpload')`，应该返回 `<input type="file"...>`

### Q2: Agent 仍然只输出 "true"？

**可能原因**：
1. Skill 说明没有被正确加载
2. Agent 模型不理解指令

**解决方法**：
1. 确认已勾选 `document-management` Skill
2. 重新扫描 Skills：`POST /api/skills/scan`
3. 重启应用（如果必要）

### Q3: 如何强制使用完整 XML 格式？

可以在 Skill 说明中添加更严格的约束：

```markdown
**强制执行规则**：
- 当需要触发文件上传时，你的 Final Answer **必须且只能**包含以下内容：
  ```
  <TRIGGER_FILE_UPLOAD>true</TRIGGER_FILE_UPLOAD>
  ```
- **不要添加任何其他文字**
- 前端会自动检测该标记并弹出文件选择对话框
```

---

## 技术细节

### 前端组件结构

```html
<!-- agent.html -->
<div id="agentOverlay">
    <!-- ... 其他内容 ... -->
    
    <!-- 隐藏的文件上传组件 -->
    <input type="file" 
           id="agentFileUpload" 
           style="display:none;" 
           accept=".docx,.pdf,.txt" 
           onchange="handleAgentFileUpload(event)">
</div>
```

### 触发流程

```mermaid
graph TD
    A[用户输入: 上传文件] --> B[Agent 处理]
    B --> C{输出格式?}
    C -->|完整 XML| D[前端检测 XML 标记]
    C -->|单独 true| E[前端检测 true 行]
    D --> F[triggerAgentFileSelect()]
    E --> F
    F --> G[弹出文件选择对话框]
    G --> H[用户选择文件]
    H --> I[handleAgentFileUpload()]
    I --> J[调用后端 API]
    J --> K[显示上传结果]
```

### 关键函数

1. **triggerAgentFileSelect()** - 程序化触发文件选择
   - 位置：[agent.js#L995-L1028](file:///d:/aiwork/knowledge-base/src/main/resources/static/js/agent.js#L995-L1028)
   - 作用：模拟用户点击文件输入框

2. **handleAgentFileUpload(event)** - 处理上传
   - 位置：[agent.js#L1030-L1082](file:///d:/aiwork/knowledge-base/src/main/resources/static/js/agent.js#L1030-L1082)
   - 作用：调用后端 API 并展示结果

3. **finalizeStreamingCard(type, label, content)** - 检测标记
   - 位置：[agent.js#L253-L311](file:///d:/aiwork/knowledge-base/src/main/resources/static/js/agent.js#L253-L311)
   - 作用：检测触发标记并调用 triggerAgentFileSelect()

---

## 下一步优化

1. **统一格式**：让 Agent 始终输出完整 XML 标签
2. **添加超时处理**：如果用户长时间不选择文件，显示提示
3. **支持多文件**：添加 `multiple` 属性
4. **拖拽上传**：在覆盖层中添加拖拽区域
5. **进度条**：大文件显示上传进度

---

*最后更新：2026-08-17*
