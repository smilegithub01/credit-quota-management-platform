<template>
  <div class="usage-query-tab">
    <el-form :model="usageFilter" inline label-width="76px" style="margin-bottom: 12px">
      <el-form-item label="客户编号">
        <el-input v-model="usageFilter.customerId" placeholder="客户编号" clearable style="width: 140px" />
      </el-form-item>
      <el-form-item label="额度ID">
        <el-input-number v-model="usageFilter.quotaId" :min="1" :controls="false" placeholder="额度ID" style="width: 110px" />
      </el-form-item>
      <el-form-item label="交易类型">
        <el-select v-model="usageFilter.transactionType" placeholder="全部" clearable style="width: 135px">
          <el-option label="占用 OCCUPY" value="OCCUPY" />
          <el-option label="释放 RELEASE" value="RELEASE" />
          <el-option label="预占 PRE_OCCUPY" value="PRE_OCCUPY" />
          <el-option label="取消预占" value="CANCEL_PRE_OCCUPY" />
          <el-option label="冻结 FREEZE" value="FREEZE" />
          <el-option label="解冻 UNFREEZE" value="UNFREEZE" />
          <el-option label="调整 ADJUST" value="ADJUST" />
          <el-option label="停用 DISABLE" value="DISABLE" />
          <el-option label="启用 ENABLE" value="ENABLE" />
        </el-select>
      </el-form-item>
      <el-form-item label="来源系统">
        <el-select v-model="usageFilter.businessSystem" placeholder="全部" clearable style="width: 135px">
          <el-option label="信贷核心 LOAN_SYS" value="LOAN_SYS" />
          <el-option label="贸易系统 TRADE_SYS" value="TRADE_SYS" />
          <el-option label="票据系统 BILL_SYS" value="BILL_SYS" />
          <el-option label="手工管理 MANUAL" value="MANUAL" />
        </el-select>
      </el-form-item>
      <el-form-item label="关键字">
        <el-input v-model="usageFilter.keyword" placeholder="流水号 / 备注" clearable style="width: 150px" />
      </el-form-item>
      <el-form-item>
        <el-button type="primary" @click="searchUsage">查询</el-button>
        <el-button @click="resetUsage">重置</el-button>
        <el-button @click="exportUsage">导出CSV</el-button>
        <DemoOnlyBadge label="仅用于演示" title="导出当前筛选流水用于演示核对" style="margin-left: 8px" />
      </el-form-item>
    </el-form>

    <el-table :data="usageList" v-loading="usageLoading" stripe empty-text="暂无符合条件的用信流水">
      <el-table-column prop="detailId" label="流水ID" width="90" />
      <el-table-column prop="quotaId" label="额度ID" width="90" />
      <el-table-column prop="customerId" label="客户编号" width="120" />
      <el-table-column prop="transactionType" label="交易类型" width="140" />
      <el-table-column label="交易金额" width="130" align="right">
        <template #default="{ row }"><span class="num">¥{{ fmt(row.transactionAmount) }}</span></template>
      </el-table-column>
      <el-table-column label="交易后余额" width="135" align="right">
        <template #default="{ row }"><span class="num">¥{{ fmt(row.afterBalance) }}</span></template>
      </el-table-column>
      <el-table-column prop="businessSystem" label="来源系统" width="120" />
      <el-table-column prop="businessRefNo" label="业务参考号" min-width="150" show-overflow-tooltip />
      <el-table-column prop="remark" label="备注" min-width="180" show-overflow-tooltip />
      <el-table-column label="交易时间" width="165">
        <template #default="{ row }">{{ formatDateTime(row.transactionTime) }}</template>
      </el-table-column>
    </el-table>

    <div v-show="!usageLoading" class="pagination-area">
      <el-pagination
        v-model:current-page="usagePage.pageNum"
        v-model:page-size="usagePage.pageSize"
        :page-sizes="[10, 20, 50, 100]"
        :total="usagePage.total"
        layout="total, sizes, prev, pager, next"
        @size-change="loadUsage"
        @current-change="loadUsage"
      />
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, watch } from 'vue'
import { getUsageDetails } from '@/api/view'
import { exportCsv, formatDateTime } from '@/utils/export'
import DemoOnlyBadge from '@/components/DemoOnlyBadge.vue'

const props = defineProps({ active: { type: Boolean, default: false } })

const usageFilter = reactive({
  customerId: '',
  quotaId: null,
  transactionType: '',
  businessSystem: '',
  keyword: ''
})
const usageList = ref([])
const usageLoading = ref(false)
const usagePage = reactive({ pageNum: 1, pageSize: 20, total: 0 })

const fmt = (val) => Number(val || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

const loadUsage = async () => {
  usageLoading.value = true
  try {
    const res = await getUsageDetails({
      customerId: usageFilter.customerId || undefined,
      quotaId: usageFilter.quotaId || undefined,
      transactionType: usageFilter.transactionType || undefined,
      businessSystem: usageFilter.businessSystem || undefined,
      keyword: usageFilter.keyword || undefined,
      pageNum: usagePage.pageNum,
      pageSize: usagePage.pageSize
    })
    const payload = res.data || res || {}
    usageList.value = payload.list || []
    usagePage.total = payload.total || 0
  } catch (e) {
    usageList.value = []
    usagePage.total = 0
  } finally {
    usageLoading.value = false
  }
}

const searchUsage = () => {
  usagePage.pageNum = 1
  loadUsage()
}

const resetUsage = () => {
  usageFilter.customerId = ''
  usageFilter.quotaId = null
  usageFilter.transactionType = ''
  usageFilter.businessSystem = ''
  usageFilter.keyword = ''
  searchUsage()
}

const exportUsage = () => {
  exportCsv('业务用信流水明细', usageList.value, [
    { key: 'detailId', label: '流水ID' },
    { key: 'quotaId', label: '额度ID' },
    { key: 'customerId', label: '客户编号' },
    { key: 'transactionType', label: '交易类型' },
    { key: 'transactionAmount', label: '交易金额' },
    { key: 'afterBalance', label: '交易后余额' },
    { key: 'businessSystem', label: '来源系统' },
    { key: 'businessRefNo', label: '业务参考号' },
    { key: 'remark', label: '备注' }
  ])
}

const filterByCustomer = (customerId) => {
  usageFilter.customerId = customerId || ''
  usageFilter.quotaId = null
  searchUsage()
}

watch(() => props.active, (on) => {
  if (on && !usageList.value.length) loadUsage()
}, { immediate: true })

defineExpose({ reload: loadUsage, filterByCustomer })
</script>

<style scoped>
.num { font-variant-numeric: tabular-nums; }
.pagination-area { margin-top: 14px; display: flex; justify-content: flex-end; }
</style>
