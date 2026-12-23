<template>
  <el-drawer :model-value="visible" title="额度详情" size="420px" @update:model-value="emit('update:visible', $event)">
    <div v-if="row" class="detail-container">
      <div class="detail-composite-wrap">
        <QuotaCompositeBar
          :total-quota="row.totalQuota"
          :nominal-limit="row.nominalLimit ?? row.exposureLimitAmt ?? row.totalQuota"
          :used-quota="row.usedQuota"
          :exposure-used="row.exposureUsed ?? row.exposureOccupied ?? row.usedQuota"
          :mitigant-deducted="row.mitigantDeducted"
          :frozen-quota="row.frozenQuota"
          :available-quota="row.availableExposure ?? row.availableQuota"
          show-legend
        />
      </div>
      <div class="detail-item"><span class="detail-label">额度ID</span><span class="detail-value">{{ row.quotaId }}</span></div>
      <div class="detail-item"><span class="detail-label">客户</span><span class="detail-value">{{ row.customerId }}</span></div>
      <div class="detail-item"><span class="detail-label">额度类型</span><span class="detail-value">{{ getTypeLabel(row.quotaType) }}</span></div>
      <div class="detail-item"><span class="detail-label">总额度</span><span class="detail-value">¥{{ formatCurrency(row.totalQuota) }}</span></div>
      <div class="detail-item"><span class="detail-label">已用额度</span><span class="detail-value">¥{{ formatCurrency(row.usedQuota) }}</span></div>
      <div class="detail-item"><span class="detail-label">名义占用</span><span class="detail-value num">¥{{ formatCurrency(row.nominalOccupied ?? row.usedQuota) }}</span></div>
      <div class="detail-item"><span class="detail-label">敞口占用</span><span class="detail-value num">¥{{ formatCurrency(row.exposureOccupied ?? row.exposureUsed ?? row.usedQuota) }}</span></div>
      <div class="detail-item"><span class="detail-label">冻结额度</span><span class="detail-value">¥{{ formatCurrency(row.frozenQuota) }}</span></div>
      <div class="detail-item"><span class="detail-label">可用额度</span><span class="detail-value">¥{{ formatCurrency(row.availableQuota) }}</span></div>
      <div class="detail-item"><span class="detail-label">额度层级</span><span class="detail-value">{{ getLevelLabel(row.quotaLevel) }}</span></div>
      <div class="detail-item"><span class="detail-label">父额度ID</span><span class="detail-value">{{ row.parentQuotaId || '无(顶层)' }}</span></div>
      <div class="detail-item"><span class="detail-label">状态</span><span class="detail-value">{{ getStatusLabel(row.quotaStatus) }}</span></div>
      <div class="detail-item detail-item--guarantee">
        <span class="detail-label">
          担保信息
          <el-tag size="small" type="info" effect="plain" class="caliber-inline-tag">备注，不抵扣</el-tag>
        </span>
        <span class="detail-value">{{ row.guaranteeInfo || '—' }}</span>
      </div>
      <div class="detail-item"><span class="detail-label">生效日期</span><span class="detail-value">{{ formatDateTime(row.effectiveDate) }}</span></div>
      <div class="detail-item"><span class="detail-label">到期日期</span><span class="detail-value">{{ formatDateTime(row.expireDate) }}</span></div>
      <div v-if="row.mitigantDeducted !== undefined && row.mitigantDeducted !== null" class="detail-item">
        <span class="detail-label">低风险缓释抵扣</span>
        <span class="detail-value num">¥{{ formatCurrency(row.mitigantDeducted) }}</span>
      </div>
      <div class="detail-item"><span class="detail-label">提款截止</span><span class="detail-value num">{{ formatTimelineDate(row.drawdownDeadline || row.withdrawalDeadline) }}</span></div>
      <div class="detail-item"><span class="detail-label">单笔最晚到期</span><span class="detail-value num">{{ formatTimelineDate(row.latestLoanMaturity || row.maxMaturityDate) }}</span></div>
      <div class="detail-item"><span class="detail-label">最晚结清</span><span class="detail-value num">{{ formatTimelineDate(row.latestSettlementDate || row.finalSettlementDate || row.expireDate) }}</span></div>
      <div v-if="lockBuckets.length" class="detail-item detail-item--locks">
        <span class="detail-label">锁桶来源</span>
        <div class="lock-bucket-list">
          <el-tag
            v-for="bucket in lockBuckets"
            :key="bucket"
            size="small"
            :type="getLockBucketTagType(bucket)"
            effect="light"
            class="lock-bucket-tag"
          >
            {{ getLockBucketLabel(bucket) }} ({{ bucket }})
          </el-tag>
        </div>
      </div>
    </div>
  </el-drawer>
</template>

<script setup>
import { computed } from 'vue'
import { formatDateTime } from '@/utils/export'
import QuotaCompositeBar from '@/components/QuotaCompositeBar.vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  row: { type: Object, default: null },
  getTypeLabel: { type: Function, required: true },
  getLevelLabel: { type: Function, required: true },
  getStatusLabel: { type: Function, required: true },
  getLockBucketLabel: { type: Function, default: (b) => b },
  getLockBucketTagType: { type: Function, default: () => 'info' }
})
const emit = defineEmits(['update:visible'])

const formatCurrency = (value) => Number(value || 0).toLocaleString('zh-CN', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2
})
const formatTimelineDate = (value) => {
  if (!value) return '—'
  const str = String(value)
  const matched = str.match(/^(\d{4}-\d{2}-\d{2})/)
  return matched ? matched[1] : str
}
const lockBuckets = computed(() => {
  const raw = props.row?.lockBuckets || props.row?.lockSources || props.row?.lockReasons || []
  if (Array.isArray(raw)) return raw.map(item => String(item || '').trim()).filter(Boolean)
  if (typeof raw === 'string') return raw.split(/[,，;\s]+/).map(item => item.trim()).filter(Boolean)
  return []
})
</script>

<style scoped>
.detail-composite-wrap {
  padding: 12px 14px;
  margin-bottom: 12px;
  border-radius: 10px;
  border: 1px solid var(--border, #E5E8EE);
  background: var(--bg, #F7F8FA);
}
.caliber-inline-tag { font-size: 10.5px; height: 18px; line-height: 16px; padding: 0 5px; margin-left: 4px; vertical-align: middle; }
.detail-item--guarantee { flex-direction: column; align-items: flex-start; gap: 6px; }
.detail-item--locks { flex-direction: column; align-items: flex-start; gap: 8px; }
.lock-bucket-list { display: flex; flex-wrap: wrap; gap: 4px; }
.lock-bucket-tag { font-size: 10.5px; height: 18px; line-height: 16px; padding: 0 6px; }
.detail-container .detail-item {
  display: flex;
  justify-content: space-between;
  padding: 10px 0;
  border-bottom: 1px solid var(--border, #E5E8EE);
}
.detail-label { color: var(--muted, #5A6577); }
.detail-value { color: var(--text, #0B1221); font-variant-numeric: tabular-nums; }
</style>
