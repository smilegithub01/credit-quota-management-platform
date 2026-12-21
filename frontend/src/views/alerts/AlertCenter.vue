<template>
  <div class="fusion-page">
    <div class="page-head">
      <div>
        <h2 class="page-head__title">预警中心</h2>
        <p class="page-head__desc">
          统一汇总超限、使用率偏高、临近到期与预占超时风险（仅做额度预警，数字源自真实账本，无数据显空态）。
        </p>
      </div>
      <div class="page-head__actions">
        <el-switch
          v-model="showDemoData"
          active-text="含演练"
          inactive-text="仅主账本"
          @change="loadAll"
        />
        <el-button @click="loadAll" :loading="loading">
          <el-icon><Refresh /></el-icon>重新扫描
        </el-button>
      </div>
    </div>

    <div class="kpi-grid">
      <div class="kpi-card">
        <span class="kpi-card__label">全部未结预警</span>
        <span class="kpi-card__value tabular">{{ allAlerts.length }}<small>条</small></span>
        <span class="kpi-card__sub">按当前主账本实时计算</span>
      </div>
      <div class="kpi-card">
        <span class="kpi-card__label">超限 / 高使用率</span>
        <span class="kpi-card__value tabular danger-text">{{ usageAlerts.length }}<small>条</small></span>
        <span class="kpi-card__sub">占用率 ≥ 85% 或超限</span>
      </div>
      <div class="kpi-card">
        <span class="kpi-card__label">临近到期（30天）</span>
        <span class="kpi-card__value tabular warn-text">{{ expiryAlerts.length }}<small>条</small></span>
        <span class="kpi-card__sub">到期自动停止新增用信</span>
      </div>
      <div class="kpi-card">
        <span class="kpi-card__label">冻结 / 锁定关注</span>
        <span class="kpi-card__value tabular">{{ lockAlerts.length }}<small>条</small></span>
        <span class="kpi-card__sub">含停用与人工冻结额</span>
      </div>
    </div>

    <div class="panel">
      <el-tabs v-model="activeTab">
        <el-tab-pane :label="`全部未结 (${allAlerts.length})`" name="all" />
        <el-tab-pane :label="`超限与使用率 (${usageAlerts.length})`" name="usage" />
        <el-tab-pane :label="`临近到期 (${expiryAlerts.length})`" name="expiry" />
        <el-tab-pane :label="`预占超时 (${holdTimeoutAlerts.length})`" name="timeout" />
      </el-tabs>

      <el-table :data="currentList" v-loading="loading" empty-text="当前分类暂无触发的额度预警" size="small">
        <el-table-column label="级别" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.level === 'HIGH' ? 'danger' : 'warning'" effect="plain">
              {{ row.level === 'HIGH' ? '重点' : '关注' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="预警类型" width="140">
          <template #default="{ row }">{{ row.categoryLabel }}</template>
        </el-table-column>
        <el-table-column label="客户 / 额度" min-width="200">
          <template #default="{ row }">
            <div class="cell-primary">{{ row.customerName || row.customerId }}</div>
            <div class="mono-cell cell-sub">#{{ row.quotaId }}</div>
          </template>
        </el-table-column>
        <el-table-column label="触发指标" min-width="220">
          <template #default="{ row }"><span class="tabular">{{ row.detail }}</span></template>
        </el-table-column>
        <el-table-column label="处置建议" min-width="180">
          <template #default="{ row }">{{ row.suggestion }}</template>
        </el-table-column>
        <el-table-column label="操作" width="130" align="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="$router.push('/lifecycle')">生命周期</el-button>
            <el-button link type="primary" size="small" @click="$router.push('/quota')">台账</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>
  </div>
</template>

<script>
import { ref, computed, onMounted } from 'vue'
import { getQuotaList } from '@/api/quota'
import { getExpiringQuotas } from '@/api/lifecycle'

function isDemoRow(row) {
  if (!row) return false
  if (String(row.dataRealm || '').trim().toUpperCase() === 'SIM') return true
  return [row.quotaType, row.quotaSubtype, row.nodeCode, row.productCode, row.approvalNo, row.customerId, row.customerName]
    .some((v) => {
      if (!v) return false
      const u = String(v).trim().toUpperCase()
      return u.startsWith('DEMO_') || u.startsWith('SIM_')
    })
}

export default {
  name: 'AlertCenter',
  setup() {
    const activeTab = ref('all')
    const showDemoData = ref(false)
    const loading = ref(false)
    const quotas = ref([])
    const expiring = ref([])

    const loadAll = async () => {
      loading.value = true
      try {
        const [qRes, eRes] = await Promise.allSettled([
          getQuotaList({ page: 1, size: 500 }),
          getExpiringQuotas({ days: 30 })
        ])
        if (qRes.status === 'fulfilled') {
          const d = qRes.value?.data
          const list = Array.isArray(d) ? d : (d?.records || d?.list || [])
          quotas.value = showDemoData.value ? list : list.filter((r) => !isDemoRow(r))
        } else {
          quotas.value = []
        }
        if (eRes.status === 'fulfilled') {
          const d = eRes.value?.data
          const list = Array.isArray(d) ? d : (d?.records || d?.list || [])
          expiring.value = showDemoData.value ? list : list.filter((r) => !isDemoRow(r))
        } else {
          expiring.value = []
        }
      } finally {
        loading.value = false
      }
    }

    const usageAlerts = computed(() => {
      const items = []
      quotas.value.forEach((row) => {
        const total = Number(row.totalQuota || 0)
        const used = Number(row.exposureUsed ?? row.exposureOccupied ?? row.usedQuota ?? 0)
        if (total <= 0) return
        const ratio = (used / total) * 100
        if (used > total) {
          items.push({
            id: `over-${row.quotaId}`,
            category: 'usage',
            categoryLabel: '额度超限',
            level: 'HIGH',
            quotaId: row.quotaId,
            customerId: row.customerId,
            customerName: row.customerName,
            detail: `使用率 ${ratio.toFixed(1)}%（已超限）`,
            suggestion: '停止新增用信，核查并发起运维复核'
          })
        } else if (ratio >= 85) {
          items.push({
            id: `use-${row.quotaId}`,
            category: 'usage',
            categoryLabel: '使用率偏高',
            level: ratio >= 95 ? 'HIGH' : 'MEDIUM',
            quotaId: row.quotaId,
            customerId: row.customerId,
            customerName: row.customerName,
            detail: `使用率 ${ratio.toFixed(1)}%`,
            suggestion: '关注后续预占空间与到期回款'
          })
        }
      })
      return items
    })

    const expiryAlerts = computed(() =>
      expiring.value.map((row) => ({
        id: `exp-${row.quotaId}`,
        category: 'expiry',
        categoryLabel: '临近到期',
        level: 'MEDIUM',
        quotaId: row.quotaId,
        customerId: row.customerId,
        customerName: row.customerName,
        detail: `到期日 ${row.expireDate || '—'}`,
        suggestion: '确认续期或转入到期停新增退出流程'
      }))
    )

    const lockAlerts = computed(() =>
      quotas.value
        .filter((r) => Number(r.frozenQuota || 0) > 0 || (r.quotaStatus && r.quotaStatus !== 'ACTIVE'))
        .map((row) => ({
          id: `lock-${row.quotaId}`,
          category: 'lock',
          categoryLabel: '冻结 / 锁定',
          level: row.quotaStatus !== 'ACTIVE' ? 'HIGH' : 'MEDIUM',
          quotaId: row.quotaId,
          customerId: row.customerId,
          customerName: row.customerName,
          detail: `状态 ${row.quotaStatus || 'ACTIVE'} · 冻结 ¥${Number(row.frozenQuota || 0).toLocaleString('zh-CN')}`,
          suggestion: '核查锁桶来源，解冻须经运维复核'
        }))
    )

    // 后端预占超时明细接口尚未暴露列表聚合，诚实返回空数组
    const holdTimeoutAlerts = computed(() => [])

    const allAlerts = computed(() => [
      ...usageAlerts.value,
      ...expiryAlerts.value,
      ...lockAlerts.value,
      ...holdTimeoutAlerts.value
    ])

    const currentList = computed(() => {
      if (activeTab.value === 'usage') return usageAlerts.value
      if (activeTab.value === 'expiry') return expiryAlerts.value
      if (activeTab.value === 'timeout') return holdTimeoutAlerts.value
      return allAlerts.value
    })

    onMounted(loadAll)

    return {
      activeTab,
      showDemoData,
      loading,
      usageAlerts,
      expiryAlerts,
      lockAlerts,
      holdTimeoutAlerts,
      allAlerts,
      currentList,
      loadAll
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

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
}

.kpi-card {
  background: var(--surface, #ffffff);
  border: 1px solid var(--border, #e5e8ee);
  border-radius: 12px;
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.kpi-card__label {
  font-size: 12.5px;
  color: var(--muted, #5a6577);
}

.kpi-card__value {
  font-size: 24px;
  font-weight: 700;
  color: var(--text, #0b1221);
}

.kpi-card__value small {
  font-size: 12px;
  color: var(--muted, #5a6577);
  margin-left: 4px;
}

.kpi-card__sub {
  font-size: 11.5px;
  color: var(--muted, #5a6577);
}

.panel {
  background: var(--surface, #ffffff);
  border: 1px solid var(--border, #e5e8ee);
  border-radius: 12px;
  padding: 6px 18px 18px;
}

.cell-primary {
  font-weight: 600;
  color: var(--text, #0b1221);
}

.cell-sub {
  font-size: 11.5px;
  color: var(--muted, #5a6577);
}

.mono-cell {
  font-family: var(--font-mono, 'JetBrains Mono', ui-monospace, monospace);
  font-size: 12px;
}

.tabular {
  font-variant-numeric: tabular-nums;
}

.warn-text {
  color: var(--warn, #d97706);
}

.danger-text {
  color: var(--danger, #dc2626);
}

@media (max-width: 960px) {
  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
