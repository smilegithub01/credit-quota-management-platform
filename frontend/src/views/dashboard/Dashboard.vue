<template>
  <div class="dashboard">
    <!-- 页头 -->
    <div class="page-head">
      <div>
        <h2 class="page-head__title">工作台</h2>
        <p class="page-head__desc">{{ greeting }}，{{ username }} · 今天是 {{ today }}</p>
      </div>
      <div class="page-head__actions">
        <el-date-picker v-model="range" type="daterange" range-separator="至" start-placeholder="开始日期"
          end-placeholder="结束日期" size="default" :clearable="false" class="date-range" />
      </div>
    </div>

    <!-- 待办行动区：此刻该处理什么 -->
    <div class="action-strip">
      <div class="action-card" @click="$router.push('/approval')">
        <div class="action-card__icon action-card__icon--amber"><el-icon><DocumentChecked /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">待我审批</span>
          <span class="action-card__value">{{ summary.pendingApprovals ?? 0 }}<small>件</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" @click="$router.push('/risk/warning')">
        <div class="action-card__icon action-card__icon--red"><el-icon><Bell /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">未处理预警</span>
          <span class="action-card__value">{{ summary.unhandledWarnings ?? 0 }}<small>件</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" @click="$router.push('/risk/monitor')">
        <div class="action-card__icon action-card__icon--blue"><el-icon><Monitor /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">监控中指标</span>
          <span class="action-card__value">{{ summary.monitoringIndexes ?? 0 }}<small>项</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" @click="$router.push('/postloan/inspection')">
        <div class="action-card__icon action-card__icon--amber"><el-icon><Calendar /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">逾期未检</span>
          <span class="action-card__value">{{ postloan.inspectionOverdue ?? 0 }}<small>次</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" @click="$router.push('/postloan/overdue')">
        <div class="action-card__icon action-card__icon--red"><el-icon><AlarmClock /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">未结清逾期</span>
          <span class="action-card__value">{{ postloan.overdueCount ?? 0 }}<small>笔</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" @click="$router.push('/postloan/review')">
        <div class="action-card__icon action-card__icon--blue"><el-icon><Stamp /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">待审批年审</span>
          <span class="action-card__value">{{ postloan.annualReviewPending ?? 0 }}<small>笔</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
    </div>

    <!-- KPI -->
    <el-row :gutter="16" class="kpi-row">
      <el-col :xs="12" :sm="12" :md="6" v-for="stat in stats" :key="stat.label">
        <div class="kpi">
          <div class="kpi__top">
            <span class="kpi__label">{{ stat.label }}</span>
            <span class="kpi__icon" :class="'tint-' + stat.cls"><el-icon><component :is="stat.icon" /></el-icon></span>
          </div>
          <div class="kpi__value">{{ stat.value }}</div>
          <div class="kpi__hint">{{ stat.hint }}</div>
        </div>
      </el-col>
    </el-row>

    <!-- 主动风险洞察条（异步只读，不阻塞看板渲染） -->
    <InsightBar page="dashboard" :filter-hash="insightFilterHash" />

    <!-- 趋势 + 风险分布 -->
    <el-row :gutter="16" class="chart-row">
      <el-col :xs="24" :lg="16">
        <div class="panel chart-panel">
          <div class="panel__head">
            <h3 class="panel__title">额度占用趋势</h3>
            <el-tag size="small" type="info" effect="plain">近 7 天</el-tag>
          </div>
          <div class="panel__body"><div id="quota-trend-chart" class="chart"></div></div>
        </div>
      </el-col>
      <el-col :xs="24" :lg="8">
        <div class="panel chart-panel">
          <div class="panel__head"><h3 class="panel__title">风险分布</h3></div>
          <div class="panel__body"><div id="risk-distribution-chart" class="chart"></div></div>
        </div>
      </el-col>
    </el-row>

    <!-- 客户结构 + 操作日志 -->
    <el-row :gutter="16" class="chart-row">
      <el-col :xs="24" :lg="10">
        <div class="panel chart-panel">
          <div class="panel__head"><h3 class="panel__title">客户类型结构</h3></div>
          <div class="panel__body"><div id="customer-type-chart" class="chart"></div></div>
        </div>
      </el-col>
      <el-col :xs="24" :lg="14">
        <div class="panel chart-panel">
          <div class="panel__head">
            <h3 class="panel__title">近期操作</h3>
            <el-link type="primary" :underline="false" @click="$router.push('/system/logs')" v-if="isAdmin">
              查看全部 <el-icon><Right /></el-icon>
            </el-link>
          </div>
          <div class="panel__body log-body">
            <el-table :data="recentLogs" style="width: 100%" empty-text="暂无操作记录" size="small">
              <el-table-column prop="operator" label="操作人" width="100" />
              <el-table-column label="操作内容" show-overflow-tooltip min-width="140">
                <template #default="{ row }">{{ formatLogLabel(row) }}</template>
              </el-table-column>
              <el-table-column label="时间" width="150">
                <template #default="{ row }">{{ formatDateTime(row.createdTime) }}</template>
              </el-table-column>
            </el-table>
          </div>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useStore } from 'vuex'
