/**
 * ============================================
 * 知识库系统 - 全局工具函数
 * ============================================
 */

// API基础路径
const API_BASE = '/api';

// 生成会话ID
function generateSessionId() {
    const id = 'session_' + Date.now() + '_' + Math.random().toString(36).substr(2, 9);
    localStorage.setItem('sessionId', id);
    return id;
}

// 获取或创建会话ID
function getSessionId() {
    let sessionId = localStorage.getItem('sessionId');
    if (!sessionId) {
        sessionId = generateSessionId();
    }
    return sessionId;
}

// 格式化文件大小
function formatFileSize(bytes) {
    if (bytes < 1024) return bytes + ' B';
    if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(2) + ' KB';
    return (bytes / (1024 * 1024)).toFixed(2) + ' MB';
}

// XSS防护：清理HTML内容
function sanitizeHtml(html) {
    if (!html) return '';
    let safe = html
        .replace(/<script\b[^<]*(?:(?!<\/script>)<[^<]*)*<\/script>/gi, '')
        .replace(/on\w+\s*=\s*["'][^"']*["']/gi, '')
        .replace(/on\w+\s*=\s*\S+/gi, '')
        .replace(/javascript\s*:/gi, '')
        .replace(/<iframe\b[^>]*>.*?<\/iframe>/gi, '')
        .replace(/<object\b[^>]*>.*?<\/object>/gi, '')
        .replace(/<embed\b[^>]*/gi, '')
        .replace(/<form\b[^>]*>.*?<\/form>/gi, '')
        .replace(/style\s*=\s*["'][^"']*expression\([^"']*["']/gi, '')
        .replace(/style\s*=\s*["'][^"']*javascript\([^"']*["']/gi, '');
    return safe;
}

// 渲染HTML内容（支持富文本）
function renderHtmlContent(content) {
    if (!content) return '';
    const hasHtml = /<[a-z][\s\S]*>/i.test(content);
    if (!hasHtml) {
        return content.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/\n/g, '<br>');
    }
    return sanitizeHtml(content);
}

// 修复 LLM 生成的不标准 JSON（渐进式修复）
function repairJson(jsonStr) {
    if (!jsonStr) return jsonStr;
    let s = jsonStr.trim();
    
    // 第一轮：基础修复
    // 1. 移除末尾多余逗号: ,}  → }  和 ,]  → ]
    s = s.replace(/,\s*([\]}])/g, '$1');
    // 2. 修复中文引号
    s = s.replace(/\u201c/g, '"').replace(/\u201d/g, '"');
    s = s.replace(/\u2018/g, "'").replace(/\u2019/g, "'");
    // 3. 将单引号替换为双引号
    s = s.replace(/'/g, '"');
    // 4. 修复未加引号的键名: {key:  → {"key":
    s = s.replace(/(\{|,)\s*([a-zA-Z_][a-zA-Z0-9_]*)\s*:/g, '$1"$2":');
    
    return s;
}

// 从内容中提取图表JSON（支持新旧两种格式）
function extractChartJson(content) {
    if (!content) return null;
    
    // 优先匹配新格式: <CHART_DATA>...</CHART_DATA>
    let match = content.match(/<CHART_DATA>([\s\S]+?)<\/CHART_DATA>/);
    // 兼容旧格式: {{CHART_JSON:...}}
    if (!match) {
        match = content.match(/\{\{CHART_JSON:([\s\S]+?)\}\}/);
    }
    
    if (match) {
        const rawJson = match[1].trim();
        // 第一次尝试直接解析
        try {
            return JSON.parse(rawJson);
        } catch (e) {
            // 第二次尝试：修复后解析
            try {
                const repaired = repairJson(rawJson);
                console.log('[Chart JSON Repair] Attempting repair, original error:', e.message);
                console.log('[Chart JSON Repair] Repaired JSON:', repaired.substring(0, 200));
                return JSON.parse(repaired);
            } catch (e2) {
                console.error('[Chart JSON] Failed to parse even after repair:', e2.message);
                console.error('[Chart JSON] Raw content (first 300 chars):', rawJson.substring(0, 300));
                return null;
            }
        }
    }
    return null;
}

// 从内容中移除图表标记（支持新旧两种格式）
function removeChartJson(content) {
    if (!content) return content;
    let result = content.replace(/<CHART_DATA>[\s\S]+?<\/CHART_DATA>/g, '').trim();
    result = result.replace(/\{\{CHART_JSON:[\s\S]+?\}\}/g, '').trim();
    return result;
}

// 复制文本到剪贴板
async function copyToClipboard(text) {
    try {
        await navigator.clipboard.writeText(text);
        return true;
    } catch (err) {
        console.error('Copy failed:', err);
        return false;
    }
}

// 复制步骤内容
function copyStepContent(button) {
    const card = button.closest('.agent-step-card');
    const content = card.querySelector('.agent-step-content');
    if (content) {
        copyToClipboard(content.innerText).then(success => {
            if (success) {
                const originalText = button.textContent;
                button.textContent = '已复制';
                setTimeout(() => {
                    button.textContent = originalText;
                }, 2000);
            }
        });
    }
}

// 显示提示消息
function showToast(message, type = 'info') {
    const toast = document.createElement('div');
    toast.style.cssText = `
        position: fixed;
        top: 20px;
        right: 20px;
        padding: 12px 20px;
        border-radius: 4px;
        color: white;
        font-size: 14px;
        z-index: 10000;
        animation: slideIn 0.3s ease-in;
    `;
    
    switch(type) {
        case 'success':
            toast.style.background = '#4CAF50';
            break;
        case 'error':
            toast.style.background = '#f44336';
            break;
        case 'warning':
            toast.style.background = '#ff9800';
            break;
        default:
            toast.style.background = '#2196F3';
    }
    
    toast.textContent = message;
    document.body.appendChild(toast);
    
    setTimeout(() => {
        toast.style.animation = 'slideOut 0.3s ease-out';
        setTimeout(() => toast.remove(), 300);
    }, 3000);
}

// 添加动画样式
if (!document.getElementById('toast-styles')) {
    const style = document.createElement('style');
    style.id = 'toast-styles';
    style.textContent = `
        @keyframes slideIn {
            from { transform: translateX(400px); opacity: 0; }
            to { transform: translateX(0); opacity: 1; }
        }
        @keyframes slideOut {
            from { transform: translateX(0); opacity: 1; }
            to { transform: translateX(400px); opacity: 0; }
        }
    `;
    document.head.appendChild(style);
}

// 初始化：确保有会话ID
getSessionId();
