<template>
  <div class="fusion-page">
    <div class="page-head">
      <div>
        <div class="page-head__title-row">
          <h2 class="page-head__title">额度生命周期</h2>
          <DemoOnlyBadge label="授信设立入口仅用于演示" title="UQMS 仅承接批复要素与占用管控，不产生真实授信" />
        </div>
        <p class="page-head__desc">
          围绕「分配与共享 / 额度变更 / 冻结与解冻 / 到期与退出」管理现有额度树、临时额度、预占状态机与到期清单。
        </p>
      </div>
      <div class="page-head__actions">
        <el-switch
          v-model="showDemoData"
          active-text="含演练"
          inactive-text="仅主账本"
          @change="applyFilter"
        />
        <el-button @click="loadAll" :loading="loading">
          <el-icon><Refresh /></el-icon>刷新
        </el-button>
        <el-button type="primary" @click="$router.push('/quota')">前往额度台账</el-button>
      </div>
    </div>

    <DemoOnlyBadge
      mode="banner"
      label="边界提示 · 仅用于演示"
      text="「授信设立」与「可新增授信」落单属于信贷审批系统职责，本页仅提供试算与生命周期状态联动展示，不写假授信账本；调剂、解冻等变更请通过运维复核提交。"
    />

    <!-- 双层限额与占用粒度 KPI -->
    <div class="kpi-grid">
      <div class="kpi-card">
        <span class="kpi-card__label">生效中额度</span>
        <span class="kpi-card__value tabular">{{ stats.activeCount }}<small>笔</small></span>
        <span class="kpi-card__sub">含集团/客户/产品层级</span>
      </div>
      <div class="kpi-card">
        <span class="kpi-card__label">冻结 / 锁定中</span>
        <span class="kpi-card__value tabular">{{ stats.frozenCount }}<small>笔</small></span>
        <span class="kpi-card__sub">冻结额 &gt; 0 或停用</span>
      </div>
      <div class="kpi-card">
        <span class="kpi-card__label">30天内临近到期</span>
        <span class="kpi-card__value tabular">{{ expiringRows.length }}<small>笔</small></span>
        <span class="kpi-card__sub">到期停新增、允许还款</span>
      </div>
      <div class="kpi-card">
        <span class="kpi-card__label">独享 / 共享分布</span>
        <span class="kpi-card__value tabular">{{ stats.preAllocCount }} / {{ stats.sharedCount }}</span>
        <span class="kpi-card__sub">预分配独享 / 共享上限</span>
      </div>
    </div>

    <div class="panel">
      <el-tabs v-model="activeTab" class="fusion-tabs">
        <!-- 1. 分配与共享 -->
        <el-tab-pane label="分配与共享" name="share">
          <div class="tab-toolbar">
            <span class="tab-hint">双层限额：客户限额 + 授信额度；独享分项可调剂，共享额度取总余额与分项余额较小值。</span>
            <el-button size="small" @click="$router.push('/query')">打开集团三层下钻</el-button>
          </div>
          <el-table :data="filteredQuotas" v-loading="loading" empty-text="暂无符合条件的额度记录" size="small">
            <el-table-column label="额度编号" width="100">
              <template #default="{ row }"><span class="mono-cell">#{{ row.quotaId }}</span></template>
            </el-table-column>
            <el-table-column label="客户 / 层级" min-width="180">
              <template #default="{ row }">
                <div class="cell-primary">{{ row.customerName || row.customerId }}</div>
                <div class="cell-sub">{{ levelLabel(row.quotaLevel) }} · {{ row.quotaType || 'CREDIT_LINE' }}</div>
              </template>
            </el-table-column>
            <el-table-column label="分配模式" width="110">
              <template #default="{ row }">
                <el-tag size="small" :type="row.allocationMode === 'PRE_ALLOCATED' ? 'warning' : 'success'" effect="plain">
                  {{ row.allocationMode === 'PRE_ALLOCATED' ? '独享(预分配)' : '共享上限' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="双层限额 / 占用构成" min-width="250">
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
            <el-table-column label="可用敞口" width="130" align="right">
              <template #default="{ row }"><span class="tabular mono-cell">¥{{ fmt(row.availableExposure ?? row.availableQuota) }}</span></template>
            </el-table-column>
            <el-table-column label="操作" width="120" align="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="openDrawer(row)">详情</el-button>
                <el-button link type="primary" size="small" @click="$router.push('/preflight')">试算</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 2. 额度变更（含临时额度 / 批复切换说明） -->
        <el-tab-pane label="额度变更与预占" name="change">
          <div class="tab-toolbar">
            <span class="tab-hint">临时额度增额与批复切换须经 Maker-Checker 运维复核；预占流水可在此按单号核查。</span>
            <div class="inline-search">
              <el-input
                v-model="reservationNo"
                placeholder="输入预占流水号查询状态"
                size="small"
                clearable
                style="width: 240px"
                @keyup.enter="queryReservation"
              />
              <el-button size="small" type="primary" :loading="resLoading" @click="queryReservation">查询预占</el-button>
            </div>
          </div>

          <div v-if="reservationResult" class="res-box">
            <div class="res-box__head">
              <span class="mono-cell">预占号：{{ reservationResult.reservationNo || reservationNo }}</span>
              <el-tag size="small" effect="plain">{{ reservationResult.status || 'UNKNOWN' }}</el-tag>
            </div>
            <div class="res-box__grid">
              <div><small>额度编号</small><div class="mono-cell">{{ reservationResult.quotaId ?? '—' }}</div></div>
              <div><small>预占金额</small><div class="tabular">¥{{ fmt(reservationResult.amount || reservationResult.reservedAmt) }}</div></div>
              <div><small>业务引用号</small><div class="mono-cell">{{ reservationResult.businessRefNo || '—' }}</div></div>
              <div><small>到期时间</small><div class="mono-cell">{{ reservationResult.expireAt || reservationResult.expireTime || '—' }}</div></div>
            </div>
          </div>

          <el-alert
            v-if="resError"
            type="info"
            :title="resError"
            show-icon
            closable
            style="margin-bottom: 12px"
            @close="resError = ''"
          />

          <div class="action-cards-row">
            <div class="mini-action-card">
              <div class="mini-action-card__head">
                <strong>授信设立 / 新增落单</strong>
                <DemoOnlyBadge />
              </div>
              <p>授信批复设立由授信审批系统完成，UQMS 仅承接批复要素；点击可体验事前试算。</p>
              <el-button size="small" @click="$router.push('/preflight')">去事前试算（不落授信）</el-button>
            </div>
            <div class="mini-action-card">
              <div class="mini-action-card__head">
                <strong>临时额度 / 批复版本切换</strong>
                <el-tag size="small" type="success" effect="plain">运维复核</el-tag>
              </div>
              <p>增额走双人复核（Maker-Checker），切换旧批复自动置 RUNOFF（只许还款、禁新预占）。</p>
              <el-button size="small" type="primary" plain @click="$router.push('/approval')">前往运维复核</el-button>
            </div>
          </div>
        </el-tab-pane>

        <!-- 3. 冻结与解冻 -->
        <el-tab-pane label="冻结与解冻" name="freeze">
          <div class="tab-toolbar">
            <span class="tab-hint">实时展示冻结额大于 0 或非 ACTIVE 状态的额度，支持经办快速冻结/解冻（受角色权限控制）。</span>
          </div>
          <el-table :data="frozenOrLockedRows" v-loading="loading" empty-text="当前无冻结或停用额度" size="small">
            <el-table-column label="额度编号" width="100">
              <template #default="{ row }"><span class="mono-cell">#{{ row.quotaId }}</span></template>
            </el-table-column>
            <el-table-column label="客户" min-width="170">
              <template #default="{ row }">{{ row.customerName || row.customerId }}</template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag size="small" :type="row.quotaStatus === 'ACTIVE' ? 'warning' : 'danger'" effect="plain">
                  {{ row.quotaStatus }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="总额度" width="130" align="right">
              <template #default="{ row }"><span class="tabular">¥{{ fmt(row.totalQuota) }}</span></template>
            </el-table-column>
            <el-table-column label="冻结金额" width="130" align="right">
              <template #default="{ row }"><span class="tabular warn-text">¥{{ fmt(row.frozenQuota) }}</span></template>
            </el-table-column>
            <el-table-column label="可用金额" width="130" align="right">
              <template #default="{ row }"><span class="tabular">¥{{ fmt(row.availableExposure ?? row.availableQuota) }}</span></template>
            </el-table-column>
            <el-table-column label="操作" width="140" align="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="openDrawer(row)">详情</el-button>
                <el-button v-if="canMutateQuota" link type="primary" size="small" @click="$router.push('/quota')">去台账处置</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- 4. 到期与退出 -->
        <el-tab-pane label="到期与退出" name="expiry">
          <div class="tab-toolbar">
            <span class="tab-hint">接口：<code>/api/v1/quotas/expiring</code>；到期额度自动停止新增用信，存量仅允许还款释放。</span>
            <el-select v-model="expiringDays" size="small" style="width: 130px" @change="loadExpiring">
              <el-option :value="15" label="15 天内到期" />
              <el-option :value="30" label="30 天内到期" />
              <el-option :value="90" label="90 天内到期" />
            </el-select>
          </div>
          <el-alert
            v-if="expiringError"
            type="info"
            :title="expiringError"
            show-icon
            closable
            style="margin-bottom: 12px"
            @close="expiringError = ''"
          />
          <el-table :data="expiringRows" v-loading="expiringLoading" empty-text="当前窗口内无临近到期额度" size="small">
            <el-table-column label="额度编号" width="100">
              <template #default="{ row }"><span class="mono-cell">#{{ row.quotaId }}</span></template>
            </el-table-column>
            <el-table-column label="客户" min-width="170">
              <template #default="{ row }">{{ row.customerName || row.customerId }}</template>
            </el-table-column>
            <el-table-column label="到期日" width="160">
              <template #default="{ row }"><span class="mono-cell">{{ row.expireDate || row.latestSettlementDate || '—' }}</span></template>
            </el-table-column>
            <el-table-column label="已用 / 总额" min-width="170" align="right">
              <template #default="{ row }"><span class="tabular">¥{{ fmt(row.usedQuota) }} / ¥{{ fmt(row.totalQuota) }}</span></template>
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="{ row }">
                <el-tag size="small" type="warning" effect="plain">{{ row.quotaStatus || 'EXPIRING' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="100" align="right">
              <template #default="{ row }">
                <el-button link type="primary" size="small" @click="openDrawer(row)">查看</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </div>

    <el-drawer v-model="drawerVisible" title="额度生命周期详情" size="420px">
      <div v-if="activeRow" class="drawer-body">
        <QuotaCompositeBar
          :total-quota="activeRow.totalQuota"
          :nominal-limit="activeRow.nominalLimit ?? activeRow.exposureLimitAmt ?? activeRow.totalQuota"
          :used-quota="activeRow.usedQuota"
          :exposure-used="activeRow.exposureUsed ?? activeRow.exposureOccupied ?? activeRow.usedQuota"
          :mitigant-deducted="activeRow.mitigantDeducted"
          :frozen-quota="activeRow.frozenQuota"
          :available-quota="activeRow.availableExposure ?? activeRow.availableQuota"
          show-legend
        />
        <div class="kv-list">
          <div class="kv-item"><span>额度编号</span><b class="mono-cell">#{{ activeRow.quotaId }}</b></div>
          <div class="kv-item"><span>客户编号</span><b class="mono-cell">{{ activeRow.customerId }}</b></div>
          <div class="kv-item"><span>额度层级</span><b>{{ levelLabel(activeRow.quotaLevel) }}</b></div>
          <div class="kv-item"><span>分配模式</span><b>{{ activeRow.allocationMode === 'PRE_ALLOCATED' ? '独享（预分配）' : '共享上限' }}</b></div>
          <div class="kv-item"><span>状态</span><b>{{ activeRow.quotaStatus || '—' }}</b></div>
          <div class="kv-item"><span>名义总额</span><b class="tabular">¥{{ fmt(activeRow.totalQuota) }}</b></div>
          <div class="kv-item"><span>已用额度</span><b class="tabular">¥{{ fmt(activeRow.usedQuota) }}</b></div>
          <div class="kv-item"><span>冻结金额</span><b class="tabular">¥{{ fmt(activeRow.frozenQuota) }}</b></div>
          <div class="kv-item"><span>到期日</span><b class="mono-cell">{{ activeRow.expireDate || '—' }}</b></div>
        </div>
        <DemoOnlyBadge
          mode="banner"
          label="仅用于演示"
          text="如需新增授信或办理业务审批，请在信贷审批系统完成；本系统仅支持占用管控与运维复核。"
        />
      </div>
    </el-drawer>
  </div>
</template>

<script>
import { ref, computed, onMounted } from 'vue'
import { getQuotaList } from '@/api/quota'
import { getExpiringQuotas, getReservation } from '@/api/lifecycle'
import QuotaCompositeBar from '@/components/QuotaCompositeBar.vue'
import DemoOnlyBadge from '@/components/DemoOnlyBadge.vue'
import { canMutateQuota } from '@/utils/roleView'

const LEVEL_MAP = {
  GROUP: '集团额度',
  CUSTOMER: '客户额度',
  PRODUCT: '产品额度',
  SUB_QUOTA: '子额度',
  SINGLE: '单笔额度'
}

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
  name: 'LifecycleCenter',
  components: { QuotaCompositeBar, DemoOnlyBadge },
  setup() {
    const activeTab = ref('share')
    const showDemoData = ref(false)
    const loading = ref(false)
    const allQuotas = ref([])
    const expiringDays = ref(30)
    const expiringLoading = ref(false)
    const expiringRows = ref([])
    const expiringError = ref('')
    const reservationNo = ref('')
    const resLoading = ref(false)
    const reservationResult = ref(null)
    const resError = ref('')
    const drawerVisible = ref(false)
    const activeRow = ref(null)

    const fmt = (v) => Number(v || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
    const levelLabel = (lvl) => LEVEL_MAP[lvl] || lvl || '额度'

    const filteredQuotas = computed(() =>
      showDemoData.value ? allQuotas.value : allQuotas.value.filter((r) => !isDemoRow(r))
    )

    const frozenOrLockedRows = computed(() =>
      filteredQuotas.value.filter((r) => Number(r.frozenQuota || 0) > 0 || (r.quotaStatus && r.quotaStatus !== 'ACTIVE'))
    )

    const stats = computed(() => {
      const rows = filteredQuotas.value
      return {
        activeCount: rows.filter((r) => r.quotaStatus === 'ACTIVE').length,
        frozenCount: frozenOrLockedRows.value.length,
        preAllocCount: rows.filter((r) => r.allocationMode === 'PRE_ALLOCATED').length,
        sharedCount: rows.filter((r) => r.allocationMode !== 'PRE_ALLOCATED').length
      }
    })

    const loadQuotas = async () => {
      loading.value = true
      try {
        const res = await getQuotaList({ page: 1, size: 500 })
        const data = res?.data
        allQuotas.value = Array.isArray(data) ? data : (data?.records || data?.list || [])
      } catch (e) {
        allQuotas.value = []
      } finally {
        loading.value = false
      }
    }

    const loadExpiring = async () => {
      expiringLoading.value = true
      expiringError.value = ''
      try {
        const res = await getExpiringQuotas({ days: expiringDays.value })
        const data = res?.data
        const list = Array.isArray(data) ? data : (data?.records || data?.list || [])
        expiringRows.value = showDemoData.value ? list : list.filter((r) => !isDemoRow(r))
      } catch (e) {
        expiringRows.value = []
        expiringError.value = '暂未获取到到期清单数据（接口未就绪或当前无记录），已显示真实空态。'
      } finally {
        expiringLoading.value = false
      }
    }

    const queryReservation = async () => {
      const no = reservationNo.value.trim()
      if (!no) return
      resLoading.value = true
      resError.value = ''
      reservationResult.value = null
      try {
        const res = await getReservation(no)
        reservationResult.value = res?.data || null
        if (!reservationResult.value) resError.value = `未查到预占流水 ${no}。`
      } catch (e) {
        resError.value = `未查到预占流水 ${no} 或预占服务暂不可用。`
      } finally {
        resLoading.value = false
      }
    }

    const loadAll = async () => {
      await Promise.all([loadQuotas(), loadExpiring()])
    }

    const applyFilter = () => {
      loadExpiring()
    }

    const openDrawer = (row) => {
      activeRow.value = row
      drawerVisible.value = true
    }

    onMounted(loadAll)

    return {
      activeTab,
      showDemoData,
      loading,
      filteredQuotas,
      frozenOrLockedRows,
      expiringDays,
      expiringLoading,
      expiringRows,
      expiringError,
      reservationNo,
      resLoading,
      reservationResult,
      resError,
      drawerVisible,
      activeRow,
      stats,
      canMutateQuota,
      fmt,
      levelLabel,
      loadAll,
      loadExpiring,
      queryReservation,
      applyFilter,
      openDrawer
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
  font-weight: 500;
}

.kpi-card__value {
  font-size: 24px;
  font-weight: 700;
  color: var(--text, #0b1221);
  line-height: 1.2;
}

.kpi-card__value small {
  font-size: 12px;
  font-weight: 500;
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

.tab-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}

.tab-hint {
  font-size: 12.5px;
  color: var(--muted, #5a6577);
}

.inline-search {
  display: flex;
  align-items: center;
  gap: 8px;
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
  font-weight: 600;
}

.res-box {
  background: var(--surface-sunken, #f8fafc);
  border: 1px solid var(--border, #e5e8ee);
  border-radius: 10px;
  padding: 14px;
  margin-bottom: 14px;
}

.res-box__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
  color: var(--text, #0b1221);
}

.res-box__grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.res-box__grid small {
  color: var(--muted, #5a6577);
  font-size: 11.5px;
}

.action-cards-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}

.mini-action-card {
  background: var(--surface-sunken, #f8fafc);
  border: 1px solid var(--border, #e5e8ee);
  border-radius: 10px;
  padding: 16px;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 10px;
}

.mini-action-card__head {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: var(--text, #0b1221);
}

.mini-action-card p {
  margin: 0;
  font-size: 12.5px;
  color: var(--muted, #5a6577);
  line-height: 1.55;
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
  .kpi-grid,
  .res-box__grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .action-cards-row {
    grid-template-columns: 1fr;
  }
}
</style>
