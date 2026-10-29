// 沙盒检测 - 前端逻辑
let eventSource = null;
let timerInterval = null;
let startTime = 0;

function startLifecycle(mode) {
    // 禁用所有按钮
    document.querySelectorAll('.btn-sandbox').forEach(btn => btn.disabled = true);

    // 打开模态框
    const modal = document.getElementById('lifecycleModal');
    modal.style.display = 'flex';
    const titles = {
        'tool': '🔧 Tool 方式 - 沙盒生命周期',
        'mcp': '🔌 MCP 方式 - 沙盒生命周期',
        'code-interpreter': '🧮 Code Interpreter 模版 - 生命周期'
    };
    document.getElementById('modalTitle').textContent =
        titles[mode] || '沙盒生命周期';
    document.getElementById('timeline').innerHTML = '';
    document.getElementById('liveLog').innerHTML = '';

    // 状态 & 计时器
    const statusEl = document.getElementById('modalStatus');
    statusEl.textContent = '运行中';
    statusEl.className = 'status-badge running';
    startTimer();

    // 连接 SSE
    const url = '/api/sandbox/' + mode + '/lifecycle';
    eventSource = new EventSource(url);

    eventSource.addEventListener('step_start', function(e) {
        const data = JSON.parse(e.data);
        addTimelineStep(data);
        addLog('event-start', '[Step ' + data.step + '] ' + data.name + ' → ' + data.api);
    });

    eventSource.addEventListener('step_progress', function(e) {
        const data = JSON.parse(e.data);
        updateStepProgress(data.step, data.progress, data.message);
        addLog('', '  ├─ ' + data.message + ' (' + data.progress + '%)');
    });

    eventSource.addEventListener('step_complete', function(e) {
        const data = JSON.parse(e.data);
        completeStep(data.step, data.detail);
        addLog('event-complete', '  └─ ✅ ' + data.summary);
    });

    eventSource.addEventListener('all_done', function(e) {
        const data = JSON.parse(e.data);
        finishLifecycle('done', '✅ ' + data.message);
        addLog('event-complete', '\n🎉 ' + data.message);
    });

    eventSource.addEventListener('error', function(e) {
        try {
            const data = JSON.parse(e.data);
            finishLifecycle('error', '❌ 错误: ' + data.message);
            addLog('event-error', '❌ ' + data.message);
        } catch (ex) {
            finishLifecycle('error', '❌ 连接异常');
        }
    });

    eventSource.onerror = function() {
        if (eventSource.readyState === EventSource.CLOSED) return;
        finishLifecycle('error', '❌ SSE 连接中断');
    };
}

function addTimelineStep(data) {
    const timeline = document.getElementById('timeline');
    const stepEl = document.createElement('div');
    stepEl.className = 'timeline-step active';
    stepEl.id = 'step-' + data.step;
    stepEl.innerHTML = `
        <div class="step-header">
            <span class="step-name">${data.step}. ${data.name}</span>
            <span class="step-api">${data.api}</span>
        </div>
        <div class="step-desc">${data.description}</div>
        <div class="step-progress"><div class="step-progress-bar" id="progress-bar-${data.step}"></div></div>
        <div class="step-message" id="step-msg-${data.step}">等待中...</div>
    `;
    timeline.appendChild(stepEl);
    stepEl.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
}

function updateStepProgress(step, progress, message) {
    const bar = document.getElementById('progress-bar-' + step);
    const msg = document.getElementById('step-msg-' + step);
    if (bar) bar.style.width = progress + '%';
    if (msg) msg.textContent = message;
}

function completeStep(step, detail) {
    const el = document.getElementById('step-' + step);
    if (!el) return;
    el.className = 'timeline-step completed';
    const bar = document.getElementById('progress-bar-' + step);
    if (bar) bar.style.width = '100%';
    const msg = document.getElementById('step-msg-' + step);
    if (msg) msg.textContent = '✅ 完成';

    // 添加结果展示
    if (detail) {
        const resultDiv = document.createElement('div');
        resultDiv.className = 'step-result';
        resultDiv.textContent = detail;
        el.appendChild(resultDiv);
    }
    el.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
}

function addLog(className, text) {
    const log = document.getElementById('liveLog');
    const line = document.createElement('div');
    line.className = 'log-line' + (className ? ' ' + className : '');
    const time = new Date().toLocaleTimeString('zh-CN', { hour12: false });
    line.textContent = '[' + time + '] ' + text;
    log.appendChild(line);
    log.scrollTop = log.scrollHeight;
}

function finishLifecycle(status, message) {
    const statusEl = document.getElementById('modalStatus');
    statusEl.textContent = status === 'done' ? '完成' : '错误';
    statusEl.className = 'status-badge ' + status;

    stopTimer();
    if (eventSource) {
        eventSource.close();
        eventSource = null;
    }
    document.querySelectorAll('.btn-sandbox').forEach(btn => btn.disabled = false);
}

function closeModal() {
    document.getElementById('lifecycleModal').style.display = 'none';
    if (eventSource) {
        eventSource.close();
        eventSource = null;
    }
    stopTimer();
    document.querySelectorAll('.btn-sandbox').forEach(btn => btn.disabled = false);
}

function startTimer() {
    startTime = Date.now();
    timerInterval = setInterval(updateTimer, 1000);
}

function stopTimer() {
    if (timerInterval) {
        clearInterval(timerInterval);
        timerInterval = null;
    }
}

function updateTimer() {
    const elapsed = Math.floor((Date.now() - startTime) / 1000);
    const min = String(Math.floor(elapsed / 60)).padStart(2, '0');
    const sec = String(elapsed % 60).padStart(2, '0');
    document.getElementById('modalTimer').textContent = min + ':' + sec;
}
