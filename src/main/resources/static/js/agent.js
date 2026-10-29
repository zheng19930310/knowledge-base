/**
 * ============================================
 * 知识库系统 - 智能协作页面模块
 * ============================================
 * 功能：Agent推理、ECharts图表渲染、HTML富文本支持
 */

// ========== 全局变量 ==========
let currentAgentSessionId = null;
let agentEventSource = null;
let streamingCard = null;
let streamingContent = '';
let agentConversationRounds = 0;
let pendingChartConfig = null; // SSE chart事件中的图表配置

// Skill 相关变量
let allSkills = []; // 所有可用的 Skills
let selectedSkills = new Set(); // 已选中的 Skill 名称集合

// ========== Agent覆盖层管理 ==========

// 新建对话 - 打开覆盖层
function openNewAgentChat() {
    currentAgentSessionId = null;
    agentConversationRounds = 0;
    document.getElementById('agentSteps').innerHTML = '<p style="color:#aaa;text-align:center;padding:40px;">输入问题后点击“发送”，Agent 将逐步展示推理和执行过程</p>';
    document.getElementById('agentChatTitle').textContent = '智能协助对话';
    document.getElementById('agentRoundInfo').textContent = '';
    document.getElementById('agentInput').value = '';
    document.getElementById('agentOverlay').style.display = 'block';
    
    // 加载 Skill 列表
    loadSkillList();
    // 加载模型列表
    loadAgentModelList();
    
    setTimeout(() => document.getElementById('agentInput').focus(), 100);
}

// 关闭覆盖层
function closeAgentOverlay() {
    if (agentEventSource) {
        agentEventSource.close();
        agentEventSource = null;
    }
    document.getElementById('agentOverlay').style.display = 'none';
    loadAgentHistory();
}

// ========== Agent核心功能 ==========

// 发送消息（支持连续对话）
async function sendAgentMessage() {
    console.log('[Agent] sendAgentMessage called');
    const input = document.getElementById('agentInput');
    const question = input.value.trim();
    console.log('[Agent] Question:', question);
    if (!question) {
        console.log('[Agent] Empty question, returning');
        return;
    }
    
    const modeRadio = document.querySelector('input[name="agentMode"]:checked');
    console.log('[Agent] Mode radio:', modeRadio);
    if (!modeRadio) {
        console.error('[Agent] No mode selected!');
        alert('请选择对话模式（自动或确认）');
        return;
    }
    const mode = modeRadio.value;
    console.log('[Agent] Mode:', mode);
    input.value = '';
    
    // 添加用户消息到对话区
    appendAgentUserMessage(question);
    
    // 清空执行过程区（保留用户消息）
    streamingCard = null;
    streamingContent = '';
    
    // 禁用发送按钮，启用终止按钮
    document.getElementById('agentStartBtn').disabled = true;
    document.getElementById('agentStopBtn').disabled = false;
    
    try {
        if (currentAgentSessionId) {
            // 继续对话 - 使用已有会话，传递当前模式
            const currentMode = document.querySelector('input[name="agentMode"]:checked').value;
            const skillsParam = getSelectedSkillsString();
            const url = API_BASE + '/agent/continue?sessionId=' + currentAgentSessionId + 
                       '&message=' + encodeURIComponent(question) + 
                       '&mode=' + currentMode +
                       (skillsParam ? '&skills=' + encodeURIComponent(skillsParam) : '');
            const response = await fetch(url, {
                method: 'POST'
            });
            const data = await response.json();
            
            // 建立 SSE 连接
            connectAgentSSEContinue(currentAgentSessionId, question);
        } else {
            // 新对话
            const skillsParam = getSelectedSkillsString();
            const url = API_BASE + '/agent/run?question=' + encodeURIComponent(question) + 
                       '&mode=' + mode +
                       (skillsParam ? '&skills=' + encodeURIComponent(skillsParam) : '');
            const response = await fetch(url, {
                method: 'POST'
            });
            const data = await response.json();
            currentAgentSessionId = data.sessionId;
            agentConversationRounds = 1;
            
            // 更新标题
            document.getElementById('agentChatTitle').textContent = '会话 - ' + question.substring(0, 20) + (question.length > 20 ? '...' : '');
            
            // 建立 SSE 连接
            connectAgentSSENew(currentAgentSessionId);
        }
    } catch (error) {
        alert('启动失败: ' + error.message);
        finishAgent();
    }
}

// 添加用户消息到对话区
function appendAgentUserMessage(text) {
    const container = document.getElementById('agentSteps');
    const msgDiv = document.createElement('div');
    msgDiv.className = 'message user';
    msgDiv.textContent = text;
    container.appendChild(msgDiv);
    container.scrollTop = container.scrollHeight;
}

// SSE 连接 - 新对话
function connectAgentSSENew(sessionId) {
    const skillsParam = getSelectedSkillsString();
    const modelParam = getAgentModel();
    let url = API_BASE + '/agent/stream/' + sessionId;
    const qs = [];
    if (skillsParam) qs.push('skills=' + encodeURIComponent(skillsParam));
    if (modelParam) qs.push('model=' + encodeURIComponent(modelParam));
    if (qs.length) url += '?' + qs.join('&');
    agentEventSource = new EventSource(url);
    setupAgentSSEHandlers(agentEventSource);
}

// SSE 连接 - 继续对话
function connectAgentSSEContinue(sessionId, message) {
    const skillsParam = getSelectedSkillsString();
    const modelParam = getAgentModel();
    let url = API_BASE + '/agent/stream/continue/' + sessionId + '?message=' + encodeURIComponent(message);
    if (skillsParam) url += '&skills=' + encodeURIComponent(skillsParam);
    if (modelParam) url += '&model=' + encodeURIComponent(modelParam);
    agentEventSource = new EventSource(url);
    setupAgentSSEHandlers(agentEventSource);
}

