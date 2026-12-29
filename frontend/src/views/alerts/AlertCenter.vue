<template>
  <div class="fusion-page">
    <div class="page-head">
      <div>
        <h2 class="page-head__title">预警中心</h2>
        <p class="page-head__desc">
          统一汇总存量风险预警与预占超时风险（口径：{{ warningCaliberNote }}）。
        </p>
      </div>
      <div class="page-head__actions">
        <el-button @click="loadAll" :loading="loading">
          <el-icon><Refresh /></el-icon>重新扫描
        </el-button>
      </div>
    </div>

    <div class="kpi-grid">
      <div class="kpi-card">
        <span class="kpi-card__label">存量未结预警</span>
        <span class="kpi-card__value tabular">{{ activeWarningDisplay }}<small v-if="activeWarningCount !== null">条</small></span>
        <span class="kpi-card__sub" :title="warningCaliberNote">与工作台同源 · 历史累计 {{ warningTotalDisplay }}</span>
      </div>
      <div class="kpi-card">
        <span class="kpi-card__label">超限 / 高使用率（台账扫描）</span>
        <span class="kpi-card__value tabular danger-text">{{ loading && !quotas.length ? '—' : usageAlerts.length }}<small v-if="!(loading && !quotas.length)">条</small></span>
        <span class="kpi-card__sub">占用率 ≥ 85% 或超限</span>
      </div>
      <div class="kpi-card">
        <span class="kpi-card__label">临近到期（30天扫描）</span>
        <span class="kpi-card__value tabular warn-text">{{ loading && !expiring.length ? '—' : expiryAlerts.length }}<small v-if="!(loading && !expiring.length)">条</small></span>
        <span class="kpi-card__sub">到期自动停止新增用信</span>
      </div>
      <div class="kpi-card">
        <span class="kpi-card__label">预占超时</span>
        <span class="kpi-card__value tabular">{{ holdTimeoutCount }}<small>条</small></span>
        <span class="kpi-card__sub" :title="holdTimeoutCaliber">{{ holdTimeoutCaliber }}</span>
      </div>
    </div>

    <div class="panel">
      <el-tabs v-model="activeTab">
        <el-tab-pane :label="`存量未结预警 (${activeWarningCount ?? '—'})`" name="active" />
        <el-tab-pane :label="`超限与使用率 (${usageAlerts.length})`" name="usage" />
        <el-tab-pane :label="`临近到期 (${expiryAlerts.length})`" name="expiry" />
        <el-tab-pane :label="`冻结 / 锁定 (${lockAlerts.length})`" name="lock" />
        <el-tab-pane :label="`预占超时 (${holdTimeoutCount})`" name="timeout" />
      </el-tabs>

      <div v-if="activeTab === 'active'" class="caliber-strip">
        <span>口径：{{ warningCaliberNote }}</span>
        <span v-if="statusCountsSummary" class="tabular">{{ statusCountsSummary }}</span>
      </div>

      <el-table :data="currentList" v-loading="loading" size="small">
        <template #empty>{{ loading ? '' : emptyText }}</template>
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
            <div class="cell-primary">{{ row.customerName || row.customerId || '—' }}</div>
            <div class="mono-cell cell-sub">{{ row.quotaId ? '#' + row.quotaId : (row.customerId || '—') }}</div>
          </template>
        </el-table-column>
        <el-table-column label="触发指标" min-width="220">
          <template #default="{ row }"><span class="tabular">{{ row.detail }}</span></template>
        </el-table-column>
        <el-table-column label="处置建议" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">{{ row.suggestion }}</template>
        </el-table-column>
        <el-table-column label="操作" width="220" align="right">
          <template #default="{ row }">
            <el-button v-if="row.category === 'active' && row.warningStatus === 'UNHANDLED'"
              link type="primary" size="small" :loading="actingId === row.warningId" @click="claim(row)">认领</el-button>
            <el-button v-else-if="row.category === 'active' && row.warningStatus === 'HANDLING'"
              link type="primary" size="small" @click="openHandle(row)">处理</el-button>
            <el-button link type="primary" size="small" @click="$router.push('/lifecycle')">生命周期</el-button>
            <el-button link type="primary" size="small" @click="$router.push('/quota')">台账</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="handleVisible" title="处理预警" width="480px" destroy-on-close>
      <el-form label-width="84px">
        <el-form-item label="客户">
          <span>{{ handleTarget?.customerName || handleTarget?.customerId || '—' }}</span>
        </el-form-item>
        <el-form-item label="处理结果" required>
          <el-input v-model="handleResult" type="textarea" :rows="4" maxlength="500" show-word-limit
            placeholder="填写核查结论与处置结果" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handleVisible = false">取消</el-button>
        <el-button type="primary" :loading="actingId !== null" :disabled="!handleResult.trim()" @click="submitHandle">提交处理</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script>
