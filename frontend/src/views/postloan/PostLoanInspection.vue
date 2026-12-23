<template>
  <div class="postloan-page">
    <div class="page-head">
      <div>
        <h2 class="page-head__title">贷后检查</h2>
        <p class="page-head__desc">首次检查、常规检查与专项检查的全流程跟踪，风险结论自动联动预警</p>
      </div>
      <div class="page-head__actions">
        <el-button @click="loadSummary"><el-icon><Refresh /></el-icon>刷新</el-button>
        <el-button @click="handleExport"><el-icon><Download /></el-icon>导出</el-button>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon>新建检查计划</el-button>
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
            <el-form-item label="检查类型">
              <el-select v-model="searchForm.inspectionType" placeholder="全部" clearable>
                <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="检查状态">
              <el-select v-model="searchForm.status" placeholder="全部" clearable>
                <el-option label="待检查" value="PLANNED" />
                <el-option label="已完成" value="COMPLETED" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="关键字">
              <el-input v-model="searchForm.keyword" placeholder="检查编号/检查人" clearable @keyup.enter="handleSearch" />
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
      <el-table :data="list" v-loading="loading" stripe style="width: 100%" empty-text="暂无检查记录">
        <el-table-column prop="inspectionNo" label="检查编号" width="170" show-overflow-tooltip />
        <el-table-column label="客户" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="cell-strong">{{ row.customerName || row.customerId }}</div>
            <small class="cell-sub">{{ row.customerId }}</small>
          </template>
        </el-table-column>
        <el-table-column label="检查类型" width="100">
          <template #default="{ row }">{{ typeLabel(row.inspectionType) }}</template>
        </el-table-column>
        <el-table-column label="检查方式" width="90">
          <template #default="{ row }">{{ methodLabel(row.inspectionMethod) }}</template>
        </el-table-column>
        <el-table-column label="计划日期" width="120">
          <template #default="{ row }">
            <span :class="{ 'text-danger': row.overdue }">{{ formatDate(row.plannedDate) }}</span>
            <el-tag v-if="row.overdue" size="small" type="danger" effect="plain" style="margin-left: 6px">逾期</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="实际检查日" width="120">
          <template #default="{ row }">{{ formatDate(row.actualDate) }}</template>
        </el-table-column>
        <el-table-column prop="inspector" label="检查人" width="100">
          <template #default="{ row }">{{ row.inspector || '-' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'COMPLETED' ? 'success' : 'warning'" effect="light">
              {{ row.status === 'COMPLETED' ? '已完成' : '待检查' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="检查结论" width="100">
          <template #default="{ row }">
            <el-tag v-if="row.conclusion" size="small" :type="conclusionTagType(row.conclusion)" effect="light">
              {{ conclusionLabel(row.conclusion) }}
            </el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="riskSignals" label="风险信号" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.riskSignals || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 'PLANNED'" size="small" type="primary" @click="openComplete(row)">完成检查</el-button>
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

    <!-- 新建/编辑检查计划 -->
    <el-dialog v-model="dialogVisible" :title="form.inspectionId ? '编辑检查计划' : '新建检查计划'" width="640px" destroy-on-close>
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
            <el-form-item label="检查类型" prop="inspectionType">
              <el-select v-model="form.inspectionType" style="width: 100%">
                <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="检查方式">
              <el-select v-model="form.inspectionMethod" style="width: 100%">
                <el-option label="现场检查" value="ONSITE" />
                <el-option label="非现场检查" value="OFFSITE" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="计划日期" prop="plannedDate">
              <el-date-picker v-model="form.plannedDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="检查人" prop="inspector">
              <el-input v-model="form.inspector" placeholder="检查经办人" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="备注">
              <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleSubmit">确定</el-button>
      </template>
    </el-dialog>

    <!-- 完成检查 -->
    <el-dialog v-model="completeVisible" title="完成贷后检查" width="640px" destroy-on-close>
      <el-alert
        v-if="completeTarget"
        :title="`${completeTarget.inspectionNo} · ${completeTarget.customerName || completeTarget.customerId}`"
        type="info"
        :closable="false"
        show-icon
        style="margin-bottom: 16px"
      />
      <el-form ref="completeFormRef" :model="completeForm" :rules="completeRules" label-width="100px">
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12">
            <el-form-item label="检查结论" prop="conclusion">
              <el-radio-group v-model="completeForm.conclusion">
                <el-radio-button label="NORMAL">正常</el-radio-button>
                <el-radio-button label="ATTENTION">关注</el-radio-button>
                <el-radio-button label="RISK">风险</el-radio-button>
              </el-radio-group>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="实际检查日" prop="actualDate">
              <el-date-picker v-model="completeForm.actualDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="检查人">
              <el-input v-model="completeForm.inspector" placeholder="检查经办人" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="下次检查日">
              <el-date-picker v-model="completeForm.nextInspectionDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="风险信号" :class="{ 'is-required': completeForm.conclusion !== 'NORMAL' }">
              <el-input v-model="completeForm.riskSignals" type="textarea" :rows="2" maxlength="1000" show-word-limit
                placeholder="如：经营现金流持续为负、抵押物价值下跌、涉诉等" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="整改要求">
              <el-input v-model="completeForm.rectification" type="textarea" :rows="2" maxlength="1000" show-word-limit />
            </el-form-item>
          </el-col>
        </el-row>
        <el-alert
          v-if="completeForm.conclusion !== 'NORMAL' || completeForm.riskSignals"
          type="warning"
          :closable="false"
          show-icon
          title="提交后将按结论自动生成风险预警，请在风险监控中跟踪处置。"
        />
      </el-form>
      <template #footer>
        <el-button @click="completeVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleCompleteSubmit">提交检查结果</el-button>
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
  getInspectionList, createInspection, updateInspection, completeInspection, deleteInspection, getPostLoanSummary
} from '@/api/postloan'
import { exportCsv, formatDate } from '@/utils/export'

const typeOptions = [
  { value: 'FIRST', label: '首次检查' },
  { value: 'REGULAR', label: '常规检查' },
  { value: 'SPECIAL', label: '专项检查' }
]

const emptyForm = () => ({
  inspectionId: null,
  customerId: '',
  inspectionType: 'REGULAR',
  inspectionMethod: 'OFFSITE',
  plannedDate: new Date().toISOString().substring(0, 10),
  inspector: '',
  remark: ''
})

const emptyComplete = () => ({
  conclusion: 'NORMAL',
  actualDate: new Date().toISOString().substring(0, 10),
  inspector: '',
  riskSignals: '',
  rectification: '',
  nextInspectionDate: ''
})

export default {
  name: 'PostLoanInspection',
  components: { StatCards },
  setup() {
    const searchForm = reactive({ customerId: '', inspectionType: '', status: '', keyword: '' })
    const list = ref([])
    const loading = ref(false)
    const summary = ref({})
    const customers = ref([])
    const pagination = reactive({ page: 1, pageSize: 10, total: 0 })

    const dialogVisible = ref(false)
    const completeVisible = ref(false)
    const submitting = ref(false)
    const formRef = ref(null)
    const completeFormRef = ref(null)
    const form = ref(emptyForm())
    const completeForm = ref(emptyComplete())
    const completeTarget = ref(null)

    const rules = {
      customerId: [{ required: true, message: '请选择客户', trigger: 'change' }],
      inspectionType: [{ required: true, message: '请选择检查类型', trigger: 'change' }],
      plannedDate: [{ required: true, message: '请选择计划日期', trigger: 'change' }],
      inspector: [{ required: true, message: '请输入检查人', trigger: 'blur' }]
    }
    const completeRules = {
      conclusion: [{ required: true, message: '请选择检查结论', trigger: 'change' }],
      actualDate: [{ required: true, message: '请选择实际检查日', trigger: 'change' }]
    }

    const statItems = computed(() => [
      { label: '检查总数', value: summary.value.inspectionTotal ?? 0, unit: '次', icon: 'DocumentChecked', tone: 'brand' },
      { label: '待检查', value: summary.value.inspectionPlanned ?? 0, unit: '次', icon: 'Calendar', tone: 'info' },
      { label: '逾期未检', value: summary.value.inspectionOverdue ?? 0, unit: '次', icon: 'AlarmClock', tone: 'danger' },
      { label: '关注/风险结论', value: summary.value.inspectionRisk ?? 0, unit: '次', icon: 'Warning', tone: 'warning' }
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
        const res = await getInspectionList({
          page: pagination.page,
          pageSize: pagination.pageSize,
          customerId: searchForm.customerId || undefined,
          inspectionType: searchForm.inspectionType || undefined,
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
      Object.assign(searchForm, { customerId: '', inspectionType: '', status: '', keyword: '' })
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
          if (form.value.inspectionId) {
            await updateInspection(form.value.inspectionId, form.value)
            ElMessage.success('检查计划已更新')
          } else {
            await createInspection(form.value)
            ElMessage.success('检查计划已创建')
          }
          dialogVisible.value = false
          loadList()
          loadSummary()
        } finally {
          submitting.value = false
        }
      })
    }

    const openComplete = (row) => {
      completeTarget.value = row
      completeForm.value = { ...emptyComplete(), inspector: row.inspector || '' }
      completeVisible.value = true
    }
    const handleCompleteSubmit = async () => {
      if (!completeFormRef.value) return
      await completeFormRef.value.validate(async (valid) => {
        if (!valid) return
        submitting.value = true
        try {
          await completeInspection(completeTarget.value.inspectionId, completeForm.value)
          ElMessage.success('检查已完成，风险结论已联动预警')
          completeVisible.value = false
          loadList()
          loadSummary()
        } finally {
          submitting.value = false
        }
      })
    }

    const handleDelete = (row) => {
      ElMessageBox.confirm(`确认删除检查记录「${row.inspectionNo}」？`, '删除确认', { type: 'warning' })
        .then(async () => {
          await deleteInspection(row.inspectionId)
          ElMessage.success('已删除')
          loadList()
          loadSummary()
        })
        .catch(() => {})
    }

    const handleExport = () => {
      const ok = exportCsv('贷后检查', [
        { label: '检查编号', prop: 'inspectionNo' },
        { label: '客户编号', prop: 'customerId' },
        { label: '客户名称', prop: 'customerName' },
        { label: '检查类型', formatter: row => typeLabel(row.inspectionType) },
        { label: '检查方式', formatter: row => methodLabel(row.inspectionMethod) },
        { label: '计划日期', formatter: row => formatDate(row.plannedDate) },
        { label: '实际检查日', formatter: row => formatDate(row.actualDate) },
        { label: '检查人', prop: 'inspector' },
        { label: '状态', formatter: row => (row.status === 'COMPLETED' ? '已完成' : '待检查') },
        { label: '检查结论', formatter: row => conclusionLabel(row.conclusion) },
        { label: '风险信号', prop: 'riskSignals' },
        { label: '整改要求', prop: 'rectification' }
      ], list.value)
      if (!ok) ElMessage.warning('当前筛选结果为空，暂无可导出数据')
    }

    const typeLabel = (value) => (typeOptions.find(item => item.value === value) || {}).label || value || '-'
    const methodLabel = (value) => ({ ONSITE: '现场检查', OFFSITE: '非现场检查' }[value] || value || '-')
    const conclusionLabel = (value) => ({ NORMAL: '正常', ATTENTION: '关注', RISK: '风险' }[value] || value || '-')
    const conclusionTagType = (value) => ({ NORMAL: 'success', ATTENTION: 'warning', RISK: 'danger' }[value] || 'info')

    onMounted(async () => {
      loadSummary()
      loadList()
      try {
        customers.value = await getAllCustomers()
      } catch (e) { customers.value = [] }
    })

    return {
      searchForm, list, loading, summary, customers, pagination,
      dialogVisible, completeVisible, submitting, formRef, completeFormRef, form, completeForm, completeTarget,
      rules, completeRules, typeOptions, statItems,
      loadSummary, loadList, handleSearch, handleReset, handleSizeChange,
      openCreate, openEdit, handleSubmit, openComplete, handleCompleteSubmit, handleDelete, handleExport,
      typeLabel, methodLabel, conclusionLabel, conclusionTagType, formatDate
    }
  }
}
</script>

<style lang="scss" scoped>
.cell-strong { font-weight: 500; color: var(--ld-ink-900); }
.cell-sub { color: var(--ld-ink-400); font-size: 11px; }
.text-danger { color: var(--danger); font-weight: 600; }
</style>