// 设置 SSE 事件处理器
function setupAgentSSEHandlers(es) {
    // 流式文本块
    es.addEventListener('stream_chunk', function(e) {
        const data = JSON.parse(e.data);
        streamingContent += data.text;
        
        if (!streamingCard) {
            const container = document.getElementById('agentSteps');
            streamingCard = document.createElement('div');
            streamingCard.className = 'agent-step-card thought';
            streamingCard.innerHTML = '<div class="agent-step-label"> 思考中...</div><div class="agent-step-content" id="streamingText"></div>';
            container.appendChild(streamingCard);
        }
        
        const textEl = document.getElementById('streamingText');
        if (textEl) textEl.textContent = streamingContent;
        
        const container = document.getElementById('agentSteps');
        container.scrollTop = container.scrollHeight;
    });
    
    es.addEventListener('thought', function(e) {
        const step = JSON.parse(e.data);
        finalizeStreamingCard('thought', '💭 思考', step.content);
    });
    
    es.addEventListener('action', function(e) {
        const step = JSON.parse(e.data);
        finalizeStreamingCard('action', '🔧 行动: ' + step.toolName, '参数: ' + step.toolArgs);
    });
    
    // 确认事件 - 显示确认/取消按钮
    es.addEventListener('confirm', function(e) {
        const step = JSON.parse(e.data);
        finalizeStreamingCard('action', '🔧 行动: ' + step.toolName, '参数: ' + step.toolArgs);
        showConfirmCard(step.stepOrder, step.toolName, step.toolArgs);
    });
    
    // 命令状态更新事件
    es.addEventListener('command_status', function(e) {
        const data = JSON.parse(e.data);
        updateCommandStatus(data.stepOrder, data.status);
    });
    
    es.addEventListener('observation', function(e) {
        const step = JSON.parse(e.data);
        finalizeStreamingCard('observation', '👁️ 观察: ' + step.toolName, step.content);
    });
    
    es.addEventListener('chart', function(e) {
        const data = JSON.parse(e.data);
        console.log('[Agent SSE] Chart event received, stepOrder:', data.stepOrder);
        // 存储图表配置，等待 final 事件时使用
        try {
            pendingChartConfig = typeof data.chartJson === 'string' ? JSON.parse(data.chartJson) : data.chartJson;
            console.log('[Agent SSE] Chart config parsed:', pendingChartConfig.type, pendingChartConfig.title);
        } catch (err) {
            console.error('[Agent SSE] Failed to parse chart config from SSE event:', err);
            pendingChartConfig = null;
        }
    });
    
    es.addEventListener('final', function(e) {
        const step = JSON.parse(e.data);
        console.log('[Agent SSE] Final event received, content length:', step.content ? step.content.length : 0);
        console.log('[Agent SSE] Final content preview:', step.content ? step.content.substring(0, 200) : 'null');
        console.log('[Agent SSE] streamingCard is:', streamingCard ? 'exists' : 'null');
        finalizeStreamingCard('final', '✅ 最终结论', step.content);
        finishAgent();
    });
    
    es.addEventListener('error', function(e) {
        const step = JSON.parse(e.data);
        finalizeStreamingCard('error', '❌ 错误', step.content);
        finishAgent();
    });
    
    es.addEventListener('done', function(e) {
        finishAgent();
    });
    
    es.onerror = function(e) {
        console.error('SSE error:', e);
        finishAgent();
    };
}

// 添加步骤卡片
function appendAgentStep(type, label, content) {
    console.log('[Agent appendStep] Called with type:', type, 'content length:', content ? content.length : 0);
    const container = document.getElementById('agentSteps');
    const card = document.createElement('div');
    card.className = 'agent-step-card ' + type;
    
    let renderedContent;
    if (type === 'final') {
        // 检测文件上传触发标记（支持两种格式）
        let shouldTriggerUpload = false;
        
        // 格式 1: 完整 XML 标签
        if (content.includes('<TRIGGER_FILE_UPLOAD>true</TRIGGER_FILE_UPLOAD>')) {
            console.log('[Agent] Detected file upload trigger in appendAgentStep (XML format)');
            shouldTriggerUpload = true;
            content = content.replace(/<TRIGGER_FILE_UPLOAD>true<\/TRIGGER_FILE_UPLOAD>/g, '');
        }
        // 格式 2: 单独的 "true" 行（兼容旧格式）
        else if (/^\s*true\s*$/m.test(content)) {
            console.log('[Agent] Detected file upload trigger in appendAgentStep (simple format)');
            shouldTriggerUpload = true;
            content = content.replace(/^\s*true\s*$/gm, '');
        }
        
        if (shouldTriggerUpload) {
            // 在卡片渲染后插入可点击的上传按钮
            setTimeout(() => {
                const contentEl = card.querySelector('.agent-step-content');
                if (contentEl) insertUploadButton(contentEl);
            }, 100);
        }
        
        // 优先使用 SSE chart 事件中的图表配置
        let chartRendered = null;
        if (pendingChartConfig) {
            chartRendered = renderChartFromConfig(content, pendingChartConfig);
            pendingChartConfig = null;
        }
        if (chartRendered !== null) {
            renderedContent = chartRendered;
        } else {
            // 兜底：尝试从内容中提取图表（兼容旧数据）
            chartRendered = detectAndRenderCharts(card, content);
            if (chartRendered !== null) {
                renderedContent = chartRendered;
            } else {
                renderedContent = renderHtmlContent(content);
            }
        }
    } else {
        renderedContent = formatAgentContent(content);
    }
    
    card.innerHTML = '<div class="agent-step-label">' + label + '</div><div class="agent-step-content' + (type === 'final' ? ' html-content' : '') + '">' + renderedContent + '</div><button class="step-copy-btn" onclick="copyStepContent(this)">复制</button>';
    container.appendChild(card);
    container.scrollTop = container.scrollHeight;
}

