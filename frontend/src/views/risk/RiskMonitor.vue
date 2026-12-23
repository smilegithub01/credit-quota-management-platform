<template>
  <div class="risk-monitor-container">
    <div class="search-area">
      <el-form :model="searchForm" inline label-width="90px">
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="客户编号">
              <el-input v-model="searchForm.customerId" placeholder="请输入客户编号" clearable @keyup.enter="handleSearch" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="指标类型">
              <el-select v-model="searchForm.indexType" placeholder="请选择" clearable>
                <el-option v-for="item in indexTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item>
              <el-button type="primary" @click="handleSearch">搜索</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
    </div>

    <div class="top-operation">
      <el-button type="primary" @click="handleCreateIndex">
        <el-icon><Plus /></el-icon>
        新建指标
      </el-button>
      <el-button :loading="checking" @click="handleCheckAll">
        <el-icon><Refresh /></el-icon>
        全部检查
      </el-button>
    </div>

    <div class="dashboard-cards">
      <el-row :gutter="20">
        <el-col :xs="12" :sm="6">
          <el-card class="dashboard-card">
            <div class="card-content">
              <div class="card-icon low-risk"><el-icon><TrendCharts /></el-icon></div>
              <div class="card-info">
                <div class="card-number">{{ summary.lowRiskCount }}</div>
                <div class="card-label">低风险</div>
              </div>
            </div>
          </el-card>
        </el-col>
        <el-col :xs="12" :sm="6">
          <el-card class="dashboard-card">
            <div class="card-content">
              <div class="card-icon medium-risk"><el-icon><Warning /></el-icon></div>
              <div class="card-info">
                <div class="card-number">{{ summary.mediumRiskCount }}</div>
                <div class="card-label">中风险</div>
              </div>
            </div>
          </el-card>
        </el-col>
        <el-col :xs="12" :sm="6">
          <el-card class="dashboard-card">
            <div class="card-content">
              <div class="card-icon high-risk"><el-icon><CircleClose /></el-icon></div>
              <div class="card-info">
                <div class="card-number">{{ summary.highRiskCount }}</div>
                <div class="card-label">高风险</div>
              </div>
            </div>
          </el-card>
        </el-col>
        <el-col :xs="12" :sm="6">
          <el-card class="dashboard-card">
            <div class="card-content">
              <div class="card-icon critical-risk"><el-icon><CircleCloseFilled /></el-icon></div>
              <div class="card-info">
                <div class="card-number">{{ summary.criticalRiskCount }}</div>
                <div class="card-label">危急风险</div>
              </div>
            </div>
          </el-card>
        </el-col>
      </el-row>
    </div>

    <div class="table-area">
      <el-table :data="pagedList" v-loading="loading" stripe style="width: 100%" empty-text="暂无数据">
        <el-table-column prop="indexId" label="指标编号" width="100" />
        <el-table-column prop="customerName" label="客户" min-width="140" show-overflow-tooltip />
        <el-table-column prop="indexType" label="指标类型" width="140">
          <template #default="{ row }">{{ getIndexTypeLabel(row.indexType) }}</template>
        </el-table-column>
        <el-table-column prop="indexName" label="指标名称" min-width="140" show-overflow-tooltip />
        <el-table-column prop="indexValue" label="指标值" width="110" align="right">
          <template #default="{ row }">{{ row.indexValue }} {{ row.indexUnit || '' }}</template>
        </el-table-column>
        <el-table-column prop="thresholdValue" label="阈值" width="110" align="right">
          <template #default="{ row }">{{ row.thresholdValue }} {{ row.indexUnit || '' }}</template>
        </el-table-column>
        <el-table-column prop="riskLevel" label="风险等级" width="110">
          <template #default="{ row }">
            <el-tag :type="getRiskLevelTagType(row.riskLevel)">{{ getRiskLevelLabel(row.riskLevel) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="计算日期" width="160">
          <template #default="{ row }">{{ formatDateTime(row.calcDate) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="handleView(row)">详情</el-button>
            <el-button size="small" type="primary" @click="handleEdit(row)">编辑</el-button>
            <el-button size="small" @click="handleCheck(row)">检查</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-area">
        <el-pagination
          v-model:current-page="pagination.currentPage"
          v-model:page-size="pagination.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="filteredList.length"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="handleCurrentChange"
        />
      </div>
    </div>

    <!-- 新建/编辑指标 -->
    <el-dialog v-model="formVisible" :title="formMode === 'create' ? '新建风险指标' : '编辑风险指标'" width="640px" destroy-on-close>
      <el-form ref="indexFormRef" :model="indexForm" :rules="indexRules" label-width="100px">
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="客户编号" prop="customerId">
              <el-input v-model="indexForm.customerId" :disabled="formMode !== 'create'" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="指标类型" prop="indexType">
              <el-select v-model="indexForm.indexType" style="width: 100%">
                <el-option v-for="item in indexTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="指标代码" prop="indexCode">
              <el-input v-model="indexForm.indexCode" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="指标名称" prop="indexName">
              <el-input v-model="indexForm.indexName" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="指标值" prop="indexValue">
              <el-input-number v-model="indexForm.indexValue" :precision="2" :controls="false" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="指标单位" prop="indexUnit">
              <el-input v-model="indexForm.indexUnit" placeholder="如 %、倍" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="阈值" prop="thresholdValue">
              <el-input-number v-model="indexForm.thresholdValue" :precision="2" :controls="false" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="风险等级" prop="riskLevel">
              <el-select v-model="indexForm.riskLevel" style="width: 100%">
                <el-option v-for="item in riskLevelOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="计算日期" prop="calcDate">
          <el-date-picker v-model="indexForm.calcDate" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" style="width: 100%" />
        </el-form-item>
        <el-form-item label="计算方式" prop="calcMethod">
          <el-input v-model="indexForm.calcMethod" />
        </el-form-item>
        <el-form-item label="数据来源" prop="dataSource">
          <el-input v-model="indexForm.dataSource" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleSubmit">保存</el-button>
      </template>
    </el-dialog>

    <!-- 指标详情 -->
    <el-dialog v-model="detailVisible" title="风险指标详情" width="600px" destroy-on-close>
      <el-descriptions v-if="currentIndex" :column="2" border>
        <el-descriptions-item label="指标编号">{{ currentIndex.indexId }}</el-descriptions-item>
        <el-descriptions-item label="客户">{{ currentIndex.customerName }} ({{ currentIndex.customerId }})</el-descriptions-item>
        <el-descriptions-item label="指标类型">{{ getIndexTypeLabel(currentIndex.indexType) }}</el-descriptions-item>
        <el-descriptions-item label="指标名称">{{ currentIndex.indexName }}</el-descriptions-item>
        <el-descriptions-item label="指标值">{{ currentIndex.indexValue }} {{ currentIndex.indexUnit || '' }}</el-descriptions-item>
        <el-descriptions-item label="阈值">{{ currentIndex.thresholdValue }} {{ currentIndex.indexUnit || '' }}</el-descriptions-item>
        <el-descriptions-item label="风险等级">
          <el-tag :type="getRiskLevelTagType(currentIndex.riskLevel)">{{ getRiskLevelLabel(currentIndex.riskLevel) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="计算日期">{{ formatDateTime(currentIndex.calcDate) }}</el-descriptions-item>
        <el-descriptions-item label="计算方式">{{ currentIndex.calcMethod || '-' }}</el-descriptions-item>
        <el-descriptions-item label="数据来源">{{ currentIndex.dataSource || '-' }}</el-descriptions-item>
      </el-descriptions>
      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import {
  getRiskMonitoringIndex,
  createRiskMonitoringIndex,
  updateRiskMonitoringIndex,
  checkRiskIndex,
  checkAllRiskIndexes
} from '@/api/risk'
import { formatDateTime } from '@/utils/export'

const emptyIndexForm = () => ({
  indexId: null,
  customerId: '',
  indexType: 'LOAN_TO_VALUE',
  indexCode: `IDX-${Date.now()}`,
  indexName: '',
  indexValue: 0,
  indexUnit: '%',
  thresholdValue: 0,
  riskLevel: 'LOW',
  calcDate: new Date().toISOString().substring(0, 19),
  calcMethod: '',
  dataSource: ''
})

export default {
  name: 'RiskMonitor',
  setup() {
    const searchForm = reactive({
      customerId: '',
      indexType: ''
    })

    const monitorList = ref([])
    const loading = ref(false)
    const checking = ref(false)
    const submitting = ref(false)

    const pagination = reactive({
      currentPage: 1,
      pageSize: 10
    })

    const summary = reactive({
      lowRiskCount: 0,
      mediumRiskCount: 0,
      highRiskCount: 0,
      criticalRiskCount: 0
    })

    const detailVisible = ref(false)
    const currentIndex = ref(null)

    const formVisible = ref(false)
    const formMode = ref('create')
    const indexFormRef = ref(null)
    const indexForm = ref(emptyIndexForm())

    const indexTypeOptions = [
      { value: 'LOAN_TO_VALUE', label: '贷款价值比' },
      { value: 'DEBT_TO_ASSET_RATIO', label: '资产负债率' },
      { value: 'CURRENT_RATIO', label: '流动比率' },
      { value: 'QUICK_RATIO', label: '速动比率' },
      { value: 'INTEREST_COVERAGE_RATIO', label: '利息保障倍数' },
      { value: 'DEBT_SERVICE_RATIO', label: '债务偿付比率' }
    ]

    const riskLevelOptions = [
      { value: 'LOW', label: '低风险' },
      { value: 'MEDIUM', label: '中风险' },
      { value: 'HIGH', label: '高风险' },
      { value: 'CRITICAL', label: '危急风险' }
    ]

    const indexRules = {
      customerId: [{ required: true, message: '请输入客户编号', trigger: 'blur' }],
      indexType: [{ required: true, message: '请选择指标类型', trigger: 'change' }],
      indexCode: [{ required: true, message: '请输入指标代码', trigger: 'blur' }],
      indexName: [{ required: true, message: '请输入指标名称', trigger: 'blur' }],
      riskLevel: [{ required: true, message: '请选择风险等级', trigger: 'change' }],
      calcDate: [{ required: true, message: '请选择计算日期', trigger: 'change' }]
    }

    // 前端过滤后的指标列表（后端 /risk-indexes 返回全量）
    const filteredList = computed(() => {
      return monitorList.value.filter(item => {
        if (searchForm.customerId && item.customerId !== searchForm.customerId) return false
        if (searchForm.indexType && item.indexType !== searchForm.indexType) return false
        return true
      })
    })

    const pagedList = computed(() => {
      const start = (pagination.currentPage - 1) * pagination.pageSize
      return filteredList.value.slice(start, start + pagination.pageSize)
    })

    const updateSummary = () => {
      const list = filteredList.value
      summary.lowRiskCount = list.filter(item => item.riskLevel === 'LOW').length
      summary.mediumRiskCount = list.filter(item => item.riskLevel === 'MEDIUM').length
      summary.highRiskCount = list.filter(item => item.riskLevel === 'HIGH').length
      summary.criticalRiskCount = list.filter(item => item.riskLevel === 'CRITICAL').length
    }

    const getRiskMonitorData = async () => {
      loading.value = true
      try {
        const response = await getRiskMonitoringIndex()
        monitorList.value = (response.data && response.data.list) || []
        updateSummary()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        loading.value = false
      }
    }

    const handleSearch = () => {
      pagination.currentPage = 1
      updateSummary()
    }

    const handleReset = () => {
      searchForm.customerId = ''
      searchForm.indexType = ''
      pagination.currentPage = 1
      updateSummary()
    }

    const handleView = (row) => {
      currentIndex.value = row
      detailVisible.value = true
    }

    const handleCreateIndex = () => {
      formMode.value = 'create'
      indexForm.value = emptyIndexForm()
      formVisible.value = true
    }

    const handleEdit = (row) => {
      formMode.value = 'edit'
      indexForm.value = { ...emptyIndexForm(), ...row }
      formVisible.value = true
    }

    const handleSubmit = async () => {
      if (!indexFormRef.value) return
      const valid = await indexFormRef.value.validate().catch(() => false)
      if (!valid) return
      submitting.value = true
      try {
        if (formMode.value === 'create') {
          await createRiskMonitoringIndex(indexForm.value)
          ElMessage.success('指标创建成功')
        } else {
          await updateRiskMonitoringIndex(indexForm.value)
          ElMessage.success('指标更新成功')
        }
        formVisible.value = false
        getRiskMonitorData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        submitting.value = false
      }
    }

    const handleCheck = async (row) => {
      try {
        const response = await checkRiskIndex(row.customerId)
        const exceeded = Array.isArray(response.data) ? response.data : []
        if (exceeded.length > 0) {
          ElMessage.warning(`发现 ${exceeded.length} 项指标超过阈值`)
        } else {
          ElMessage.success('检查完成，指标均正常')
        }
        getRiskMonitorData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      }
    }

    const handleCheckAll = async () => {
      checking.value = true
      try {
        const response = await checkAllRiskIndexes()
        const exceeded = Array.isArray(response.data) ? response.data : []
        if (exceeded.length > 0) {
          ElMessage.warning(`批量检查完成，发现 ${exceeded.length} 项指标超过阈值`)
        } else {
          ElMessage.success('批量检查完成，指标均正常')
        }
        getRiskMonitorData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        checking.value = false
      }
    }

    const handleSizeChange = (size) => {
      pagination.pageSize = size
      pagination.currentPage = 1
    }

    const handleCurrentChange = (page) => {
      pagination.currentPage = page
    }

    const getIndexTypeLabel = (type) => {
      const option = indexTypeOptions.find(item => item.value === type)
      return option ? option.label : (type || '-')
    }

    const getRiskLevelTagType = (level) => {
      switch (level) {
        case 'LOW': return 'success'
        case 'MEDIUM': return 'warning'
        case 'HIGH': return 'danger'
        case 'CRITICAL': return 'danger'
        default: return 'info'
      }
    }

    const getRiskLevelLabel = (level) => {
      const option = riskLevelOptions.find(item => item.value === level)
      return option ? option.label : (level || '-')
    }

    onMounted(() => {
      getRiskMonitorData()
    })

    return {
      searchForm,
      monitorList,
      filteredList,
      pagedList,
      loading,
      checking,
      submitting,
      pagination,
      summary,
      detailVisible,
      currentIndex,
      formVisible,
      formMode,
      indexFormRef,
      indexForm,
      indexTypeOptions,
      riskLevelOptions,
      indexRules,
      handleSearch,
      handleReset,
      handleView,
      handleCreateIndex,
      handleEdit,
      handleSubmit,
      handleCheck,
      handleCheckAll,
      handleSizeChange,
      handleCurrentChange,
      getIndexTypeLabel,
      getRiskLevelTagType,
      getRiskLevelLabel,
      formatDateTime
    }
  }
}
</script>

<style lang="scss" scoped>
.risk-monitor-container {
  .search-area {
    background: var(--surface, #FFFFFF);
    padding: 20px;
    border-radius: 6px;
    border: 1px solid #e5e6eb;
    box-shadow: 0 1px 2px 0 rgba(0, 0, 0, 0.03), 0 1px 6px -1px rgba(0, 0, 0, 0.02);
    margin-bottom: 20px;
  }

  .top-operation {
    margin-bottom: 20px;
    display: flex;
    gap: 10px;
    flex-wrap: wrap;
  }

  .dashboard-cards {
    margin-bottom: 20px;
  }

  .dashboard-card {
    height: 100px;
    cursor: pointer;

    .card-content {
      display: flex;
      align-items: center;
      justify-content: space-between;

      .card-icon {
        width: 50px;
        height: 50px;
        border-radius: 50%;
        display: flex;
        align-items: center;
        justify-content: center;
        font-size: 24px;

        &.low-risk { background-color: var(--mitigation-bg); color: var(--mitigation-solid); }
        &.medium-risk { background-color: var(--warn-bg); color: var(--warn-text); }
        &.high-risk { background-color: var(--danger-bg); color: var(--danger); }
        &.critical-risk { background-color: var(--ai-bg); color: var(--ai); }
      }

      .card-info {
        text-align: right;

        .card-number {
          font-size: 24px;
          font-weight: bold;
          color: var(--text);
        }

        .card-label {
          font-size: 14px;
          color: var(--muted);
          margin-top: 4px;
        }
      }
    }
  }

  .table-area {
    background: var(--surface, #FFFFFF);
    padding: 20px;
    border-radius: 6px;
    border: 1px solid #e5e6eb;
    box-shadow: 0 1px 2px 0 rgba(0, 0, 0, 0.03), 0 1px 6px -1px rgba(0, 0, 0, 0.02);
  }

  .pagination-area {
    margin-top: 20px;
    text-align: right;
  }
}
</style>
