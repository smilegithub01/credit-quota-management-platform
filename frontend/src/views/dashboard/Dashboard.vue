<template>
  <div class="dashboard">
    <!-- 页头 -->
    <div class="page-head">
      <div>
        <div class="page-head__title-row">
          <h2 class="page-head__title">工作台</h2>
          <span class="caliber-badge caliber-badge--all" title="后端 /api/v1/dashboard/summary 执行全表 creditQuotaMapper.selectAll() 求和，包含父/子层级、SIM 演练及对照种子">
            <span class="caliber-badge__dot" />
            口径：全表 SUM(total_quota) · 含子额度与演练
          </span>
        </div>
        <p class="page-head__desc">
          {{ greeting }}，{{ username }} · 今天是 {{ today }}
          <span class="caliber-note">（工作台汇总取后端全表；主账本不含 SIM/DEMO_ 口径请在「额度管理」或授信总额卡片副注核对）</span>
        </p>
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
          <span class="action-card__value tabular">{{ summary.pendingApprovals ?? 0 }}<small>件</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" @click="$router.push('/risk/warning')">
        <div class="action-card__icon action-card__icon--red"><el-icon><Bell /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">未处理预警</span>
          <span class="action-card__value tabular">{{ summary.unhandledWarnings ?? 0 }}<small>件</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" @click="$router.push('/risk/monitor')">
        <div class="action-card__icon action-card__icon--blue"><el-icon><Monitor /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">监控中指标</span>
          <span class="action-card__value tabular">{{ summary.monitoringIndexes ?? 0 }}<small>项</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" @click="$router.push('/postloan/inspection')">
        <div class="action-card__icon action-card__icon--amber"><el-icon><Calendar /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">逾期未检</span>
          <span class="action-card__value tabular">{{ postloan.inspectionOverdue ?? 0 }}<small>次</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" @click="$router.push('/postloan/overdue')">
        <div class="action-card__icon action-card__icon--red"><el-icon><AlarmClock /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">未结清逾期</span>
          <span class="action-card__value tabular">{{ postloan.overdueCount ?? 0 }}<small>笔</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" @click="$router.push('/postloan/review')">
        <div class="action-card__icon action-card__icon--blue"><el-icon><Stamp /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">待审批年审</span>
          <span class="action-card__value tabular">{{ postloan.annualReviewPending ?? 0 }}<small>笔</small></span>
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
          <div class="kpi__value tabular">{{ stat.value }}</div>
          <div class="kpi__meta">
            <span class="kpi__hint tabular" :title="stat.hintTitle || stat.hint">{{ stat.hint }}</span>
            <span class="kpi__delta tabular" :class="stat.deltaCls" :title="stat.deltaTitle">{{ stat.delta }}</span>
          </div>
          <div v-if="stat.caliberDetail" class="kpi__caliber tabular" :title="stat.hintTitle || stat.caliberDetail">{{ stat.caliberDetail }}</div>
          <div class="kpi__foot">
            <span class="snapshot-pill" :class="stat.verified ? 'snapshot-pill--ok' : 'snapshot-pill--live'">
              {{ stat.snapshotLabel }}
            </span>
          </div>
        </div>
      </el-col>
    </el-row>

    <!-- 主动风险洞察条（异步只读，不阻塞看板渲染） -->
    <InsightBar page="dashboard" :filter-hash="insightFilterHash" />

    <!-- 融合原型工作台布局：我的待办（运维复核 / 风险预警双页签）+ 主账本额度概览 -->
    <el-row :gutter="16" class="fusion-row">
      <el-col :xs="24" :lg="15">
        <div class="panel chart-panel">
          <div class="panel__head">
            <h3 class="panel__title">客户额度概览 <small class="muted-inline">（主账本不含 SIM/DEMO_）</small></h3>
            <el-link type="primary" :underline="false" @click="$router.push('/quota')">
              全部台账 <el-icon><Right /></el-icon>
            </el-link>
          </div>
          <div class="panel__body log-body">
            <el-table :data="overviewQuotas" size="small" empty-text="主账本暂无额度记录" style="width: 100%">
              <el-table-column label="客户 / 层级" min-width="150">
                <template #default="{ row }">
                  <div class="ov-name">{{ row.customerName || row.customerId }}</div>
                  <div class="ov-sub">{{ row.quotaLevel || 'QUOTA' }} · #{{ row.quotaId }}</div>
                </template>
              </el-table-column>
              <el-table-column label="敞口 / 缓释 / 可用" min-width="220">
                <template #default="{ row }">
                  <QuotaCompositeBar
                    :total-quota="row.totalQuota"
                    :nominal-limit="row.nominalLimit ?? row.exposureLimitAmt ?? row.totalQuota"
                    :used-quota="row.usedQuota"
                    :exposure-used="row.exposureUsed ?? row.exposureOccupied ?? row.usedQuota"
                    :mitigant-deducted="row.mitigantDeducted"
                    :frozen-quota="row.frozenQuota"
                    :available-quota="row.availableExposure ?? row.availableQuota"
                  />
                </template>
              </el-table-column>
              <el-table-column label="状态" width="90" align="right">
                <template #default="{ row }">
                  <el-tag size="small" :type="row.quotaStatus === 'ACTIVE' ? 'success' : 'warning'" effect="plain">
                    {{ row.quotaStatus || 'ACTIVE' }}
                  </el-tag>
                </template>
              </el-table-column>
            </el-table>
          </div>
        </div>
      </el-col>
      <el-col :xs="24" :lg="9">
        <div class="panel chart-panel">
          <div class="panel__head">
            <h3 class="panel__title">我的待办</h3>
            <el-link type="primary" :underline="false" @click="$router.push(todoTab === 'review' ? '/approval' : '/alerts')">
              查看全部 <el-icon><Right /></el-icon>
            </el-link>
          </div>
          <div class="panel__body todo-body">
            <el-tabs v-model="todoTab" class="todo-tabs">
              <el-tab-pane :label="`运维复核 (${summary.pendingApprovals ?? 0})`" name="review">
                <div class="todo-item" @click="$router.push('/approval')">
                  <div>
                    <div class="todo-title">待复核运维工单</div>
                    <div class="todo-desc">调剂 / 解冻 / 差错调账 / 白名单 / 补录</div>
                  </div>
                  <el-button size="small" type="primary" plain>去处理</el-button>
                </div>
                <div class="todo-item" @click="$router.push('/recon')">
                  <div>
                    <div class="todo-title">日终对账差错池</div>
                    <div class="todo-desc">核对核心回执并提交复核调账</div>
                  </div>
                  <el-button size="small" plain>查看</el-button>
                </div>
              </el-tab-pane>
              <el-tab-pane :label="`风险预警 (${highAlertCount})`" name="alert">
                <div v-if="alertPreview.length === 0" class="todo-empty">当前主账本暂无超限或高使用率预警</div>
                <div v-for="item in alertPreview" :key="item.quotaId" class="todo-item" @click="$router.push('/alerts')">
                  <div>
                    <div class="todo-title">{{ item.customerName || item.customerId }} (#{{ item.quotaId }})</div>
                    <div class="todo-desc tabular">{{ item.desc }}</div>
                  </div>
                  <el-tag size="small" :type="item.high ? 'danger' : 'warning'" effect="plain">
                    {{ item.high ? '超限/高危' : '关注' }}
                  </el-tag>
                </div>
              </el-tab-pane>
            </el-tabs>
          </div>
        </div>
      </el-col>
    </el-row>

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
                <template #default="{ row }"><span class="tabular mono-cell">{{ formatDateTime(row.createdTime) }}</span></template>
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
import { getQuotaList } from '@/api/quota'
import { getOperationLogList } from '@/api/system'
import { formatDateTime } from '@/utils/export'
import InsightBar from '@/components/ai/InsightBar.vue'
import QuotaCompositeBar from '@/components/QuotaCompositeBar.vue'
import { isLedgerScope } from '@/utils/navScope'

const CUSTOMER_TYPE_LABELS = {
  ENTERPRISE: '企业', INDIVIDUAL: '个人', FINANCIAL: '金融机构',
  GOVERNMENT: '政府机构', UNKNOWN: '其他'
}
const RISK_LEVEL_LABELS = { LOW: '低风险', MEDIUM: '中风险', HIGH: '高风险', CRITICAL: '危急风险' }

function readCssVar(name, fallback) {
  if (typeof window === 'undefined' || !document.documentElement) return fallback
  const v = getComputedStyle(document.documentElement).getPropertyValue(name).trim()
  return v || fallback
}

function getThemeChartPalette() {
  return {
    text: readCssVar('--text', '#0B1221'),
    muted: readCssVar('--muted', '#5A6577'),
    border: readCssVar('--border', '#E5E8EE'),
    surface: readCssVar('--surface', '#FFFFFF'),
    exposure: readCssVar('--exposure-solid', '#1D4ED8'),
    mitigation: readCssVar('--mitigation-solid', '#0F766E'),
    warn: readCssVar('--warn', '#D97706'),
    danger: readCssVar('--danger', '#DC2626'),
    ai: readCssVar('--ai', '#5B4CE6'),
    track: readCssVar('--track', '#E9EDF2')
  }
}

function isDemoOrSimRow(row) {
  if (!row) return false
  if (String(row.dataRealm || '').trim().toUpperCase() === 'SIM') return true
  return [row.quotaType, row.quotaSubtype, row.nodeCode, row.productCode, row.approvalNo, row.customerId, row.customerName]
    .some(v => {
      if (!v) return false
      const u = String(v).trim().toUpperCase()
      return u.startsWith('DEMO_') || u.startsWith('SIM_')
    })
}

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
  if (Math.abs(num) >= 100000000) return '¥' + (num / 100000000).toFixed(2) + '亿'
  if (Math.abs(num) >= 10000) return '¥' + (num / 10000).toFixed(2) + '万'
  return '¥' + num.toFixed(2)
}