// 完成流式卡片
function finalizeStreamingCard(type, label, content) {
    console.log('[Agent finalize] Called with type:', type, 'streamingCard:', streamingCard ? 'exists' : 'null');
    const container = document.getElementById('agentSteps');
    
    if (streamingCard) {
        let renderedContent;
        if (type === 'final') {
            // 检测文件上传触发标记（支持两种格式）
            let shouldTriggerUpload = false;
            
            // 格式 1: 完整 XML 标签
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
                // 捕获当前卡片引用，因为后面 streamingCard 会被置 null
                const currentCard = streamingCard;
                // 在卡片渲染后插入可点击的上传按钮
                setTimeout(() => {
                    const contentEl = currentCard.querySelector('.agent-step-content');
                    if (contentEl) insertUploadButton(contentEl);
                }, 100);
            }
            
            // 优先使用 SSE chart 事件中的图表配置
            let chartRendered = null;
            if (pendingChartConfig) {
                chartRendered = renderChartFromConfig(content, pendingChartConfig);
                pendingChartConfig = null; // 使用后清除
            }
            if (chartRendered !== null) {
                renderedContent = chartRendered;
            } else {
                // 兜底：尝试从内容中提取图表（兼容旧数据）
                chartRendered = detectAndRenderCharts(streamingCard, content);
                if (chartRendered !== null) {
                    renderedContent = chartRendered;
                } else {
                    renderedContent = renderHtmlContent(content);
                }
            }
        } else {
            renderedContent = formatAgentContent(content);
        }
        streamingCard.className = 'agent-step-card ' + type;
        streamingCard.innerHTML = '<div class="agent-step-label">' + label + '</div><div class="agent-step-content' + (type === 'final' ? ' html-content' : '') + '">' + renderedContent + '</div><button class="step-copy-btn" onclick="copyStepContent(this)">复制</button>';
        streamingCard = null;
        streamingContent = '';
    } else {
        // streamingCard 不存在时，也检测上传触发标记
        let processedContent = content;
        if (type === 'final') {
            let shouldTriggerUpload = false;
            
            if (processedContent.includes('<TRIGGER_FILE_UPLOAD>true</TRIGGER_FILE_UPLOAD>')) {
                console.log('[Agent] Detected file upload trigger in fallback path (XML format)');
                shouldTriggerUpload = true;
                processedContent = processedContent.replace(/<TRIGGER_FILE_UPLOAD>true<\/TRIGGER_FILE_UPLOAD>/g, '');
            } else if (/^\s*true\s*$/m.test(processedContent)) {
                console.log('[Agent] Detected file upload trigger in fallback path (simple format)');
                shouldTriggerUpload = true;
                processedContent = processedContent.replace(/^\s*true\s*$/gm, '');
            }
            
            if (shouldTriggerUpload) {
                // 在 appendAgentStep 创建卡片后，查找并插入上传按钮
                setTimeout(() => {
                    const cards = container.querySelectorAll('.agent-step-card.final');
                    const lastCard = cards[cards.length - 1];
                    if (lastCard) {
                        const contentEl = lastCard.querySelector('.agent-step-content');
                        if (contentEl) insertUploadButton(contentEl);
                    }
                }, 150);
            }
        }
        appendAgentStep(type, label, processedContent);
    }
    
    container.scrollTop = container.scrollHeight;
}

// 格式化内容：检测代码/cmd并包装为灰色小框
function formatAgentContent(content) {
    if (!content) return '';
    // 检测是否包含 cmd 命令特征
    const cmdPatterns = [/^(dir|cd|echo|type|copy|move|del|ren|md|rd|cls|ver|date|time|set|path|ping|ipconfig|netstat|tasklist|systeminfo|where|wmic|powershell|cmd|reg|sc|net)\s/im, /[\n]\s*(C:\\|D:\\|>)/m, /^\s*(\$|>|#)\s/m];
    const isCode = cmdPatterns.some(p => p.test(content)) || content.includes('```');
    
    if (isCode) {
        // 去除 markdown 代码块标记
        let cleanContent = content.replace(/```[\w]*\n?/g, '').replace(/```/g, '');
        // 转义 HTML
        cleanContent = cleanContent.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
        return '<div class="cmd-code-block"><button class="copy-btn" onclick="copyCodeBlock(this)">复制</button>' + cleanContent + '</div>';
    }
    return content;
}

// 复制代码块内容
function copyCodeBlock(btn) {
    const codeBlock = btn.parentElement;
    const text = codeBlock.textContent.replace('复制', '').trim();
    navigator.clipboard.writeText(text).then(() => {
        btn.textContent = '已复制';
        setTimeout(() => btn.textContent = '复制', 1500);
    }).catch(() => {
        // 兼容方案
        const textarea = document.createElement('textarea');
        textarea.value = text;
        document.body.appendChild(textarea);
        textarea.select();
        document.execCommand('copy');
        document.body.removeChild(textarea);
        btn.textContent = '已复制';
        setTimeout(() => btn.textContent = '复制', 1500);
    });
}

// 渲染 HTML 内容（支持富文本）
function renderHtmlContent(content) {
    if (!content) return '';
    // 检测是否包含 HTML 标签
    const hasHtml = /<[a-z][\s\S]*>/i.test(content);
    if (!hasHtml) {
        // 纯文本，转义后返回
        return content.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/\n/g, '<br>');
    }
    // 包含 HTML，安全渲染
    return sanitizeHtml(content);
}

// 复制步骤卡片内容
function copyStepContent(btn) {
    const card = btn.parentElement;
    const contentEl = card.querySelector('.agent-step-content');
    const text = contentEl.textContent.trim();
    navigator.clipboard.writeText(text).then(() => {
        btn.textContent = '已复制';
        setTimeout(() => btn.textContent = '复制', 1500);
    }).catch(() => {
        const textarea = document.createElement('textarea');
        textarea.value = text;
        document.body.appendChild(textarea);
        textarea.select();
        document.execCommand('copy');
        document.body.removeChild(textarea);
        btn.textContent = '已复制';
        setTimeout(() => btn.textContent = '复制', 1500);
    });
}

// 显示确认卡片（含确认/取消按钮）
function showConfirmCard(stepOrder, toolName, toolArgs) {
    const container = document.getElementById('agentSteps');
    const confirmDiv = document.createElement('div');
    confirmDiv.className = 'action-confirm-card';
    confirmDiv.id = 'confirm-card-' + stepOrder;
    confirmDiv.innerHTML = '<div class="confirm-title">⚠️ 等待确认 - 即将执行: ' + toolName + '</div>' +
        '<div class="confirm-detail">参数: ' + toolArgs.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;') + '</div>' +
        '<div class="confirm-buttons">' +
        '<button class="confirm-btn-yes" onclick="confirmCommand(' + stepOrder + ', \'confirm\')">✅ 确认执行</button>' +
        '<button class="confirm-btn-no" onclick="confirmCommand(' + stepOrder + ', \'reject\')">❌ 取消</button>' +
        '</div>';
    container.appendChild(confirmDiv);
    container.scrollTop = container.scrollHeight;
}

// 用户确认或拒绝执行
async function confirmCommand(stepOrder, action) {
    if (!currentAgentSessionId) return;
    
    // 禁用按钮防止重复点击
    const confirmCard = document.getElementById('confirm-card-' + stepOrder);
    if (confirmCard) {
        const buttons = confirmCard.querySelectorAll('button');
        buttons.forEach(b => b.disabled = true);
    }
    
    try {
        await fetch(API_BASE + '/agent/confirm/' + currentAgentSessionId, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ action: action })
        });
        
        // 更新确认卡片显示
        if (confirmCard) {
            const buttonsDiv = confirmCard.querySelector('.confirm-buttons');
            if (action === 'confirm') {
                buttonsDiv.innerHTML = '<span style="color:#4CAF50;font-weight:bold;">✅ 已确认，正在执行...</span>';
            } else {
                buttonsDiv.innerHTML = '<span style="color:#f44336;font-weight:bold;">❌ 已取消</span>';
            }
        }
    } catch (e) {
        console.error('Confirm failed:', e);
        if (confirmCard) {
            const buttonsDiv = confirmCard.querySelector('.confirm-buttons');
            buttonsDiv.innerHTML = '<span style="color:#f44336;">操作失败: ' + e.message + '</span>';
        }
    }
}

