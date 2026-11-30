<template>
  <div class="dashboard-container">
    <div class="dashboard-header">
      <h2>欢迎使用银行信贷额度管控平台</h2>
      <p>实时监控信贷额度使用情况，高效管控风险</p>
    </div>

    <div class="dashboard-stats">
      <el-row :gutter="20">
        <el-col :xs="24" :sm="12" :md="6" v-for="stat in stats" :key="stat.label">
          <div class="stat-card">
            <div class="stat-icon" :class="stat.cls">
              <el-icon><component :is="stat.icon" /></el-icon>
            </div>
            <div class="stat-content">
              <div class="stat-number">{{ stat.value }}</div>
              <div class="stat-label">{{ stat.label }}</div>
              <div class="stat-trend" :class="stat.trendUp ? 'up' : 'down'">
                {{ stat.trendUp ? '▲' : '▼' }} {{ stat.trend }} 较昨日
              </div>
            </div>
          </div>
        </el-col>
      </el-row>
    </div>

    <el-row :gutter="20" class="dashboard-charts">
      <el-col :xs="24" :lg="16">
        <div class="chart-container">
          <div class="chart-header"><h3>额度使用趋势</h3></div>
          <div id="quota-trend-chart" class="chart"></div>
        </div>
      </el-col>
      <el-col :xs="24" :lg="8">
        <div class="chart-container">
          <div class="chart-header"><h3>风险分布</h3></div>
          <div id="risk-distribution-chart" class="chart"></div>
        </div>
      </el-col>
    </el-row>

    <el-row :gutter="20">
      <el-col :xs="24" :lg="12">
        <div class="chart-container">
          <div class="chart-header"><h3>客户类型分布</h3></div>
          <div id="customer-type-chart" class="chart"></div>
        </div>
      </el-col>
      <el-col :xs="24" :lg="12">
        <div class="chart-container">
          <div class="chart-header"><h3>近期操作日志</h3></div>
          <div class="table-wrap">
          <el-table :data="recentLogs" style="width: 100%">
            <el-table-column prop="operator" label="操作人" width="120" />
            <el-table-column prop="operation" label="操作内容" show-overflow-tooltip />
            <el-table-column prop="time" label="时间" width="150" />
          </el-table>
          </div>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script>
import { ref, onMounted, onUnmounted } from 'vue'
import * as echarts from 'echarts'

const PALETTE = ['#0052D9', '#00B42A', '#FF7D00', '#722ED1', '#13C2C2']

export default {
  name: 'Dashboard',
  setup() {
    const stats = ref([
      { value: '1,245', label: '客户总数', icon: 'User', cls: 'tint-blue', trend: '1.2%', trendUp: true },
      { value: '¥8.6亿', label: '总额度', icon: 'Coin', cls: 'tint-green', trend: '0.8%', trendUp: true },
      { value: '234', label: '待审批', icon: 'Document', cls: 'tint-orange', trend: '3.1%', trendUp: false },
      { value: '12', label: '风险预警', icon: 'Warning', cls: 'tint-red', trend: '2', trendUp: false }
    ])
    const recentLogs = ref([
      { operator: '张三', operation: '新增客户：某某公司', time: '2026-02-05 10:30' },
      { operator: '李四', operation: '调整额度：某某公司', time: '2026-02-05 09:45' },
      { operator: '王五', operation: '处理风险预警', time: '2026-02-05 09:15' },
      { operator: '赵六', operation: '审批通过：额度申请', time: '2026-02-05 08:30' },
      { operator: '钱七', operation: '新增集团关系', time: '2026-02-04 17:20' }
    ])

    let quotaTrendChart = null
    let riskDistributionChart = null
    let customerTypeChart = null

    const initCharts = () => {
      quotaTrendChart = echarts.init(document.getElementById('quota-trend-chart'))
      quotaTrendChart.setOption({
        color: PALETTE,
        tooltip: { trigger: 'axis', valueFormatter: (v) => '¥' + Number(v).toLocaleString('zh-CN') },
        legend: { data: ['总额度', '已用额度', '可用额度'] },
        grid: { left: '3%', right: '4%', bottom: '3%', containLabel: true },
        xAxis: { type: 'category', boundaryGap: false, data: ['周一', '周二', '周三', '周四', '周五', '周六', '周日'] },
        yAxis: { type: 'value', axisLabel: { formatter: (v) => '¥' + (v / 10000).toLocaleString('zh-CN') + '万' } },
        series: [
          { name: '总额度', type: 'line', smooth: true, data: [12000000, 13200000, 10100000, 13400000, 9000000, 23000000, 21000000] },
          { name: '已用额度', type: 'line', smooth: true, areaStyle: { opacity: 0.08 }, data: [2200000, 1820000, 1910000, 2340000, 2900000, 3300000, 3100000] },
          { name: '可用额度', type: 'line', smooth: true, areaStyle: { opacity: 0.08 }, data: [9800000, 11380000, 8190000, 11060000, 6100000, 19700000, 17900000] }
        ]
      })

      riskDistributionChart = echarts.init(document.getElementById('risk-distribution-chart'))
      riskDistributionChart.setOption({
        color: ['#00B42A', '#FF7D00', '#F53F3F', '#722ED1'],
        tooltip: { trigger: 'item' },
        legend: { orient: 'horizontal', left: 'center', bottom: 0 },
        series: [{
          name: '风险等级', type: 'pie', radius: '55%', center: ['50%', '45%'],
          data: [
            { value: 1048, name: '低风险' },
            { value: 735, name: '中风险' },
            { value: 580, name: '高风险' },
            { value: 484, name: '危急风险' }
          ],
          emphasis: { itemStyle: { shadowBlur: 10, shadowOffsetX: 0, shadowColor: 'rgba(0, 0, 0, 0.5)' } }
        }]
      })

      customerTypeChart = echarts.init(document.getElementById('customer-type-chart'))
      customerTypeChart.setOption({
        color: ['#0052D9'],
        tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
        grid: { left: '3%', right: '4%', bottom: '3%', containLabel: true },
        xAxis: { type: 'value' },
        yAxis: { type: 'category', data: ['企业', '个人', '金融机构', '政府机构'] },
        series: [{ name: '客户数量', type: 'bar', label: { show: true, position: 'right' }, data: [800, 300, 100, 45] }]
      })
    }

    const resizeCharts = () => {
      quotaTrendChart?.resize()
      riskDistributionChart?.resize()
      customerTypeChart?.resize()
    }

    onMounted(() => {
      initCharts()
      window.addEventListener('resize', resizeCharts)
    })

    onUnmounted(() => {
      window.removeEventListener('resize', resizeCharts)
      quotaTrendChart?.dispose()
      riskDistributionChart?.dispose()
      customerTypeChart?.dispose()
    })

    return { stats, recentLogs }
  }
}
</script>

