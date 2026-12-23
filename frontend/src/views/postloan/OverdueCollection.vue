<template>
  <div class="postloan-page">
    <div class="page-head">
      <div>
        <h2 class="page-head__title">逾期催收</h2>
        <p class="page-head__desc">逾期台账与催收进展跟踪，逾期超 90 天自动触发风险预警</p>
      </div>
      <div class="page-head__actions">
        <el-button @click="loadSummary"><el-icon><Refresh /></el-icon>刷新</el-button>
        <el-button @click="handleExport"><el-icon><Download /></el-icon>导出</el-button>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon>登记逾期</el-button>
      </div>
    </div>

    <StatCards :items="statItems" />

    <div class="search-area">
      <el-form :model="searchForm" inline label-width="90px" @submit.prevent>
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="客户编号">
              <el-input v-model="searchForm.customerId" placeholder="请输入客户编号" clearable @keyup.enter="handleSearch" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="催收状态">
              <el-select v-model="searchForm.collectionStatus" placeholder="全部" clearable>
                <el-option v-for="item in collectionStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="记录状态">
              <el-select v-model="searchForm.status" placeholder="全部" clearable>
                <el-option label="未结清" value="OPEN" />
                <el-option label="已结清" value="CLOSED" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="关键字">
              <el-input v-model="searchForm.keyword" placeholder="借据号/客户名称" clearable @keyup.enter="handleSearch" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item>
              <el-button type="primary" @click="handleSearch"><el-icon><Search /></el-icon>搜索</el-button>
              <el-button @click="handleReset"><el-icon><RefreshLeft /></el-icon>重置</el-button>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
    </div>

    <div class="table-area">
      <el-table :data="list" v-loading="loading" stripe style="width: 100%" empty-text="暂无逾期记录">
        <el-table-column label="客户" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="cell-strong">{{ row.customerName || row.customerId }}</div>
            <small class="cell-sub">{{ row.loanNo || '无借据号' }}</small>
          </template>
        </el-table-column>
        <el-table-column label="逾期本金" width="130" align="right">
          <template #default="{ row }">{{ formatMoney(row.overduePrincipal) }}</template>
        </el-table-column>
        <el-table-column label="欠息" width="110" align="right">
          <template #default="{ row }">{{ formatMoney(row.overdueInterest) }}</template>
        </el-table-column>
        <el-table-column label="已收回" width="110" align="right">
          <template #default="{ row }">{{ formatMoney(row.recoveredAmount) }}</template>
        </el-table-column>
        <el-table-column label="敞口" width="130" align="right">
          <template #default="{ row }">
            <b class="exposure">{{ formatMoney(outstanding(row)) }}</b>
          </template>
        </el-table-column>
        <el-table-column label="逾期天数" width="100" align="right">
          <template #default="{ row }">
            <span :class="daysClass(row.overdueDays)">{{ row.overdueDays ?? 0 }}</span>
          </template>
        </el-table-column>
        <el-table-column label="逾期起始日" width="120">
          <template #default="{ row }">{{ formatDate(row.overdueStartDate) }}</template>
        </el-table-column>
        <el-table-column label="催收状态" width="110">
          <template #default="{ row }">
            <el-tag size="small" :type="collectionTagType(row.collectionStatus)" effect="light">
              {{ collectionStatusLabel(row.collectionStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="最近催收" width="150">
          <template #default="{ row }">
            <div v-if="row.lastCollectionTime" class="cell-sub">{{ formatDateTime(row.lastCollectionTime) }}</div>
            <div v-if="row.collector" class="cell-sub">催收人：{{ row.collector }}</div>
            <span v-if="!row.lastCollectionTime" class="cell-sub">暂无催收</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'CLOSED' ? 'success' : 'danger'" effect="light">
              {{ row.status === 'CLOSED' ? '已结清' : '未结清' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" :disabled="row.status === 'CLOSED'" @click="openCollect(row)">催收</el-button>
            <el-button size="small" @click="openHistory(row)">催收记录</el-button>
            <el-button size="small" @click="openEdit(row)">编辑</el-button>
            <el-button size="small" type="danger" link @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-area">
        <el-pagination
          v-model:current-page="pagination.page"
          v-model:page-size="pagination.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="pagination.total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="loadList"
        />
      </div>
    </div>

    <!-- 登记/编辑逾期 -->
    <el-dialog v-model="dialogVisible" :title="form.overdueId ? '编辑逾期记录' : '登记逾期'" width="660px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12">
            <el-form-item label="所属客户" prop="customerId">
              <el-select v-model="form.customerId" filterable placeholder="请选择客户" style="width: 100%">
                <el-option v-for="c in customers" :key="c.customerId" :label="`${c.customerName}（${c.customerId}）`" :value="c.customerId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="借据号">
              <el-input v-model="form.loanNo" placeholder="贷款借据号" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="逾期本金" prop="overduePrincipal">
              <el-input-number v-model="form.overduePrincipal" :min="0" :precision="2" :step="10000" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="逾期利息">
              <el-input-number v-model="form.overdueInterest" :min="0" :precision="2" :step="1000" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="已收回金额">
              <el-input-number v-model="form.recoveredAmount" :min="0" :precision="2" :step="1000" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="逾期起始日" prop="overdueStartDate">
              <el-date-picker v-model="form.overdueStartDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <template v-if="form.overdueId">
            <el-col :xs="24" :sm="12">
              <el-form-item label="催收状态">
                <el-select v-model="form.collectionStatus" style="width: 100%">
                  <el-option v-for="item in collectionStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12">
              <el-form-item label="记录状态">
                <el-select v-model="form.status" style="width: 100%">
                  <el-option label="未结清" value="OPEN" />
                  <el-option label="已结清" value="CLOSED" />
                </el-select>
              </el-form-item>
            </el-col>
          </template>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleSubmit">确定</el-button>
      </template>
    </el-dialog>

    <!-- 新增催收 -->
    <el-dialog v-model="collectVisible" title="新增催收记录" width="620px" destroy-on-close>
      <el-alert
        v-if="collectTarget"
        :title="`${collectTarget.customerName || collectTarget.customerId} · 逾期 ${collectTarget.overdueDays ?? 0} 天 · 敞口 ${formatMoney(outstanding(collectTarget))} 元`"
        type="warning"
        :closable="false"
        show-icon
        style="margin-bottom: 16px"
      />
      <el-form ref="collectFormRef" :model="collectForm" :rules="collectRules" label-width="100px">
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12">
            <el-form-item label="催收方式" prop="collectionMethod">
              <el-select v-model="collectForm.collectionMethod" style="width: 100%">
                <el-option v-for="item in methodOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="催收结果" prop="result">
              <el-select v-model="collectForm.result" style="width: 100%">
                <el-option v-for="item in resultOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="催收人" prop="collector">
              <el-input v-model="collectForm.collector" placeholder="催收经办人" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="联系人">
              <el-input v-model="collectForm.contactPerson" placeholder="客户联系人" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="承诺还款日">
              <el-date-picker v-model="collectForm.promiseDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="催收纪要">
              <el-input v-model="collectForm.note" type="textarea" :rows="3" maxlength="1000" show-word-limit
                placeholder="记录沟通情况、还款安排等" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="collectVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleCollectSubmit">保存催收记录</el-button>
      </template>
    </el-dialog>

    <!-- 催收历史 -->
    <el-dialog v-model="historyVisible" title="催收记录" width="760px" destroy-on-close>
      <div v-loading="historyLoading">
        <el-table :data="historyList" stripe style="width: 100%" empty-text="暂无催收记录" max-height="420">
          <el-table-column label="催收时间" width="150">
            <template #default="{ row }">{{ formatDateTime(row.collectionTime) }}</template>
          </el-table-column>
          <el-table-column label="方式" width="90">
            <template #default="{ row }">{{ methodLabel(row.collectionMethod) }}</template>
          </el-table-column>
          <el-table-column prop="collector" label="催收人" width="100" />
          <el-table-column prop="contactPerson" label="联系人" width="100">
            <template #default="{ row }">{{ row.contactPerson || '-' }}</template>
          </el-table-column>
          <el-table-column label="结果" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="resultTagType(row.result)" effect="light">{{ resultLabel(row.result) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="承诺还款日" width="120">
            <template #default="{ row }">{{ formatDate(row.promiseDate) }}</template>
          </el-table-column>
          <el-table-column prop="note" label="催收纪要" min-width="160" show-overflow-tooltip>
            <template #default="{ row }">{{ row.note || '-' }}</template>
          </el-table-column>
        </el-table>
      </div>
      <template #footer>
        <el-button @click="historyVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StatCards from '@/components/StatCards.vue'
import { getAllCustomers } from '@/api/customer'
import {
  getOverdueList, createOverdue, updateOverdue, deleteOverdue,
  getCollectionList, addCollection, getPostLoanSummary
} from '@/api/postloan'
import { exportCsv, formatMoney, formatDate, formatDateTime } from '@/utils/export'

const collectionStatusOptions = [
  { value: 'PENDING', label: '待催收' },
  { value: 'CONTACTED', label: '已联系' },
  { value: 'PROMISED', label: '承诺还款' },
  { value: 'LEGAL', label: '法务介入' },
  { value: 'RECOVERED', label: '已收回' }
]
const methodOptions = [
  { value: 'PHONE', label: '电话催收' },
  { value: 'VISIT', label: '上门催收' },
  { value: 'LETTER', label: '催收函' },
  { value: 'SMS', label: '短信催收' },
  { value: 'LEGAL', label: '法律途径' }
]
const resultOptions = [
  { value: 'PROMISE', label: '承诺还款' },
  { value: 'PARTIAL', label: '部分还款' },
  { value: 'FULL', label: '全额收回' },
  { value: 'REFUSED', label: '拒绝还款' },
  { value: 'NO_ANSWER', label: '无法联系' }
]

const emptyForm = () => ({
  overdueId: null,
  customerId: '',
  loanNo: '',
  overduePrincipal: null,
  overdueInterest: 0,
  recoveredAmount: 0,
  overdueStartDate: new Date().toISOString().substring(0, 10),
  collectionStatus: 'PENDING',
  status: 'OPEN'
})
const emptyCollect = () => ({
  collectionMethod: 'PHONE',
  result: 'PROMISE',
  collector: '',
  contactPerson: '',
  promiseDate: '',
  note: ''
})

export default {
  name: 'OverdueCollection',
  components: { StatCards },
  setup() {
    const searchForm = reactive({ customerId: '', collectionStatus: '', status: '', keyword: '' })
    const list = ref([])
    const loading = ref(false)
    const summary = ref({})
    const customers = ref([])
    const pagination = reactive({ page: 1, pageSize: 10, total: 0 })

    const dialogVisible = ref(false)
    const collectVisible = ref(false)
    const historyVisible = ref(false)
    const historyLoading = ref(false)
    const historyList = ref([])
    const submitting = ref(false)
    const formRef = ref(null)
    const collectFormRef = ref(null)
    const form = ref(emptyForm())
    const collectForm = ref(emptyCollect())
    const collectTarget = ref(null)
    const historyTarget = ref(null)

    const rules = {
      customerId: [{ required: true, message: '请选择客户', trigger: 'change' }],
      overduePrincipal: [{ required: true, message: '请输入逾期本金', trigger: 'blur' }],
      overdueStartDate: [{ required: true, message: '请选择逾期起始日', trigger: 'change' }]
    }
    const collectRules = {
      collectionMethod: [{ required: true, message: '请选择催收方式', trigger: 'change' }],
      result: [{ required: true, message: '请选择催收结果', trigger: 'change' }],
      collector: [{ required: true, message: '请输入催收人', trigger: 'blur' }]
    }

    const statItems = computed(() => [
      { label: '未结清笔数', value: summary.value.overdueCount ?? 0, unit: '笔', icon: 'Tickets', tone: 'danger' },
      { label: '逾期敞口', value: formatMoney(summary.value.overduePrincipal), unit: '元', icon: 'Money', tone: 'warning' },
      { label: '最长逾期天数', value: summary.value.maxOverdueDays ?? 0, unit: '天', icon: 'AlarmClock', tone: 'danger' }
    ])

    const loadSummary = async () => {
      try {
        const res = await getPostLoanSummary()
        summary.value = res.data || {}
      } catch (e) { /* 汇总失败静默 */ }
    }

    const loadList = async () => {
      loading.value = true
      try {
        const res = await getOverdueList({
          page: pagination.page,
          pageSize: pagination.pageSize,
          customerId: searchForm.customerId || undefined,
          collectionStatus: searchForm.collectionStatus || undefined,
          status: searchForm.status || undefined,
          keyword: searchForm.keyword || undefined
        })
        const data = res.data || {}
        list.value = data.list || []
        pagination.total = data.total || 0
      } catch (e) {
        list.value = []
      } finally {
        loading.value = false
      }
    }

    const handleSearch = () => { pagination.page = 1; loadList() }
    const handleReset = () => {
      Object.assign(searchForm, { customerId: '', collectionStatus: '', status: '', keyword: '' })
      pagination.page = 1
      loadList()
    }
    const handleSizeChange = () => { pagination.page = 1; loadList() }

    const openCreate = () => {
      form.value = emptyForm()
      dialogVisible.value = true
    }
    const openEdit = (row) => {
      form.value = { ...emptyForm(), ...row }
      dialogVisible.value = true
    }
    const handleSubmit = async () => {
      if (!formRef.value) return
      await formRef.value.validate(async (valid) => {
        if (!valid) return
        submitting.value = true
        try {
          if (form.value.overdueId) {
            await updateOverdue(form.value.overdueId, form.value)
            ElMessage.success('逾期记录已更新')
          } else {
            await createOverdue(form.value)
            ElMessage.success('逾期已登记')
          }
          dialogVisible.value = false
          loadList()
          loadSummary()
        } finally {
          submitting.value = false
        }
      })
    }

    const openCollect = (row) => {
      collectTarget.value = row
      collectForm.value = emptyCollect()
      collectVisible.value = true
    }
    const handleCollectSubmit = async () => {
      if (!collectFormRef.value) return
      await collectFormRef.value.validate(async (valid) => {
        if (!valid) return
        submitting.value = true
        try {
          await addCollection(collectTarget.value.overdueId, collectForm.value)
          ElMessage.success('催收记录已保存')
          collectVisible.value = false
          loadList()
          loadSummary()
        } finally {
          submitting.value = false
        }
      })
    }

    const openHistory = async (row) => {
      historyTarget.value = row
      historyVisible.value = true
      historyLoading.value = true
      try {
        const res = await getCollectionList(row.overdueId)
        historyList.value = res.data || []
      } catch (e) {
        historyList.value = []
      } finally {
        historyLoading.value = false
      }
    }

    const handleDelete = (row) => {
      ElMessageBox.confirm('确认删除该逾期记录？', '删除确认', { type: 'warning' })
        .then(async () => {
          await deleteOverdue(row.overdueId)
          ElMessage.success('已删除')
          loadList()
          loadSummary()
        })
        .catch(() => {})
    }

    const handleExport = () => {
      const ok = exportCsv('逾期催收', [
        { label: '客户编号', prop: 'customerId' },
        { label: '客户名称', prop: 'customerName' },
        { label: '借据号', prop: 'loanNo' },
        { label: '逾期本金', formatter: row => row.overduePrincipal },
        { label: '欠息', formatter: row => row.overdueInterest },
        { label: '已收回', formatter: row => row.recoveredAmount },
        { label: '敞口', formatter: row => outstanding(row) },
        { label: '逾期天数', formatter: row => row.overdueDays },
        { label: '逾期起始日', formatter: row => formatDate(row.overdueStartDate) },
        { label: '催收状态', formatter: row => collectionStatusLabel(row.collectionStatus) },
        { label: '记录状态', formatter: row => (row.status === 'CLOSED' ? '已结清' : '未结清') }
      ], list.value)
      if (!ok) ElMessage.warning('当前筛选结果为空，暂无可导出数据')
    }

    const outstanding = (row) => {
      const total = Number(row.overduePrincipal || 0) + Number(row.overdueInterest || 0)
      return Math.max(total - Number(row.recoveredAmount || 0), 0).toFixed(2)
    }
    const daysClass = (days) => {
      const value = Number(days || 0)
      if (value > 90) return 'text-danger'
      if (value > 30) return 'text-warning'
      return ''
    }
    const collectionStatusLabel = (value) =>
      (collectionStatusOptions.find(item => item.value === value) || {}).label || value || '-'
    const collectionTagType = (value) => ({
      PENDING: 'danger', CONTACTED: 'warning', PROMISED: 'warning', LEGAL: 'danger', RECOVERED: 'success'
    }[value] || 'info')
    const methodLabel = (value) => (methodOptions.find(item => item.value === value) || {}).label || value || '-'
    const resultLabel = (value) => (resultOptions.find(item => item.value === value) || {}).label || value || '-'
    const resultTagType = (value) => ({
      PROMISE: 'warning', PARTIAL: 'warning', FULL: 'success', REFUSED: 'danger', NO_ANSWER: 'info'
    }[value] || 'info')

    onMounted(async () => {
      loadSummary()
      loadList()
      try {
        customers.value = await getAllCustomers()
      } catch (e) { customers.value = [] }
    })

    return {
      searchForm, list, loading, summary, customers, pagination,
      dialogVisible, collectVisible, historyVisible, historyLoading, historyList,
      submitting, formRef, collectFormRef, form, collectForm, collectTarget, historyTarget,
      rules, collectRules, collectionStatusOptions, methodOptions, resultOptions, statItems,
      loadSummary, loadList, handleSearch, handleReset, handleSizeChange,
      openCreate, openEdit, handleSubmit, openCollect, handleCollectSubmit, openHistory,
      handleDelete, handleExport, outstanding, daysClass,
      collectionStatusLabel, collectionTagType, methodLabel, resultLabel, resultTagType,
      formatMoney, formatDate, formatDateTime
    }
  }
}
</script>

<style lang="scss" scoped>
.cell-strong { font-weight: 500; color: var(--ld-ink-900); }
.cell-sub { color: var(--ld-ink-400); font-size: 11px; }
.exposure { color: var(--danger); }
.text-danger { color: var(--danger); font-weight: 600; }
.text-warning { color: var(--warn-text); font-weight: 600; }
</style>