// 更新命令执行状态
function updateCommandStatus(stepOrder, status) {
    const statusMap = {
        'pending': { text: '⏳ 未执行', cls: 'cmd-status-pending' },
        'executing': { text: '🔄 执行中', cls: 'cmd-status-executing' },
        'completed': { text: '✅ 执行完成', cls: 'cmd-status-completed' },
        'failed': { text: '❌ 执行失败', cls: 'cmd-status-failed' },
        'aborted': { text: '🚫 已中止', cls: 'cmd-status-aborted' }
    };
    
    const statusInfo = statusMap[status] || { text: status, cls: '' };
    
    // 查找对应的 action 卡片，更新或添加状态徽章
    const container = document.getElementById('agentSteps');
    const cards = container.querySelectorAll('.agent-step-card.action');
    let targetCard = null;
    
    // 从后往前找，匹配最新的同类型卡片
    for (let i = cards.length - 1; i >= 0; i--) {
        const label = cards[i].querySelector('.agent-step-label');
        if (label && !cards[i].querySelector('.cmd-status-badge')) {
            targetCard = cards[i];
            break;
        }
    }
    
    if (targetCard) {
        const label = targetCard.querySelector('.agent-step-label');
        // 移除旧状态徽章
        const oldBadge = label.querySelector('.cmd-status-badge');
        if (oldBadge) oldBadge.remove();
        // 添加新状态徽章
        const badge = document.createElement('span');
        badge.className = 'cmd-status-badge ' + statusInfo.cls;
        badge.textContent = statusInfo.text;
        label.appendChild(badge);
    }
}

// 结束Agent会话
function finishAgent() {
    if (agentEventSource) {
        agentEventSource.close();
        agentEventSource = null;
    }
    // 移除所有确认卡片中的按钮
    document.querySelectorAll('.confirm-buttons').forEach(btns => {
        btns.innerHTML = '<span style="color:#888;font-size:12px;">已处理</span>';
    });
    document.getElementById('agentStartBtn').disabled = false;
    document.getElementById('agentStopBtn').disabled = true;
    updateAgentRoundInfo();
    loadAgentHistory();
}

// 更新轮数信息
function updateAgentRoundInfo() {
    const info = document.getElementById('agentRoundInfo');
    if (agentConversationRounds > 0) {
        info.textContent = '对话轮数: ' + agentConversationRounds + '/10';
        if (agentConversationRounds >= 8) {
            info.style.color = '#e74c3c';
        } else {
            info.style.color = '#888';
        }
    }
}

// ========== ECharts图表渲染功能 ==========

// 检测并渲染内容中的图表（兜底方案：从内容中提取）
function detectAndRenderCharts(contentElement, content) {
    console.log('[Chart Detection] Starting chart detection...');
    console.log('[Chart Detection] Content length:', content ? content.length : 0);
    
    const chartConfig = extractChartJson(content);
    console.log('[Chart Detection] Extracted chart config:', chartConfig);
    
    if (!chartConfig) {
        console.log('[Chart Detection] No chart found in content');
        return null; // 没有图表时返回null，让调用者使用普通HTML渲染
    }
    
    return renderChartFromConfig(content, chartConfig);
}

// 根据已有的图表配置对象渲染图表（SSE事件驱动 + 历史记录渲染）
function renderChartFromConfig(content, chartConfig) {
    console.log('[Chart Render] Chart config type:', Array.isArray(chartConfig) ? 'Array' : 'Object');
    console.log('[Chart Render] Chart config:', JSON.stringify(chartConfig));
    
    // 移除图表标记后的纯文本内容
    let textContent = removeChartJson(content);
    console.log('[Chart Render] Text after removing chart marker length:', textContent.length);
    
    // 对剩余文本进行HTML安全渲染
    textContent = renderHtmlContent(textContent);
    
    const badgeHtml = '<span class="ai-generated-badge">AI生成</span>';
    let chartsHtml = '';
    
    // 检测是否是数组（多图表）
    if (Array.isArray(chartConfig)) {
        console.log('[Chart Render] Rendering multiple charts:', chartConfig.length);
        chartConfig.forEach((config, index) => {
            const chartId = 'agent-chart-' + Date.now() + '-' + index + '-' + Math.random().toString(36).substr(2, 5);
            const chartTitle = config.title || '图表 ' + (index + 1);
            chartsHtml += '<div style="margin-bottom:20px;">';
            chartsHtml += '<h4 style="text-align:center;color:#2c3e50;margin-bottom:10px;">' + chartTitle + '</h4>';
            chartsHtml += '<div class="chart-container" id="' + chartId + '" style="width:100%;height:350px;min-height:300px;"></div>';
            chartsHtml += '</div>';
            
            // 异步渲染每个图表
            setTimeout(() => {
                console.log('[Chart Render] Rendering chart', index + 1, 'with config:', config);
                renderChart(chartId, config);
            }, 150 + index * 100); // 错开渲染时间
        });
    } else {
        // 单个图表
        const chartId = 'agent-chart-' + Date.now() + '-' + Math.random().toString(36).substr(2, 5);
        const chartHtml = '<div class="chart-container" id="' + chartId + '" style="width:100%;height:350px;min-height:300px;"></div>';
        chartsHtml = chartHtml;
        
        console.log('[Chart Render] Chart container ID:', chartId);
        
        // 先插入DOM，再异步渲染图表（确保容器已有尺寸）
        setTimeout(() => {
            console.log('[Chart Render] Starting to render chart...');
            renderChart(chartId, chartConfig);
        }, 150);
    }
    
    return textContent + '<div style="margin-top:8px;">' + badgeHtml + '</div>' + chartsHtml;
}

