/**
 * ============================================
 * 知识库系统 - 基础管理页面模块
 * ============================================
 * 功能：模型配置CRUD、模型测试、统计概览
 */

// ========== 全局变量 ==========
let allModels = [];

const vendorDefaults = {
    '阿里通义': {
        apiUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
        chatApiUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions',
        embeddingApiUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1/embeddings'
    },
    '百度文心': {
        apiUrl: 'https://aip.baidubce.com/rpc/2.0/ai_custom/v1',
        chatApiUrl: 'https://aip.baidubce.com/rpc/2.0/ai_custom/v1/wenxinworkshop/chat',
        embeddingApiUrl: 'https://aip.baidubce.com/rpc/2.0/ai_custom/v1/wenxinworkshop/embeddings'
    },
    'OpenAI': {
        apiUrl: 'https://api.openai.com/v1',
        chatApiUrl: 'https://api.openai.com/v1/chat/completions',
        embeddingApiUrl: 'https://api.openai.com/v1/embeddings'
    },
    'DeepSeek': {
        apiUrl: 'https://api.deepseek.com/v1',
        chatApiUrl: 'https://api.deepseek.com/v1/chat/completions',
        embeddingApiUrl: 'https://api.deepseek.com/v1/embeddings'
    },
    '其他': { apiUrl: '', chatApiUrl: '', embeddingApiUrl: '' }
};

// ========== 模型列表 ==========

async function loadModelList() {
    try {
        const response = await fetch(API_BASE + '/model/list');
        allModels = await response.json();
        renderModelCards();
    } catch (e) { console.error('Load models failed:', e); }
}

async function loadModelStats() {
    try {
        const response = await fetch(API_BASE + '/model/stats');
        const stats = await response.json();
        document.getElementById('modelStatsBar').innerHTML = `
            <div style="background:#f0f7ff;padding:12px 20px;border-radius:8px;min-width:120px;">
                <div style="font-size:20px;font-weight:bold;color:#1565c0;">${stats.totalModels}</div>
                <div style="font-size:12px;color:#666;">模型总数</div>
            </div>
            <div style="background:#f0fff4;padding:12px 20px;border-radius:8px;min-width:120px;">
                <div style="font-size:20px;font-weight:bold;color:#2e7d32;">${stats.enabledModels}</div>
                <div style="font-size:12px;color:#666;">已启用</div>
            </div>
            <div style="background:#fff8e1;padding:12px 20px;border-radius:8px;min-width:120px;">
                <div style="font-size:20px;font-weight:bold;color:#e65100;">${stats.totalCalls}</div>
                <div style="font-size:12px;color:#666;">总调用次数</div>
            </div>
            <div style="background:#fff0f0;padding:12px 20px;border-radius:8px;min-width:120px;">
                <div style="font-size:20px;font-weight:bold;color:#c62828;">${stats.totalErrors}</div>
                <div style="font-size:12px;color:#666;">总错误次数</div>
            </div>`;
    } catch (e) { console.error('Load stats failed:', e); }
}

// ========== 模型卡片渲染 ==========

