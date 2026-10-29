# Agent 文件上传功能测试指南

## 功能概述

当用户在智能协助对话中要求上传文件时，Agent 会自动触发前端文件选择对话框，用户选择文件后自动上传到后台。

---

## 测试步骤

### 1. 打开智能协助页面

- 访问：http://localhost:8080/agent.html
- 或点击左侧菜单的"智能协助"

### 2. 新建对话

- 点击"+ 新建对话"按钮
- 在 Skills 选择器中勾选 `document-management`（文档管理）

### 3. 测试场景 A：直接说"上传文件"

**操作**：
1. 在输入框中输入："帮我上传一份文档" 或 "上传文件"
2. 点击"发送"

**预期结果**：
1. Agent 回复中包含 `<TRIGGER_FILE_UPLOAD>true</TRIGGER_FILE_UPLOAD>` 标记（该标记会被前端检测并隐藏）
2. **系统自动弹出文件选择对话框**
3. 选择一个 PDF/DOCX/TXT 文件
4. 对话框关闭后，Agent 显示：
   ```
   📤 正在上传文件：xxx.pdf (500 KB)
   ✅ 文件上传成功！
   - 文件名：xxx.pdf
   - 类型：PDF
   - 大小：500 KB
   - ID：123
   
   💡 文件已上传。是否需要立即同步到向量库？
   ```
5. 如果用户回复"是"或"同步"，Agent 会自动调用同步 API

### 4. 测试场景 B：提供本地文件路径

**操作**：
1. 在输入框中输入："上传 C:\Users\name\Documents\report.pdf"
2. 点击"发送"

**预期结果**：
1. Agent 回复：
   ```
   由于安全限制，我无法直接访问您的本地文件系统。请按照以下步骤操作：
   
   1. 我说"好的，正在准备上传..."
   2. 系统会自动弹出文件选择对话框
   3. 请您选择 C:\Users\name\Documents\report.pdf 文件
   4. 选择后会自动上传并显示结果
   ```
2. **系统自动弹出文件选择对话框**
3. 后续流程同场景 A

### 5. 测试场景 C：取消文件选择

**操作**：
1. 输入"上传文件"
2. 文件选择对话框弹出后，点击"取消"或按 ESC

**预期结果**：
1. 对话框关闭
2. Agent 不显示任何错误（因为用户主动取消）
3. 可以重新输入"上传文件"再次尝试

### 6. 测试场景 D：上传后查看列表

**操作**：
1. 完成文件上传
2. 输入"有哪些文档？"或"列出所有文件"

**预期结果**：
1. Agent 显示文档列表，包含刚上传的文件
2. 格式类似：
   ```
    **当前文档列表**（共 3 个）
   
   - **report.pdf** (PDF, 500 KB) -  未同步
   - **manual.docx** (DOCX, 1.2 MB) - ✅ 已同步
   - **guide.txt** (TXT, 50 KB) - ✅ 已同步
   ```

---

## 技术实现细节

### 前端组件

