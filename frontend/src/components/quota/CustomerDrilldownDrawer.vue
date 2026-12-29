<template>
  <el-drawer v-model="visible" title="客户授信全景下钻" size="min(94vw, 1000px)">
    <div v-loading="loading" style="min-height: 160px">
      <el-alert
        v-if="error"
        type="error"
        :title="error"
        show-icon
        :closable="false"
        style="margin-bottom: 12px"
      >
        <template #default>
          <el-button link type="primary" size="small" @click="load(activeCustomerId, activeFromGroup)">重试</el-button>
        </template>
      </el-alert>

      <template v-else-if="data">
        <div class="drill-breadcrumb" v-if="activeFromGroup || (data.parentGroups && data.parentGroups.length)">
          <span class="chain-label">路径：</span>
          <el-button
            v-if="activeFromGroup"
            link
            type="primary"
            size="small"
            @click="load(activeFromGroup.groupId, null)"
          >
            ← 返回 {{ activeFromGroup.groupName || activeFromGroup.groupId }}
          </el-button>
          <span v-if="activeFromGroup" class="crumb-sep">/</span>
          <span class="crumb-curr">{{ profile.customerName }} ({{ profile.customerId }})</span>
        </div>

        <el-descriptions :column="2" border size="small" style="margin-bottom: 14px">
          <el-descriptions-item label="客户编号">{{ profile.customerId || '—' }}</el-descriptions-item>
          <el-descriptions-item label="客户名称">{{ profile.customerName || '—' }}</el-descriptions-item>
          <el-descriptions-item label="客户类型">{{ profile.customerType || '—' }}</el-descriptions-item>
          <el-descriptions-item label="客户等级">{{ profile.customerLevel || '—' }}</el-descriptions-item>
          <el-descriptions-item label="所属行业" :span="2">{{ profile.industryType || '—' }}</el-descriptions-item>
        </el-descriptions>

        <div v-if="data.parentGroups && data.parentGroups.length" class="parent-group-bar">
          <span class="chain-label">所属集团：</span>
          <el-tag
            v-for="pg in data.parentGroups"
            :key="pg.groupId"
            size="small"
            style="margin-right: 6px; cursor: pointer"
            @click="load(pg.groupId, null)"
          >
            {{ pg.groupName || pg.groupId }}
            <template v-if="pg.relationshipType"> · {{ pg.relationshipType }}</template>
            <template v-if="pg.controlRatio != null"> ({{ pg.controlRatio }}%)</template>
          </el-tag>
        </div>

        <h4 class="section-title">授信批复 ({{ (data.approvals || []).length }})</h4>
        <el-table :data="data.approvals || []" size="small" border empty-text="该客户暂无批复记录" style="margin-bottom: 16px">
          <el-table-column prop="applicationId" label="批复/申请编号" min-width="140" show-overflow-tooltip />
          <el-table-column prop="applicationType" label="类型" width="105" />
          <el-table-column label="批复金额" width="156" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.applicationAmount) }}</span></template>
          </el-table-column>
          <el-table-column prop="approveResult" label="审批结论" width="90" />
          <el-table-column prop="status" label="状态" width="90" />
        </el-table>

        <h4 class="section-title">名下额度层级树 ({{ quotaCount }})</h4>
        <QuotaSubtotals label="客户对账" :rows="[{ label: '客户贡献', summary: data.quotaSummary }]" />
        <el-table
          :data="quotaTree"
          row-key="quotaId"
          :tree-props="{ children: 'children' }"
          default-expand-all
          size="small"
          border
          empty-text="该客户暂无关联额度记录"
          style="margin-bottom: 16px"
        >
          <el-table-column prop="quotaId" label="ID" width="80" />
          <el-table-column prop="quotaLevel" label="层级" width="80">
            <template #default="{ row }"><QuotaTreeBadge kind="level" :label="row.quotaLevel" /></template>
          </el-table-column>
          <el-table-column prop="quotaType" label="产品/类型" min-width="125" show-overflow-tooltip />
          <el-table-column label="总额度" width="156" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.totalQuota) }}</span></template>
          </el-table-column>
          <el-table-column label="已用" width="156" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.usedQuota) }}</span></template>
          </el-table-column>
          <el-table-column label="汇总口径" width="146">
            <template #default="{ row }">{{ contributionLabel(row) }}</template>
          </el-table-column>
          <el-table-column label="冻结占用" width="156" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.frozenQuota) }}</span></template>
          </el-table-column>
          <el-table-column label="可用" width="156" align="right">
            <template #default="{ row }"><span class="num avail">¥{{ fmt(row.availableQuota) }}</span></template>
          </el-table-column>
          <el-table-column label="占用率" width="75" align="right">
            <template #default="{ row }">
              <span class="num" :class="{ 'over-limit': row.overLimit }">{{ fmtRate(row.usageRate) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="quotaStatus" label="状态" width="90">
            <template #default="{ row }"><QuotaTreeBadge kind="status" :status="row.quotaStatus" /></template>
          </el-table-column>
        </el-table>

        <div class="section-head">
          <h4 class="section-title">近期用信流水 ({{ usages.length }})</h4>
          <el-button link type="primary" size="small" @click="emit('jump-to-usage', profile.customerId)">
            在流水中筛选全部 →
          </el-button>
        </div>
        <el-table :data="usages" size="small" border empty-text="该客户暂无近期用信流水">
          <el-table-column prop="transactionType" label="类型" width="115" />
          <el-table-column label="金额" width="156" align="right">
            <template #default="{ row }"><span class="num">¥{{ fmt(row.transactionAmount) }}</span></template>
          </el-table-column>
          <el-table-column prop="businessRefNo" label="业务参考号" min-width="140" show-overflow-tooltip />
          <el-table-column prop="businessSystem" label="来源系统" width="100" />
          <el-table-column label="交易时间" width="150">
            <template #default="{ row }">{{ formatDateTime(row.transactionTime) }}</template>
          </el-table-column>
        </el-table>
      </template>
    </div>
  </el-drawer>
</template>

<script setup>
import QuotaSubtotals from '@/components/quota/QuotaSubtotals.vue'
import { contributionLabel, amountText } from '@/utils/ledgerView'
import { ref, computed, watch } from 'vue'
import { getCustomerDrilldown } from '@/api/view'
import { formatDateTime } from '@/utils/export'
import QuotaTreeBadge from './QuotaTreeBadge.vue'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  customerId: { type: String, default: '' },
  fromGroup: { type: Object, default: null },
  nonce: { type: Number, default: 0 }
})
const emit = defineEmits(['update:modelValue', 'jump-to-usage'])

