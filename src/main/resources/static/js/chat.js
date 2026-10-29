/**
 * ============================================
 * 知识库系统 - 智能问答页面模块
 * ============================================
 * 功能：SSE流式输出、对话历史、反馈系统
 */

// ========== 全局变量 ==========
let sessionId = localStorage.getItem('sessionId') || generateSessionId();

// ========== 模型选择（来自基础管理 ModelConfig） ==========

async function loadModelList() {
    const sel = document.getElementById('modelSelect');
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
        console.error('加载模型列表失败:', e);
        sel.innerHTML = '<option value="">默认模型</option>';
    }
}

// ========== 聊天历史 ==========

async function loadChatHistory() {
    try {
        const response = await fetch(API_BASE + '/chat/history?sessionId=' + sessionId);
        const result = await response.json();
        
        if (result.success && result.data.length > 0) {
            const container = document.getElementById('chatMessages');
            container.innerHTML = '';
            
            result.data.forEach(item => {
                addMessage(item.question, 'user');
                
                let answerHtml = `<div class="answer-content">${item.answer.replace(/\n/g, '<br>')}</div>`;
                
                // 添加来源文件信息
                if (item.sources && item.sources.trim() !== '') {
                    answerHtml += `
                        <div class="sources-section">
                            <div class="sources-label">📚 来源文件：</div>
                            <div class="sources-list">${item.sources.split('; ').map(source => 
                                `<div class="source-item">📄 ${source}</div>`
                            ).join('')}</div>
                        </div>
                    `;
                }
                
                // 添加引用原文
                let quotes = item.quotes;
                if (typeof quotes === 'string') {
                    try { quotes = JSON.parse(quotes); } catch(e) { quotes = null; }
                }
                if (quotes && quotes.length > 0) {
                    answerHtml += `
                        <div class="quotes-section">
                            <div class="quotes-label">💬 引用原文：</div>
                            ${quotes.map(quote => `<div class="quote-item">"${quote}"</div>`).join('')}
                        </div>
                    `;
                }
                
                // 添加匹配指标
                if (item.matchScore !== null && item.matchScore > 0) {
                    answerHtml += `<div class="metrics-section"><span class="metric-item">匹配度: ${item.matchScore.toFixed(2)}%</span></div>`;
                }
                
                // 添加反馈按钮
                answerHtml += buildFeedbackButtons(item.id, item.thumbsUp, item.thumbsDown);
                
                addMessageHtml(answerHtml, 'ai');
            });
        }
    } catch (error) {
        console.error('加载聊天历史失败:', error);
    }
}

// ========== 发送消息（SSE流式） ==========

