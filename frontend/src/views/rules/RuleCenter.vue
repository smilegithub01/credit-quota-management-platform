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
            v-else-if="ruleSource === 'offline' || ruleSource === 'empty'"
            size="small"
            type="warning"
            effect="dark"
            class="offline-badge"
          >
            {{ ruleSource === 'empty' ? '暂无策略' : '规则服务不可用' }}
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
        <span v-if="canConfigureProducts" style="display:inline-flex;align-items:center;gap:6px">
          <el-button type="primary" @click="$router.push(productConfigPath)">配置产品规则</el-button>
          <DemoOnlyBadge label="仅用于演示" title="产品规则在线变更演示入口，生产须经审批与版本发布" />
        </span>
        <el-button v-else-if="isAdmin" type="primary" title="切换至管理员视角可配置产品规则" @click="activeTab = 'products'">
          查看产品规则（只读）
        </el-button>
      </div>
    </div>

    <div v-if="ruleSource === 'offline' || ruleSource === 'empty'" class="offline-banner" role="status">
      <strong>{{ ruleSource === 'empty' ? '策略库未返回记录' : '策略请求失败' }}</strong>
      <el-button size="small" type="warning" plain @click="loadRules">重试</el-button>
    </div>

    <div class="panel">
      <el-tabs v-model="activeTab">
        <el-tab-pane :label="`强弱控分级矩阵 (${ruleSource === 'live' ? controlRules.length : '—'})`" name="matrix">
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

          <el-table class="responsive-table" :data="controlRules" v-loading="rulesLoading" :empty-text="ruleSource === 'loading' ? '正在加载实时策略库…' : '暂无实时策略数据，请点击上方重试'" size="small" style="width: 100%">
            <el-table-column type="expand" width="44">
              <template #default="{ row }">
                <div class="rule-description"><strong>检查项与口径</strong> {{ row.desc }}</div>
              </template>
            </el-table-column>
            <el-table-column label="规则名称 / 编码" min-width="212">
              <template #default="{ row }">
                {{ row.name }}
                <span class="mono-cell cell-secondary">{{ row.code }}</span>
              </template>
            </el-table-column>
            <el-table-column label="分类" width="88">
              <template #default="{ row }">{{ categoryLabel(row.category) }}</template>
            </el-table-column>
            <el-table-column label="分级策略" width="98">
              <template #default="{ row }">
                <el-tag size="small" :type="levelTag(row.controlLevel)" effect="plain">
                  {{ modeLabel(row.controlLevel) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="阈值" min-width="86" align="right">
              <template #default="{ row }">
                <span class="tabular-cell">{{ formatThreshold(row) }}</span>
              </template>
            </el-table-column>
            <el-table-column label="共享/独享" width="94" align="center">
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
            <el-table-column label="来源" width="112" align="center">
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
            <el-table-column label="验证入口" width="90" align="right">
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
              <template #default="{ row }">{{ row.revolving == null ? '—' : row.revolving ? '循环' : '非循环' }}</template>
            </el-table-column>
            <el-table-column label="分配模式" width="120">
              <template #default="{ row }">{{ row.allocationMode === 'PRE_ALLOCATED' ? '独享(预分配)' : ['SHARED', 'SHARED_CEILING'].includes(row.allocationMode) ? '共享上限' : '—' }}</template>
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
import { isMenuAllowedForRole } from '@/utils/roleView'
import { getActiveProductQuotas } from '@/api/productQuota'
import DemoOnlyBadge from '@/components/DemoOnlyBadge.vue'
import { getFusionRules } from '@/api/fusion'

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
  return null
}

const mapPolicyRow = (item) => {
  const level = normalizeControlLevel(item.controlLevel)
  const category = String(item.category || '').toUpperCase()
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
    const ruleSource = ref('loading')
    const isAdmin = computed(() => store.getters.isAdmin)
    const productConfigPath = '/quota/product-config'
    const canConfigureProducts = computed(() => isAdmin.value && isMenuAllowedForRole(productConfigPath, isAdmin.value))

    const levelTag = (level) => {
      const normalized = normalizeControlLevel(level)
      if (!normalized) return 'info'
      return normalized === 'HARD_BLOCK' ? 'danger' : normalized === 'SOFT_WARN' ? 'warning' : 'success'
    }
    const modeLabel = (level) => {
      const normalized = normalizeControlLevel(level)
      if (!normalized) return '—'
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
      ruleSource.value = 'loading'
      controlRules.value = []
      try {
        const res = await getFusionRules()
        const data = res?.data
        const list = Array.isArray(data) ? data : (data?.records || data?.list || [])
        if (list.length > 0) {
          controlRules.value = list.map(mapPolicyRow)
          ruleSource.value = 'live'
        } else {
          controlRules.value = []
          ruleSource.value = 'empty'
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
      productConfigPath,
      canConfigureProducts,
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

.rule-description {
  padding-inline: 16px;
  white-space: normal;
  overflow-wrap: anywhere;
}

.status-meta {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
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