// 渲染 ECharts 图表
function renderChart(containerId, chartConfig) {
    console.log('[ECharts Render] Container ID:', containerId);
    console.log('[ECharts Render] Chart config:', JSON.stringify(chartConfig));
    
    const container = document.getElementById(containerId);
    if (!container) {
        console.error('[ECharts Render] Container not found:', containerId);
        return;
    }
    console.log('[ECharts Render] Container element found, size:', container.offsetWidth, 'x', container.offsetHeight);
    
    // 确保容器有有效尺寸
    if (container.offsetWidth === 0 || container.offsetHeight === 0) {
        console.warn('[ECharts Render] Container has no size, forcing dimensions');
        container.style.width = '100%';
        container.style.height = '350px';
    }
    
    try {
        console.log('[ECharts Render] Initializing ECharts...');
        const chart = echarts.init(container, null, { renderer: 'canvas' });
        console.log('[ECharts Render] ECharts initialized successfully');
        
        const type = chartConfig.type || 'bar';
        const title = chartConfig.title || '';
        console.log('[ECharts Render] Chart type:', type, 'Title:', title);
        
        let option = {
            title: { text: title, left: 'center', textStyle: { fontSize: 14, color: '#2c3e50' } },
            tooltip: { trigger: type === 'pie' ? 'item' : 'axis' },
            legend: { bottom: 0 },
            grid: { left: '3%', right: '4%', bottom: '15%', containLabel: true }
        };
        
        if (type === 'bar' || type === 'line') {
            option.xAxis = { type: 'category', data: chartConfig.xAxis || [] };
            option.yAxis = { type: 'value' };
            option.series = (chartConfig.series || []).map(s => ({
                name: s.name,
                type: type,
                data: s.data,
                smooth: type === 'line',
                itemStyle: { borderRadius: type === 'bar' ? 4 : 0 }
            }));
        } else if (type === 'pie') {
            option.series = [{
                type: 'pie',
                radius: chartConfig.radius || ['40%', '70%'],
                avoidLabelOverlap: true,
                itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
                label: { show: true, formatter: '{b}: {c} ({d}%)' },
                data: chartConfig.data || []
            }];
            option.legend = { bottom: 0, type: 'scroll' };
        } else if (type === 'gauge') {
            option.series = [{
                type: 'gauge',
                startAngle: 180,
                endAngle: 0,
                min: 0,
                max: 100,
                splitNumber: 5,
                itemStyle: { color: '#3498db' },
                progress: { show: true, width: 18 },
                pointer: { show: false },
                axisLine: { lineStyle: { width: 18 } },
                axisTick: { show: false },
                splitLine: { show: false },
                axisLabel: { show: false },
                detail: { valueAnimation: true, offsetCenter: [0, '-20%'], fontSize: 20, color: '#2c3e50', formatter: '{value}%' },
                title: { offsetCenter: [0, '40%'], fontSize: 13, color: '#888' },
                data: [{ value: chartConfig.value || 0, name: title }]
            }];
        }
        
        console.log('[ECharts Render] Setting chart option...');
        chart.setOption(option);
        // 强制 resize 确保图表填充容器
        setTimeout(() => {
            chart.resize();
            console.log('[ECharts Render] Chart resized, final size:', container.offsetWidth, 'x', container.offsetHeight);
        }, 50);
        console.log('[ECharts Render] Chart rendered successfully!');
        
        window.addEventListener('resize', () => chart.resize());
    } catch (e) {
        console.error('[ECharts Render] Failed to render chart:', e);
        container.innerHTML = '<p style="color:#e74c3c;text-align:center;padding:20px;">图表渲染失败: ' + e.message + '</p>';
    }
}

// ========== Agent历史记录管理 ==========

// 压缩对话
async function compressAgentChat() {
    if (!currentAgentSessionId) {
        alert('当前没有活跃的对话');
        return;
    }
    
    try {
        const response = await fetch(API_BASE + '/agent/compress/' + currentAgentSessionId, {
            method: 'POST'
        });
        const result = await response.json();
        
        if (result.success) {
            alert('压缩成功！\n原始: ' + result.originalChars + ' 字符\n压缩后: ' + result.compressedChars + ' 字符\n节省: ' + result.savedChars + ' 字符');
        } else {
            alert('压缩结果: ' + result.message);
        }
    } catch (error) {
        alert('压缩失败: ' + error.message);
    }
}

// 终止Agent
async function terminateAgent() {
    if (currentAgentSessionId) {
        try {
            await fetch(API_BASE + '/agent/terminate/' + currentAgentSessionId, { method: 'POST' });
        } catch (e) {
            console.error('Terminate failed:', e);
        }
        finishAgent();
    }
}

// 加载Agent历史
async function loadAgentHistory() {
    try {
        const response = await fetch(API_BASE + '/agent/history');
        const sessions = await response.json();
        const container = document.getElementById('agentHistoryList');
        
        if (sessions.length === 0) {
            container.innerHTML = '<p style="color:#aaa;text-align:center;padding:20px;">暂无历史记录</p>';
            return;
        }
        
        container.innerHTML = sessions.map(s => {
            const isActive = s.sessionId === currentAgentSessionId;
            const bgStyle = isActive ? 'background:#e8f4fd;border-color:#3498db;' : '';
            return '<div class="agent-history-item" style="' + bgStyle + '" onclick="loadAndContinueAgent(\'' + s.sessionId + '\')">' +
                '<div style="font-weight:bold;font-size:13px;">会话 ' + new Date(s.createdAt).toLocaleString() + '</div>' +
                '<div style="font-size:12px;color:#555;margin-top:2px;">' + s.userQuery + '</div>' +
                '<div style="font-size:11px;color:#888;margin-top:4px;">' +
                '模式: ' + (s.mode === 'auto' ? '自动' : '确认') +
                ' | 状态: ' + s.status +
                ' | 轮数: ' + (s.conversationRounds || 0) +
                '</div></div>';
        }).join('');
    } catch (e) {
        console.error('Load history failed:', e);
    }
}