<style lang="scss" scoped>
.dashboard-container {
  padding: 0;
  .dashboard-header {
    margin-bottom: 20px;
    h2 { margin: 0 0 8px 0; font-size: 20px; color: #1d2129; font-weight: 600; }
    p { margin: 0; color: #86909c; font-size: 14px; }
  }
  .dashboard-stats {
    margin-bottom: 20px;
    .stat-card {
      display: flex;
      align-items: center;
      padding: 20px;
      background: #fff;
      border: 1px solid #e5e6eb;
      border-radius: 6px;
      box-shadow: 0 1px 2px 0 rgba(0, 0, 0, 0.03), 0 1px 6px -1px rgba(0, 0, 0, 0.02);
      transition: box-shadow 0.2s ease;
      &:hover { box-shadow: 0 4px 16px 0 rgba(0, 0, 0, 0.08); }
      .stat-icon {
        width: 48px;
        height: 48px;
        border-radius: 6px;
        display: flex;
        align-items: center;
        justify-content: center;
        margin-right: 16px;
        flex: none;
        .el-icon { font-size: 22px; }
        &.tint-blue { background: #e6eefc; color: #0052d9; }
        &.tint-green { background: #e6f7eb; color: #00b42a; }
        &.tint-orange { background: #fff3e6; color: #ff7d00; }
        &.tint-red { background: #fee8e8; color: #f53f3f; }
      }
      .stat-content {
        flex: 1;
        min-width: 0;
        .stat-number { font-size: 24px; font-weight: 600; color: #1d2129; margin-bottom: 2px; font-variant-numeric: tabular-nums; }
        .stat-label { font-size: 13px; color: #86909c; }
        .stat-trend { font-size: 12px; margin-top: 4px; &.up { color: #00b42a; } &.down { color: #f53f3f; } }
      }
    }
  }
  .dashboard-charts { margin-bottom: 20px; }
  .chart-container {
    background: #fff;
    border: 1px solid #e5e6eb;
    border-radius: 6px;
    box-shadow: 0 1px 2px 0 rgba(0, 0, 0, 0.03), 0 1px 6px -1px rgba(0, 0, 0, 0.02);
    padding: 20px;
    margin-bottom: 20px;
    .chart-header {
      margin-bottom: 15px;
      h3 { margin: 0; font-size: 16px; font-weight: 600; color: #1d2129; }
    }
    .chart { height: 300px; }
  }
  @media (max-width: 767px) {
    .chart-container .chart { height: 260px; }
    .dashboard-stats .stat-card { margin-bottom: 12px; }
  }
}
</style>
