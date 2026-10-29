/**
 * ============================================
 * 知识库系统 - 知识图谱页面模块
 * ============================================
 * 功能：ECharts力导向图渲染、图谱数据加载
 */

// ========== 全局变量 ==========
let graphChart = null;

// ========== 图谱加载 ==========

async function loadGraph() {
    try {
        const response = await fetch(API_BASE + '/graph');
        const result = await response.json();
        
        if (result.success && result.data) {
            renderGraph(result.data);
        }
    } catch (error) {
        console.error('加载图谱失败:', error);
    }
}

// ========== 图谱渲染 ==========

function renderGraph(data) {
    const container = document.getElementById('graph-container');
    
    if (!graphChart) {
        graphChart = echarts.init(container);
    }
    
    // 实体类型中英文映射
    const categoryMap = {
        'PERSON': '人物',
        'LOCATION': '地点',
        'ORGANIZATION': '组织',
        'TERM': '术语'
    };
    
    const categories = [
        {name: '人物'},
        {name: '地点'},
        {name: '组织'},
        {name: '术语'}
    ];
    
    const option = {
        title: {
            text: '知识图谱',
            left: 'center'
        },
        tooltip: {
            formatter: function(params) {
                if (params.dataType === 'node') {
                    return `<strong>${params.name}</strong><br/>类型：${categoryMap[params.data.category] || params.data.category}<br/>出现次数：${params.value}`;
                } else if (params.dataType === 'edge') {
                    return `关系：${params.data.relationType || '关联'}`;
                }
                return params.name;
            }
        },
        legend: {
            data: categories.map(c => c.name)
        },
        series: [{
            type: 'graph',
            layout: 'force',
            data: data.nodes.map(node => {
                const chineseCategory = categoryMap[node.category] || node.category;
                const categoryIndex = categories.findIndex(c => c.name === chineseCategory);
                
                console.log('节点:', node.name, '原始类型:', node.category, '转换后:', chineseCategory, '索引:', categoryIndex);
                
                return {
                    ...node,
                    category: categoryIndex >= 0 ? categoryIndex : 0
                };
            }),
            links: data.links,
            categories: categories,
            roam: true,
            label: {
                show: true,
                position: 'right'
            },
            force: {
                repulsion: 100,
                edgeLength: 150
            }
        }]
    };
    
    graphChart.setOption(option);
}