import * as echarts from 'echarts'
import {
  getDashboardSummary, getQuotaTrend, getRiskDistribution, getCustomerTypeDistribution
} from '@/api/dashboard'
import { getPostLoanSummary } from '@/api/postloan'
import { getOperationLogList } from '@/api/system'
import { formatDateTime } from '@/utils/export'
import InsightBar from '@/components/ai/InsightBar.vue'
import { isLedgerScope } from '@/utils/navScope'

const PALETTE = ['#2563EB', '#10B981', '#F59E0B', '#6366F1', '#0EA5E9']

const CUSTOMER_TYPE_LABELS = {
  ENTERPRISE: '企业', INDIVIDUAL: '个人', FINANCIAL: '金融机构',
  GOVERNMENT: '政府机构', UNKNOWN: '其他'
}
const RISK_LEVEL_LABELS = { LOW: '低风险', MEDIUM: '中风险', HIGH: '高风险', CRITICAL: '危急风险' }

function formatLogLabel(row) {
  if (row && row.description) return row.description
  const path = String((row && row.path) || '')
  const method = String((row && row.method) || '').toUpperCase()
  if (path.includes('preflight-check')) return '执行业务前预检试算'
  if (path.includes('/demo/generate')) return '生成演示数据'
  if (path.includes('/demo/reset')) return '重置演示数据'
  if (path.includes('/unfreeze')) return '执行额度解冻'
  if (path.includes('/freeze')) return '执行额度冻结'
  if (path.includes('/occupy') || path.includes('/consume')) return '发起额度占用'
  if (path.includes('/release')) return '执行额度释放'
  if (path.includes('/adjust')) return '调整授信额度'
  if (path.includes('/distribute')) return '集团额度分配'
  if (path.includes('/enable')) return '启用授信额度'
  if (path.includes('/disable')) return '停用授信额度'
  if (path.includes('/product-quotas')) return method === 'GET' ? '查询产品额度配置' : '更新产品额度配置'
  if (path.includes('/quotas') || path.includes('/quota/')) return method === 'GET' ? '查询额度台账' : '变更授信额度'
  if (path.includes('/customers')) return method === 'GET' ? '查询客户信息' : '维护客户档案'
  if (path.includes('/approvals')) return '处理审批流程'
  if (path.includes('/postloan/collaterals')) return '维护押品台账'
  if (path.includes('/postloan/inspections')) return '贷后检查记录操作'
  if (path.includes('/postloan/classifications')) return '五级分类操作'
  if (path.includes('/postloan/overdues')) return '逾期催收记录操作'
  if (path.includes('/postloan/reviews')) return '额度年审操作'
  if (path.includes('/system/users')) return '维护系统用户'
  if (path.includes('/system/roles')) return '维护系统角色'
  if (path.includes('/system/config')) return '更新系统配置'
  if (path.includes('/warnings') || path.includes('/risk')) return '风险监控与预警操作'
  const verbMap = { POST: '新增', PUT: '更新', DELETE: '删除', GET: '查询' }
  return `${verbMap[method] || '处理'}业务记录`
}