#### 1. 隐藏的文件输入框
```html
<input type="file" id="agentFileUpload" style="display:none;" accept=".docx,.pdf,.txt" onchange="handleAgentFileUpload(event)">
```
- 位置：[agent.html](file:///d:/aiwork/knowledge-base/src/main/resources/static/agent.html#L87)
- 作用：供 Agent 触发文件选择

#### 2. 触发函数
```javascript
function triggerAgentFileSelect() {
    return new Promise((resolve) => {
        const fileInput = document.getElementById('agentFileUpload');
        fileInput.value = ''; // 重置，允许重复选择同一文件
        
        const handleChange = (event) => {
            const file = event.target.files[0];
            fileInput.removeEventListener('change', handleChange);
            resolve(file ? file.name : null);
        };
        
        fileInput.addEventListener('change', handleChange);
        fileInput.click(); // 触发点击
    });
}
```
- 位置：[agent.js](file:///d:/aiwork/knowledge-base/src/main/resources/static/js/agent.js#L995-L1028)
- 作用：程序化触发文件选择对话框

#### 3. 上传处理函数
```javascript
async function handleAgentFileUpload(event) {
    const file = event.target.files[0];
    if (!file) return;
    
    // 显示上传提示
    appendAgentStep({ type: 'action', content: `📤 正在上传文件：${file.name}` });
    
    // 调用后端 API
    const formData = new FormData();
    formData.append('file', file);
    const response = await fetch('/api/documents/upload', { method: 'POST', body: formData });
    
    // 显示结果
    const result = await response.json();
    if (result.success) {
        appendAgentStep({ type: 'observation', content: `✅ 文件上传成功！...` });
        loadDocumentsFromAgent(); // 刷新列表
    }
}
```
- 位置：[agent.js](file:///d:/aiwork/knowledge-base/src/main/resources/static/js/agent.js#L1030-L1082)
- 作用：处理文件上传并展示结果

#### 4. 标记检测逻辑
```javascript
function finalizeStreamingCard(type, label, content) {
    if (type === 'final') {
        // 检测文件上传触发标记
        if (content.includes('<TRIGGER_FILE_UPLOAD>true</TRIGGER_FILE_UPLOAD>')) {
            console.log('[Agent] Detected file upload trigger');
            content = content.replace(/<TRIGGER_FILE_UPLOAD>true<\/TRIGGER_FILE_UPLOAD>/g, '');
            setTimeout(() => {
                triggerAgentFileSelect(); // 自动触发
            }, 500);
        }
        // ... 其他处理
    }
}
```
- 位置：[agent.js](file:///d:/aiwork/knowledge-base/src/main/resources/static/js/agent.js#L253-L299)
- 作用：检测 Agent 输出中的特殊标记并触发文件选择

### 后端 API

#### 文档上传接口
- **端点**: `POST /api/documents/upload`
- **参数**: FormData（file 字段）
- **响应**: 
  ```json
  {
    "success": true,
    "data": {
      "id": 123,
      "originalFileName": "report.pdf",
      "fileType": "PDF",
      "fileSize": 512000,
      "uploadTime": "2026-08-17T23:30:00"
    }
  }
  ```

#### 文档列表接口
- **端点**: `GET /api/documents`
- **响应**: 文档数组

---

## Skill 配置

### document-management Skill

**关键说明**（在 [02-相关步骤.md](file:///d:/aiwork/knowledge-base/skills/document-management/02-相关步骤.md) 中）：

> **重要**: Agent **不能直接访问本地文件系统**，必须通过前端文件选择对话框让用户选择文件
> 
> 当用户说"上传文件"但未提供具体路径时，Agent 应该：
> 1. 在 Final Answer 中输出特殊标记：`<TRIGGER_FILE_UPLOAD>true</TRIGGER_FILE_UPLOAD>`
> 2. 前端检测到该标记后，自动弹出文件选择对话框
> 3. 用户选择文件后，前端自动调用 `handleAgentFileUpload()` 函数上传
> 4. 上传完成后，前端自动展示结果并询问是否同步

---

## 常见问题

### Q1: 文件选择对话框没有弹出？

**可能原因**：
1. Agent 没有输出 `<TRIGGER_FILE_UPLOAD>true</TRIGGER_FILE_UPLOAD>` 标记
2. 浏览器阻止了弹窗（检查地址栏是否有拦截提示）
3. JavaScript 错误（打开 F12 控制台查看）

**解决方法**：
1. 确认选择了 `document-management` Skill
2. 检查浏览器控制台是否有错误
3. 手动刷新页面重试

### Q2: 上传后看不到文件？

**可能原因**：
1. 上传失败（检查控制台错误）
2. 列表未刷新

**解决方法**：
1. 输入"有哪些文档？"手动刷新列表
2. 检查后端日志确认上传是否成功

### Q3: 如何上传多个文件？

**当前限制**：一次只能选择一个文件

**变通方法**：
1. 上传第一个文件
2. 等待上传完成
3. 再次输入"上传文件"
4. 选择第二个文件
5. 重复以上步骤

---

## 安全考虑

### 为什么不让 Agent 直接访问文件系统？

1. **浏览器沙箱限制**：Web 应用无法直接访问用户本地文件系统
2. **安全性**：防止恶意脚本读取敏感文件
3. **用户体验**：用户需要明确知道哪些文件被上传

### 解决方案的优势

✅ **用户可控**：用户明确选择要上传的文件  
✅ **安全可靠**：符合浏览器安全模型  
✅ **体验流畅**：自动触发，无需手动点击上传按钮  
✅ **反馈清晰**：上传过程和结果都有明确提示  

---

## 下一步优化建议

1. **支持多文件选择**：添加 `multiple` 属性到 file input
2. **拖拽上传**：在覆盖层中添加拖拽区域
3. **进度条**：对于大文件显示上传进度
4. **文件预览**：上传前显示文件缩略图（图片）或名称列表
5. **批量同步**：上传多个文件后一键同步所有

---

## 相关文件清单

- [agent.html](file:///d:/aiwork/knowledge-base/src/main/resources/static/agent.html#L87) - 隐藏的文件输入框
- [agent.js](file:///d:/aiwork/knowledge-base/src/main/resources/static/js/agent.js#L995-L1138) - 触发和上传逻辑
- [02-相关步骤.md](file:///d:/aiwork/knowledge-base/skills/document-management/02-相关步骤.md) - Skill 说明
- [使用示例.md](file:///d:/aiwork/knowledge-base/skills/document-management/使用示例.md) - 使用场景

---

*最后更新：2026-08-17*
