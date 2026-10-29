/**
 * ============================================
 * 知识库系统 - 文档管理页面模块
 * ============================================
 * 功能：文件上传、文档列表、同步进度、向量管理
 */

// ========== 全局变量 ==========
let progressInterval = null;

// ========== 文件上传 ==========

async function uploadFile(event) {
    const file = event.target.files[0];
    if (!file) return;
    
    const formData = new FormData();
    formData.append('file', file);
    
    try {
        const response = await fetch(API_BASE + '/documents/upload', {
            method: 'POST',
            body: formData
        });
        
        const result = await response.json();
        if (result.success) {
            alert('文件上传成功！');
            loadDocuments();
        } else {
            alert('上传失败：' + result.message);
        }
    } catch (error) {
        alert('上传错误：' + error.message);
    }
}

// ========== 文档列表 ==========

async function loadDocuments() {
    try {
        const response = await fetch(API_BASE + '/documents');
        const result = await response.json();
        
        if (result.success) {
            const tbody = document.getElementById('documentList');
            tbody.innerHTML = '';
            
            result.data.forEach(doc => {
                const row = document.createElement('tr');
                row.innerHTML = `
                    <td>${doc.originalFileName}</td>
                    <td>${doc.fileType}</td>
                    <td>${formatFileSize(doc.fileSize)}</td>
                    <td>${new Date(doc.uploadTime).toLocaleString()}</td>
                    <td>${doc.syncedToVector ? '已同步' : '未同步'}</td>
                    <td>
                        <button class="btn btn-success" onclick="syncDocument(${doc.id})">同步</button>
                        <button class="btn btn-primary" onclick="removeFromVector(${doc.id})">移除向量</button>
                        <button class="btn btn-danger" onclick="deleteDocument(${doc.id})">删除</button>
                    </td>
                `;
                tbody.appendChild(row);
            });
        }
    } catch (error) {
        console.error('加载文档列表失败:', error);
    }
}

// ========== 文档删除 ==========

async function deleteDocument(id) {
    if (!confirm('确定要删除这个文档吗？')) return;
    
    try {
        const response = await fetch(API_BASE + '/documents/' + id, {
            method: 'DELETE'
        });
        
        const result = await response.json();
        if (result.success) {
            alert('删除成功');
            loadDocuments();
        } else {
            alert('删除失败：' + result.message);
        }
    } catch (error) {
        alert('删除错误：' + error.message);
    }
}

// ========== 文档同步 ==========

async function syncDocument(id) {
    try {
        const response = await fetch(API_BASE + '/documents/' + id + '/sync', {
            method: 'POST'
        });
        
        const result = await response.json();
        if (result.success) {
            showProgressDialog(id);
        } else {
            alert('同步失败：' + result.message);
        }
    } catch (error) {
        alert('同步错误：' + error.message);
    }
}

// ========== 同步进度对话框 ==========

function showProgressDialog(documentId) {
    const dialog = document.createElement('div');
    dialog.id = 'progress-dialog';
    dialog.style.cssText = `
        position: fixed;
        top: 0;
        left: 0;
        width: 100%;
        height: 100%;
        background: rgba(0, 0, 0, 0.5);
        display: flex;
        align-items: center;
        justify-content: center;
        z-index: 10000;
    `;
    
    dialog.innerHTML = `
        <div style="
            background: white;
            padding: 30px;
            border-radius: 10px;
            min-width: 400px;
            box-shadow: 0 4px 6px rgba(0, 0, 0, 0.1);
        ">
            <h3 style="margin-top: 0; margin-bottom: 20px;">文档同步进度</h3>
            <div id="progress-info" style="margin-bottom: 15px;">
                <p><strong>文件：</strong><span id="progress-file-name">加载中...</span></p>
                <p><strong>状态：</strong><span id="progress-status">处理中...</span></p>
            </div>
            <div style="margin-bottom: 15px;">
                <div style="
                    background: #f0f0f0;
                    border-radius: 10px;
                    height: 20px;
                    overflow: hidden;
                ">
                    <div id="progress-bar" style="
                        background: linear-gradient(90deg, #4CAF50, #45a049);
                        height: 100%;
                        width: 0%;
                        transition: width 0.3s;
                        text-align: center;
                        line-height: 20px;
                        color: white;
                        font-size: 12px;
                        font-weight: bold;
                    ">0%</div>
                </div>
            </div>
            <p id="progress-message" style="color: #666; font-size: 14px;">正在初始化...</p>
            <button onclick="closeProgressDialog()" style="
                margin-top: 15px;
                padding: 8px 20px;
                background: #2196F3;
                color: white;
                border: none;
                border-radius: 5px;
                cursor: pointer;
                display: none;
            " id="progress-close-btn">关闭</button>
        </div>
    `;
    
    document.body.appendChild(dialog);
    
    // 开始轮询进度
    progressInterval = setInterval(() => {
        updateProgress(documentId);
    }, 1000);
    
    // 立即获取一次进度
    updateProgress(documentId);
}

async function updateProgress(documentId) {
    try {
        const response = await fetch(API_BASE + '/documents/' + documentId + '/sync-progress');
        const result = await response.json();
        
        if (result.success && result.data) {
            const progress = result.data;
            
            document.getElementById('progress-file-name').textContent = progress.fileName || '未知文件';
            
            const progressBar = document.getElementById('progress-bar');
            progressBar.style.width = progress.progress + '%';
            progressBar.textContent = progress.progress + '%';
            
            const statusElement = document.getElementById('progress-status');
            if (progress.status === 'COMPLETED') {
                statusElement.textContent = '✅ 完成';
                statusElement.style.color = '#4CAF50';
            } else if (progress.status === 'FAILED') {
                statusElement.textContent = '❌ 失败';
                statusElement.style.color = '#f44336';
            } else {
                statusElement.textContent = '⏳ 处理中';
                statusElement.style.color = '#2196F3';
            }
            
            document.getElementById('progress-message').textContent = progress.message || '处理中...';
            
            if (progress.status === 'COMPLETED' || progress.status === 'FAILED') {
                clearInterval(progressInterval);
                document.getElementById('progress-close-btn').style.display = 'inline-block';
                setTimeout(() => { loadDocuments(); }, 2000);
            }
        }
    } catch (error) {
        console.error('获取进度失败:', error);
    }
}

function closeProgressDialog() {
    const dialog = document.getElementById('progress-dialog');
    if (dialog) {
        dialog.remove();
    }
    if (progressInterval) {
        clearInterval(progressInterval);
        progressInterval = null;
    }
    loadDocuments();
}

// ========== 向量库管理 ==========

async function removeFromVector(id) {
    try {
        const response = await fetch(API_BASE + '/documents/' + id + '/remove-from-vector', {
            method: 'POST'
        });
        
        const result = await response.json();
        if (result.success) {
            alert('已从矢量库移除');
            loadDocuments();
        } else {
            alert('移除失败：' + result.message);
        }
    } catch (error) {
        alert('移除错误：' + error.message);
    }
}