function formatDelta(rawDelta, isMoney = true) {
  if (rawDelta === undefined || rawDelta === null || rawDelta === '') {
    return { text: '较昨日 —', cls: 'kpi__delta--empty', title: '后端暂未返回昨日基准快照增量' }
  }
  const num = Number(rawDelta)
  if (!Number.isFinite(num)) {
    return { text: '较昨日 —', cls: 'kpi__delta--empty', title: '后端暂未返回昨日基准快照增量' }
  }
  if (num === 0) {
    return { text: '较昨日 持平', cls: 'kpi__delta--flat', title: '与昨日基准快照无变化' }
  }
  const sign = num > 0 ? '+' : ''
  const body = isMoney ? formatMoney(num) : String(num)
  return {
    text: `较昨日 ${sign}${body}`,
    cls: num > 0 ? 'kpi__delta--up' : 'kpi__delta--down',
    title: '基于后端返回的昨日快照增量'
  }
}

export default {
  name: 'Dashboard',
  components: { InsightBar, QuotaCompositeBar },
  setup() {
    const store = useStore()
    const summary = ref({})
    const postloan = ref({})
    const monitoringIndexCount = ref(0)
    const stats = ref([
      { value: '-', label: '客户总数', icon: 'User', cls: 'blue', hint: '全表客户记录数', delta: '较昨日 —', deltaCls: 'kpi__delta--empty', deltaTitle: '后端暂未返回昨日基准快照增量', snapshotLabel: '实时快照', verified: false },
      { value: '-', label: '授信总额', icon: 'Coin', cls: 'green', hint: '全表 SUM(total_quota) · 含子额度与演练', caliberDetail: '公式：所有层级含 SIM/DEMO_', delta: '较昨日 —', deltaCls: 'kpi__delta--empty', deltaTitle: '后端暂未返回昨日基准快照增量', snapshotLabel: '实时快照', verified: false },
      { value: '-', label: '已用额度', icon: 'Histogram', cls: 'amber', hint: '全表 SUM(used_quota) · 含子额度与演练', delta: '较昨日 —', deltaCls: 'kpi__delta--empty', deltaTitle: '后端暂未返回昨日基准快照增量', snapshotLabel: '实时快照', verified: false },
      { value: '-', label: '可用额度', icon: 'CircleCheck', cls: 'blue', hint: '授信总额 − 已用额度（同全表口径）', delta: '较昨日 —', deltaCls: 'kpi__delta--empty', deltaTitle: '后端暂未返回昨日基准快照增量', snapshotLabel: '实时快照', verified: false }
    ])
    const recentLogs = ref([])
    const todoTab = ref('review')
    const overviewQuotas = ref([])
    const alertPreview = computed(() => {
      return overviewQuotas.value
        .map((r) => {
          const total = Number(r.totalQuota || 0)
          const used = Number(r.exposureUsed ?? r.exposureOccupied ?? r.usedQuota ?? 0)
          if (total <= 0) return null
          const pct = (used / total) * 100
          if (used > total) return { quotaId: r.quotaId, customerId: r.customerId, customerName: r.customerName, desc: `使用率 ${pct.toFixed(1)}%（已超限）`, high: true }
          if (pct >= 85) return { quotaId: r.quotaId, customerId: r.customerId, customerName: r.customerName, desc: `使用率 ${pct.toFixed(1)}%`, high: pct >= 95 }
          return null
        })
        .filter(Boolean)
        .slice(0, 3)
    })
    const highAlertCount = computed(() => alertPreview.value.length)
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
    let themeObserver = null

    const applyChartTheme = () => {
      const p = getThemeChartPalette()
      const lineColors = [p.exposure, p.mitigation, p.warn, p.ai, p.danger]
      quotaTrendChart?.setOption({
        color: lineColors,
        tooltip: { backgroundColor: p.surface, borderColor: p.border, textStyle: { color: p.text } },
        xAxis: { axisLine: { lineStyle: { color: p.border } }, axisLabel: { color: p.muted } },
        yAxis: { splitLine: { lineStyle: { color: p.border, type: 'dashed', opacity: 0.7 } }, axisLabel: { color: p.muted } }
      })
      riskDistributionChart?.setOption({
        color: [p.mitigation, p.warn, p.danger, p.ai],
        tooltip: { backgroundColor: p.surface, borderColor: p.border, textStyle: { color: p.text } },
        legend: { textStyle: { color: p.muted } },
        series: [{ itemStyle: { borderColor: p.surface, borderWidth: 2 } }]
      })
      customerTypeChart?.setOption({
        color: [p.exposure, p.mitigation, p.warn, p.ai],
        tooltip: { backgroundColor: p.surface, borderColor: p.border, textStyle: { color: p.text } },
        xAxis: { splitLine: { lineStyle: { color: p.border, type: 'dashed', opacity: 0.7 } }, axisLabel: { color: p.muted } },
        yAxis: { axisLabel: { color: p.muted } },
        series: [{ label: { color: p.muted } }]
      })
    }

    const initCharts = () => {
      const p = getThemeChartPalette()
      quotaTrendChart = echarts.init(document.getElementById('quota-trend-chart'))
      quotaTrendChart.setOption({
        color: [p.exposure, p.mitigation, p.warn, p.ai],
        tooltip: { trigger: 'axis', valueFormatter: (v) => formatMoney(v), backgroundColor: p.surface, borderColor: p.border, textStyle: { color: p.text } },
        grid: { left: '3%', right: '4%', bottom: '3%', top: '8%', containLabel: true },
        xAxis: { type: 'category', boundaryGap: false, data: [], axisLine: { lineStyle: { color: p.border } }, axisLabel: { color: p.muted }, axisTick: { show: false } },
        yAxis: { type: 'value', min: 0, splitLine: { lineStyle: { color: p.border, type: 'dashed', opacity: 0.7 } }, axisLabel: { color: p.muted, formatter: (v) => formatMoney(v) } },
        series: [{ name: '额度占用', type: 'line', smooth: true, symbol: 'circle', symbolSize: 6,
          lineStyle: { width: 2.5 }, areaStyle: { opacity: 0.12 }, data: [] }]
      })
      riskDistributionChart = echarts.init(document.getElementById('risk-distribution-chart'))
      riskDistributionChart.setOption({
        color: [p.mitigation, p.warn, p.danger, p.ai],
        tooltip: { trigger: 'item', formatter: '{b}: {c} ({d}%)', backgroundColor: p.surface, borderColor: p.border, textStyle: { color: p.text } },
        legend: { orient: 'horizontal', left: 'center', bottom: 0, itemWidth: 9, itemHeight: 9, textStyle: { fontSize: 11, color: p.muted } },
        series: [{ name: '风险等级', type: 'pie', radius: ['42%', '62%'], center: ['50%', '44%'],
          itemStyle: { borderColor: p.surface, borderWidth: 2 }, label: { show: false }, data: [] }]
      })
      customerTypeChart = echarts.init(document.getElementById('customer-type-chart'))
      customerTypeChart.setOption({
        color: [p.exposure, p.mitigation, p.warn, p.ai],
        tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, backgroundColor: p.surface, borderColor: p.border, textStyle: { color: p.text } },
        grid: { left: '3%', right: '10%', bottom: '3%', top: '6%', containLabel: true },
        xAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: p.border, type: 'dashed', opacity: 0.7 } }, axisLabel: { color: p.muted } },
        yAxis: { type: 'category', data: [], axisLine: { show: false }, axisTick: { show: false }, axisLabel: { color: p.muted } },
        series: [{ name: '客户数量', type: 'bar', barWidth: 14, itemStyle: { borderRadius: [0, 3, 3, 0] },
          label: { show: true, position: 'right', color: p.muted }, data: [] }]
      })
    }

    const loadSummary = async () => {
      const [summaryRes, quotaListRes] = await Promise.allSettled([
        getDashboardSummary(),
        getQuotaList({ page: 1, size: 500 })
      ])
      const data = summaryRes.status === 'fulfilled' ? (summaryRes.value.data || {}) : {}
      summary.value = data
      const totalQ = Number(data.totalQuota || 0)
      const usedQ = Number(data.usedQuota || 0)
      const availQ = data.availableQuota !== undefined ? Number(data.availableQuota) : Math.max(0, totalQ - usedQ)
      const ratioPct = totalQ > 0 ? ((usedQ / totalQ) * 100).toFixed(1) + '%' : '0.0%'
      const verified = data.snapshotVerified === true
      const snapLabel = verified ? '快照已核验' : '实时快照'

      let totalCaliberDetail = '公式：SUM(t_credit_quota.total_quota)，含父/子额度及 SIM/DEMO_'
      let totalHintTitle = '来源：GET /api/v1/dashboard/summary（后端 creditQuotaMapper.selectAll() 全表求和，包含父子层级重复与 SIM/DEMO_ 演练数据）'
      if (quotaListRes.status === 'fulfilled') {
        const rows = (quotaListRes.value && quotaListRes.value.data && quotaListRes.value.data.list) || []
        if (rows.length > 0) {
          const mainRows = rows.filter(r => !isDemoOrSimRow(r))
          overviewQuotas.value = mainRows.slice(0, 5)
          const mainAllSum = mainRows.reduce((acc, r) => acc + Number(r.totalQuota || 0), 0)
          const mainRootSum = mainRows
            .filter(r => r.parentQuotaId === null || r.parentQuotaId === undefined || r.parentQuotaId === '')
            .reduce((acc, r) => acc + Number(r.totalQuota || 0), 0)
          totalCaliberDetail = `主账本全层 ${formatMoney(mainAllSum)} · 仅顶层 ${formatMoney(mainRootSum)}`
          totalHintTitle = `全表 SUM(total_quota) = ${formatMoney(totalQ)}（含父子层级 + SIM/DEMO_）；主账本排除 SIM/DEMO_ 全层级 = ${formatMoney(mainAllSum)}；主账本仅顶层根额度 (parentQuotaId=null) = ${formatMoney(mainRootSum)}`
        }
      }

      const dCust = formatDelta(data.customerCountDelta, false)
      const dTotal = formatDelta(data.totalQuotaDelta, true)
      const dUsed = formatDelta(data.usedQuotaDelta, true)
      const dAvail = formatDelta(data.availableQuotaDelta, true)

      stats.value = [
        { value: String(data.customerCount ?? 0), label: '客户总数', icon: 'User', cls: 'blue', hint: '全表客户记录数（含演练）', hintTitle: '来源：GET /api/v1/dashboard/summary customerInfoMapper.selectAll().size()', delta: dCust.text, deltaCls: dCust.cls, deltaTitle: dCust.title, snapshotLabel: snapLabel, verified },
        { value: formatMoney(totalQ), label: '授信总额', icon: 'Coin', cls: 'green', hint: '全表 SUM(total_quota) · 含子额度与演练', hintTitle: totalHintTitle, caliberDetail: totalCaliberDetail, delta: dTotal.text, deltaCls: dTotal.cls, deltaTitle: dTotal.title, snapshotLabel: snapLabel, verified },
        { value: formatMoney(usedQ), label: '已用额度', icon: 'Histogram', cls: 'amber', hint: '全表使用率 ' + ratioPct + '（含子额度与演练）', hintTitle: '来源：GET /api/v1/dashboard/summary 全表 SUM(used_quota)', delta: dUsed.text, deltaCls: dUsed.cls, deltaTitle: dUsed.title, snapshotLabel: snapLabel, verified },
        { value: formatMoney(availQ), label: '可用额度', icon: 'CircleCheck', cls: 'blue', hint: '授信总额 − 已用额度（同全表口径）', hintTitle: '计算公式：summary.totalQuota - summary.usedQuota（含子额度与演练）', delta: dAvail.text, deltaCls: dAvail.cls, deltaTitle: dAvail.title, snapshotLabel: snapLabel, verified }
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
      initCharts()
      loadAll()
      window.addEventListener('resize', resizeCharts)
      if (typeof MutationObserver !== 'undefined' && document.documentElement) {
        themeObserver = new MutationObserver(() => applyChartTheme())
        themeObserver.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] })
      }
    })
    onUnmounted(() => {
      window.removeEventListener('resize', resizeCharts)
      themeObserver?.disconnect()
      quotaTrendChart?.dispose(); riskDistributionChart?.dispose(); customerTypeChart?.dispose()
    })
    return { stats, summary, postloan, recentLogs, todoTab, overviewQuotas, alertPreview, highAlertCount, range, insightFilterHash, today, greeting, username, isAdmin, isLedgerScope, formatDateTime, formatLogLabel }
  }
}
</script>

