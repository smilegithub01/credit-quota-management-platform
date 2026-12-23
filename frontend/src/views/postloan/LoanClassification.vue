<template>
  <div class="postloan-page">
    <div class="page-head">
      <div>
        <h2 class="page-head__title">五级分类</h2>
        <p class="page-head__desc">按监管口径划分正常/关注/次级/可疑/损失，自动计提贷款损失准备</p>
      </div>
      <div class="page-head__actions">
        <el-button @click="loadSummary"><el-icon><Refresh /></el-icon>刷新</el-button>
        <el-button @click="handleExport"><el-icon><Download /></el-icon>导出</el-button>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon>新增分类</el-button>
      </div>
    </div>

    <StatCards :items="statItems" />

    <div class="distribution">
      <span class="distribution__title">五级分类分布</span>
      <div class="distribution__list">
        <span v-for="item in levelSummary" :key="item.value" class="distribution__item" :class="'level-' + item.value.toLowerCase()">
          {{ item.label }}<b>{{ item.count }}</b>
        </span>
      </div>
      <span class="distribution__note">拨备率：正常 1% · 关注 2% · 次级 25% · 可疑 50% · 损失 100%</span>
    </div>

    <div class="search-area">
      <el-form :model="searchForm" inline label-width="80px" @submit.prevent>
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="客户编号">
              <el-input v-model="searchForm.customerId" placeholder="请输入客户编号" clearable @keyup.enter="handleSearch" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="五级分类">
              <el-select v-model="searchForm.fiveLevel" placeholder="全部" clearable>
                <el-option v-for="item in fiveLevelOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="状态">
              <el-select v-model="searchForm.status" placeholder="全部" clearable>
                <el-option label="草稿" value="DRAFT" />
                <el-option label="已确认" value="CONFIRMED" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="关键字">
              <el-input v-model="searchForm.keyword" placeholder="客户名称/分类人" clearable @keyup.enter="handleSearch" />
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
      <el-table :data="list" v-loading="loading" stripe style="width: 100%" empty-text="暂无分类记录">
        <el-table-column label="客户" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="cell-strong">{{ row.customerName || row.customerId }}</div>
            <small class="cell-sub">{{ row.customerId }}</small>
          </template>
        </el-table-column>
        <el-table-column label="分类日期" width="120">
          <template #default="{ row }">{{ formatDate(row.classificationDate) }}</template>
        </el-table-column>
        <el-table-column label="五级分类" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="levelTagType(row.fiveLevel)" effect="dark">{{ levelLabel(row.fiveLevel) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="逾期天数" width="100" align="right">
          <template #default="{ row }">
            <span :class="{ 'text-danger': row.overdueDays > 90 }">{{ row.overdueDays ?? 0 }}</span>
          </template>
        </el-table-column>
        <el-table-column label="风险暴露" width="140" align="right">
          <template #default="{ row }">{{ formatMoney(row.exposureAmount) }}</template>
        </el-table-column>
        <el-table-column label="拨备率" width="90" align="right">
          <template #default="{ row }">{{ row.provisionRate ?? 0 }}%</template>
        </el-table-column>
        <el-table-column label="应计提拨备" width="140" align="right">
          <template #default="{ row }">
            <b class="provision">{{ formatMoney(row.provisionAmount) }}</b>
          </template>
        </el-table-column>
        <el-table-column prop="classifier" label="分类人" width="100">
          <template #default="{ row }">{{ row.classifier || '-' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status === 'CONFIRMED' ? 'success' : 'info'" effect="light">
              {{ row.status === 'CONFIRMED' ? '已确认' : '草稿' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status !== 'CONFIRMED'" size="small" type="primary" @click="handleConfirm(row)">确认</el-button>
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

    <el-dialog v-model="dialogVisible" :title="form.classificationId ? '编辑五级分类' : '新增五级分类'" width="640px" destroy-on-close>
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
            <el-form-item label="分类日期" prop="classificationDate">
              <el-date-picker v-model="form.classificationDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="五级分类" prop="fiveLevel">
              <el-select v-model="form.fiveLevel" style="width: 100%">
                <el-option v-for="item in fiveLevelOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="逾期天数">
              <el-input-number v-model="form.overdueDays" :min="0" :precision="0" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="风险暴露" prop="exposureAmount">
              <el-input-number v-model="form.exposureAmount" :min="0" :precision="2" :step="10000" controls-position="right" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12">
            <el-form-item label="分类人">
              <el-input v-model="form.classifier" placeholder="风险经理" />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="备注">
              <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <div class="form-preview">
              <span>标准拨备率：<b>{{ previewRate }}%</b></span>
              <span>应计提拨备：<b>{{ formatMoney(previewProvision) }}</b></span>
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
  getClassificationList, createClassification, updateClassification, confirmClassification,
  deleteClassification, getPostLoanSummary
} from '@/api/postloan'
import { exportCsv, formatMoney, formatDate } from '@/utils/export'

const fiveLevelOptions = [
  { value: 'NORMAL', label: '正常', rate: 1 },
  { value: 'WATCH', label: '关注', rate: 2 },
  { value: 'SUBSTANDARD', label: '次级', rate: 25 },
  { value: 'DOUBTFUL', label: '可疑', rate: 50 },
  { value: 'LOSS', label: '损失', rate: 100 }
]

const emptyForm = () => ({
  classificationId: null,
  customerId: '',
  classificationDate: new Date().toISOString().substring(0, 10),
  fiveLevel: 'NORMAL',
  overdueDays: 0,
  exposureAmount: null,
  classifier: '',
  remark: ''
})

export default {
  name: 'LoanClassification',
  components: { StatCards },
  setup() {
    const searchForm = reactive({ customerId: '', fiveLevel: '', status: '', keyword: '' })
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
      classificationDate: [{ required: true, message: '请选择分类日期', trigger: 'change' }],
      fiveLevel: [{ required: true, message: '请选择五级分类', trigger: 'change' }],
      exposureAmount: [{ required: true, message: '请输入风险暴露金额', trigger: 'blur' }]
    }

    const previewRate = computed(() =>
      (fiveLevelOptions.find(item => item.value === form.value.fiveLevel) || {}).rate || 0)
    const previewProvision = computed(() =>
      (Number(form.value.exposureAmount || 0) * previewRate.value / 100).toFixed(2))

    const levelSummary = computed(() => {
      const counts = summary.value.classificationCounts || {}
      return fiveLevelOptions.map(item => ({ ...item, count: counts[item.value] ?? 0 }))
    })
    const substandardCount = computed(() =>
      ['SUBSTANDARD', 'DOUBTFUL', 'LOSS'].reduce((sum, key) => sum + Number((summary.value.classificationCounts || {})[key] || 0), 0))

    const statItems = computed(() => [
      { label: '分类记录数', value: summary.value.classificationTotal ?? 0, unit: '条', icon: 'DataAnalysis', tone: 'brand' },
      { label: '风险暴露合计', value: formatMoney(summary.value.exposureAmount), unit: '元', icon: 'Money', tone: 'info' },
      { label: '应计提拨备', value: formatMoney(summary.value.provisionAmount), unit: '元', icon: 'Wallet', tone: 'warning' },
      { label: '次级及以下', value: substandardCount.value, unit: '户', icon: 'WarningFilled', tone: 'danger', hint: '次级 / 可疑 / 损失' }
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
        const res = await getClassificationList({
          page: pagination.page,
          pageSize: pagination.pageSize,
          customerId: searchForm.customerId || undefined,
          fiveLevel: searchForm.fiveLevel || undefined,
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
      Object.assign(searchForm, { customerId: '', fiveLevel: '', status: '', keyword: '' })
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
          if (form.value.classificationId) {
            await updateClassification(form.value.classificationId, form.value)
            ElMessage.success('分类记录已更新')
          } else {
            await createClassification(form.value)
            ElMessage.success('分类记录已创建')
          }
          dialogVisible.value = false
          loadList()
          loadSummary()
        } finally {
          submitting.value = false
        }
      })
    }
    const handleConfirm = (row) => {
      ElMessageBox.confirm(`确认将 ${row.customerName || row.customerId} 的分类结果锁定？`, '确认分类', { type: 'warning' })
        .then(async () => {
          await confirmClassification(row.classificationId)
          ElMessage.success('分类已确认')
          loadList()
          loadSummary()
        })
        .catch(() => {})
    }
    const handleDelete = (row) => {
      ElMessageBox.confirm('确认删除该分类记录？', '删除确认', { type: 'warning' })
        .then(async () => {
          await deleteClassification(row.classificationId)
          ElMessage.success('已删除')
          loadList()
          loadSummary()
        })
        .catch(() => {})
    }

    const handleExport = () => {
      const ok = exportCsv('五级分类', [
        { label: '客户编号', prop: 'customerId' },
        { label: '客户名称', prop: 'customerName' },
        { label: '分类日期', formatter: row => formatDate(row.classificationDate) },
        { label: '五级分类', formatter: row => levelLabel(row.fiveLevel) },
        { label: '逾期天数', formatter: row => row.overdueDays },
        { label: '风险暴露', formatter: row => row.exposureAmount },
        { label: '拨备率(%)', formatter: row => row.provisionRate },
        { label: '应计提拨备', formatter: row => row.provisionAmount },
        { label: '分类人', prop: 'classifier' },
        { label: '状态', formatter: row => (row.status === 'CONFIRMED' ? '已确认' : '草稿') }
      ], list.value)
      if (!ok) ElMessage.warning('当前筛选结果为空，暂无可导出数据')
    }

    const levelLabel = (value) => (fiveLevelOptions.find(item => item.value === value) || {}).label || value || '-'
    const levelTagType = (value) => ({
      NORMAL: 'success', WATCH: 'warning', SUBSTANDARD: 'danger', DOUBTFUL: 'danger', LOSS: 'danger'
    }[value] || 'info')

    onMounted(async () => {
      loadSummary()
      loadList()
      try {
        customers.value = await getAllCustomers()
      } catch (e) { customers.value = [] }
    })

    return {
      searchForm, list, loading, summary, customers, pagination, dialogVisible, submitting, formRef, form, rules,
      fiveLevelOptions, levelSummary, statItems, previewRate, previewProvision,
      loadSummary, loadList, handleSearch, handleReset, handleSizeChange,
      openCreate, openEdit, handleSubmit, handleConfirm, handleDelete, handleExport,
      levelLabel, levelTagType, formatMoney, formatDate
    }
  }
}
</script>

<style lang="scss" scoped>
.cell-strong { font-weight: 500; color: var(--ld-ink-900); }
.cell-sub { color: var(--ld-ink-400); font-size: 11px; }
.text-danger { color: var(--danger); font-weight: 600; }
.provision { color: var(--danger); }

.distribution {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px 20px;
  padding: 12px 18px;
  margin-bottom: 16px;
  background: var(--ld-paper-0);
  border: 1px solid var(--ld-paper-200);
  border-radius: var(--ld-radius-md);
  box-shadow: var(--ld-shadow-1);
  &__title { font-size: 13px; font-weight: 600; color: var(--ld-ink-700); }
  &__list { display: flex; flex-wrap: wrap; gap: 8px; }
  &__item {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    padding: 3px 10px;
    border-radius: 4px;
    font-size: 12px;
    background: var(--ld-paper-50);
    color: var(--ld-ink-700);
    b { font-size: 14px; font-variant-numeric: tabular-nums; }
    &.level-normal { background: var(--mitigation-bg); color: var(--mitigation-solid); }
    &.level-watch { background: var(--warn-bg); color: var(--warn-text); }
    &.level-substandard, &.level-doubtful, &.level-loss { background: var(--danger-bg); color: var(--danger); }
  }
  &__note { margin-left: auto; font-size: 11px; color: var(--ld-ink-400); }
}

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

@media (max-width: 767px) {
  .distribution__note { margin-left: 0; }
}
</style>