function renderModelCards() {
    const container = document.getElementById('modelCardList');
    const vf = document.getElementById('vendorFilter').value;
    const sf = document.getElementById('statusFilter').value;
    let filtered = allModels;
    if (vf) filtered = filtered.filter(m => m.vendor === vf);
    if (sf === 'enabled') filtered = filtered.filter(m => m.enabled);
    if (sf === 'disabled') filtered = filtered.filter(m => !m.enabled);
    if (filtered.length === 0) {
        container.innerHTML = '<p style="color:#aaa;text-align:center;padding:40px;grid-column:1/-1;">暂无模型配置，点击"+ 新增模型"添加</p>';
        return;
    }
    const typeMap = { 'chat': '仅聊天', 'embedding': '仅嵌入', 'both': '聊天+嵌入' };
    container.innerHTML = filtered.map(m => {
        const sc = m.enabled ? '#4CAF50' : '#999';
        const st = m.enabled ? '● 已启用' : '○ 已禁用';
        const db = m.isDefault ? '<span style="background:#ff9800;color:white;padding:1px 8px;border-radius:3px;font-size:11px;margin-left:6px;">默认</span>' : '';
        const mk = m.apiKey ? m.apiKey.substring(0, 6) + '****' + m.apiKey.substring(m.apiKey.length - 4) : '';
        return `<div style="background:white;border:1px solid #e0e0e0;border-radius:10px;padding:16px;transition:box-shadow 0.2s;" onmouseover="this.style.boxShadow='0 4px 12px rgba(0,0,0,0.1)'" onmouseout="this.style.boxShadow='none'">
            <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">
                <div style="font-weight:bold;font-size:15px;">${m.modelName}${db}</div>
                <span style="color:${sc};font-size:12px;">${st}</span>
            </div>
            <div style="font-size:12px;color:#666;margin-bottom:4px;">厂家: ${m.vendor} | 类型: ${typeMap[m.modelType]||m.modelType}</div>
            <div style="font-size:12px;color:#666;margin-bottom:4px;">模型: ${m.modelId}</div>
            <div style="font-size:11px;color:#999;margin-bottom:8px;">Key: ${mk}</div>
            <div style="display:flex;gap:12px;font-size:11px;color:#888;margin-bottom:10px;">
                <span>调用:${m.totalCalls||0}</span><span>错误:${m.errorCount||0}</span><span>超时:${m.timeout||30000}ms</span><span>温度:${m.temperature||0.7}</span>
            </div>
            <div style="display:flex;gap:6px;flex-wrap:wrap;">
                <button class="btn" style="padding:3px 10px;font-size:11px;" onclick="editModel(${m.id})">编辑</button>
                <button class="btn" style="padding:3px 10px;font-size:11px;" onclick="toggleModel(${m.id})">${m.enabled?'禁用':'启用'}</button>
                ${!m.isDefault?'<button class="btn" style="padding:3px 10px;font-size:11px;" onclick="setDefaultModel('+m.id+')">设为默认</button>':''}
                <button class="btn" style="padding:3px 10px;font-size:11px;" onclick="testModel(${m.id})">测试</button>
                <button class="btn btn-danger" style="padding:3px 10px;font-size:11px;" onclick="deleteModel(${m.id})">删除</button>
            </div></div>`;
    }).join('');
}

// ========== 模型配置对话框 ==========

function openModelDialog() {
    document.getElementById('modelDialogTitle').textContent = '新增模型';
    document.getElementById('modelEditId').value = '';
    document.getElementById('md_testBtn').style.display = 'none';
    document.getElementById('md_modelName').value = '';
    document.getElementById('md_vendor').value = '阿里通义';
    document.getElementById('md_modelType').value = 'both';
    document.getElementById('md_modelId').value = '';
    document.getElementById('md_apiKey').value = '';
    document.getElementById('md_description').value = '';
    fillVendorDefaults();
    document.getElementById('md_maxPromptLength').value = '8000';
    document.getElementById('md_maxReplyLength').value = '4000';
    document.getElementById('md_maxConversationLength').value = '10';
    document.getElementById('md_maxTaskTime').value = '300';
    document.getElementById('md_errorRetryCount').value = '3';
    document.getElementById('md_timeout').value = '30000';
    document.getElementById('md_temperature').value = '0.7';
    document.getElementById('modelDialog').style.display = 'block';
}

function closeModelDialog() {
    document.getElementById('modelDialog').style.display = 'none';
}

function fillVendorDefaults() {
    const v = document.getElementById('md_vendor').value;
    const d = vendorDefaults[v] || {};
    document.getElementById('md_apiUrl').value = d.apiUrl||'';
    document.getElementById('md_chatApiUrl').value = d.chatApiUrl||'';
    document.getElementById('md_embeddingApiUrl').value = d.embeddingApiUrl||'';
}

// ========== 模型编辑 ==========

async function editModel(id) {
    try {
        const r = await fetch(API_BASE + '/model/' + id);
        const m = await r.json();
        document.getElementById('modelDialogTitle').textContent = '编辑模型';
        document.getElementById('modelEditId').value = m.id;
        document.getElementById('md_modelName').value = m.modelName||'';
        document.getElementById('md_vendor').value = m.vendor||'其他';
        document.getElementById('md_modelType').value = m.modelType||'both';
        document.getElementById('md_modelId').value = m.modelId||'';
        document.getElementById('md_apiUrl').value = m.apiUrl||'';
        document.getElementById('md_chatApiUrl').value = m.chatApiUrl||'';
        document.getElementById('md_embeddingApiUrl').value = m.embeddingApiUrl||'';
        document.getElementById('md_apiKey').value = m.apiKey||'';
        document.getElementById('md_maxPromptLength').value = m.maxPromptLength||8000;
        document.getElementById('md_maxReplyLength').value = m.maxReplyLength||4000;
        document.getElementById('md_maxConversationLength').value = m.maxConversationLength||10;
        document.getElementById('md_maxTaskTime').value = m.maxTaskTime||300;
        document.getElementById('md_errorRetryCount').value = m.errorRetryCount||3;
        document.getElementById('md_timeout').value = m.timeout||30000;
        document.getElementById('md_temperature').value = m.temperature||0.7;
        document.getElementById('md_description').value = m.description||'';
        document.getElementById('md_testBtn').style.display = 'inline-block';
        document.getElementById('modelDialog').style.display = 'block';
    } catch (e) { alert('加载失败: ' + e.message); }
}

