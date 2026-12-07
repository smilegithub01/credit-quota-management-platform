<template>
  <div class="postloan-page">
    <div class="page-head">
      <div>
        <h2 class="page-head__title">额度年审</h2>
        <p class="page-head__desc">年度重检客户授信额度，审批通过后按核定额度调整授信总量</p>
      </div>
      <div class="page-head__actions">
        <el-button @click="loadSummary"><el-icon><Refresh /></el-icon>刷新</el-button>
        <el-button @click="handleExport"><el-icon><Download /></el-icon>导出</el-button>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon>发起年审</el-button>
      </div>
    </div>

    <StatCards :items="statItems" />

    <div class="search-area">
      <el-form :model="searchForm" inline label-width="80px" @submit.prevent>
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="客户编号">
              <el-input v-model="searchForm.customerId" placeholder="请输入客户编号" clearable @keyup.enter="handleSearch" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="审批状态">
              <el-select v-model="searchForm.status" placeholder="全部" clearable>
                <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="年审年度">
              <el-date-picker v-model="searchForm.reviewYear" type="year" value-format="YYYY" placeholder="全部" clearable style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="关键字">
              <el-input v-model="searchForm.keyword" placeholder="年审编号/年审人" clearable @keyup.enter="handleSearch" />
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
      <el-table :data="list" v-loading="loading" stripe style="width: 100%" empty-text="暂无年审记录">
        <el-table-column prop="reviewNo" label="年审编号" width="170" show-overflow-tooltip />
        <el-table-column label="客户" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="cell-strong">{{ row.customerName || row.customerId }}</div>
            <small class="cell-sub">{{ row.customerId }}</small>
          </template>
        </el-table-column>
        <el-table-column label="年审年度" width="90" align="center">
          <template #default="{ row }">{{ row.reviewYear }}</template>
        </el-table-column>
        <el-table-column label="当前额度" width="130" align="right">
          <template #default="{ row }">{{ formatMoney(row.currentTotalQuota) }}</template>
        </el-table-column>
        <el-table-column label="建议额度" width="130" align="right">
          <template #default="{ row }">{{ formatMoney(row.proposedQuota) }}</template>
        </el-table-column>
        <el-table-column label="核定额度" width="130" align="right">
          <template #default="{ row }">
            <b class="approved">{{ formatMoney(row.approvedQuota) }}</b>
          </template>
        </el-table-column>
        <el-table-column label="年审结论" width="110">
          <template #default="{ row }">
            <el-tag v-if="row.reviewConclusion" size="small" :type="conclusionTagType(row.reviewConclusion)" effect="light">
              {{ conclusionLabel(row.reviewConclusion) }}
            </el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.status)" effect="light">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="年审日期" width="120">
          <template #default="{ row }">{{ formatDate(row.reviewDate) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="250" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 'DRAFT'" size="small" type="primary" @click="handleSubmit(row)">提交审批</el-button>
            <el-button v-if="row.status === 'SUBMITTED'" size="small" type="primary" @click="openApprove(row, 'approve')">通过</el-button>
            <el-button v-if="row.status === 'SUBMITTED'" size="small" type="warning" @click="openApprove(row, 'reject')">驳回</el-button>
            <el-button size="small" @click="openDetail(row)">详情</el-button>
            <el-button v-if="row.status === 'DRAFT'" size="small" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="row.status === 'DRAFT'" size="small" type="danger" link @click="handleDelete(row)">删除</el-button>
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

    <!-- 发起/编辑年审 -->
    <el-dialog v-model="dialogVisible" :title="form.reviewId ? '编辑年审' : '发起额度年审'" width="680px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12">
            <el-form-item label="所属客户" prop="customerId">
              <el-select v-model="form.customerId" filterable placeholder="请选择客户" style="width: 100%" @change="handleCustomerChange">
                <el-option v-for="c in customers" :key="c.customerId" :label="`${c.customerName}（${c.customerId}）`" :value="c.customerId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="年审额度" prop="quotaId">
              <el-select v-model="form.quotaId" placeholder="请选择额度" style="width: 100%" :loading="quotaLoading" @change="handleQuotaChange">
                <el-option v-for="q in quotas" :key="q.quotaId" :label="`${q.quotaType} / ${q.quotaSubtype || ''}（${formatMoney(q.totalQuota)}）`" :value="q.quotaId" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="年审年度" prop="reviewYear">
              <el-date-picker v-model="form.reviewYear" type="year" value-format="YYYY" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="年审结论" prop="reviewConclusion">
              <el-select v-model="form.reviewConclusion" style="width: 100%">
                <el-option v-for="item in conclusionOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="当前额度">
              <el-input-number v-model="form.currentTotalQuota" :min="0" :precision="2" :step="10000" controls-position="right" style="width: 100%" disabled />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="建议额度" prop="proposedQuota">
              <el-input-number v-model="form.proposedQuota" :min="0" :precision="2" :step="10000" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="年审依据">
              <el-input v-model="form.basis" type="textarea" :rows="3" maxlength="1000" show-word-limit
                placeholder="经营情况、财务指标、担保变化、用信表现等" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleSave">保存草稿</el-button>
      </template>
    </el-dialog>

    <!-- 审批 -->
    <el-dialog v-model="approveVisible" :title="approveMode === 'approve' ? '年审审批通过' : '年审驳回'" width="600px" destroy-on-close>
      <el-alert
        v-if="approveTarget"
        :title="`${approveTarget.reviewNo} · ${approveTarget.customerName || approveTarget.customerId}`"
        type="info"
        :closable="false"
        show-icon
        style="margin-bottom: 16px"
      />
      <el-form ref="approveFormRef" :model="approveForm" :rules="approveRules" label-width="100px">
        <el-row :gutter="20">
          <el-col v-if="approveMode === 'approve'" :xs="24" :sm="12">
            <el-form-item label="核定额度" prop="approvedQuota">
              <el-input-number v-model="approveForm.approvedQuota" :min="0" :precision="2" :step="10000" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="审批人">
              <el-input v-model="approveForm.reviewer" placeholder="审批人" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="审批意见" :prop="approveMode === 'reject' ? 'approveOpinion' : ''">
              <el-input v-model="approveForm.approveOpinion" type="textarea" :rows="3" maxlength="500" show-word-limit
                :placeholder="approveMode === 'reject' ? '请填写驳回原因' : '请填写审批意见'" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-alert
          v-if="approveMode === 'approve'"
          type="warning"
          :closable="false"
          show-icon
          title="审批通过后，系统将按核定额度更新该额度的授信总量，且不得低于已用额度。"
        />
      </el-form>
      <template #footer>
        <el-button @click="approveVisible = false">取消</el-button>
        <el-button :type="approveMode === 'approve' ? 'primary' : 'warning'" :loading="submitting" @click="handleApproveSubmit">
          {{ approveMode === 'approve' ? '确认通过' : '确认驳回' }}
        </el-button>
      </template>
    </el-dialog>

    <!-- 详情 -->
    <el-dialog v-model="detailVisible" title="年审详情" width="680px" destroy-on-close>
      <el-descriptions v-if="detailTarget" :column="2" border>
        <el-descriptions-item label="年审编号">{{ detailTarget.reviewNo }}</el-descriptions-item>
        <el-descriptions-item label="客户">{{ detailTarget.customerName }}（{{ detailTarget.customerId }}）</el-descriptions-item>
        <el-descriptions-item label="年审年度">{{ detailTarget.reviewYear }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag size="small" :type="statusTagType(detailTarget.status)" effect="light">{{ statusLabel(detailTarget.status) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="当前额度">{{ formatMoney(detailTarget.currentTotalQuota) }}</el-descriptions-item>
        <el-descriptions-item label="建议额度">{{ formatMoney(detailTarget.proposedQuota) }}</el-descriptions-item>
        <el-descriptions-item label="核定额度">{{ formatMoney(detailTarget.approvedQuota) }}</el-descriptions-item>
        <el-descriptions-item label="年审结论">{{ conclusionLabel(detailTarget.reviewConclusion) }}</el-descriptions-item>
        <el-descriptions-item label="年审日期">{{ formatDate(detailTarget.reviewDate) }}</el-descriptions-item>
        <el-descriptions-item label="审批人">{{ detailTarget.reviewer || '-' }}</el-descriptions-item>
        <el-descriptions-item label="年审依据" :span="2">{{ detailTarget.basis || '-' }}</el-descriptions-item>
        <el-descriptions-item label="审批意见" :span="2">{{ detailTarget.approveOpinion || '-' }}</el-descriptions-item>
      </el-descriptions>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import StatCards from '@/components/StatCards.vue'
import { getAllCustomers } from '@/api/customer'
import { getQuotaByCustomer } from '@/api/quota'
import {
  getReviewList, createReview, updateReview, submitReview, approveReview, rejectReview,
  deleteReview, getPostLoanSummary
} from '@/api/postloan'
import { exportCsv, formatMoney, formatDate } from '@/utils/export'

const statusOptions = [
  { value: 'DRAFT', label: '草稿' },
  { value: 'SUBMITTED', label: '待审批' },
  { value: 'APPROVED', label: '已通过' },
  { value: 'REJECTED', label: '已驳回' }
]
const conclusionOptions = [
  { value: 'MAINTAIN', label: '维持额度' },
  { value: 'INCREASE', label: '上调额度' },
  { value: 'DECREASE', label: '下调额度' },
  { value: 'EXIT', label: '退出授信' }
]

const emptyForm = () => ({
  reviewId: null,
  customerId: '',
  quotaId: null,
  reviewYear: String(new Date().getFullYear()),
  currentTotalQuota: null,
  proposedQuota: null,
  reviewConclusion: 'MAINTAIN',
  basis: ''
})

export default {
  name: 'QuotaAnnualReview',
  components: { StatCards },
  setup() {
    const searchForm = reactive({ customerId: '', status: '', reviewYear: '', keyword: '' })
    const list = ref([])
    const loading = ref(false)
    const summary = ref({})
    const customers = ref([])
    const quotas = ref([])
    const quotaLoading = ref(false)
    const pagination = reactive({ page: 1, pageSize: 10, total: 0 })

    const dialogVisible = ref(false)
    const approveVisible = ref(false)
    const detailVisible = ref(false)
    const submitting = ref(false)
    const formRef = ref(null)
    const approveFormRef = ref(null)
    const form = ref(emptyForm())
    const approveForm = ref({})
    const approveMode = ref('approve')
    const approveTarget = ref(null)
    const detailTarget = ref(null)

    const rules = {
      customerId: [{ required: true, message: '请选择客户', trigger: 'change' }],
      quotaId: [{ required: true, message: '请选择年审额度', trigger: 'change' }],
      reviewYear: [{ required: true, message: '请选择年审年度', trigger: 'change' }],
      reviewConclusion: [{ required: true, message: '请选择年审结论', trigger: 'change' }],
      proposedQuota: [{ required: true, message: '请输入建议额度', trigger: 'blur' }]
    }
    const approveRules = {
      approvedQuota: [{ required: true, message: '请输入核定额度', trigger: 'blur' }],
      approveOpinion: [{ required: true, message: '请填写驳回原因', trigger: 'blur' }]
    }

    const statItems = computed(() => [
      { label: '年审总数', value: summary.value.annualReviewTotal ?? 0, unit: '笔', icon: 'DocumentChecked', tone: 'brand' },
      { label: '待审批', value: summary.value.annualReviewPending ?? 0, unit: '笔', icon: 'Stamp', tone: 'warning', hint: '已提交待审批的年审' }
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
        const res = await getReviewList({
          page: pagination.page,
          pageSize: pagination.pageSize,
          customerId: searchForm.customerId || undefined,
          status: searchForm.status || undefined,
          reviewYear: searchForm.reviewYear || undefined,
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
      Object.assign(searchForm, { customerId: '', status: '', reviewYear: '', keyword: '' })
      pagination.page = 1
      loadList()
    }
    const handleSizeChange = () => { pagination.page = 1; loadList() }

    const loadQuotas = async (customerId) => {
      quotas.value = []
      if (!customerId) return
      quotaLoading.value = true
      try {
        const res = await getQuotaByCustomer(customerId)
        quotas.value = res.data || []
      } catch (e) {
        quotas.value = []
      } finally {
        quotaLoading.value = false
      }
    }
    const handleCustomerChange = async (customerId) => {
      form.value.quotaId = null
      form.value.currentTotalQuota = null
      form.value.proposedQuota = null
      await loadQuotas(customerId)
    }
    const handleQuotaChange = (quotaId) => {
      const quota = quotas.value.find(item => item.quotaId === quotaId)
      if (quota) {
        form.value.currentTotalQuota = quota.totalQuota
        if (form.value.proposedQuota === null) form.value.proposedQuota = quota.totalQuota
      }
    }

    const openCreate = () => {
      form.value = emptyForm()
      quotas.value = []
      dialogVisible.value = true
    }
    const openEdit = async (row) => {
      form.value = { ...emptyForm(), ...row }
      dialogVisible.value = true
      await loadQuotas(row.customerId)
    }
    const handleSave = async () => {
      if (!formRef.value) return
      await formRef.value.validate(async (valid) => {
        if (!valid) return
        submitting.value = true
        try {
          const payload = { ...form.value, reviewYear: Number(form.value.reviewYear) }
          if (form.value.reviewId) {
            await updateReview(form.value.reviewId, payload)
            ElMessage.success('年审草稿已更新')
          } else {
            await createReview(payload)
            ElMessage.success('年审已发起')
          }
          dialogVisible.value = false
          loadList()
          loadSummary()
        } finally {
          submitting.value = false
        }
      })
    }

    const handleSubmit = (row) => {
      ElMessageBox.confirm(`确认提交年审「${row.reviewNo}」进入审批？`, '提交确认', { type: 'warning' })
        .then(async () => {
          await submitReview(row.reviewId)
          ElMessage.success('已提交审批')
          loadList()
          loadSummary()
        })
        .catch(() => {})
    }

    const openApprove = (row, mode) => {
      approveTarget.value = row
      approveMode.value = mode
      approveForm.value = {
        approvedQuota: row.proposedQuota ?? row.currentTotalQuota,
        approveOpinion: '',
        reviewer: ''
      }
      approveVisible.value = true
    }
    const handleApproveSubmit = async () => {
      if (!approveFormRef.value) return
      await approveFormRef.value.validate(async (valid) => {
        if (!valid) return
        submitting.value = true
        try {
          if (approveMode.value === 'approve') {
            await approveReview(approveTarget.value.reviewId, approveForm.value)
            ElMessage.success('年审已通过，授信总量已更新')
          } else {
            await rejectReview(approveTarget.value.reviewId, approveForm.value)
            ElMessage.success('年审已驳回')
          }
          approveVisible.value = false
          loadList()
          loadSummary()
        } finally {
          submitting.value = false
        }
      })
    }

    const openDetail = (row) => {
      detailTarget.value = row
      detailVisible.value = true
    }

    const handleDelete = (row) => {
      ElMessageBox.confirm('确认删除该年审草稿？', '删除确认', { type: 'warning' })
        .then(async () => {
          await deleteReview(row.reviewId)
          ElMessage.success('已删除')
          loadList()
          loadSummary()
        })
        .catch(() => {})
    }

    const handleExport = () => {
      const ok = exportCsv('额度年审', [
        { label: '年审编号', prop: 'reviewNo' },
        { label: '客户编号', prop: 'customerId' },
        { label: '客户名称', prop: 'customerName' },
        { label: '年审年度', formatter: row => row.reviewYear },
        { label: '当前额度', formatter: row => row.currentTotalQuota },
        { label: '建议额度', formatter: row => row.proposedQuota },
        { label: '核定额度', formatter: row => row.approvedQuota },
        { label: '年审结论', formatter: row => conclusionLabel(row.reviewConclusion) },
        { label: '状态', formatter: row => statusLabel(row.status) },
        { label: '年审日期', formatter: row => formatDate(row.reviewDate) },
        { label: '审批人', prop: 'reviewer' }
      ], list.value)
      if (!ok) ElMessage.warning('当前筛选结果为空，暂无可导出数据')
    }

    const statusLabel = (value) => (statusOptions.find(item => item.value === value) || {}).label || value || '-'
    const statusTagType = (value) => ({ DRAFT: 'info', SUBMITTED: 'warning', APPROVED: 'success', REJECTED: 'danger' }[value] || 'info')
    const conclusionLabel = (value) => (conclusionOptions.find(item => item.value === value) || {}).label || value || '-'
    const conclusionTagType = (value) => ({ MAINTAIN: 'info', INCREASE: 'success', DECREASE: 'warning', EXIT: 'danger' }[value] || 'info')

    onMounted(async () => {
      loadSummary()
      loadList()
      try {
        customers.value = await getAllCustomers()
      } catch (e) { customers.value = [] }
    })

    return {
      searchForm, list, loading, summary, customers, quotas, quotaLoading, pagination,
      dialogVisible, approveVisible, detailVisible, submitting, formRef, approveFormRef,
      form, approveForm, approveMode, approveTarget, detailTarget,
      rules, approveRules, statusOptions, conclusionOptions, statItems,
      loadSummary, loadList, handleSearch, handleReset, handleSizeChange,
      handleCustomerChange, handleQuotaChange,
      openCreate, openEdit, handleSave, handleSubmit, openApprove, handleApproveSubmit,
      openDetail, handleDelete, handleExport,
      statusLabel, statusTagType, conclusionLabel, conclusionTagType,
      formatMoney, formatDate
    }
  }
}
</script>

<style lang="scss" scoped>
.cell-strong { font-weight: 500; color: var(--ld-ink-900); }
.cell-sub { color: var(--ld-ink-400); font-size: 11px; }
.approved { color: var(--ld-brand-900); }
</style>