// 加载历史并继续对话
async function loadAndContinueAgent(sessionId) {
    try {
        currentAgentSessionId = sessionId;
        const response = await fetch(API_BASE + '/agent/history/' + sessionId + '/messages');
        const data = await response.json();
        
        const container = document.getElementById('agentSteps');
        container.innerHTML = '';
        
        // 显示会话标题
        document.getElementById('agentChatTitle').textContent = '会话 - ' + (data.session.userQuery || '').substring(0, 20);
        agentConversationRounds = data.conversationRounds || 0;
        updateAgentRoundInfo();
        
        // 打开覆盖层
        document.getElementById('agentOverlay').style.display = 'block';
        
        // 加载 Skill 列表
        loadSkillList();
        // 加载模型列表（历史会话入口同样需要填充模型下拉）
        loadAgentModelList();
        
        // 加载历史步骤
        const typeMap = {
            'user': '👤 用户',
            'thought': '💭 思考',
            'action': '🔧 行动',
            'observation': '👁️ 观察',
            'final': '✅ 最终结论',
            'error': '❌ 错误'
        };
        
        data.steps.forEach(step => {
            const card = document.createElement('div');
            card.className = 'agent-step-card ' + step.type;
            
            // 用户消息特殊渲染
            if (step.type === 'user') {
                card.innerHTML = '<div class="agent-step-label">' + (typeMap[step.type] || step.type) + '</div><div class="agent-step-content user-message">' + renderHtmlContent(step.content) + '</div>';
                container.appendChild(card);
                return;
            }
            
            // 行动步骤显示命令状态徽章
            let statusBadge = '';
            if (step.type === 'action' && step.commandStatus) {
                const cmdStatusMap = {
                    'pending': { text: ' 未执行', cls: 'cmd-status-pending' },
                    'executing': { text: '🔄 执行中', cls: 'cmd-status-executing' },
                    'completed': { text: '✅ 执行完成', cls: 'cmd-status-completed' },
                    'failed': { text: '❌ 执行失败', cls: 'cmd-status-failed' },
                    'aborted': { text: ' 已中止', cls: 'cmd-status-aborted' }
                };
                const si = cmdStatusMap[step.commandStatus] || { text: step.commandStatus, cls: '' };
                statusBadge = '<span class="cmd-status-badge ' + si.cls + '">' + si.text + '</span>';
            }
            
            // final 类型步骤：检测并渲染图表
            let renderedContent;
            if (step.type === 'final') {
                // 检测文件上传触发标记（支持两种格式）
                let shouldTriggerUpload = false;
                let processedContent = step.content;
                
                // 格式 1: 完整 XML 标签
                if (processedContent.includes('<TRIGGER_FILE_UPLOAD>true</TRIGGER_FILE_UPLOAD>')) {
                    console.log('[History] Detected file upload trigger (XML format)');
                    shouldTriggerUpload = true;
                    processedContent = processedContent.replace(/<TRIGGER_FILE_UPLOAD>true<\/TRIGGER_FILE_UPLOAD>/g, '');
                }
                // 格式 2: 单独的 "true" 行（兼容旧格式）
                else if (/^\s*true\s*$/m.test(processedContent)) {
                    console.log('[History] Detected file upload trigger (simple format)');
                    shouldTriggerUpload = true;
                    processedContent = processedContent.replace(/^\s*true\s*$/gm, '');
                }
                
                if (shouldTriggerUpload) {
                    // 标记需要插入上传按钮，等卡片渲染后再插入
                    card._shouldInsertUploadBtn = true;
                }
                
                const chartConfig = extractChartJson(processedContent);
                if (chartConfig) {
                    console.log('[History Chart] Found chart in history step, type:', chartConfig.type);
                    renderedContent = renderChartFromConfig(processedContent, chartConfig);
                } else {
                    renderedContent = renderHtmlContent(processedContent);
                }
            } else {
                renderedContent = formatAgentContent(step.content);
            }
            
            card.innerHTML = '<div class="agent-step-label">' + (typeMap[step.type] || step.type) + statusBadge + '</div><div class="agent-step-content' + (step.type === 'final' ? ' html-content' : '') + '">' + renderedContent + '</div><button class="step-copy-btn" onclick="copyStepContent(this)">复制</button>';
            container.appendChild(card);
            
            // 如果需要插入上传按钮，在卡片添加到 DOM 后插入
            if (card._shouldInsertUploadBtn) {
                const contentEl = card.querySelector('.agent-step-content');
                if (contentEl) insertUploadButton(contentEl);
            }
        });
        
        container.scrollTop = container.scrollHeight;
        
        // 聚焦输入框，允许继续对话
        document.getElementById('agentInput').focus();
        
        // 刷新历史记录高亮
        loadAgentHistory();
    } catch (e) {
        alert('加载历史失败: ' + e.message);
    }
}

// 查看Agent历史
async function viewAgentHistory(sessionId) {
    loadAndContinueAgent(sessionId);
}

// ========== Skill 管理功能 ==========

/**
 * 加载 Skill 列表
 */
async function loadSkillList() {
    try {
        console.log('[Skill] Starting to load skills...');
        const response = await fetch('/api/skills/enabled');
        console.log('[Skill] Response status:', response.status);
        
        if (!response.ok) throw new Error('加载失败: ' + response.status);
        
        allSkills = await response.json();
        console.log('[Skill] Loaded', allSkills.length, 'skills:', allSkills.map(s => s.name));
        console.log('[Skill] First skill:', allSkills[0]);
        
        renderSkillTree();
        restoreSelectedSkills(); // 恢复上次选择
    } catch (e) {
        console.error('[Skill] Load failed:', e);
        document.getElementById('skillTree').innerHTML = 
            '<div class="skill-error">加载失败: ' + e.message + '</div>';
    }
}

/**
 * 渲染 Skill 树
 */
