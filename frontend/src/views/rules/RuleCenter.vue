<template>
  <div class="fusion-page">
    <div class="page-head">
      <div>
        <div class="page-head__title-row">
          <h2 class="page-head__title">规则管理（控制与规则合并）</h2>
          <el-tag
            v-if="ruleSource === 'live'"
            size="small"
            type="success"
            effect="plain"
          >
            实时策略库 · {{ controlRules.length }} 条
          </el-tag>
          <el-tag
            v-else-if="ruleSource === 'offline'"
            size="small"
            type="warning"
            effect="dark"
            class="offline-badge"
          >
            规则服务离线
          </el-tag>
          <el-tag
            v-else
            size="small"
            type="info"
            effect="plain"
          >
            加载中…
          </el-tag>
        </div>
        <p class="page-head__desc">
          按强弱控分级（刚性拦截 / 柔性提示 / 白名单）统一展示额度控制规则与产品额度配置口径，只读展示不直接改写账本。
        </p>
      </div>
      <div class="page-head__actions">
        <el-button @click="$router.push('/preflight')">规则试算</el-button>
        <span v-if="isAdmin" style="display:inline-flex;align-items:center;gap:6px">
          <el-button type="primary" @click="$router.push('/quota/product-config')">配置产品规则</el-button>
          <DemoOnlyBadge label="仅用于演示" title="产品规则在线变更演示入口，生产须经审批与版本发布" />
        </span>
      </div>
    </div>

    <div v-if="ruleSource === 'offline'" class="offline-banner" role="status">
      <strong>规则服务离线 / 暂无实时数据</strong>
      <span>融合策略接口（/api/v1/fusion/rules）暂不可用或未返回规则记录，已诚实留空（不展示硬编码假规则）。</span>
      <el-button size="small" type="warning" plain @click="loadRules">重试</el-button>
    </div>

    <div class="panel">
      <el-tabs v-model="activeTab">
        <el-tab-pane :label="`强弱控分级矩阵 (${controlRules.length})`" name="matrix">
          <div class="level-strip">
            <div class="level-chip level-chip--block">
              <strong>刚性拦截 (HARD_BLOCK)</strong>
              <span>硬约束未通过时直接拒绝提交或预占</span>
            </div>
            <div class="level-chip level-chip--warn">
              <strong>柔性提示 (SOFT_WARN)</strong>
              <span>生成预警并记录跟踪，不阻断合法还款</span>
            </div>
            <div class="level-chip level-chip--allow">
              <strong>白名单 (WHITELIST)</strong>
              <span>豁免须走运维复核（Maker-Checker）留痕</span>
            </div>
          </div>

          <el-table :data="controlRules" v-loading="rulesLoading" :empty-text="ruleSource === 'loading' ? '正在加载实时策略库…' : '暂无实时策略数据，请点击上方重试'" size="small" style="width: 100%">
            <el-table-column label="规则编码" min-width="136">
              <template #default="{ row }"><span class="mono-cell">{{ row.code }}</span></template>
            </el-table-column>
            <el-table-column label="规则名称" prop="name" min-width="92" />
            <el-table-column label="分类" width="74">
              <template #default="{ row }">{{ categoryLabel(row.category) }}</template>
            </el-table-column>
            <el-table-column label="分级策略" width="82">
              <template #default="{ row }">
                <el-tag size="small" :type="levelTag(row.controlLevel)" effect="plain">
                  {{ modeLabel(row.controlLevel) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="阈值" width="62" align="right">
              <template #default="{ row }">
                <span class="tabular-cell">{{ formatThreshold(row) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="共享/独享" width="70" align="center">
              <template #default="{ row }">
                <el-tag
                  v-if="row.shareMode"
                  size="small"
                  :type="row.shareMode === 'SHARED' ? 'info' : 'primary'"
                  effect="plain"
                >
                  {{ shareModeLabel(row.shareMode) }}
                </el-tag>
                <span v-else class="muted-dash">—</span>
              </template>
            </el-table-column>
            <el-table-column label="复核/状态" width="110">
              <template #default="{ row }">
                <div class="status-meta">
                  <span v-if="row.requiresReview !== null" class="review-chip">
                    {{ row.requiresReview ? '需运维复核' : '自动生效' }}
                  </span>
                  <el-tag
                    v-if="row.enabled !== null"
                    size="small"
                    :type="row.enabled ? 'success' : 'info'"
                    effect="plain"
                  >
                    {{ row.enabled ? '启用' : '停用' }}
                  </el-tag>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="来源" width="92" min-width="92" align="center">
              <template #default>
                <el-tag
                  size="small"
                  :type="ruleSource === 'live' ? 'success' : 'warning'"
                  effect="plain"
                >
                  {{ ruleSource === 'live' ? '实时策略库' : '离线' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="检查项与口径" prop="desc" min-width="184" show-overflow-tooltip />
            <el-table-column label="验证入口" width="64" align="right" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="$router.push(row.path)">查看 →</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="产品额度配置快照" name="products">
          <el-table :data="productRules" v-loading="loading" empty-text="暂无已启用的产品额度配置" size="small">
            <el-table-column label="产品编码" width="150">
              <template #default="{ row }"><span class="mono-cell">{{ row.productCode || '—' }}</span></template>
            </el-table-column>
            <el-table-column label="产品名称" prop="productName" min-width="180" />
            <el-table-column label="默认币种" prop="currency" width="90" />
            <el-table-column label="是否循环" width="90">
              <template #default="{ row }">{{ row.revolving ? '循环' : '非循环' }}</template>
            </el-table-column>
            <el-table-column label="分配模式" width="120">
              <template #default="{ row }">{{ row.allocationMode === 'PRE_ALLOCATED' ? '独享(预分配)' : '共享上限' }}</template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="row.status === 'ACTIVE' ? 'success' : 'info'" effect="plain">
                  {{ row.status || 'ACTIVE' }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </div>
  </div>
</template>

<script>
import { ref, computed, onMounted } from 'vue'
import { useStore } from 'vuex'
import { getActiveProductQuotas } from '@/api/productQuota'
import DemoOnlyBadge from '@/components/DemoOnlyBadge.vue'
import { getFusionRules } from '@/api/fusion'

// 离线兜底口径：仅在 /api/v1/fusion/rules 请求失败或返回空数组时启用，页面同步显式标注「离线口径」
const CONTROL_RULES = [
  { code: 'CP_GATE_BLOCK', name: '用信前门控', category: 'LIMIT_CHECK', controlLevel: 'HARD_BLOCK', thresholdValue: null, thresholdUnit: null, shareMode: null, requiresReview: true, enabled: true, desc: '批复生效前提条件（CP）未落实前禁止正式占用', path: '/preflight' },
  { code: 'EXPIRY_STOP_NEW', name: '到期控制', category: 'LIFECYCLE', controlLevel: 'HARD_BLOCK', thresholdValue: null, thresholdUnit: null, shareMode: null, requiresReview: true, enabled: true, desc: '批复到期后自动停止新增预占与提款，允许还款释放', path: '/lifecycle' },
  { code: 'LIMIT_EXPOSURE', name: '敞口余额', category: 'LIMIT_CHECK', controlLevel: 'HARD_BLOCK', thresholdValue: null, thresholdUnit: null, shareMode: null, requiresReview: true, enabled: true, desc: '校验 敞口 = 名义 − 低风险缓释 后的可用敞口余额', path: '/preflight' },
  { code: 'TEMP_EXPIRED_LOCK', name: '临时额度', category: 'LIFECYCLE', controlLevel: 'HARD_BLOCK', thresholdValue: null, thresholdUnit: null, shareMode: null, requiresReview: true, enabled: true, desc: '临时额度到期后存量超基础额不动存量，仅挂锁停新增', path: '/lifecycle' },
  { code: 'RESERVE_TIMEOUT', name: '预占超时', category: 'ALERT_THRESHOLD', controlLevel: 'SOFT_WARN', thresholdValue: 30, thresholdUnit: 'MINUTES', shareMode: null, requiresReview: false, enabled: true, desc: '核心预占超过阈值未收到回执时提示核实，不盲目释放', path: '/alerts' },
  { code: 'USAGE_RATIO_WARN', name: '使用率监测', category: 'ALERT_THRESHOLD', controlLevel: 'SOFT_WARN', thresholdValue: null, thresholdUnit: null, shareMode: null, requiresReview: false, enabled: true, desc: '授信使用率达到预警阈值时分别触发关注与重点预警', path: '/alerts' },
  { code: 'OPS_WHITELIST', name: '白名单豁免', category: 'LIMIT_CHECK', controlLevel: 'WHITELIST', thresholdValue: null, thresholdUnit: null, shareMode: null, requiresReview: true, enabled: false, desc: '特殊情形白名单/调账/解冻须经 Maker-Checker 双人运维复核', path: '/approval' }
]

const CATEGORY_LABELS = {
  LIMIT_CHECK: '限额校验',
  ALERT_THRESHOLD: '预警阈值',
  LIFECYCLE: '生命周期',
  RECON: '对账控制',
  SHARE_MODE: '共享/独享'
}

const ROUTE_BY_CATEGORY = {
  LIMIT_CHECK: '/preflight',
  ALERT_THRESHOLD: '/alerts',
  LIFECYCLE: '/lifecycle',
  RECON: '/recon',
  SHARE_MODE: '/lifecycle'
}

const normalizeControlLevel = (raw) => {
  const val = String(raw || '').toUpperCase()
  if (val === 'HARD_BLOCK' || val === 'BLOCK') return 'HARD_BLOCK'
  if (val === 'SOFT_WARN' || val === 'WARN') return 'SOFT_WARN'
  if (val === 'WHITELIST' || val === 'ALLOW') return 'WHITELIST'
  return 'HARD_BLOCK'
}

const mapPolicyRow = (item) => {
  const level = normalizeControlLevel(item.controlLevel)
  const category = String(item.category || 'LIMIT_CHECK').toUpperCase()
  const fallbackPath = level === 'WHITELIST' ? '/approval' : (ROUTE_BY_CATEGORY[category] || '/preflight')
  return {
    code: item.ruleCode || '—',
    name: item.ruleName || item.ruleCode || '—',
    category,
    controlLevel: level,
    thresholdValue: item.thresholdValue !== undefined ? item.thresholdValue : null,
    thresholdUnit: item.thresholdUnit || null,
    shareMode: item.shareMode || null,
    requiresReview: typeof item.requiresReview === 'boolean' ? item.requiresReview : null,
    enabled: typeof item.enabled === 'boolean' ? item.enabled : null,
    desc: item.description || '—',
    path: item.ruleCode === 'WHITELIST_TEMP_BYPASS' ? '/approval' : fallbackPath
  }
}

export default {
  name: 'RuleCenter',
  components: { DemoOnlyBadge },
  setup() {
    const store = useStore()
    const activeTab = ref('matrix')
    const loading = ref(false)
    const rulesLoading = ref(true)
    const productRules = ref([])
    const controlRules = ref([])
    const ruleSource = ref('loading') // 'loading' | 'live' | 'offline'
    const isAdmin = computed(() => store.getters.isAdmin)

    const levelTag = (level) => {
      const normalized = normalizeControlLevel(level)
      return normalized === 'HARD_BLOCK' ? 'danger' : normalized === 'SOFT_WARN' ? 'warning' : 'success'
    }
    const modeLabel = (level) => {
      const normalized = normalizeControlLevel(level)
      return normalized === 'HARD_BLOCK' ? '刚性拦截' : normalized === 'SOFT_WARN' ? '柔性提示' : '白名单'
    }
    const categoryLabel = (category) => CATEGORY_LABELS[String(category || '').toUpperCase()] || category || '—'
    const shareModeLabel = (mode) => (mode === 'SHARED' ? '共享' : mode === 'EXCLUSIVE' ? '独享' : mode)
    const formatThreshold = (row) => {
      if (row.thresholdValue === null || row.thresholdValue === undefined || row.thresholdValue === '') return '—'
      const num = Number(row.thresholdValue)
      const valText = Number.isNaN(num) ? String(row.thresholdValue) : (Number.isInteger(num) ? String(num) : String(num))
      if (row.thresholdUnit === 'PCT') return `${valText}%`
      if (row.thresholdUnit === 'DAYS') return `${valText} 天`
      if (row.thresholdUnit === 'MINUTES') return `${valText} 分钟`
      return valText
    }

    const loadRules = async () => {
      rulesLoading.value = true
      try {
        const res = await getFusionRules()
        const data = res?.data
        const list = Array.isArray(data) ? data : (data?.records || data?.list || [])
        if (list.length > 0) {
          controlRules.value = list.map(mapPolicyRow)
          ruleSource.value = 'live'
        } else {
          controlRules.value = []
          ruleSource.value = 'offline'
        }
      } catch (e) {
        controlRules.value = []
        ruleSource.value = 'offline'
      } finally {
        rulesLoading.value = false
      }
    }

    const loadProducts = async () => {
      loading.value = true
      try {
        const res = await getActiveProductQuotas()
        const data = res?.data
        productRules.value = Array.isArray(data) ? data : (data?.records || data?.list || [])
      } catch (e) {
        productRules.value = []
      } finally {
        loading.value = false
      }
    }

    onMounted(() => {
      loadRules()
      loadProducts()
    })

    return {
      activeTab,
      loading,
      rulesLoading,
      productRules,
      controlRules,
      ruleSource,
      isAdmin,
      loadRules,
      levelTag,
      modeLabel,
      categoryLabel,
      shareModeLabel,
      formatThreshold
    }
  }
}
</script>

<style scoped>
.fusion-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.page-head__title-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.page-head__title {
  margin: 0;
  font-size: 20px;
  font-weight: 700;
  color: var(--text, #0b1221);
}

.page-head__desc {
  margin: 4px 0 0;
  font-size: 13px;
  color: var(--muted, #5a6577);
}

.page-head__actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.offline-banner {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  border-radius: 10px;
  border: 1px solid var(--warn, #d97706);
  background: var(--surface, #ffffff);
  color: var(--text, #0b1221);
  font-size: 12.5px;
}

.offline-banner strong {
  color: var(--warn-text, #92400e);
  flex-shrink: 0;
}

.offline-banner span {
  flex: 1;
  min-width: 0;
}

.panel {
  background: var(--surface, #ffffff);
  border: 1px solid var(--border, #e5e8ee);
  border-radius: 12px;
  padding: 6px 18px 18px;
}

.level-strip {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}

.level-chip {
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid var(--border, #e5e8ee);
  background: var(--surface-sunken, var(--bg, #f8fafc));
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.level-chip strong {
  font-size: 13px;
  color: var(--text, #0b1221);
}

.level-chip span {
  font-size: 12px;
  color: var(--muted, #5a6577);
}

.level-chip--block {
  border-left: 3px solid var(--danger, #dc2626);
}

.level-chip--warn {
  border-left: 3px solid var(--warn, #d97706);
}

.level-chip--allow {
  border-left: 3px solid var(--mitigation-solid, #0f766e);
}

.mono-cell {
  font-family: var(--font-mono, 'JetBrains Mono', ui-monospace, monospace);
  font-size: 12px;
}

.tabular-cell {
  font-variant-numeric: tabular-nums;
  font-size: 12px;
}

.muted-dash {
  color: var(--muted, #5a6577);
}

.status-meta {
  display: flex;
  align-items: center;
  gap: 6px;
}

.review-chip {
  font-size: 11.5px;
  color: var(--muted, #5a6577);
  white-space: nowrap;
}

@media (max-width: 900px) {
  .level-strip {
    grid-template-columns: 1fr;
  }
}
</style>