function sendMessage() {
    const input = document.getElementById('questionInput');
    const question = input.value.trim();
    if (!question) return;
            
    const memoryEnabled = document.getElementById('memoryToggle').checked;
    addMessage(question, 'user');
    input.value = '';
            
    const container = document.getElementById('chatMessages');
    
    // 创建思考中容器
    const thinkingDiv = document.createElement('div');
    thinkingDiv.className = 'message ai';
    thinkingDiv.id = 'thinking-box';
    thinkingDiv.innerHTML = '<div class="thinking-indicator"><div class="thinking-dots"><span></span><span></span><span></span></div><span class="thinking-text">思考中...</span><span class="thinking-time">0s</span></div>';
    container.appendChild(thinkingDiv);
    container.scrollTop = container.scrollHeight;
    
    // 开始计时
    let seconds = 0;
    const timeEl = thinkingDiv.querySelector('.thinking-time');
    const thinkTimer = setInterval(() => {
        seconds++;
        if (timeEl) timeEl.textContent = seconds + 's';
    }, 1000);
    
    let fullText = '';
    let meta = null;
    let streamDiv = null;
    let contentEl = null;
    let gotFirstChunk = false;
            
    // 双重 requestAnimationFrame 确保在下一帧绘制后再执行
    requestAnimationFrame(() => {
        requestAnimationFrame(() => {
            startSSEConnection();
        });
    });
    
    function startSSEConnection() {
        const model = document.getElementById('modelSelect').value;
        const params = new URLSearchParams({
            question: question,
            sessionId: sessionId,
            memoryEnabled: memoryEnabled,
            model: model
        });
                
        const eventSource = new EventSource(API_BASE + '/chat/stream?' + params.toString());
        
        // 当收到第一个 chunk 时，隐藏思考中，创建回复框
        function onFirstChunk() {
            clearInterval(thinkTimer);
            const box = document.getElementById('thinking-box');
            if (box) box.style.display = 'none';
            streamDiv = document.createElement('div');
            streamDiv.className = 'message ai';
            streamDiv.innerHTML = '<div class="answer-content streaming-content"></div>';
            container.appendChild(streamDiv);
            contentEl = streamDiv.querySelector('.streaming-content');
            container.scrollTop = container.scrollHeight;
        }
                
        function appendStreamText(text) {
            fullText += text;
            if (contentEl) {
                contentEl.innerHTML = fullText.replace(/\n/g, '<br>');
                container.scrollTop = container.scrollHeight;
            }
        }
                
        eventSource.onmessage = function(event) {
            console.log('[SSE] 收到事件:', event.data);
            const data = JSON.parse(event.data);
            console.log('[SSE] 事件类型:', data.type);
                    
            if (data.type === 'start' || data.type === 'meta') {
                if (data.type === 'meta') meta = data;
                console.log('[SSE] 收到 start/meta，保持思考中显示');
            } else if (data.type === 'chunk') {
                console.log('[SSE] 收到 chunk，内容长度:', data.content ? data.content.length : 0);
                if (!gotFirstChunk && data.content && data.content.length > 1) {
                    gotFirstChunk = true;
                    console.log('[SSE] 第一个有效 chunk，隐藏思考中，创建回复框');
                    onFirstChunk();
                }
                if (gotFirstChunk) {
                    appendStreamText(data.content);
                }
            } else if (data.type === 'done') {
                console.log('[SSE] 收到 done');
                clearInterval(thinkTimer);
                if (!gotFirstChunk) {
                    gotFirstChunk = true;
                    onFirstChunk();
                }
                
                // 解析 sources
                let sourcesArr = [];
                if (data.sources) {
                    if (typeof data.sources === 'string') {
                        sourcesArr = data.sources.split('; ').filter(s => s.trim());
                    } else if (Array.isArray(data.sources)) {
                        sourcesArr = data.sources;
                    }
                }
                        
                // 解析 quotes
                let quotesArr = data.quotes || [];
                if (typeof quotesArr === 'string') {
                    try { quotesArr = JSON.parse(quotesArr); } catch(e) { quotesArr = []; }
                }
                        
                // 构建最终 HTML
                let answerHtml = `<div class="answer-content">${data.answer.replace(/\n/g, '<br>')}</div>`;
                        
                if (sourcesArr.length > 0) {
                    answerHtml += `
                        <div class="sources-section">
                            <div class="sources-label">📚 来源文件：</div>
                            <div class="sources-list">${sourcesArr.map(s => `<div class="source-item">📄 ${s}</div>`).join('')}</div>
                        </div>
                    `;
                }
                        
                if (quotesArr.length > 0) {
                    answerHtml += `
                        <div class="quotes-section">
                            <div class="quotes-label">💬 引用原文：</div>
                            ${quotesArr.map(q => `<div class="quote-item">"${q}"</div>`).join('')}
                        </div>
                    `;
                }
                        
                if (meta) {
                    if (meta.matchScore !== null || meta.recallRate !== null) {
                        answerHtml += `
                            <div class="metrics-section">
                                ${meta.matchScore !== null ? `<span class="metric-item">匹配度: ${Number(meta.matchScore).toFixed(2)}%</span>` : ''}
                                ${meta.recallRate !== null ? `<span class="metric-item">📊 召回率: ${Number(meta.recallRate).toFixed(2)}%</span>` : ''}
                            </div>
                        `;
                    }
                }
                        
                answerHtml += buildFeedbackButtons(data.recordId, null, null);
                streamDiv.innerHTML = answerHtml;
                        
                eventSource.close();
            } else if (data.type === 'error') {
                clearInterval(thinkTimer);
                const box = document.getElementById('thinking-box');
                if (box) box.style.display = 'none';
                if (!gotFirstChunk) {
                    gotFirstChunk = true;
                    onFirstChunk();
                }
                streamDiv.innerHTML = `<div class="answer-content" style="color:#e74c3c">错误：${data.message}</div>`;
                eventSource.close();
            }
        };
                
        eventSource.onerror = function(e) {
            console.log('[SSE] onerror 触发, readyState:', eventSource.readyState);
            if (eventSource.readyState === EventSource.CLOSED) {
                clearInterval(thinkTimer);
                if (!gotFirstChunk) {
                    gotFirstChunk = true;
                    onFirstChunk();
                    streamDiv.innerHTML = '<div class="answer-content" style="color:#e74c3c">连接中断，请重试。</div>';
                }
                eventSource.close();
            } else {
                console.log('[SSE] onerror 忽略，连接仍活跃');
            }
        };
    }
}

