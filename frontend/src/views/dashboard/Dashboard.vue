<template>
  <div class="dashboard">
    <!-- 页头 -->
    <div class="page-head">
      <div>
        <div class="page-head__title-row">
          <h2 class="page-head__title">工作台</h2>
          <span class="caliber-badge" title="后端 /api/v1/dashboard/summary 执行统一全表账本汇总，数据不区分演示，功能才区分">
            <span class="caliber-badge__dot" />
            统一账本口径 · 全表汇总
          </span>
        </div>
        <p class="page-head__desc">
          {{ greeting }}，{{ username }} · 今天是 {{ today }}
          <span class="caliber-note">（全站数据统一取同一套账本口径；涉及演示功能入口已单独标注「仅用于演示」）</span>
        </p>
      </div>
      <div class="page-head__actions">
        <el-date-picker v-model="range" type="daterange" range-separator="至" start-placeholder="开始日期"
          end-placeholder="结束日期" size="default" :clearable="false" class="date-range" />
      </div>
    </div>

    <!-- 待办行动区：此刻该处理什么 -->
    <div class="action-strip" :class="{ 'action-strip--ledger': isLedgerScope }">
      <div class="action-card">
        <div class="action-card__icon action-card__icon--blue"><el-icon><User /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">客户总数</span>
          <span class="action-card__value tabular">{{ summary.customerCount ?? '—' }}</span>
        </div>
        <span class="kpi__delta tabular" :class="customerDelta.cls" :title="customerDelta.title">{{ customerDelta.text }}</span>
      </div>
      <div class="action-card" role="button" tabindex="0" @click="$router.push(pendingApprovalRoute)" @keydown.enter="$router.push(pendingApprovalRoute)" @keydown.space.prevent="$router.push(pendingApprovalRoute)">
        <div class="action-card__icon action-card__icon--amber"><el-icon><DocumentChecked /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">运维复核 · 进行中流程</span>
          <span class="action-card__value tabular">{{ summary.pendingApprovals ?? '—' }}<small>件</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" role="button" tabindex="0" :title="warningCaliberNote" @click="$router.push('/alerts')" @keydown.enter="$router.push('/alerts')" @keydown.space.prevent="$router.push('/alerts')">
        <div class="action-card__icon action-card__icon--red"><el-icon><Bell /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">未处理预警</span>
          <span class="action-card__value tabular">{{ unifiedWarningCount ?? '—' }}<small>件</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" role="button" tabindex="0" @click="$router.push('/risk/monitor')" @keydown.enter="$router.push('/risk/monitor')" @keydown.space.prevent="$router.push('/risk/monitor')">
        <div class="action-card__icon action-card__icon--blue"><el-icon><Monitor /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">监控中指标</span>
          <span class="action-card__value tabular">{{ risk?.total ?? '—' }}<small>项</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" role="button" tabindex="0" @click="$router.push('/postloan/inspection')" @keydown.enter="$router.push('/postloan/inspection')" @keydown.space.prevent="$router.push('/postloan/inspection')">
        <div class="action-card__icon action-card__icon--amber"><el-icon><Calendar /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">逾期未检</span>
          <span class="action-card__value tabular">{{ postloan.inspectionOverdue ?? 0 }}<small>次</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" role="button" tabindex="0" @click="$router.push('/postloan/overdue')" @keydown.enter="$router.push('/postloan/overdue')" @keydown.space.prevent="$router.push('/postloan/overdue')">
        <div class="action-card__icon action-card__icon--red"><el-icon><AlarmClock /></el-icon></div>
        <div class="action-card__body">
          <span class="action-card__label">未结清逾期</span>
          <span class="action-card__value tabular">{{ postloan.overdueCount ?? 0 }}<small>笔</small></span>
        </div>
        <el-icon class="action-card__arrow"><Right /></el-icon>
      </div>
      <div v-if="!isLedgerScope" class="action-card" role="button" tabindex="0" @click="$router.push('/postloan/review')" @keydown.enter="$router.push('/postloan/review')" @keydown.space.prevent="$router.push('/postloan/review')">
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
      <el-col :xs="24" :sm="12" :lg="6" v-for="stat in stats" :key="stat.label">
        <div class="kpi">
          <div class="kpi__top">
            <span class="kpi__label">{{ stat.label }}</span>
            <span class="kpi__icon" :class="'tint-' + stat.cls"><el-icon><component :is="stat.icon" /></el-icon></span>
          </div>
          <div class="kpi__value tabular">{{ stat.value }}</div>
          <span class="kpi__delta tabular" :class="stat.delta.cls" :title="stat.delta.title">{{ stat.delta.text }}</span>
          <div class="kpi__hint tabular" :title="stat.hintTitle">{{ stat.hint }}</div>
          <div v-if="stat.caliberDetail" class="kpi__caliber tabular">{{ stat.caliberDetail }}</div>
          <div class="kpi__foot">
            <span class="snapshot-pill" :class="summary.snapshotVerified ? 'snapshot-pill--ok' : 'snapshot-pill--live'">
              {{ stat.value === '—' ? '数据缺失' : summary.snapshotVerified ? '快照已核验' : '实时快照' }}
            </span>
          </div>
        </div>
      </el-col>
    </el-row>

    <div class="dashboard-filter-basis">
      <FilterBasisNote prefix="全账本" :basis="summary.filterBasis" />
    </div>

    <!-- 主动风险洞察条（异步只读，不阻塞看板渲染） -->
    <InsightBar
      page="dashboard"
      :filter-hash="insightFilterHash"
      :warning-count="unifiedWarningCount"
      :hold-timeout-count="unifiedHoldTimeoutCount"
      :warning-caliber="warningCaliberNote"
    />

    <!-- 融合原型工作台布局：我的待办（运维复核 / 风险预警双页签）+ 统一账本额度概览 -->
    <el-row :gutter="16" class="fusion-row">
      <el-col :xs="24" :lg="15">
        <div class="panel chart-panel">
          <div class="panel__head">
            <h3 class="panel__title">客户额度概览 <small class="muted-inline">（统一账本）</small></h3>
            <el-link type="primary" :underline="false" @click="$router.push('/quota')">
              全部台账 <el-icon><Right /></el-icon>
            </el-link>
          </div>
          <div class="panel__body log-body">
            <el-table :data="overviewQuotas" size="small" empty-text="暂无额度记录" style="width: 100%">
              <el-table-column label="客户 / 层级" min-width="150">
                <template #default="{ row }">
                  <div class="ov-name">{{ row.customerName || row.customerId }}</div>
                  <div class="ov-sub">{{ row.quotaLevel || 'QUOTA' }} · #{{ row.quotaId }} · {{ contributionLabel(row) }}</div>
                </template>
              </el-table-column>
              <el-table-column label="敞口 / 缓释 / 可用（可用=限额−占用−冻结）" min-width="240">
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
                    {{ enumLabel('quotaStatus', row.quotaStatus || 'ACTIVE') }}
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
            <el-link type="primary" :underline="false" @click="$router.push(todoTab === 'review' ? pendingApprovalRoute : '/alerts')">
              查看全部 <el-icon><Right /></el-icon>
            </el-link>
          </div>
          <div class="panel__body todo-body">
            <el-tabs v-model="todoTab" class="todo-tabs">
              <el-tab-pane :label="`运维复核 (${summary.pendingApprovals ?? '—'})`" name="review">
                <div v-if="!summary.pendingApprovals" class="todo-empty">
                  {{ summary.pendingApprovals === 0 ? '暂无进行中流程' : '待办数据缺失' }}
                </div>
                <div v-else class="todo-item" role="button" tabindex="0" @click="$router.push(pendingApprovalRoute)" @keydown.enter="$router.push(pendingApprovalRoute)" @keydown.space.prevent="$router.push(pendingApprovalRoute)">
                  <div>
                    <div class="todo-title">进行中流程</div>
                    <div class="todo-desc">全部业务类型 · 共 {{ summary.pendingApprovals }} 件</div>
                  </div>
                  <el-button size="small" type="primary" plain>去处理</el-button>
                </div>
                <el-link v-if="canViewRecon" type="primary" @click="$router.push('/recon')">查看日终对账差错池</el-link>
              </el-tab-pane>
              <el-tab-pane :label="`风险预警 (${unifiedWarningCount ?? '—'})`" name="alert">
                <div class="todo-caliber">
                  {{ warningCaliberNote }} · 预占超时 {{ unifiedHoldTimeoutCount ?? '—' }} 条
                </div>
                <div v-if="!activeWarningPreview.length" class="todo-empty">{{ unifiedWarningCount === 0 ? '暂无未结预警' : '预警明细暂不可用' }}</div>
                <div v-for="item in activeWarningPreview" :key="item.key" class="todo-item" role="button" tabindex="0" @click="$router.push('/alerts')" @keydown.enter="$router.push('/alerts')" @keydown.space.prevent="$router.push('/alerts')">
                  <div>
                    <div class="todo-title">{{ item.title }}</div>
                    <div class="todo-desc tabular">{{ item.desc }}</div>
                  </div>
                  <el-tag size="small" :type="item.high ? 'danger' : 'warning'" effect="plain">
                    {{ item.high ? '重点' : '关注' }}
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
      <el-col :xs="24" :lg="12">
        <div class="panel chart-panel chart-panel--paired">
          <div class="panel__head">
            <h3 class="panel__title">额度占用趋势</h3>
            <el-tag size="small" type="info" effect="plain">近 7 天</el-tag>
          </div>
          <div class="panel__body trend-empty">
            <strong>暂无历史快照</strong>
            <span>近 7 天缺少每日占用余额快照。单日新增占用金额无法反映当日余额，当前已用额度请查看上方卡片。</span>
          </div>
        </div>
      </el-col>
      <el-col :xs="24" :lg="12">
        <div class="panel chart-panel chart-panel--paired">
          <div class="panel__head"><h3 class="panel__title">风险分布</h3></div>
          <div v-if="risk" class="panel__body risk-distribution tabular">
            <div class="risk-ring" :style="{ background: risk.background }">
              <div class="risk-ring__center"><strong>{{ risk.total }}</strong>监控指标总数</div>
            </div>
            <ul class="risk-legend">
              <li v-for="item in risk.items" :key="item.name">
                <i :style="{ background: item.color }" aria-hidden="true" />
                <span>{{ item.name }}</span>
                <strong>{{ item.count }}</strong>
                <span>{{ item.percent }}</span>
              </li>
            </ul>
          </div>
          <div v-else class="panel__body chart-message">{{ distributionMessage }}</div>
        </div>
      </el-col>
    </el-row>

    <!-- 客户结构 + 操作日志 -->
    <el-row :gutter="16" class="chart-row">
      <el-col :xs="24" :lg="10">
        <div class="panel chart-panel">
          <div class="panel__head"><h3 class="panel__title">客户类型结构</h3></div>
          <div v-if="customerTypes.length" class="panel__body customer-types tabular">
            <template v-for="item in customerTypes" :key="item.name">
              <span>{{ item.name }}</span>
              <div class="customer-track" aria-hidden="true"><div :style="{ width: item.width }" /></div>
              <strong>{{ item.count }}</strong>
            </template>
          </div>
          <div v-else class="panel__body chart-message">{{ distributionMessage }}</div>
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
              <el-table-column label="操作人" width="130"><template #default="{ row }">{{ operatorLabel(row.operator) }}</template></el-table-column>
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
import { ref, computed, onMounted } from 'vue'
import { useStore } from 'vuex'
import {
  getDashboardSummary, getRiskDistribution, getCustomerTypeDistribution
} from '@/api/dashboard'
import { getPostLoanSummary } from '@/api/postloan'
import { getQuotaList } from '@/api/quota'
import { getRiskWarningSummary } from '@/api/risk'
import { getOperationLogList } from '@/api/system'
import { formatDateTime } from '@/utils/export'
import InsightBar from '@/components/ai/InsightBar.vue'
import QuotaCompositeBar from '@/components/QuotaCompositeBar.vue'
import { contributionLabel, filterBasisText, moneyText } from '@/utils/ledgerView'
import FilterBasisNote from '@/components/FilterBasisNote.vue'
import { isLedgerScope } from '@/utils/navScope'
import { isMenuAllowedForRole } from '@/utils/roleView'
import { pendingApprovalRoute } from '../approval/approvalView'
import { customerTypeBars, dashboardDate, defaultTodoTab, riskDistribution } from './dashboardView'
import { enumLabel, operatorLabel } from '@/utils/enumLabels'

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
  components: { InsightBar, QuotaCompositeBar, FilterBasisNote },
  setup() {
    const store = useStore()
    const summary = ref({})
    const warningSummary = ref(null)
    const postloan = ref({})
    const risk = ref(null)
    const customerTypes = ref([])
    const distributionMessage = ref('加载中…')
    const customerDelta = computed(() => formatDelta(summary.value.customerCountDelta, false))
    const stats = computed(() => {
      const data = summary.value
      const basis = data.filterBasis
      const ratio = data.usageRate == null ? '—' : Number(data.usageRate).toFixed(1) + '%'
      return [
        {
          key: 'totalQuota', label: '授信总额', icon: 'Coin', cls: 'green',
          hint: '有效顶层额度合计',
          caliberDetail: filterBasisText(basis) ? `纳入 ${basis.includedRowCount} / ${basis.totalRowCount} 行` : '数据缺失'
        },
        {
          key: 'usedQuota', label: '已用额度', icon: 'Histogram', cls: 'amber',
          hint: '名义金额 − 低风险缓释', caliberDetail: '使用率 ' + ratio
        },
        { key: 'frozenQuota', label: '冻结占用', icon: 'Lock', cls: 'red', hint: '已冻结、暂不可用的额度' },
        { key: 'availableQuota', label: '可用额度', icon: 'CircleCheck', cls: 'blue', hint: 'max(0, 限额 − 已用 − 冻结占用)' }
      ].map(stat => ({
        ...stat,
        value: moneyText(data[stat.key]),
        hintTitle: 'GET /api/v1/dashboard/summary · ' + stat.key,
        delta: formatDelta(data[stat.key + 'Delta'])
      }))
    })
    const recentLogs = ref([])
    const overviewQuotas = ref([])
    const warningCaliberNote = computed(() => (
      (summary.value && summary.value.warningCaliber) ||
      (warningSummary.value && warningSummary.value.caliberNote) ||
      '存量预警 = 待处理 + 处理中'
    ))
    const unifiedWarningCount = computed(() => summary.value.unhandledWarnings ?? warningSummary.value?.activeCount ?? null)
    const unifiedHoldTimeoutCount = computed(() => summary.value.holdTimeoutCount ?? warningSummary.value?.holdTimeoutCount ?? null)
    const selectedTodoTab = ref(null)
    const todoTab = computed({
      get: () => selectedTodoTab.value ?? defaultTodoTab(summary.value.pendingApprovals, unifiedWarningCount.value),
      set: tab => { selectedTodoTab.value = tab }
    })
    const activeWarningPreview = computed(() => {
      const list = warningSummary.value && warningSummary.value.activeWarnings
      if (!unifiedWarningCount.value || !Array.isArray(list)) return []
      return list.slice(0, 3).map((w, idx) => ({
        key: w.warningId || w.id || `w-${idx}`,
        title: `${w.customerName || w.customerId || '—'}${w.quotaId ? ` (#${w.quotaId})` : ''}`,
        desc: w.warningMessage || w.description || w.warningTitle || `状态：${w.warningStatus || 'UNHANDLED'}`,
        high: ['HIGH', 'CRITICAL'].includes(String(w.riskLevel || w.warningLevel || '').toUpperCase())
      }))
    })
    const range = ref([])
    const insightFilterHash = computed(() => {
      if (!Array.isArray(range.value) || range.value.length !== 2) return ''
      return `${range.value[0]}_${range.value[1]}`
    })

    const today = dashboardDate(new Date())
    const hour = new Date().getHours()
    const greeting = computed(() => hour < 6 ? '夜深了' : hour < 11 ? '早上好' : hour < 14 ? '中午好' : hour < 18 ? '下午好' : '晚上好')
    const username = computed(() => store.state.user?.realName || store.state.user?.username || '专员')
    const isAdmin = computed(() => store.getters.isAdmin)

    const canViewRecon = computed(() => isMenuAllowedForRole('/recon', isAdmin.value))

    const loadSummary = async () => {
      const [summaryRes, warnRes, quotaListRes] = await Promise.allSettled([
        getDashboardSummary(),
        getRiskWarningSummary(),
        getQuotaList({ page: 1, size: 5 })
      ])
      summary.value = summaryRes.status === 'fulfilled' ? (summaryRes.value.data || {}) : {}
      warningSummary.value = warnRes.status === 'fulfilled' ? warnRes.value.data : null
      if (quotaListRes.status === 'fulfilled') {
        overviewQuotas.value = quotaListRes.value.data?.list || []
      }
    }
    const loadDistributions = async () => {
      const [riskRes, typeRes] = await Promise.allSettled([getRiskDistribution(), getCustomerTypeDistribution()])
      if (riskRes.status === 'fulfilled') risk.value = riskDistribution(riskRes.value.data)
      if (typeRes.status === 'fulfilled') customerTypes.value = customerTypeBars(typeRes.value.data)
      distributionMessage.value = '暂无分布数据'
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
    onMounted(() => {
      loadSummary()
      loadDistributions()
      loadRecentLogs()
      loadPostLoan()
    })
    return {
      contributionLabel, enumLabel, operatorLabel, stats, summary, customerDelta, risk, customerTypes, distributionMessage,
      pendingApprovalRoute, canViewRecon, postloan, recentLogs, todoTab, overviewQuotas, warningCaliberNote,
      unifiedWarningCount, unifiedHoldTimeoutCount, activeWarningPreview, range, insightFilterHash,
      today, greeting, username, isAdmin, isLedgerScope, formatDateTime, formatLogLabel
    }
  }
}
</script>

<style lang="scss" scoped src="./Dashboard.scss"></style>
