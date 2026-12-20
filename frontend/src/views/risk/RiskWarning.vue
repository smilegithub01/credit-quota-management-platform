<template>
  <div class="risk-warning-container">
    <div class="search-area">
      <el-form :model="searchForm" inline label-width="90px">
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="客户编号">
              <el-input v-model="searchForm.customerId" placeholder="请输入客户编号" clearable @keyup.enter="handleSearch" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="风险等级">
              <el-select v-model="searchForm.riskLevel" placeholder="请选择" clearable>
                <el-option v-for="item in riskLevelOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="预警状态">
              <el-select v-model="searchForm.status" placeholder="请选择" clearable>
                <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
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
      <el-button type="primary" @click="handleCreateWarning">
        <el-icon><Plus /></el-icon>
        新建预警
      </el-button>
      <el-button @click="handleExport">
        <el-icon><Download /></el-icon>
        导出
      </el-button>
    </div>

    <div class="table-area">
      <el-table :data="riskList" v-loading="loading" stripe style="width: 100%" empty-text="暂无数据">
        <el-table-column prop="warningId" label="预警编号" width="100" />
        <el-table-column prop="customerName" label="客户" min-width="140" show-overflow-tooltip />
        <el-table-column prop="warningType" label="预警类型" width="130" />
        <el-table-column prop="warningTitle" label="预警标题" min-width="160" show-overflow-tooltip />
        <el-table-column prop="riskLevel" label="风险等级" width="110">
          <template #default="{ row }">
            <el-tag :type="getRiskLevelTagType(row.riskLevel)">{{ getRiskLevelLabel(row.riskLevel) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="warningContent" label="预警内容" min-width="200" show-overflow-tooltip />
        <el-table-column label="预警日期" width="160">
          <template #default="{ row }">{{ formatDateTime(row.warningDate) }}</template>
        </el-table-column>
        <el-table-column prop="warningStatus" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="getStatusTagType(row.warningStatus)">{{ getStatusLabel(row.warningStatus) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="180" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="handleView(row)">详情</el-button>
            <el-button
              size="small"
              type="primary"
              :disabled="row.warningStatus === 'HANDLED'"
              @click="handleHandle(row)"
            >处理</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pagination-area">
        <el-pagination
          v-model:current-page="pagination.currentPage"
          v-model:page-size="pagination.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="pagination.total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="handleCurrentChange"
        />
      </div>
    </div>

    <!-- 新建预警 -->
    <el-dialog v-model="createDialogVisible" title="新建风险预警" width="620px" destroy-on-close>
      <el-form ref="createFormRef" :model="createForm" :rules="createRules" label-width="100px">
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="客户编号" prop="customerId">
              <el-input v-model="createForm.customerId" placeholder="客户编号" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="预警类型" prop="warningType">
              <el-input v-model="createForm.warningType" placeholder="如 额度超限" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="风险等级" prop="riskLevel">
              <el-select v-model="createForm.riskLevel" style="width: 100%">
                <el-option v-for="item in riskLevelOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="预警日期" prop="warningDate">
              <el-date-picker
                v-model="createForm.warningDate"
                type="datetime"
                value-format="YYYY-MM-DDTHH:mm:ss"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="预警标题" prop="warningTitle">
          <el-input v-model="createForm.warningTitle" />
        </el-form-item>
        <el-form-item label="预警内容" prop="warningContent">
          <el-input v-model="createForm.warningContent" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleCreateSubmit">确定</el-button>
      </template>
    </el-dialog>

    <!-- 处理预警 -->
    <el-dialog v-model="handleDialogVisible" title="处理风险预警" width="520px" destroy-on-close>
      <el-form ref="handleFormRef" :model="handleForm" :rules="handleRules" label-width="100px">
        <el-form-item label="处理人" prop="handler">
          <el-input v-model="handleForm.handler" />
        </el-form-item>
        <el-form-item label="处理状态" prop="warningStatus">
          <el-select v-model="handleForm.warningStatus" style="width: 100%">
            <el-option label="处理中" value="HANDLING" />
            <el-option label="已处理" value="HANDLED" />
          </el-select>
        </el-form-item>
        <el-form-item label="处理结果" prop="handleResult">
          <el-input v-model="handleForm.handleResult" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handleDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="handleHandleSubmit">确定</el-button>
      </template>
    </el-dialog>

    <!-- 预警详情 -->
    <el-dialog v-model="detailDialogVisible" title="风险预警详情" width="640px" destroy-on-close>
      <div v-if="currentRisk">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="预警编号">{{ currentRisk.warningId }}</el-descriptions-item>
          <el-descriptions-item label="客户">{{ currentRisk.customerName }} ({{ currentRisk.customerId }})</el-descriptions-item>
          <el-descriptions-item label="预警类型">{{ currentRisk.warningType || '-' }}</el-descriptions-item>
          <el-descriptions-item label="风险等级">
            <el-tag :type="getRiskLevelTagType(currentRisk.riskLevel)">{{ getRiskLevelLabel(currentRisk.riskLevel) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="预警标题" :span="2">{{ currentRisk.warningTitle || '-' }}</el-descriptions-item>
          <el-descriptions-item label="预警内容" :span="2">{{ currentRisk.warningContent || '-' }}</el-descriptions-item>
          <el-descriptions-item label="预警日期">{{ formatDateTime(currentRisk.warningDate) }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="getStatusTagType(currentRisk.warningStatus)">{{ getStatusLabel(currentRisk.warningStatus) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="处理人">{{ currentRisk.handler || '-' }}</el-descriptions-item>
          <el-descriptions-item label="处理时间">{{ formatDateTime(currentRisk.handleTime) }}</el-descriptions-item>
          <el-descriptions-item label="处理结果" :span="2">{{ currentRisk.handleResult || '-' }}</el-descriptions-item>
        </el-descriptions>
      </div>
      <template #footer>
        <el-button @click="detailDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getRiskWarningList, createRiskWarning, handleRiskWarning } from '@/api/risk'
import { exportCsv, formatDateTime } from '@/utils/export'

const emptyCreateForm = () => ({
  customerId: '',
  warningType: '',
  warningCode: `WARN-${Date.now()}`,
  warningTitle: '',
  warningContent: '',
  riskLevel: 'MEDIUM',
  warningStatus: 'UNHANDLED',
  warningDate: new Date().toISOString().substring(0, 19)
})

export default {
  name: 'RiskWarning',
  setup() {
    const searchForm = reactive({
      customerId: '',
      riskLevel: '',
      status: ''
    })

    const riskList = ref([])
    const loading = ref(false)
    const submitting = ref(false)

    const pagination = reactive({
      currentPage: 1,
      pageSize: 10,
      total: 0
    })

    const currentRisk = ref(null)
    const detailDialogVisible = ref(false)

    const createDialogVisible = ref(false)
    const createFormRef = ref(null)
    const createForm = ref(emptyCreateForm())

    const handleDialogVisible = ref(false)
    const handleFormRef = ref(null)
    const handleTarget = ref(null)
    const handleForm = reactive({ handler: '', warningStatus: 'HANDLED', handleResult: '' })

    const riskLevelOptions = [
      { value: 'LOW', label: '低风险' },
      { value: 'MEDIUM', label: '中风险' },
      { value: 'HIGH', label: '高风险' },
      { value: 'CRITICAL', label: '危急风险' }
    ]

    const statusOptions = [
      { value: 'UNHANDLED', label: '未处理' },
      { value: 'HANDLING', label: '处理中' },
      { value: 'HANDLED', label: '已处理' }
    ]

    const createRules = {
      customerId: [{ required: true, message: '请输入客户编号', trigger: 'blur' }],
      warningType: [{ required: true, message: '请输入预警类型', trigger: 'blur' }],
      warningTitle: [{ required: true, message: '请输入预警标题', trigger: 'blur' }],
      warningContent: [{ required: true, message: '请输入预警内容', trigger: 'blur' }],
      riskLevel: [{ required: true, message: '请选择风险等级', trigger: 'change' }]
    }

    const handleRules = {
      handler: [{ required: true, message: '请输入处理人', trigger: 'blur' }],
      warningStatus: [{ required: true, message: '请选择处理状态', trigger: 'change' }],
      handleResult: [{ required: true, message: '请输入处理结果', trigger: 'blur' }]
    }

    const getRiskListData = async () => {
      loading.value = true
      try {
        const params = {
          page: pagination.currentPage,
          size: pagination.pageSize
        }
        if (searchForm.customerId) params.customerId = searchForm.customerId
        if (searchForm.riskLevel) params.riskLevel = searchForm.riskLevel
        if (searchForm.status) params.status = searchForm.status
        const response = await getRiskWarningList(params)
        riskList.value = (response.data && response.data.list) || []
        pagination.total = (response.data && response.data.total) || 0
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        loading.value = false
      }
    }

    const handleSearch = () => {
      pagination.currentPage = 1
      getRiskListData()
    }

    const handleReset = () => {
      searchForm.customerId = ''
      searchForm.riskLevel = ''
      searchForm.status = ''
      pagination.currentPage = 1
      getRiskListData()
    }

    const handleView = (row) => {
      currentRisk.value = row
      detailDialogVisible.value = true
    }

    const handleCreateWarning = () => {
      createForm.value = emptyCreateForm()
      createDialogVisible.value = true
    }

    const handleCreateSubmit = async () => {
      if (!createFormRef.value) return
      const valid = await createFormRef.value.validate().catch(() => false)
      if (!valid) return
      submitting.value = true
      try {
        await createRiskWarning(createForm.value)
        ElMessage.success('预警创建成功')
        createDialogVisible.value = false
        getRiskListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        submitting.value = false
      }
    }

    const handleHandle = (row) => {
      handleTarget.value = row
      handleForm.handler = ''
      handleForm.warningStatus = 'HANDLED'
      handleForm.handleResult = ''
      handleDialogVisible.value = true
    }

    const handleHandleSubmit = async () => {
      if (!handleFormRef.value || !handleTarget.value) return
      const valid = await handleFormRef.value.validate().catch(() => false)
      if (!valid) return
      submitting.value = true
      try {
        await handleRiskWarning(handleTarget.value.warningId, { ...handleForm })
        ElMessage.success('预警处理成功')
        handleDialogVisible.value = false
        getRiskListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        submitting.value = false
      }
    }

    const handleExport = () => {
      const ok = exportCsv(
        '风险预警',
        [
          { label: '预警编号', prop: 'warningId' },
          { label: '客户', prop: 'customerName' },
          { label: '预警类型', prop: 'warningType' },
          { label: '预警标题', prop: 'warningTitle' },
          { label: '风险等级', formatter: row => getRiskLevelLabel(row.riskLevel) },
          { label: '状态', formatter: row => getStatusLabel(row.warningStatus) },
          { label: '预警日期', formatter: row => formatDateTime(row.warningDate) }
        ],
        riskList.value
      )
      if (!ok) ElMessage.warning('当前没有可导出的数据')
    }

    const handleSizeChange = (size) => {
      pagination.pageSize = size
      pagination.currentPage = 1
      getRiskListData()
    }

    const handleCurrentChange = (page) => {
      pagination.currentPage = page
      getRiskListData()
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

    const getStatusTagType = (status) => {
      switch (status) {
        case 'UNHANDLED': return 'danger'
        case 'HANDLING': return 'warning'
        case 'HANDLED': return 'success'
        default: return 'info'
      }
    }

    const getStatusLabel = (status) => {
      const option = statusOptions.find(item => item.value === status)
      return option ? option.label : (status || '-')
    }

    onMounted(() => {
      getRiskListData()
    })

    return {
      searchForm,
      riskList,
      loading,
      submitting,
      pagination,
      currentRisk,
      detailDialogVisible,
      createDialogVisible,
      createFormRef,
      createForm,
      handleDialogVisible,
      handleFormRef,
      handleForm,
      riskLevelOptions,
      statusOptions,
      createRules,
      handleRules,
      handleSearch,
      handleReset,
      handleView,
      handleCreateWarning,
      handleCreateSubmit,
      handleHandle,
      handleHandleSubmit,
      handleExport,
      handleSizeChange,
      handleCurrentChange,
      getRiskLevelTagType,
      getRiskLevelLabel,
      getStatusTagType,
      getStatusLabel,
      formatDateTime
    }
  }
}
</script>

<style lang="scss" scoped>
.risk-warning-container {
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