function renderSkillTree() {
    const container = document.getElementById('skillTree');
    
    if (!allSkills || allSkills.length === 0) {
        container.innerHTML = '<div class="skill-empty">暂无可用 Skills<br><small>请先扫描 skills/ 目录</small></div>';
        return;
    }
    
    // 按来源分组
    const grouped = {};
    allSkills.forEach(skill => {
        const source = skill.source || 'built-in';
        if (!grouped[source]) grouped[source] = [];
        grouped[source].push(skill);
    });
    
    let html = '';
    
    // 渲染每个分组
    Object.keys(grouped).forEach(source => {
        const skills = grouped[source];
        const sourceLabel = source === 'built-in' ? '📦 内置 Skills' : '👤 用户上传';
        
        html += `<div class="skill-group" data-source="${source}">`;
        html += `<div class="skill-group-header" onclick="toggleSkillGroup(this)">`;
        html += `<span class="skill-group-icon">▼</span>`;
        html += `<span>${sourceLabel} (${skills.length})</span>`;
        html += `</div>`;
        html += `<div class="skill-list">`;
        
        skills.forEach(skill => {
            const isSelected = selectedSkills.has(skill.name);
            html += `
                <div class="skill-item ${isSelected ? 'selected' : ''}" data-name="${skill.name}" onclick="toggleSkill('${skill.name}')">
                    <input type="checkbox" class="skill-checkbox" ${isSelected ? 'checked' : ''} onclick="event.stopPropagation(); toggleSkill('${skill.name}')">
                    <div class="skill-info">
                        <div class="skill-name">
                            ${skill.name}
                            ${skill.version ? `<span class="skill-version">v${skill.version}</span>` : ''}
                        </div>
                        <div class="skill-description">${skill.description || '暂无描述'}</div>
                    </div>
                </div>
            `;
        });
        
        html += `</div></div>`;
    });
    
    // 添加统计信息
    html += `
        <div class="skill-stats">
            已选择 <strong>${selectedSkills.size}</strong> / ${allSkills.length} 个 Skills
        </div>
    `;
    
    container.innerHTML = html;
}

/**
 * 切换 Skill 分组折叠/展开
 */
function toggleSkillGroup(header) {
    const group = header.parentElement;
    group.classList.toggle('collapsed');
}

/**
 * 切换单个 Skill 选中状态
 */
function toggleSkill(skillName) {
    if (selectedSkills.has(skillName)) {
        selectedSkills.delete(skillName);
    } else {
        selectedSkills.add(skillName);
    }
    
    // 更新 UI
    const item = document.querySelector(`.skill-item[data-name="${skillName}"]`);
    const checkbox = item?.querySelector('.skill-checkbox');
    
    if (item) {
        item.classList.toggle('selected', selectedSkills.has(skillName));
    }
    if (checkbox) {
        checkbox.checked = selectedSkills.has(skillName);
    }
    
    // 更新统计
    updateSkillStats();
    
    // 保存到 sessionStorage
    saveSelectedSkills();
    
    console.log('[Skill] Toggled:', skillName, 'Selected:', Array.from(selectedSkills));
}

/**
 * 全选所有 Skills
 */
function selectAllSkills() {
    allSkills.forEach(skill => selectedSkills.add(skill.name));
    renderSkillTree();
    saveSelectedSkills();
    console.log('[Skill] Selected all');
}

/**
 * 取消全选
 */
function deselectAllSkills() {
    selectedSkills.clear();
    renderSkillTree();
    saveSelectedSkills();
    console.log('[Skill] Deselected all');
}

/**
 * 刷新 Skill 列表（重新扫描）
 */
async function refreshSkillList() {
    try {
        const btn = event.target;
        btn.disabled = true;
        btn.textContent = '⏳';
        
        const response = await fetch('/api/skills/scan', { method: 'POST' });
        const result = await response.json();
        
        console.log('[Skill] Scan result:', result.result);
        
        // 重新加载 Skill 列表
        await loadSkillList();
        
        btn.disabled = false;
        btn.textContent = '🔄';
        
        // 关闭并重新打开对话窗口，确保使用最新的 Skill 数据
        const overlay = document.getElementById('agentOverlay');
        if (overlay.style.display === 'block') {
            closeAgentOverlay();
            setTimeout(() => {
                openNewAgentChat();
                alert(`Skills 已刷新！\n新增: ${result.result.added}\n删除: ${result.result.removed}\n\n对话窗口已重新加载，请使用最新的 Skill 数据。`);
            }, 300);
        } else {
            alert(`扫描完成！\n新增: ${result.result.added}\n删除: ${result.result.removed}`);
        }
    } catch (e) {
        console.error('[Skill] Refresh failed:', e);
        alert('刷新失败: ' + e.message);
    }
}

/**
 * 更新统计信息
 */
function updateSkillStats() {
    const statsEl = document.querySelector('.skill-stats');
    if (statsEl) {
        statsEl.innerHTML = `已选择 <strong>${selectedSkills.size}</strong> / ${allSkills.length} 个 Skills`;
    }
}

/**
 * 保存选中的 Skills 到 sessionStorage
 */
function saveSelectedSkills() {
    sessionStorage.setItem('selectedSkills', JSON.stringify(Array.from(selectedSkills)));
}

/**
 * 从 sessionStorage 恢复选中的 Skills
 */
function restoreSelectedSkills() {
    const saved = sessionStorage.getItem('selectedSkills');
    if (saved) {
        try {
            const skills = JSON.parse(saved);
            selectedSkills = new Set(skills);
            renderSkillTree(); // 重新渲染以显示选中状态
        } catch (e) {
            console.error('[Skill] Restore failed:', e);
        }
    }
}

/**
 * 获取当前选中的 Skills（逗号分隔字符串）
 */
function getSelectedSkillsString() {
    return Array.from(selectedSkills).join(',');
}

// ========== Agent 模型选择 ==========

/**
 * 加载可用聊天模型（来自基础管理 ModelConfig，仅启用且 chat/both）
 */