<style lang="scss" scoped>
.dashboard {
  max-width: 1600px;
  margin: 0 auto;
  color: var(--text, #0B1221);
}

.tabular { font-variant-numeric: tabular-nums; }
.mono-cell { font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12px; }

.page-head__title-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.caliber-badge--all {
  color: var(--warn, #D97706) !important;
  background: rgba(217, 119, 6, 0.12) !important;
  border-color: rgba(217, 119, 6, 0.34) !important;
}
.caliber-badge--all .caliber-badge__dot { background: var(--warn, #D97706) !important; }
.kpi__caliber {
  margin-top: 4px;
  font-size: 11px;
  color: var(--muted, #5A6577);
  line-height: 1.35;
}
.caliber-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 2px 10px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 600;
  color: var(--mitigation-solid, #0F766E);
  background: rgba(15, 118, 110, 0.10);
  border: 1px solid rgba(15, 118, 110, 0.28);
  font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace;
}
.caliber-badge__dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--mitigation-solid, #0F766E);
}
.caliber-note {
  color: var(--muted, #5A6577);
  font-size: 12px;
}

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
  background: var(--surface, #FFFFFF);
  border: 1px solid var(--border, #E5E8EE);
  border-radius: var(--ld-radius-md, 12px);
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.04);
  cursor: pointer;
  transition: border-color 160ms ease, transform 160ms ease, box-shadow 160ms ease;
  &:hover {
    transform: translateY(-2px);
    box-shadow: 0 6px 18px rgba(0, 0, 0, 0.08);
    border-color: var(--exposure-solid, #1D4ED8);
  }
  &:focus-visible { outline: 2px solid var(--exposure, #1D4ED8); outline-offset: 2px; }
  &__icon {
    width: 44px; height: 44px; flex: none;
    border-radius: 8px; display: flex; align-items: center; justify-content: center;
    font-size: 20px;
    &--amber { background: rgba(217, 119, 6, 0.14); color: var(--warn, #D97706); }
    &--red   { background: rgba(220, 38, 38, 0.14); color: var(--danger, #DC2626); }
    &--blue  { background: rgba(29, 78, 216, 0.12); color: var(--exposure-solid, #1D4ED8); }
  }
  &__body { display: flex; flex-direction: column; line-height: 1.2; min-width: 0; }
  &__label { font-size: 12px; color: var(--muted, #5A6577); margin-bottom: 5px; }
  &__value {
    font-size: 25px; font-weight: 650; color: var(--text, #0B1221);
    font-variant-numeric: tabular-nums;
    small { font-size: 12px; font-weight: 400; color: var(--muted, #5A6577); margin-left: 4px; }
  }
  &__arrow { margin-left: auto; color: var(--muted, #5A6577); font-size: 14px; }
}

// ── KPI ──────────────────────────────────────────────────
.kpi-row { margin-bottom: 2px; }
.kpi {
  background: var(--surface, #FFFFFF);
  border: 1px solid var(--border, #E5E8EE);
  border-radius: var(--ld-radius-md, 12px);
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.04);
  padding: 16px 18px;
  margin-bottom: 16px;
  transition: border-color 160ms ease;
  &:hover { border-color: rgba(56, 189, 248, 0.45); }
  &__top { display: flex; align-items: flex-start; justify-content: space-between; }
  &__label { font-size: 12px; color: var(--muted, #5A6577); font-weight: 500; }
  &__icon {
    width: 34px; height: 34px; border-radius: 7px;
    display: flex; align-items: center; justify-content: center; font-size: 17px;
    &.tint-blue  { background: rgba(29, 78, 216, 0.12); color: var(--exposure-solid, #1D4ED8); }
    &.tint-green { background: rgba(15, 118, 110, 0.12); color: var(--mitigation-solid, #0F766E); }
    &.tint-amber { background: rgba(217, 119, 6, 0.14); color: var(--warn, #D97706); }
    &.tint-red   { background: rgba(220, 38, 38, 0.14); color: var(--danger, #DC2626); }
  }
  &__value {
    font-size: 26px; font-weight: 650; letter-spacing: -0.02em; color: var(--text, #0B1221);
    font-variant-numeric: tabular-nums; margin: 8px 0 4px;
  }
  &__meta {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    flex-wrap: wrap;
  }
  &__hint { font-size: 11px; color: var(--muted, #5A6577); }
  &__delta {
    font-size: 11px;
    font-weight: 600;
    padding: 1px 6px;
    border-radius: 4px;
    &--empty { color: var(--muted, #5A6577); background: var(--track, #E9EDF2); }
    &--flat  { color: var(--muted, #5A6577); background: var(--track, #E9EDF2); }
    &--up    { color: var(--warn, #D97706); background: rgba(217, 119, 6, 0.14); }
    &--down  { color: var(--mitigation-solid, #0F766E); background: rgba(15, 118, 110, 0.14); }
  }
  &__foot {
    margin-top: 8px;
    padding-top: 8px;
    border-top: 1px dashed var(--border, #E5E8EE);
    display: flex;
    align-items: center;
  }
}

.snapshot-pill {
  display: inline-flex;
  align-items: center;
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 10.5px;
  font-weight: 600;
  letter-spacing: 0.01em;
  &--ok {
    color: var(--mitigation-solid, #0F766E);
    background: rgba(15, 118, 110, 0.12);
    border: 1px solid rgba(15, 118, 110, 0.30);
  }
  &--live {
    color: var(--muted, #5A6577);
    background: var(--track, #E9EDF2);
    border: 1px solid var(--border, #E5E8EE);
  }
}

// ── 图表 ─────────────────────────────────────────────────
.chart-row { margin-bottom: 0; }
.chart-panel {
  margin-bottom: 16px;
  background: var(--surface, #FFFFFF);
  border: 1px solid var(--border, #E5E8EE);
  border-radius: var(--ld-radius-md, 12px);
}
.chart-panel .panel__head {
  background: var(--surface, #FFFFFF);
  border-bottom: 1px solid var(--border, #E5E8EE);
}
.chart-panel .panel__title { color: var(--text, #0B1221); }
.chart-panel .chart { height: 300px; }
.log-body { padding: 8px 12px 12px; }

.log-body :deep(.el-table) {
  --el-table-bg-color: var(--surface, #FFFFFF);
  --el-table-tr-bg-color: var(--surface, #FFFFFF);
  --el-table-header-bg-color: var(--bg, #F7F8FA);
  --el-table-header-text-color: var(--muted, #5A6577);
  --el-table-text-color: var(--text, #0B1221);
  --el-table-border-color: var(--border, #E5E8EE);
  --el-table-row-hover-bg-color: var(--track, #E9EDF2);
}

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

.fusion-row { margin-top: 16px; }
.muted-inline { font-size: 12px; font-weight: 400; color: var(--muted, #5a6577); }
.ov-name { font-weight: 600; color: var(--text, #0b1221); font-size: 13px; }
.ov-sub { font-size: 11px; color: var(--muted, #5a6577); font-family: var(--font-mono, ui-monospace, monospace); }
.todo-body { padding-top: 2px; }
.todo-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 12px 0;
  border-bottom: 1px solid var(--border, #e5e8ee);
  cursor: pointer;
}
.todo-item:last-child { border-bottom: none; }
.todo-title { font-size: 13px; font-weight: 600; color: var(--text, #0b1221); }
.todo-desc { font-size: 12px; color: var(--muted, #5a6577); margin-top: 2px; }
.todo-empty { padding: 20px 0; text-align: center; font-size: 12.5px; color: var(--muted, #5a6577); }
</style>
