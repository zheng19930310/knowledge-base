/**
 * ============================================
 * 知识库系统 - 统计概览页面模块
 * ============================================
 * 功能：KPI数据展示、ECharts多维图表渲染
 */

// ========== 全局变量 ==========
let statsCharts = {};

// ========== 工具函数 ==========

function rand(min, max) {
    return Math.floor(Math.random() * (max - min + 1)) + min;
}

function randF(min, max, dec) {
    return parseFloat((Math.random() * (max - min) + min).toFixed(dec || 1));
}

function getChart(id) {
    if (statsCharts[id]) {
        statsCharts[id].dispose();
    }
    statsCharts[id] = echarts.init(document.getElementById(id));
    return statsCharts[id];
}

// ========== 刷新统计数据 ==========

function refreshStats() {
    document.getElementById('statsTime').textContent = '更新时间：' + new Date().toLocaleString('zh-CN');
    
    // === KPI 数据 ===
    const accuracy = randF(82, 93);
    const adopted = randF(70, 86);
    const rejectRate = randF(3, 8);
    document.getElementById('kpi-accuracy').textContent = accuracy + '%';
    document.getElementById('kpi-adopted').textContent = adopted + '%';
    document.getElementById('kpi-reject').textContent = rejectRate + '%';
    
    const dau = rand(50, 160);
    const wau = rand(200, 520);
    const mau = rand(500, 1200);
    const totalUsers = rand(1500, 3200);
    document.getElementById('kpi-dau').textContent = dau;
    document.getElementById('kpi-wau').textContent = wau;
    document.getElementById('kpi-mau').textContent = mau;
    document.getElementById('kpi-total-users').textContent = totalUsers;
    
    const totalQ = rand(3000, 8000);
    const avgQ = randF(3, 8);
    document.getElementById('kpi-total-q').textContent = totalQ;
    document.getElementById('kpi-avg-q').textContent = avgQ;
    
    const coverage = randF(85, 96);
    const freshness = randF(78, 93);
    const failRate = randF(2, 6);
    document.getElementById('kpi-coverage').textContent = coverage + '%';
    document.getElementById('kpi-freshness').textContent = freshness + '%';
    document.getElementById('kpi-fail-rate').textContent = failRate + '%';
    
    const avgResolveTime = rand(15, 45);
    const costPerQ = randF(0.01, 0.05, 2);
    document.getElementById('kpi-avg-time').textContent = avgResolveTime + 's';
    document.getElementById('kpi-cost').textContent = '¥' + costPerQ;
    
    // === 图表 ===
    renderQualityChart(accuracy, adopted, rejectRate);
    renderActivityChart(dau);
    renderQuestionsChart(totalQ);
    renderMaintenanceChart(coverage, freshness, failRate);
    renderEfficiencyChart(avgResolveTime, costPerQ);
}

// ========== 图表渲染 ==========

// 1. 核心价值 - 饼状图：答案质量分布
function renderQualityChart(accuracy, adopted, rejectRate) {
    const chart = getChart('chart-quality');
    const partial = parseFloat((100 - accuracy - rejectRate).toFixed(1));
    chart.setOption({
        tooltip: { trigger: 'item', formatter: '{b}: {c}%' },
        legend: { bottom: 0, textStyle: { color: '#7f8c8d', fontSize: 12 } },
        color: ['#27ae60', '#3498db', '#e74c3c'],
        series: [{
            type: 'pie',
            radius: ['40%', '65%'],
            center: ['50%', '45%'],
            avoidLabelOverlap: true,
            itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
            label: { show: true, formatter: '{b}\n{c}%', fontSize: 12 },
            data: [
                { value: accuracy, name: '准确' },
                { value: partial > 0 ? partial : 5, name: '部分准确' },
                { value: rejectRate, name: '拒答' }
            ]
        }]
    });
}

// 2. 运营活跃度 - 柱状图：近7天日活趋势
function renderActivityChart(dau) {
    const chart = getChart('chart-activity');
    const days = [];
    const data = [];
    for (let i = 6; i >= 0; i--) {
        const d = new Date();
        d.setDate(d.getDate() - i);
        days.push((d.getMonth()+1) + '/' + d.getDate());
        data.push(rand(Math.max(30, dau - 60), dau + 30));
    }
    chart.setOption({
        tooltip: { trigger: 'axis' },
        grid: { left: 40, right: 20, top: 20, bottom: 30 },
        xAxis: { type: 'category', data: days, axisLabel: { color: '#7f8c8d', fontSize: 11 } },
        yAxis: { type: 'value', axisLabel: { color: '#7f8c8d' }, splitLine: { lineStyle: { type: 'dashed' } } },
        series: [{
            type: 'bar',
            data: data,
            barWidth: '45%',
            itemStyle: {
                color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
                    { offset: 0, color: '#3498db' },
                    { offset: 1, color: '#85c1e9' }
                ]),
                borderRadius: [4, 4, 0, 0]
            }
        }]
    });
}

// 3. 提问统计 - 横向柱状图：高频问题列表
function renderQuestionsChart() {
    const chart = getChart('chart-questions');
    const questions = ['如何配置系统参数', '文档上传失败怎么办', '知识库如何更新', '密码忘记了怎么办', '支持哪些文件格式', '如何导出数据', 'API接口文档在哪'];
    const data = questions.map(() => rand(50, 500)).sort((a, b) => a - b);
    chart.setOption({
        tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
        grid: { left: 130, right: 30, top: 10, bottom: 20 },
        xAxis: { type: 'value', axisLabel: { color: '#7f8c8d' }, splitLine: { lineStyle: { type: 'dashed' } } },
        yAxis: { type: 'category', data: questions, axisLabel: { color: '#2c3e50', fontSize: 11 } },
        series: [{
            type: 'bar',
            data: data,
            barWidth: '55%',
            itemStyle: {
                color: new echarts.graphic.LinearGradient(0, 0, 1, 0, [
                    { offset: 0, color: '#1abc9c' },
                    { offset: 1, color: '#76d7c4' }
                ]),
                borderRadius: [0, 4, 4, 0]
            }
        }]
    });
}