// ========== 保存模型配置 ==========

async function saveModelConfig() {
    const editId = document.getElementById('modelEditId').value;
    const config = {
        modelName: document.getElementById('md_modelName').value.trim(),
        vendor: document.getElementById('md_vendor').value,
        modelType: document.getElementById('md_modelType').value,
        modelId: document.getElementById('md_modelId').value.trim(),
        apiUrl: document.getElementById('md_apiUrl').value.trim(),
        chatApiUrl: document.getElementById('md_chatApiUrl').value.trim(),
        embeddingApiUrl: document.getElementById('md_embeddingApiUrl').value.trim(),
        apiKey: document.getElementById('md_apiKey').value.trim(),
        maxPromptLength: parseInt(document.getElementById('md_maxPromptLength').value)||8000,
        maxReplyLength: parseInt(document.getElementById('md_maxReplyLength').value)||4000,
        maxConversationLength: parseInt(document.getElementById('md_maxConversationLength').value)||10,
        maxTaskTime: parseInt(document.getElementById('md_maxTaskTime').value)||300,
        errorRetryCount: parseInt(document.getElementById('md_errorRetryCount').value)||3,
        timeout: parseInt(document.getElementById('md_timeout').value)||30000,
        temperature: parseFloat(document.getElementById('md_temperature').value)||0.7,
        description: document.getElementById('md_description').value.trim(),
        enabled: true, isDefault: false
    };
    if (!config.modelName || !config.modelId || !config.apiKey) {
        alert('请填写必填项：模型名称、模型标识、API 密钥'); return;
    }
    try {
        const url = editId ? API_BASE+'/model/'+editId : API_BASE+'/model';
        const method = editId ? 'PUT' : 'POST';
        const r = await fetch(url, { method, headers:{'Content-Type':'application/json'}, body:JSON.stringify(config) });
        if (r.ok) { alert(editId?'更新成功！':'添加成功！'); closeModelDialog(); loadModelList(); loadModelStats(); }
        else { alert('保存失败: ' + await r.text()); }
    } catch (e) { alert('保存失败: ' + e.message); }
}

// ========== 模型操作 ==========

async function toggleModel(id) {
    try { await fetch(API_BASE+'/model/'+id+'/toggle',{method:'POST'}); loadModelList(); }
    catch(e){alert('操作失败:'+e.message);}
}

async function setDefaultModel(id) {
    try { await fetch(API_BASE+'/model/'+id+'/set-default',{method:'POST'}); loadModelList(); }
    catch(e){alert('操作失败:'+e.message);}
}

async function deleteModel(id) {
    if(!confirm('确定删除？'))return;
    try{await fetch(API_BASE+'/model/'+id,{method:'DELETE'});loadModelList();loadModelStats();}
    catch(e){alert('删除失败:'+e.message);}
}

// ========== 模型测试 ==========

async function testModel(id) {
    const btn = event.target; btn.disabled=true; btn.textContent='测试中...';
    try {
        const r = await fetch(API_BASE+'/model/'+id+'/test',{method:'POST'});
        const result = await r.json();
        alert(result.success ? '连接成功！\n响应时间:'+result.responseTime+'ms' : '连接失败！\n'+(result.message||'未知错误'));
    } catch(e){alert('测试失败:'+e.message);}
    btn.disabled=false; btn.textContent='测试'; loadModelList();
}

async function testModelConnection() {
    const editId = document.getElementById('modelEditId').value;
    const apiKey = document.getElementById('md_apiKey').value.trim();
    const modelId = document.getElementById('md_modelId').value.trim();
    if (!modelId) { alert('请先填写模型标识'); return; }
    if (!apiKey && !editId) { alert('请先填写 API 密钥'); return; }
    const btn = document.getElementById('md_testBtn'); btn.disabled=true; btn.textContent='测试中...';
    try {
        const payload = {
            chatApiUrl: document.getElementById('md_chatApiUrl').value.trim(),
            apiUrl: document.getElementById('md_apiUrl').value.trim(),
            modelId: modelId,
            apiKey: apiKey
        };
        if (editId) payload.id = parseInt(editId);
        const r = await fetch(API_BASE+'/test',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)});
        const result = await r.json();
        alert(result.success ? '连接成功！\n响应时间:'+result.responseTime+'ms' : '连接失败！\n'+(result.message||''));
    } catch(e){alert('测试失败:'+e.message);}
    btn.disabled=false; btn.textContent='测试连接';
}