function formatMoney(value) {
  const num = Number(value || 0)
  if (num >= 100000000) return '¥' + (num / 100000000).toFixed(2) + '亿'
  if (num >= 10000) return '¥' + (num / 10000).toFixed(2) + '万'
  return '¥' + num.toFixed(2)
}

export default {
  name: 'Dashboard',
  components: { InsightBar },
  setup() {
    const store = useStore()
    const summary = ref({})
    const postloan = ref({})
    const monitoringIndexCount = ref(0)
    const stats = ref([
      { value: '-', label: '客户总数', icon: 'User', cls: 'blue', hint: '实时统计' },
      { value: '-', label: '授信总额', icon: 'Coin', cls: 'green', hint: '全行核定总量' },
      { value: '-', label: '已用额度', icon: 'Histogram', cls: 'amber', hint: '实时占用余额' },
      { value: '-', label: '可用额度', icon: 'CircleCheck', cls: 'blue', hint: '剩余可动用金额' }
    ])
    const recentLogs = ref([])
    const range = ref([])
    const insightFilterHash = computed(() => {
      if (!Array.isArray(range.value) || range.value.length !== 2) return ''
      return `${range.value[0]}_${range.value[1]}`
    })

    const today = computed(() => new Date().toLocaleDateString('zh-CN', {
      year: 'numeric', month: 'long', day: 'numeric', weekday: 'long'
    }))
    const hour = new Date().getHours()
    const greeting = computed(() => hour < 6 ? '夜深了' : hour < 11 ? '早上好' : hour < 14 ? '中午好' : hour < 18 ? '下午好' : '晚上好')
    const username = computed(() => store.state.user?.realName || store.state.user?.username || '专员')
    const isAdmin = computed(() => store.getters.isAdmin)

    let quotaTrendChart = null, riskDistributionChart = null, customerTypeChart = null

    const initCharts = () => {
      quotaTrendChart = echarts.init(document.getElementById('quota-trend-chart'))
      quotaTrendChart.setOption({
        color: PALETTE,
        tooltip: { trigger: 'axis', valueFormatter: (v) => formatMoney(v) },
        grid: { left: '3%', right: '4%', bottom: '3%', top: '8%', containLabel: true },
        xAxis: { type: 'category', boundaryGap: false, data: [], axisLine: { lineStyle: { color: '#d8e0ea' } }, axisTick: { show: false } },
        yAxis: { type: 'value', min: 0, splitLine: { lineStyle: { color: '#eef1f5', type: 'dashed' } }, axisLabel: { formatter: (v) => formatMoney(v) } },
        series: [{ name: '额度占用', type: 'line', smooth: true, symbol: 'circle', symbolSize: 6,
          lineStyle: { width: 2.5 }, areaStyle: { opacity: 0.1 }, data: [] }]
      })
      riskDistributionChart = echarts.init(document.getElementById('risk-distribution-chart'))
      riskDistributionChart.setOption({
        color: ['#10B981', '#F59E0B', '#EF4444', '#6366F1'],
        tooltip: { trigger: 'item', formatter: '{b}: {c} ({d}%)' },
        legend: { orient: 'horizontal', left: 'center', bottom: 0, itemWidth: 9, itemHeight: 9, textStyle: { fontSize: 11, color: '#5c6b7f' } },
        series: [{ name: '风险等级', type: 'pie', radius: ['42%', '62%'], center: ['50%', '44%'],
          itemStyle: { borderColor: '#fff', borderWidth: 2 }, label: { show: false }, data: [] }]
      })
      customerTypeChart = echarts.init(document.getElementById('customer-type-chart'))
      customerTypeChart.setOption({
        color: PALETTE,
        tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
        grid: { left: '3%', right: '10%', bottom: '3%', top: '6%', containLabel: true },
        xAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: '#eef1f5', type: 'dashed' } } },
        yAxis: { type: 'category', data: [], axisLine: { show: false }, axisTick: { show: false } },
        series: [{ name: '客户数量', type: 'bar', barWidth: 14, itemStyle: { borderRadius: [0, 3, 3, 0] },
          label: { show: true, position: 'right', color: '#5c6b7f' }, data: [] }]
      })
    }

    const loadSummary = async () => {
      const response = await getDashboardSummary()
      const data = response.data || {}
      summary.value = data
      const totalQ = Number(data.totalQuota || 0)
      const usedQ = Number(data.usedQuota || 0)
      const availQ = data.availableQuota !== undefined ? Number(data.availableQuota) : Math.max(0, totalQ - usedQ)
      const ratioPct = totalQ > 0 ? ((usedQ / totalQ) * 100).toFixed(1) + '%' : '0.0%'
      stats.value = [
        { value: String(data.customerCount ?? 0), label: '客户总数', icon: 'User', cls: 'blue', hint: '实时统计' },
        { value: formatMoney(totalQ), label: '授信总额', icon: 'Coin', cls: 'green', hint: '全行核定总量' },
        { value: formatMoney(usedQ), label: '已用额度', icon: 'Histogram', cls: 'amber', hint: '整体使用率 ' + ratioPct },
        { value: formatMoney(availQ), label: '可用额度', icon: 'CircleCheck', cls: 'blue', hint: '剩余可动用金额' }
      ]
    }
    const loadQuotaTrend = async () => {
      const response = await getQuotaTrend()
      const list = Array.isArray(response.data) ? response.data : []
      quotaTrendChart?.setOption({
        xAxis: { data: list.map(item => String(item.date || '').substring(5)) },
        series: [{ data: list.map(item => Number(item.amount || 0)) }]
      })
    }
    const loadRiskDistribution = async () => {
      const response = await getRiskDistribution()
      const data = response.data || {}
      const pieData = Object.keys(RISK_LEVEL_LABELS).map(level => ({
        name: RISK_LEVEL_LABELS[level], value: Number(data[level] || 0)
      }))
      riskDistributionChart?.setOption({ series: [{ data: pieData }] })
      // 风险分布总数即当前监控中的指标数（summary 接口不返回该字段）
      monitoringIndexCount.value = pieData.reduce((sum, item) => sum + item.value, 0)
    }
    const loadCustomerTypes = async () => {
      const response = await getCustomerTypeDistribution()
      const data = response.data || {}
      const entries = Object.entries(data)
      customerTypeChart?.setOption({
        yAxis: { data: entries.map(([type]) => CUSTOMER_TYPE_LABELS[type] || type) },
        series: [{ data: entries.map(([, count]) => Number(count || 0)) }]
      })
    }
    const loadRecentLogs = async () => {
      if (!isAdmin.value) return
      try {
        const response = await getOperationLogList({ page: 1, size: 8 })
        recentLogs.value = (response.data && response.data.list) || []
      } catch (error) { /* 非管理员或异常时保持空 */ }
    }
    const loadPostLoan = async () => {
      if (isLedgerScope) return
      try {
        const response = await getPostLoanSummary()
        postloan.value = response.data || {}
      } catch (error) { /* 贷后汇总非关键，失败静默 */ }
    }
    const loadAll = async () => {
      await Promise.allSettled([loadSummary(), loadQuotaTrend(), loadRiskDistribution(), loadCustomerTypes(), loadRecentLogs(), loadPostLoan()])
      summary.value = { ...summary.value, monitoringIndexes: monitoringIndexCount.value }
    }
    const resizeCharts = () => {
      quotaTrendChart?.resize(); riskDistributionChart?.resize(); customerTypeChart?.resize()
    }
    onMounted(() => {
      initCharts(); loadAll(); window.addEventListener('resize', resizeCharts)
    })
    onUnmounted(() => {
      window.removeEventListener('resize', resizeCharts)
      quotaTrendChart?.dispose(); riskDistributionChart?.dispose(); customerTypeChart?.dispose()
    })
    return { stats, summary, postloan, recentLogs, range, insightFilterHash, today, greeting, username, isAdmin, isLedgerScope, formatDateTime, formatLogLabel }
  }
}
</script>

