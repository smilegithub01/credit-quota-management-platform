<template>
  <div class="fusion-page">
    <div class="page-head">
      <div>
        <h2 class="page-head__title">对账差错中心</h2>
        <p class="page-head__desc">
          对接 C 阶段日终差异池（<code>/api/v1/recon/breaks</code>），集中处理回执核实、冲正与差错调账运维复核。
        </p>
      </div>
      <div class="page-head__actions">
        <el-select v-model="statusFilter" size="default" clearable placeholder="全部状态" style="width: 140px" @change="loadBreaks">
          <el-option label="待处理 OPEN" value="OPEN" />
          <el-option label="复核中 PENDING" value="PENDING_RECONCILE" />
          <el-option label="已核平 RESOLVED" value="RESOLVED" />
        </el-select>
        <el-button @click="loadBreaks" :loading="loading">
          <el-icon><Refresh /></el-icon>刷新
        </el-button>
      </div>
    </div>

    <div class="kpi-grid">
      <div class="kpi-card">
        <span class="kpi-card__label">差错总数</span>
        <span class="kpi-card__value tabular">{{ rows.length }}<small>笔</small></span>
        <span class="kpi-card__sub">来自日终对账批次</span>
      </div>
      <div class="kpi-card">
        <span class="kpi-card__label">待核实差错</span>
        <span class="kpi-card__value tabular warn-text">{{ openCount }}<small>笔</small></span>
        <span class="kpi-card__sub">回执未确认或金额差异</span>
      </div>
      <div class="kpi-card">
        <span class="kpi-card__label">运维复核中</span>
        <span class="kpi-card__value tabular">{{ pendingCount }}<small>笔</small></span>
        <span class="kpi-card__sub">已提交 Maker-Checker</span>
      </div>
      <div class="kpi-card">
        <span class="kpi-card__label">已核平</span>
        <span class="kpi-card__value tabular ok-text">{{ resolvedCount }}<small>笔</small></span>
        <span class="kpi-card__sub">已完成回执或调账</span>
      </div>
    </div>

    <el-alert
      v-if="loadError"
      type="info"
      :title="loadError"
      show-icon
      closable
      @close="loadError = ''"
    />

    <div class="panel">
      <div class="panel__head">
        <h3>日终差错池清单</h3>
        <el-button link type="primary" @click="$router.push('/approval')">前往运维复核 →</el-button>
      </div>
      <el-table :data="rows" v-loading="loading" empty-text="暂无对账差错记录（若日终对账未产生差异或接口未初始化，将显示真实空态）" size="small">
        <el-table-column label="差错ID" width="90">
          <template #default="{ row }"><span class="mono-cell">#{{ row.breakId ?? row.id ?? '—' }}</span></template>
        </el-table-column>
        <el-table-column label="批次 / 对账日" min-width="150">
          <template #default="{ row }">
            <div class="mono-cell">{{ row.batchNo || '—' }}</div>
            <div class="cell-sub">{{ row.fileDate || '—' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="业务引用号" min-width="160">
          <template #default="{ row }"><span class="mono-cell">{{ row.businessRefNo || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="差异类型" width="130">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ row.breakType || row.diffType || 'DIFF' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="差异金额" width="130" align="right">
          <template #default="{ row }"><span class="tabular mono-cell">¥{{ fmt(row.diffAmount ?? row.amount) }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag size="small" :type="statusType(row.status)" effect="plain">{{ row.status || 'OPEN' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="130" align="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="openBreak(row)">核对/处置</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-drawer v-model="drawerVisible" title="差错核实与调账（运维复核）" size="460px">
      <div v-if="activeBreak" class="drawer-body">
        <div class="kv-list">
          <div class="kv-item"><span>差错ID</span><b class="mono-cell">#{{ activeBreak.breakId ?? activeBreak.id }}</b></div>
          <div class="kv-item"><span>对账批次</span><b class="mono-cell">{{ activeBreak.batchNo || '—' }}</b></div>
          <div class="kv-item"><span>业务引用号</span><b class="mono-cell">{{ activeBreak.businessRefNo || '—' }}</b></div>
          <div class="kv-item"><span>账本金额</span><b class="tabular">¥{{ fmt(activeBreak.ledgerAmount ?? activeBreak.expectedAmount) }}</b></div>
          <div class="kv-item"><span>回执金额</span><b class="tabular">¥{{ fmt(activeBreak.coreAmount ?? activeBreak.actualAmount) }}</b></div>
          <div class="kv-item"><span>差异金额</span><b class="tabular warn-text">¥{{ fmt(activeBreak.diffAmount ?? activeBreak.amount) }}</b></div>
          <div class="kv-item"><span>当前状态</span><b>{{ activeBreak.status || 'OPEN' }}</b></div>
          <div class="kv-item"><span>差异说明</span><b>{{ activeBreak.reason || activeBreak.remark || '—' }}</b></div>
        </div>

        <el-form label-position="top" class="drawer-form">
          <el-form-item label="核对意见 / 调账依据（提交运维复核）">
            <el-input v-model="reason" type="textarea" :rows="3" placeholder="填写核心回执核实结果与冲正/调账说明" />
          </el-form-item>
          <el-button
            type="primary"
            :loading="submitting"
            :disabled="activeBreak.status === 'RESOLVED'"
            @click="submitReconcile"
          >
            提交运维复核调账
          </el-button>
        </el-form>
      </div>
    </el-drawer>
  </div>
</template>

<script>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getReconBreaks, submitBreakReconcile } from '@/api/recon'

export default {
  name: 'ReconCenter',
  setup() {
    const loading = ref(false)
    const rows = ref([])
    const loadError = ref('')
    const statusFilter = ref('')
    const drawerVisible = ref(false)
    const activeBreak = ref(null)
    const reason = ref('')
    const submitting = ref(false)

    const fmt = (v) => Number(v || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
    const statusType = (s) => {
      if (s === 'RESOLVED') return 'success'
      if (s === 'PENDING_RECONCILE') return 'warning'
      return 'danger'
    }

    const openCount = computed(() => rows.value.filter((r) => !r.status || r.status === 'OPEN').length)
    const pendingCount = computed(() => rows.value.filter((r) => r.status === 'PENDING_RECONCILE').length)
    const resolvedCount = computed(() => rows.value.filter((r) => r.status === 'RESOLVED').length)

    const loadBreaks = async () => {
      loading.value = true
      loadError.value = ''
      try {
        const params = statusFilter.value ? { status: statusFilter.value } : undefined
        const res = await getReconBreaks(params)
        const data = res?.data
        rows.value = Array.isArray(data) ? data : (data?.records || data?.list || [])
      } catch (e) {
        rows.value = []
        loadError.value = '暂未读取到日终差错数据（接口返回空或尚未配置批次），已展示真实空态。'
      } finally {
        loading.value = false
      }
    }

    const openBreak = (row) => {
      activeBreak.value = row
      reason.value = ''
      drawerVisible.value = true
    }

    const submitReconcile = async () => {
      const id = activeBreak.value?.breakId ?? activeBreak.value?.id
      if (!id) return
      if (!reason.value.trim()) {
        ElMessage.warning('请填写核对意见或调账依据')
        return
      }
      submitting.value = true
      try {
        await submitBreakReconcile(id, { reason: reason.value.trim() })
        ElMessage.success('已提交运维复核调账申请')
        drawerVisible.value = false
        await loadBreaks()
      } catch (e) {
        ElMessage.error(e?.message || '提交失败，请稍后重试')
      } finally {
        submitting.value = false
      }
    }

    onMounted(loadBreaks)

    return {
      loading,
      rows,
      loadError,
      statusFilter,
      drawerVisible,
      activeBreak,
      reason,
      submitting,
      openCount,
      pendingCount,
      resolvedCount,
      fmt,
      statusType,
      loadBreaks,
      openBreak,
      submitReconcile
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
  flex-wrap: wrap;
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
  padding: 14px 18px 18px;
}

.panel__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}

.panel__head h3 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: var(--text, #0b1221);
}

.mono-cell {
  font-family: var(--font-mono, 'JetBrains Mono', ui-monospace, monospace);
  font-size: 12px;
}

.cell-sub {
  font-size: 11.5px;
  color: var(--muted, #5a6577);
}

.tabular {
  font-variant-numeric: tabular-nums;
}

.warn-text {
  color: var(--warn, #d97706);
}

.ok-text {
  color: var(--mitigation-solid, #0f766e);
}

.drawer-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.kv-list {
  display: flex;
  flex-direction: column;
  border: 1px solid var(--border, #e5e8ee);
  border-radius: 10px;
  overflow: hidden;
}

.kv-item {
  display: flex;
  justify-content: space-between;
  padding: 10px 14px;
  border-bottom: 1px solid var(--border, #e5e8ee);
  font-size: 13px;
  color: var(--text, #0b1221);
}

.kv-item:last-child {
  border-bottom: none;
}

.kv-item span {
  color: var(--muted, #5a6577);
}

@media (max-width: 960px) {
  .kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