const visible = computed({
  get: () => props.modelValue,
  set: (v) => emit('update:modelValue', v)
})

const loading = ref(false)
const error = ref('')
const data = ref(null)
const activeCustomerId = ref('')
const activeFromGroup = ref(null)

const fmt = amountText
const fmtRate = (val) => val == null ? '—' : `${Number(val).toFixed(2)}%`

const profile = computed(() => {
  const d = data.value || {}
  const nested = d.customer || {}
  return {
    customerId: d.customerId || nested.customerId || activeCustomerId.value,
    customerName: d.customerName || nested.customerName || '—',
    customerType: d.customerType || nested.customerType || '—',
    customerLevel: d.customerLevel || nested.customerLevel || '—',
    industryType: d.industryType || nested.industryType || '—'
  }
})
const quotaTree = computed(() => {
  const d = data.value || {}
  return d.quotaTree || d.quotas || []
})
const countTreeNodes = (nodes) => {
  if (!Array.isArray(nodes)) return 0
  return nodes.reduce((sum, n) => sum + 1 + countTreeNodes(n.children), 0)
}
const quotaCount = computed(() => countTreeNodes(quotaTree.value))
const usages = computed(() => {
  const d = data.value || {}
  return d.usages || d.usageDetails || []
})

const load = async (customerId, fromGroup = null) => {
  if (!customerId) return
  activeCustomerId.value = customerId
  activeFromGroup.value = fromGroup
  loading.value = true
  error.value = ''
  data.value = null
  try {
    const res = await getCustomerDrilldown(customerId, { includeDemo: true })
    data.value = res.data || res
  } catch (e) {
    error.value = e?.response?.data?.message || e?.message || `加载客户 ${customerId} 下钻数据失败`
  } finally {
    loading.value = false
  }
}

watch(() => props.nonce, () => {
  if (props.modelValue && props.customerId) load(props.customerId, props.fromGroup)
})
</script>

<style scoped>
.ancestor-chain,
.parent-group-bar,
.drill-breadcrumb {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-bottom: 10px;
  padding: 8px 12px;
  background: var(--surface-sunken);
  border: 1px solid var(--border);
  border-radius: var(--ld-radius-sm);
}
.chain-label { font-size: 13px; color: var(--muted, #475569); }
.crumb-sep { color: var(--muted, #64748b); }
.crumb-curr { font-size: 13px; font-weight: 600; color: var(--text, #0f172a); }
.section-title { margin: 14px 0 8px; font-size: 15px; color: var(--text, #1e293b); }
.section-head { display: flex; justify-content: space-between; align-items: center; margin: 14px 0 8px; }
.section-head .section-title { margin: 0; }
.avail { color: var(--mitigation-solid, #0F766E); font-weight: 600; }
.over-limit { color: var(--danger, #dc2626); font-weight: 600; }
.num { font-variant-numeric: tabular-nums; }
</style>