async function loadAgentModelList() {
    const sel = document.getElementById('agentModelSelect');
    if (!sel) return;
    try {
        const response = await fetch(API_BASE + '/model/list');
        const models = await response.json();
        const chatModels = (models || []).filter(m =>
            m.enabled && (m.modelType === 'chat' || m.modelType === 'both'));
        sel.innerHTML = '';
        if (chatModels.length === 0) {
            sel.innerHTML = '<option value="">默认模型</option>';
            return;
        }
        chatModels.forEach(m => {
            const opt = document.createElement('option');
            opt.value = m.modelId;
            opt.textContent = m.modelName + ' (' + m.modelId + ')';
            if (m.isDefault) opt.selected = true;
            sel.appendChild(opt);
        });
    } catch (e) {
        console.error('[Agent] Load models failed:', e);
        sel.innerHTML = '<option value="">默认模型</option>';
    }
}

/**
 * 获取当前选中的模型标识（modelId）；无选择器时返回空串走默认
 */
function getAgentModel() {
    const sel = document.getElementById('agentModelSelect');
    return sel ? sel.value : '';
}

// ========== Agent 文件上传功能 ==========

/**
 * 在对话卡片中插入可点击的上传按钮
 * 浏览器安全策略要求文件选择对话框必须由用户主动点击触发
 * @param {HTMLElement} contentEl - 对话内容元素
 */
function insertUploadButton(contentEl) {
    const fileInput = document.getElementById('agentFileUpload');
    if (!fileInput) {
        console.error('[Agent Upload] File input not found');
        return;
    }
    
    // 创建上传按钮
    const uploadBtn = document.createElement('button');
    uploadBtn.className = 'agent-upload-btn';
    uploadBtn.innerHTML = '📎 点击上传文件';
    uploadBtn.style.cssText = 'display:inline-block;margin-top:12px;padding:10px 24px;background:linear-gradient(135deg,#667eea 0%,#764ba2 100%);color:white;border:none;border-radius:8px;font-size:14px;cursor:pointer;transition:all 0.3s ease;box-shadow:0 2px 8px rgba(102,126,234,0.4);';
    uploadBtn.onmouseenter = function() { this.style.transform = 'translateY(-2px)'; this.style.boxShadow = '0 4px 12px rgba(102,126,234,0.6)'; };
    uploadBtn.onmouseleave = function() { this.style.transform = 'translateY(0)'; this.style.boxShadow = '0 2px 8px rgba(102,126,234,0.4)'; };
    
    uploadBtn.onclick = function() {
        console.log('[Agent Upload] User clicked upload button');
        // 重置 input，确保可以重复选择同一文件
        fileInput.value = '';
        
        // 设置一次性 change 监听
        const handleChange = (event) => {
            const file = event.target.files[0];
            fileInput.removeEventListener('change', handleChange);
            
            if (file) {
                console.log('[Agent Upload] User selected:', file.name, file.size, 'bytes');
                // 上传按钮变为已选择状态
                uploadBtn.innerHTML = '✅ 已选择: ' + file.name;
                uploadBtn.style.background = 'linear-gradient(135deg,#27ae60 0%,#2ecc71 100%)';
                uploadBtn.style.pointerEvents = 'none';
                // 触发上传
                handleAgentFileUpload(event);
            } else {
                console.log('[Agent Upload] User cancelled');
            }
        };
        
        fileInput.addEventListener('change', handleChange);
        fileInput.click();
    };
    
    contentEl.appendChild(uploadBtn);
    console.log('[Agent Upload] Upload button inserted into conversation');
}

/**
 * 处理 Agent 触发的文件上传
 * @param {Event} event - change 事件对象
 */
async function handleAgentFileUpload(event) {
    const file = event.target.files[0];
    if (!file) {
        console.log('[Agent Upload] No file selected');
        return;
    }
    
    console.log('[Agent Upload] Starting upload:', file.name, file.size, 'bytes');
    
    // 显示上传提示
    appendAgentStep({
        type: 'action',
        content: `📤 正在上传文件：${file.name} (${formatFileSize(file.size)})`
    });
    
    try {
        const formData = new FormData();
        formData.append('file', file);
        
        const response = await fetch('/api/documents/upload', {
            method: 'POST',
            body: formData
        });
        
        const result = await response.json();
        
        if (result.success) {
            // 上传成功
            appendAgentStep({
                type: 'observation',
                content: `✅ 文件上传成功！\n- 文件名：${result.data.originalFileName}\n- 类型：${result.data.fileType}\n- 大小：${formatFileSize(result.data.fileSize)}\n- ID：${result.data.id}`
            });
            
            // 询问是否同步到向量库
            appendAgentStep({
                type: 'thought',
                content: `💡 文件已上传。是否需要立即同步到向量库？`
            });
            
            // 自动刷新文档列表
            setTimeout(() => {
                loadDocumentsFromAgent();
            }, 500);
        } else {
            // 上传失败
            appendAgentStep({
                type: 'error',
                content: `❌ 上传失败：${result.message || '未知错误'}`
            });
        }
    } catch (error) {
        console.error('[Agent Upload] Error:', error);
        appendAgentStep({
            type: 'error',
            content: `❌ 上传错误：${error.message}`
        });
    }
}

/**
 * 从 Agent 页面加载文档列表
 */
async function loadDocumentsFromAgent() {
    try {
        const response = await fetch('/api/documents');
        const result = await response.json();
        
        if (result.success) {
            const docs = result.data;
            let content = `📋 **当前文档列表**（共 ${docs.length} 个）\n\n`;
            
            if (docs.length === 0) {
                content += '暂无文档';
            } else {
                docs.forEach(doc => {
                    const status = doc.syncedToVector ? '✅ 已同步' : '⏳ 未同步';
                    content += `- **${doc.originalFileName}** (${doc.fileType}, ${formatFileSize(doc.fileSize)}) - ${status}\n`;
                });
            }
            
            appendAgentStep({
                type: 'observation',
                content: content
            });
        }
    } catch (error) {
        console.error('[Agent] Load documents failed:', error);
    }
}

/**
 * 格式化文件大小
 * @param {number} bytes - 字节数
 * @returns {string} 格式化后的字符串
 */
function formatFileSize(bytes) {
    if (bytes < 1024) return bytes + ' B';
    if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(2) + ' KB';
    if (bytes < 1024 * 1024 * 1024) return (bytes / (1024 * 1024)).toFixed(2) + ' MB';
    return (bytes / (1024 * 1024 * 1024)).toFixed(2) + ' GB';
}

// ========== 初始化 ==========
document.addEventListener('DOMContentLoaded', function() {
    // 加载Agent历史
    loadAgentHistory();
});