<style lang="scss" scoped>
.dashboard { max-width: 1600px; margin: 0 auto; }

.date-range { width: 250px; }

// ── 待办行动条 ────────────────────────────────────────────
.action-strip {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 14px;
  margin-bottom: 16px;
}
.action-card {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 16px 18px;
  background: var(--ld-paper-0);
  border: 1px solid var(--ld-paper-200);
  border-radius: var(--ld-radius-md);
  box-shadow: var(--ld-shadow-1);
  cursor: pointer;
  transition: border-color 160ms ease, transform 160ms ease, box-shadow 160ms ease;
  &:hover { transform: translateY(-2px); box-shadow: var(--ld-shadow-2); border-color: var(--ld-brand-200); }
  &:focus-visible { outline: 2px solid var(--ld-brand-500); outline-offset: 2px; }
  &__icon {
    width: 44px; height: 44px; flex: none;
    border-radius: 8px; display: flex; align-items: center; justify-content: center;
    font-size: 20px;
    &--amber { background: #fbf3e9; color: var(--ld-warning); }
    &--red   { background: #fbecea; color: var(--ld-danger); }
    &--blue  { background: var(--ld-brand-50); color: var(--ld-brand-700); }
  }
  &__body { display: flex; flex-direction: column; line-height: 1.2; min-width: 0; }
  &__label { font-size: 12px; color: var(--ld-ink-500); margin-bottom: 5px; }
  &__value { font-size: 25px; font-weight: 650; color: var(--ld-ink-900); font-variant-numeric: tabular-nums;
    small { font-size: 12px; font-weight: 400; color: var(--ld-ink-500); margin-left: 4px; } }
  &__arrow { margin-left: auto; color: var(--ld-ink-400); font-size: 14px; }
}

// ── KPI ──────────────────────────────────────────────────
.kpi-row { margin-bottom: 2px; }
.kpi {
  background: var(--ld-paper-0);
  border: 1px solid var(--ld-paper-200);
  border-radius: var(--ld-radius-md);
  box-shadow: var(--ld-shadow-1);
  padding: 16px 18px;
  margin-bottom: 16px;
  &__top { display: flex; align-items: flex-start; justify-content: space-between; }
  &__label { font-size: 12px; color: var(--ld-ink-500); font-weight: 500; }
  &__icon {
    width: 34px; height: 34px; border-radius: 7px;
    display: flex; align-items: center; justify-content: center; font-size: 17px;
    &.tint-blue  { background: var(--ld-brand-50); color: var(--ld-brand-700); }
    &.tint-green { background: #eaf5ef; color: var(--ld-success); }
    &.tint-amber { background: #fbf3e9; color: var(--ld-warning); }
    &.tint-red   { background: #fbecea; color: var(--ld-danger); }
  }
  &__value { font-size: 26px; font-weight: 650; letter-spacing: -0.02em; color: var(--ld-ink-900);
    font-variant-numeric: tabular-nums; margin: 8px 0 3px; }
  &__hint { font-size: 11px; color: var(--ld-ink-400); }
}

// ── 图表 ─────────────────────────────────────────────────
.chart-row { margin-bottom: 0; }
.chart-panel { margin-bottom: 16px; }
.chart-panel .chart { height: 300px; }
.log-body { padding: 8px 12px 12px; }

@media (max-width: 767px) {
  .date-range { width: 100%; }
  .action-strip { grid-template-columns: 1fr; gap: 10px; }
  .action-card { padding: 13px 14px; }
  .action-card__icon { width: 40px; height: 40px; }
  .chart-panel .chart { height: 260px; }
  .kpi { padding: 14px; }
  .kpi__value { font-size: 22px; }
}
@media (min-width: 768px) and (max-width: 991px) {
  .action-strip { grid-template-columns: repeat(3, 1fr); }
}
</style>