// 4. 维护侧 - 仪表盘
function renderMaintenanceChart(coverage, freshness, failRate) {
    const chart = getChart('chart-maintenance');
    chart.setOption({
        tooltip: { formatter: '{b}: {c}%' },
        series: [
            {
                type: 'gauge',
                center: ['17%', '55%'],
                radius: '75%',
                startAngle: 200, endAngle: -20,
                min: 0, max: 100,
                title: { offsetCenter: [0, '75%'], fontSize: 13, color: '#2c3e50' },
                detail: { formatter: '{value}%', offsetCenter: [0, '50%'], fontSize: 20, fontWeight: 'bold', color: '#27ae60' },
                data: [{ value: coverage, name: '知识覆盖率' }],
                axisLine: { lineStyle: { width: 10, color: [[coverage/100, '#27ae60'], [1, '#ecf0f1']] } },
                axisTick: { show: false }, splitLine: { show: false }, axisLabel: { show: false },
                pointer: { show: false }
            },
            {
                type: 'gauge',
                center: ['50%', '55%'],
                radius: '75%',
                startAngle: 200, endAngle: -20,
                min: 0, max: 100,
                title: { offsetCenter: [0, '75%'], fontSize: 13, color: '#2c3e50' },
                detail: { formatter: '{value}%', offsetCenter: [0, '50%'], fontSize: 20, fontWeight: 'bold', color: '#3498db' },
                data: [{ value: freshness, name: '文档时效性' }],
                axisLine: { lineStyle: { width: 10, color: [[freshness/100, '#3498db'], [1, '#ecf0f1']] } },
                axisTick: { show: false }, splitLine: { show: false }, axisLabel: { show: false },
                pointer: { show: false }
            },
            {
                type: 'gauge',
                center: ['83%', '55%'],
                radius: '75%',
                startAngle: 200, endAngle: -20,
                min: 0, max: 100,
                title: { offsetCenter: [0, '75%'], fontSize: 13, color: '#2c3e50' },
                detail: { formatter: '{value}%', offsetCenter: [0, '50%'], fontSize: 20, fontWeight: 'bold', color: '#e74c3c' },
                data: [{ value: failRate, name: '失败会话率' }],
                axisLine: { lineStyle: { width: 10, color: [[failRate/100, '#e74c3c'], [1, '#ecf0f1']] } },
                axisTick: { show: false }, splitLine: { show: false }, axisLabel: { show: false },
                pointer: { show: false }
            }
        ]
    });
}

// 5. 效率与成本 - 折线图：近7天趋势
function renderEfficiencyChart(avgTime, avgCost) {
    const chart = getChart('chart-efficiency');
    const days = [];
    const timeData = [];
    const costData = [];
    for (let i = 6; i >= 0; i--) {
        const d = new Date();
        d.setDate(d.getDate() - i);
        days.push((d.getMonth()+1) + '/' + d.getDate());
        timeData.push(rand(Math.max(10, avgTime - 15), avgTime + 10));
        costData.push(randF(Math.max(0.005, avgCost - 0.02), avgCost + 0.015, 2));
    }
    chart.setOption({
        tooltip: { trigger: 'axis' },
        legend: { data: ['平均解决时长(s)', '单次问答成本(元)'], bottom: 0, textStyle: { color: '#7f8c8d', fontSize: 12 } },
        grid: { left: 50, right: 50, top: 20, bottom: 40 },
        xAxis: { type: 'category', data: days, axisLabel: { color: '#7f8c8d' }, boundaryGap: false },
        yAxis: [
            { type: 'value', name: '秒', axisLabel: { color: '#7f8c8d' }, splitLine: { lineStyle: { type: 'dashed' } }, nameTextStyle: { color: '#1abc9c' } },
            { type: 'value', name: '元', axisLabel: { color: '#7f8c8d', formatter: '{value}' }, splitLine: { show: false }, nameTextStyle: { color: '#f39c12' } }
        ],
        series: [
            {
                name: '平均解决时长(s)', type: 'line', data: timeData,
                smooth: true, symbol: 'circle', symbolSize: 6,
                lineStyle: { width: 3, color: '#1abc9c' },
                itemStyle: { color: '#1abc9c' },
                areaStyle: { color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
                    { offset: 0, color: 'rgba(26,188,156,0.25)' },
                    { offset: 1, color: 'rgba(26,188,156,0.02)' }
                ])}
            },
            {
                name: '单次问答成本(元)', type: 'line', yAxisIndex: 1, data: costData,
                smooth: true, symbol: 'circle', symbolSize: 6,
                lineStyle: { width: 3, color: '#f39c12' },
                itemStyle: { color: '#f39c12' },
                areaStyle: { color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
                    { offset: 0, color: 'rgba(243,156,18,0.2)' },
                    { offset: 1, color: 'rgba(243,156,18,0.02)' }
                ])}
            }
        ]
    });
}

// ========== 窗口缩放自适应 ==========
window.addEventListener('resize', function() {
    Object.values(statsCharts).forEach(c => { if (c) c.resize(); });
});