import { ref, computed, onMounted } from 'vue'
import { getQuotaList } from '@/api/quota'
import { getExpiringQuotas } from '@/api/lifecycle'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getRiskWarningSummary, handleRiskWarning } from '@/api/risk'
import { enumLabel } from '@/utils/enumLabels'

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
    const activeTab = ref('active')
    const showDemoData = ref(true)
    const loading = ref(true)
    const actingId = ref(null)
    const handleVisible = ref(false)
    const handleTarget = ref(null)
    const handleResult = ref('')
    const quotas = ref([])
    const expiring = ref([])
    const warningSummary = ref(null)

    const loadAll = async () => {
      loading.value = true
      try {
        const [sRes, qRes, eRes] = await Promise.allSettled([
          getRiskWarningSummary(),
          getQuotaList({ page: 1, size: 500 }),
          getExpiringQuotas({ days: 30 })
        ])
        if (sRes.status === 'fulfilled' && sRes.value && sRes.value.data) {
          warningSummary.value = sRes.value.data
        } else {
          warningSummary.value = null
        }
        if (qRes.status === 'fulfilled') {
          const d = qRes.value?.data
          const list = Array.isArray(d) ? d : (d?.records || d?.list || [])
          quotas.value = list
        } else {
          quotas.value = []
        }
        if (eRes.status === 'fulfilled') {
          const d = eRes.value?.data
          const list = Array.isArray(d) ? d : (d?.records || d?.list || [])
          expiring.value = list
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
          detail: `状态 ${enumLabel('quotaStatus', row.quotaStatus || 'ACTIVE')} · 冻结 ¥${Number(row.frozenQuota || 0).toLocaleString('zh-CN')}`,
          suggestion: '核查锁桶来源，解冻须经运维复核'
        }))
    )

    const warningCaliberNote = computed(() => (
      (warningSummary.value && warningSummary.value.caliberNote) ||
      '存量预警 = 待处理 + 处理中'
    ))

    const holdTimeoutCaliber = computed(() => (
      (warningSummary.value && warningSummary.value.holdTimeoutCaliber) ||
      '预占超过阈值分钟数未确认回执；无超时记录返回空列表与 0'
    ))

    const activeWarningCount = computed(() => {
      const val = warningSummary.value && warningSummary.value.activeCount
      return val !== null && val !== undefined && Number.isFinite(Number(val)) ? Number(val) : null
    })

    const activeWarningDisplay = computed(() => (
      activeWarningCount.value === null ? '—' : activeWarningCount.value
    ))

    const warningTotalDisplay = computed(() => {
      const val = warningSummary.value && warningSummary.value.total
      return val !== null && val !== undefined && Number.isFinite(Number(val)) ? `${val} 条` : '—'
    })

    const statusCountsSummary = computed(() => {
      const sc = warningSummary.value && warningSummary.value.statusCounts
      if (!sc || typeof sc !== 'object') return ''
      return `待处理 ${sc.UNHANDLED ?? 0} · 处理中 ${sc.HANDLING ?? 0} · 已处理 ${sc.HANDLED ?? 0} · 已忽略 ${sc.IGNORED ?? 0}`
    })

    const activeWarningRows = computed(() => {
      const list = warningSummary.value && warningSummary.value.activeWarnings
      if (!Array.isArray(list)) return []
      return list.map((w, idx) => ({
        id: w.warningId || w.id || `active-${idx}`,
        warningId: w.warningId || w.id || null,
        warningStatus: w.warningStatus || 'UNHANDLED',
        handler: w.handler || '',
        category: 'active',
        categoryLabel: enumLabel('warningType', w.warningType || w.warningCategory) === '—' ? '存量预警' : enumLabel('warningType', w.warningType || w.warningCategory),
        level: ['HIGH', 'CRITICAL'].includes(String(w.riskLevel || w.warningLevel || '').toUpperCase()) ? 'HIGH' : 'MEDIUM',
        quotaId: w.quotaId || null,
        customerId: w.customerId || null,
        customerName: w.customerName || w.customerId || '—',
        detail: w.warningMessage || w.description || w.warningTitle || `状态：${w.warningStatus || 'UNHANDLED'}`,
        suggestion: w.warningStatus === 'HANDLING' ? '跟进处置并回写结果' : '前往风险预警核查并认领处置'
      }))
    })

    const holdTimeoutAlerts = computed(() => {
      const list = warningSummary.value && warningSummary.value.holdTimeoutAlerts
      if (!Array.isArray(list)) return []
      return list.map((item, idx) => ({
        id: `timeout-${item.businessRefNo || item.quotaId || idx}`,
        category: 'timeout',
        categoryLabel: item.category || '预占超时',
        level: String(item.level || '').toUpperCase() === 'HIGH' ? 'HIGH' : 'MEDIUM',
        quotaId: item.quotaId || '—',
        customerId: item.customerId || '—',
        customerName: item.customerId || '—',
        detail: item.description || (item.timeoutMinutes !== undefined ? `超时 ${item.timeoutMinutes} 分钟` : '预占未收到回执'),
        suggestion: '核对核心回执状态后再决定确认或释放'
      }))
    })

    const holdTimeoutCount = computed(() => {
      const raw = warningSummary.value && warningSummary.value.holdTimeoutCount
      if (raw !== null && raw !== undefined && Number.isFinite(Number(raw))) return Number(raw)
      return holdTimeoutAlerts.value.length
    })

    const currentList = computed(() => {
      if (activeTab.value === 'active') return activeWarningRows.value
      if (activeTab.value === 'usage') return usageAlerts.value
      if (activeTab.value === 'expiry') return expiryAlerts.value
      if (activeTab.value === 'lock') return lockAlerts.value
      if (activeTab.value === 'timeout') return holdTimeoutAlerts.value
      return activeWarningRows.value
    })

    const emptyText = computed(() => {
      if (activeTab.value === 'timeout') return '当前无预占超时记录（0）'
      if (activeTab.value === 'active') return '当前存量未结预警为 0'
      return '当前分类暂无触发的额度预警'
    })

    const claim = async (row) => {
      try {
        await ElMessageBox.confirm(`认领该预警后将由你负责跟进处置，确认认领？`, '认领预警', { type: 'warning' })
      } catch { return }
      actingId.value = row.warningId
      try {
        await handleRiskWarning(row.warningId, { warningStatus: 'HANDLING' }, 'UNHANDLED')
        ElMessage.success('已认领')
        await loadAll()
      } catch {
        await loadAll()
      } finally {
        actingId.value = null
      }
    }

    const openHandle = (row) => {
      handleTarget.value = row
      handleResult.value = ''
      handleVisible.value = true
    }

    const submitHandle = async () => {
      const row = handleTarget.value
      if (!row || !handleResult.value.trim()) return
      actingId.value = row.warningId
      try {
        await handleRiskWarning(row.warningId,
          { warningStatus: 'HANDLED', handleResult: handleResult.value.trim() }, 'HANDLING')
        ElMessage.success('预警已处理')
        handleVisible.value = false
        await loadAll()
      } catch {
        await loadAll()
      } finally {
        actingId.value = null
      }
    }

    onMounted(loadAll)

    return {
      activeTab,
      showDemoData,
      loading,
      warningCaliberNote,
      holdTimeoutCaliber,
      activeWarningCount,
      activeWarningDisplay,
      warningTotalDisplay,
      statusCountsSummary,
      holdTimeoutCount,
      quotas,
      expiring,
      usageAlerts,
      expiryAlerts,
      lockAlerts,
      holdTimeoutAlerts,
      currentList,
      emptyText,
      actingId,
      handleVisible,
      handleTarget,
      handleResult,
      claim,
      openHandle,
      submitHandle,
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

.caliber-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 6px 10px;
  margin-bottom: 10px;
  border-radius: 8px;
  background: var(--bg, #f7f8fa);
  border: 1px solid var(--border, #e5e8ee);
  font-size: 12px;
  color: var(--muted, #5a6577);
}

.warn-text {
  color: var(--warn-text, #92400e);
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
