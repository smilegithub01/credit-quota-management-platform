<template>
  <div class="postloan-page">
    <div class="page-head">
      <div>
        <h2 class="page-head__title">押品台账</h2>
        <p class="page-head__desc">抵质押担保物全生命周期管理 · 可担保额度 = 评估价值 × 抵押率</p>
      </div>
      <div class="page-head__actions">
        <el-button @click="loadSummary"><el-icon><Refresh /></el-icon>刷新</el-button>
        <el-button @click="handleExport"><el-icon><Download /></el-icon>导出</el-button>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon>新增押品</el-button>
      </div>
    </div>

    <div class="collateral-caliber-notice" role="note">
      一般押品台账仅作贷后监控与准入核对，不自动冲减敞口；低风险缓释金额请以缓释台账同步为准。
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
            <el-form-item label="押品类型">
              <el-select v-model="searchForm.collateralType" placeholder="全部" clearable>
                <el-option v-for="item in collateralTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="押品状态">
              <el-select v-model="searchForm.status" placeholder="全部" clearable>
                <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="关键字">
              <el-input v-model="searchForm.keyword" placeholder="押品名称/编号/权证" clearable @keyup.enter="handleSearch" />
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
      <el-table :data="list" v-loading="loading" stripe style="width: 100%" empty-text="暂无押品数据">
        <el-table-column prop="collateralNo" label="押品编号" width="170" show-overflow-tooltip />
        <el-table-column label="客户" min-width="150" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="cell-strong">{{ row.customerName || row.customerId }}</div>
            <small class="cell-sub">{{ row.customerId }}</small>
          </template>
        </el-table-column>
        <el-table-column label="押品类型" width="100">
          <template #default="{ row }">{{ collateralTypeLabel(row.collateralType) }}</template>
        </el-table-column>
        <el-table-column prop="collateralName" label="押品名称" min-width="170" show-overflow-tooltip />
        <el-table-column label="评估价值" width="130" align="right">
          <template #default="{ row }">{{ formatMoney(row.appraisedValue) }}</template>
        </el-table-column>
        <el-table-column label="抵押率" width="90" align="right">
          <template #default="{ row }">{{ row.mortgageRate == null ? '—' : row.mortgageRate + '%' }}</template>
        </el-table-column>
        <el-table-column label="可担保额度" width="130" align="right">
          <template #default="{ row }">{{ formatMoney(row.availableGuaranteeAmount) }}</template>
        </el-table-column>
        <el-table-column label="担保债权" width="130" align="right">
          <template #default="{ row }">{{ formatMoney(row.guaranteedAmount) }}</template>
        </el-table-column>
        <el-table-column label="覆盖率" width="100" align="right">
          <template #default="{ row }">
            <span :class="coverageClass(row.coverageRate)">{{ row.coverageRate ?? 0 }}%</span>
          </template>
        </el-table-column>
        <el-table-column label="登记状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="registerTagType(row.registerStatus)" effect="light">
              {{ registerStatusLabel(row.registerStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="押品状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="statusTagType(row.status)" effect="light">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="下次重估" width="120">
          <template #default="{ row }">
            <span :class="{ 'text-danger': isRevaluationDue(row.revaluationDueDate) }">
              {{ formatDate(row.revaluationDueDate) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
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

    <el-dialog v-model="dialogVisible" :title="form.collateralId ? '编辑押品' : '新增押品'" width="760px" destroy-on-close>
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
            <el-form-item label="押品类型" prop="collateralType">
              <el-select v-model="form.collateralType" placeholder="请选择" style="width: 100%">
                <el-option v-for="item in collateralTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="押品名称" prop="collateralName">
              <el-input v-model="form.collateralName" placeholder="如 浦东新区某写字楼" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="权证编号">
              <el-input v-model="form.ownershipNo" placeholder="不动产权证/股权登记号" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="所有权人">
              <el-input v-model="form.ownerName" placeholder="与权证一致" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="评估机构">
              <el-input v-model="form.appraiser" placeholder="评估公司名称" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="评估价值" prop="appraisedValue">
              <el-input-number v-model="form.appraisedValue" :min="0" :precision="2" :step="10000" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="抵押率(%)" prop="mortgageRate">
              <el-input-number v-model="form.mortgageRate" :min="0" :max="100" :precision="2" :step="5" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="担保债权">
              <el-input-number v-model="form.guaranteedAmount" :min="0" :precision="2" :step="10000" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="评估基准日">
              <el-date-picker v-model="form.valuationDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="登记状态">
              <el-select v-model="form.registerStatus" style="width: 100%">
                <el-option v-for="item in registerStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="登记日期">
              <el-date-picker v-model="form.registerDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="保险到期日">
              <el-date-picker v-model="form.insuranceExpireDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="下次重估日">
              <el-date-picker v-model="form.revaluationDueDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="押品状态">
              <el-select v-model="form.status" style="width: 100%">
                <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="备注">
              <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <div class="form-preview">
              <span>可担保额度：<b>{{ formatMoney(previewAvailable) }}</b></span>
              <span>担保覆盖率：<b>{{ previewCoverage }}%</b></span>
            </div>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleSubmit">确定</el-button>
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
  getCollateralList, createCollateral, updateCollateral, deleteCollateral, getPostLoanSummary
} from '@/api/postloan'
import { exportCsv, formatMoney, formatDate } from '@/utils/export'

const collateralTypeOptions = [
  { value: 'LAND_HOUSE', label: '土地房产' },
  { value: 'EQUIPMENT', label: '机器设备' },
  { value: 'VEHICLE', label: '车辆' },
  { value: 'DEPOSIT', label: '保证金存款' },
  { value: 'STOCK', label: '股权/股票' },
  { value: 'RECEIVABLE', label: '应收账款' },
  { value: 'OTHER', label: '其他' }
]
const statusOptions = [
  { value: 'VALID', label: '有效' },
  { value: 'EXPIRED', label: '已过期' },
  { value: 'RELEASED', label: '已释放' }
]
const registerStatusOptions = [
  { value: 'UNREGISTERED', label: '未登记' },
  { value: 'REGISTERED', label: '已登记' },
  { value: 'RELEASED', label: '已解押' }
]

const emptyForm = () => ({
  collateralId: null,
  customerId: '',
  collateralType: 'LAND_HOUSE',
  collateralName: '',
  ownershipNo: '',
  ownerName: '',
  currency: 'CNY',
  appraisedValue: null,
  mortgageRate: 70,
  guaranteedAmount: 0,
  valuationDate: '',
  appraiser: '',
  registerStatus: 'UNREGISTERED',
  registerDate: '',
  insuranceExpireDate: '',
  revaluationDueDate: '',
  status: 'VALID',
  remark: ''
})

export default {
  name: 'CollateralList',
  components: { StatCards },
  setup() {
    const searchForm = reactive({ customerId: '', collateralType: '', status: '', keyword: '' })
    const list = ref([])
    const loading = ref(false)
    const summary = ref({})
    const customers = ref([])
    const pagination = reactive({ page: 1, pageSize: 10, total: 0 })

    const dialogVisible = ref(false)
    const submitting = ref(false)
    const formRef = ref(null)
    const form = ref(emptyForm())

    const rules = {
      customerId: [{ required: true, message: '请选择客户', trigger: 'change' }],
      collateralType: [{ required: true, message: '请选择押品类型', trigger: 'change' }],
      collateralName: [{ required: true, message: '请输入押品名称', trigger: 'blur' }],
      appraisedValue: [{ required: true, message: '请输入评估价值', trigger: 'blur' }],
      mortgageRate: [{ required: true, message: '请输入抵押率', trigger: 'blur' }]
    }

    const previewAvailable = computed(() => {
      const value = Number(form.value.appraisedValue || 0)
      const rate = Number(form.value.mortgageRate || 0)
      return (value * rate / 100).toFixed(2)
    })
    const previewCoverage = computed(() => {
      const value = Number(form.value.appraisedValue || 0)
      const guaranteed = Number(form.value.guaranteedAmount || 0)
      if (value <= 0) return '0.00'
      return (guaranteed * 100 / value).toFixed(2)
    })

    const statItems = computed(() => [
      { label: '押品数量', value: summary.value.collateralCount ?? 0, unit: '件', icon: 'Files', tone: 'brand' },
      { label: '评估价值合计', value: formatMoney(summary.value.appraisedValue), unit: '元', icon: 'Money', tone: 'info' },
      { label: '担保债权合计', value: formatMoney(summary.value.guaranteedAmount), unit: '元', icon: 'Wallet', tone: 'warning' },
      { label: '担保覆盖率', value: summary.value.guaranteeCoverageRate ?? 0, unit: '%', icon: 'PieChart', tone: 'success', hint: '担保债权 / 评估价值' },
      { label: '30天内待重估', value: summary.value.collateralDueSoon ?? 0, unit: '件', icon: 'AlarmClock', tone: 'danger' }
    ])

    const loadSummary = async () => {
      try {
        const res = await getPostLoanSummary()
        summary.value = res.data || {}
      } catch (e) { /* 汇总非关键，失败静默 */ }
    }

    const loadList = async () => {
      loading.value = true
      try {
        const res = await getCollateralList({
          page: pagination.page,
          pageSize: pagination.pageSize,
          customerId: searchForm.customerId || undefined,
          collateralType: searchForm.collateralType || undefined,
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

    const handleSearch = () => {
      pagination.page = 1
      loadList()
    }
    const handleReset = () => {
      Object.assign(searchForm, { customerId: '', collateralType: '', status: '', keyword: '' })
      pagination.page = 1
      loadList()
    }
    const handleSizeChange = () => {
      pagination.page = 1
      loadList()
    }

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
          if (form.value.collateralId) {
            await updateCollateral(form.value.collateralId, form.value)
            ElMessage.success('押品信息已更新')
          } else {
            await createCollateral(form.value)
            ElMessage.success('押品已新增')
          }
          dialogVisible.value = false
          loadList()
          loadSummary()
        } finally {
          submitting.value = false
        }
      })
    }
    const handleDelete = (row) => {
      ElMessageBox.confirm(`确认删除押品「${row.collateralName}」？`, '删除确认', { type: 'warning' })
        .then(async () => {
          await deleteCollateral(row.collateralId)
          ElMessage.success('已删除')
          loadList()
          loadSummary()
        })
        .catch(() => {})
    }

    const handleExport = () => {
      const ok = exportCsv('押品台账', [
        { label: '押品编号', prop: 'collateralNo' },
        { label: '客户编号', prop: 'customerId' },
        { label: '客户名称', prop: 'customerName' },
        { label: '押品类型', formatter: row => collateralTypeLabel(row.collateralType) },
        { label: '押品名称', prop: 'collateralName' },
        { label: '评估价值', formatter: row => row.appraisedValue },
        { label: '抵押率(%)', formatter: row => row.mortgageRate },
        { label: '可担保额度', formatter: row => row.availableGuaranteeAmount },
        { label: '担保债权', formatter: row => row.guaranteedAmount },
        { label: '覆盖率(%)', formatter: row => row.coverageRate },
        { label: '登记状态', formatter: row => registerStatusLabel(row.registerStatus) },
        { label: '押品状态', formatter: row => statusLabel(row.status) },
        { label: '下次重估日', formatter: row => formatDate(row.revaluationDueDate) }
      ], list.value)
      if (!ok) ElMessage.warning('当前筛选结果为空，暂无可导出数据')
    }

    const collateralTypeLabel = (value) =>
      (collateralTypeOptions.find(item => item.value === value) || {}).label || value || '—'
    const statusLabel = (value) =>
      (statusOptions.find(item => item.value === value) || {}).label || value || '—'
    const registerStatusLabel = (value) =>
      (registerStatusOptions.find(item => item.value === value) || {}).label || value || '—'
    const statusTagType = (value) => ({ VALID: 'success', EXPIRED: 'danger', RELEASED: 'info' }[value] || 'info')
    const registerTagType = (value) => ({ REGISTERED: 'success', RELEASED: 'warning', UNREGISTERED: 'info' }[value] || 'info')
    const coverageClass = (value) => (Number(value) >= 100 ? 'text-success' : Number(value) >= 70 ? '' : 'text-danger')
    const isRevaluationDue = (value) => {
      if (!value) return false
      const due = new Date(String(value).substring(0, 10)).getTime()
      return due - Date.now() <= 30 * 24 * 3600 * 1000
    }

    onMounted(async () => {
      loadSummary()
      loadList()
      try {
        customers.value = await getAllCustomers()
      } catch (e) { customers.value = [] }
    })

    return {
      searchForm, list, loading, summary, customers, pagination, dialogVisible, submitting, formRef, form, rules,
      collateralTypeOptions, statusOptions, registerStatusOptions,
      statItems, previewAvailable, previewCoverage,
      loadSummary, loadList, handleSearch, handleReset, handleSizeChange,
      openCreate, openEdit, handleSubmit, handleDelete, handleExport,
      collateralTypeLabel, statusLabel, registerStatusLabel, statusTagType, registerTagType,
      coverageClass, isRevaluationDue, formatMoney, formatDate
    }
  }
}
</script>

<style lang="scss" scoped>
.collateral-caliber-notice {
  margin-bottom: 14px;
  padding: 8px 14px;
  border-radius: 8px;
  border: 1px solid var(--ft-primary-border);
  background: var(--ft-primary-soft);
  color: var(--ld-ink-700);
  font-size: 12.5px;
  line-height: 1.5;
}
.cell-strong { font-weight: 500; color: var(--ld-ink-900); }
.cell-sub { color: var(--ld-ink-400); font-size: 11px; }
.text-success { color: var(--mitigation-solid); font-weight: 600; }
.text-danger { color: var(--danger); font-weight: 600; }
.form-preview {
  display: flex;
  gap: 28px;
  padding: 12px 16px;
  border-radius: 6px;
  background: var(--ld-brand-50);
  color: var(--ld-ink-700);
  font-size: 13px;
  b { color: var(--ld-brand-900); font-variant-numeric: tabular-nums; }
}
</style>