// ========== 消息渲染 ==========

function addMessage(text, type) {
    const container = document.getElementById('chatMessages');
    const messageDiv = document.createElement('div');
    messageDiv.className = 'message ' + type;
    messageDiv.textContent = text;
    container.appendChild(messageDiv);
    container.scrollTop = container.scrollHeight;
}

function addMessageHtml(htmlContent, type) {
    const container = document.getElementById('chatMessages');
    const messageDiv = document.createElement('div');
    messageDiv.className = 'message ' + type;
    messageDiv.innerHTML = htmlContent;
    container.appendChild(messageDiv);
    container.scrollTop = container.scrollHeight;
}

// ========== 反馈系统 ==========

function buildFeedbackButtons(recordId, thumbsUp, thumbsDown) {
    const upClass = thumbsUp ? 'active-up' : '';
    const downClass = thumbsDown ? 'active-down' : '';
    const upDisabled = (thumbsUp || thumbsDown) ? 'disabled' : '';
    const downDisabled = (thumbsUp || thumbsDown) ? 'disabled' : '';
    
    return `
        <div class="feedback-buttons">
            <button class="feedback-btn ${upClass}" ${upDisabled} onclick="submitFeedback(${recordId}, 'up', this)">
                👍 赞
            </button>
            <button class="feedback-btn ${downClass}" ${downDisabled} onclick="submitFeedback(${recordId}, 'down', this)">
                👎 踩
            </button>
        </div>
    `;
}

async function submitFeedback(recordId, type, btn) {
    try {
        const body = {};
        if (type === 'up') {
            body.thumbsUp = true;
        } else {
            body.thumbsDown = true;
        }
        
        const response = await fetch(API_BASE + '/chat/' + recordId + '/feedback', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(body)
        });
        
        const result = await response.json();
        if (result.success) {
            const feedbackDiv = btn.parentElement;
            const buttons = feedbackDiv.querySelectorAll('.feedback-btn');
            
            buttons.forEach(b => {
                b.disabled = true;
                b.classList.remove('active-up', 'active-down');
            });
            
            if (result.thumbsUp) {
                buttons[0].classList.add('active-up');
            } else if (result.thumbsDown) {
                buttons[1].classList.add('active-down');
            }
        }
    } catch (error) {
        console.error('提交反馈失败:', error);
    }
}

// ========== 清空对话 ==========

async function clearChat() {
    if (!confirm('确定要清空对话历史吗？')) return;
    
    try {
        await fetch(API_BASE + '/chat/clear', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ sessionId: sessionId })
        });
        
        document.getElementById('chatMessages').innerHTML = '';
        sessionId = generateSessionId();
    } catch (error) {
        console.error('清空失败:', error);
    }
}
