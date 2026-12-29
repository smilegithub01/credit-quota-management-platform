<template>
  <div class="approval-list-container">
    <DemoOnlyBadge
      mode="banner"
      label="运维复核 · 业务审批仅用于演示"
      text="UQMS 审批已收敛为运维复核（调剂 / 解冻 / 差错调账 / 白名单 / 补录）。如涉及授信审批或业务审批中心流转，仅用于演示展示。"
    />
    <div class="search-area">
      <el-form :model="searchForm" inline label-width="90px">
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="业务类型">
              <el-select v-model="searchForm.businessType" placeholder="请选择" clearable>
                <el-option v-for="item in businessTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="流程状态">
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

    <div class="top-operation" style="display:flex;align-items:center;gap:12px;flex-wrap:wrap">
      <span style="display:inline-flex;align-items:center;gap:6px">
        <el-button type="primary" @click="handleStartProcess">
          <el-icon><Plus /></el-icon>
          发起流程
        </el-button>
        <DemoOnlyBadge label="仅用于演示" title="授信审批流转归属信贷审批系统，本入口仅用于演示" />
      </span>
      <span style="display:inline-flex;align-items:center;gap:6px">
        <el-button @click="handleExport">
          <el-icon><Download /></el-icon>
          导出
        </el-button>
        <DemoOnlyBadge label="仅用于演示" title="导出当前列表用于演示核对" />
      </span>
    </div>

    <div class="table-area">
      <el-table class="responsive-table" :data="processList" v-loading="loading" stripe style="width: 100%" empty-text="暂无数据">
        <el-table-column prop="processId" label="流程编号 / 业务类型" width="146">
          <template #default="{ row }">
            {{ row.processId }}
            <span class="cell-secondary">{{ getBusinessTypeLabel(row.businessType) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="processName" label="流程名称" min-width="190" />
        <el-table-column prop="processStatus" label="状态" width="88">
          <template #default="{ row }">
            <el-tag :type="getStatusTagType(row.processStatus)">{{ getStatusLabel(row.processStatus) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="currentNode" label="当前节点" width="106" />
        <el-table-column prop="currentAssignee" label="当前处理人" width="110" />
        <el-table-column label="发起时间" width="112">
          <template #default="{ row }">{{ formatDateTime(row.startTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="206">
          <template #default="{ row }">
            <el-button size="small" @click="handleView(row)">详情</el-button>
            <el-button
              size="small"
              type="primary"
              :disabled="!canApprove(row)"
              @click="handleApprove(row)"
            >批准</el-button>
            <el-button
              size="small"
              type="danger"
              class="reject-action"
              :disabled="!canApprove(row)"
              @click="handleReject(row)"
            >驳回</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div v-show="!loading" class="pagination-area">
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

    <!-- 发起流程 -->
    <el-dialog v-model="startDialogVisible" title="发起审批流程" width="520px" destroy-on-close>
      <el-form ref="startFormRef" :model="startForm" :rules="startRules" label-width="100px">
        <el-form-item label="流程名称" prop="processName">
          <el-input v-model="startForm.processName" placeholder="如 额度调整审批" />
        </el-form-item>
        <el-form-item label="业务类型" prop="businessType">
          <el-select v-model="startForm.businessType" style="width: 100%">
            <el-option v-for="item in businessTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="业务ID" prop="businessId">
          <el-input v-model="startForm.businessId" placeholder="关联业务单据编号" />
        </el-form-item>
        <el-form-item label="优先级">
          <el-select v-model="startForm.priority" style="width: 100%">
            <el-option label="低" value="LOW" />
            <el-option label="普通" value="NORMAL" />
            <el-option label="高" value="HIGH" />
            <el-option label="紧急" value="URGENT" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="startDialogVisible = false">取消</el-button>
        <DemoOnlyBadge title="演示审批提交会更改流程记录" />
        <el-button type="primary" :loading="submitting" @click="handleStartSubmit">确定</el-button>
      </template>
    </el-dialog>

    <!-- 审批意见 -->
    <el-dialog v-model="opinionDialogVisible" :title="opinionTitle" width="480px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="审批意见">
          <el-input v-model="approveOpinion" type="textarea" :rows="3" placeholder="请输入审批意见（可选）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="opinionDialogVisible = false">取消</el-button>
        <DemoOnlyBadge title="演示审批提交会更改流程记录" />
        <el-button type="primary" :loading="submitting" @click="handleOpinionSubmit">确定</el-button>
      </template>
    </el-dialog>

    <!-- 流程详情 -->
    <el-dialog v-model="detailDialogVisible" title="审批流程详情" width="72%" destroy-on-close
      modal-class="approval-detail-overlay" :transition="{ css: false }">
      <div v-if="currentProcess" class="process-detail-content">
        <el-steps v-if="!currentProcess.terminal && currentNodes.length" :active="getCurrentStep()" finish-status="success" align-center>
          <el-step
            v-for="node in currentNodes"
            :key="node.nodeId"
            :title="node.nodeName"
            :description="getNodeDescription(node)"
          />
        </el-steps>

        <el-divider>流程信息</el-divider>

        <el-descriptions :column="2" border>
          <el-descriptions-item label="流程编号">{{ currentProcess.processId }}</el-descriptions-item>
          <el-descriptions-item label="流程名称">{{ currentProcess.processName || '—' }}</el-descriptions-item>
          <el-descriptions-item label="业务类型">{{ getBusinessTypeLabel(currentProcess.businessType) }}</el-descriptions-item>
          <el-descriptions-item label="业务ID">{{ currentProcess.businessId || '—' }}</el-descriptions-item>
          <el-descriptions-item label="当前节点">{{ currentProcess.currentNode || '—' }}</el-descriptions-item>
          <el-descriptions-item label="当前处理人">{{ currentProcess.currentAssignee || '—' }}</el-descriptions-item>
          <el-descriptions-item label="流程状态">
            <el-tag :type="getStatusTagType(currentProcess.processStatus)">
              {{ getStatusLabel(currentProcess.processStatus) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="发起人">{{ currentProcess.createdBy || '—' }}</el-descriptions-item>
          <el-descriptions-item label="发起时间">{{ formatDateTime(currentProcess.startTime) }}</el-descriptions-item>
          <el-descriptions-item label="结束时间">{{ currentProcess.endTime ? formatDateTime(currentProcess.endTime) : '—' }}</el-descriptions-item>
        </el-descriptions>

        <el-divider>节点明细</el-divider>

        <el-table :data="currentNodes" v-loading="nodesLoading" style="width: 100%" stripe>
          <template #empty>{{ nodesLoading ? '' : nodesError || '暂无节点' }}</template>
          <el-table-column prop="nodeName" label="节点名称" width="150" />
          <el-table-column prop="assigneeType" label="处理角色" width="120" />
          <el-table-column prop="assigneeName" label="处理人" width="120" />
          <el-table-column prop="nodeStatus" label="节点状态" width="110">
            <template #default="{ row }">
              <el-tag :type="getNodeStatusTagType(row.nodeStatus)">{{ getNodeStatusLabel(row.nodeStatus) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="approveResult" label="审批结果" width="110">
            <template #default="{ row }">{{ getNodeResultLabel(row.approveResult) }}</template>
          </el-table-column>
          <el-table-column prop="approveOpinion" label="审批意见" min-width="160" show-overflow-tooltip />
          <el-table-column label="完成时间" width="160">
            <template #default="{ row }">{{ formatDateTime(row.endTime) }}</template>
          </el-table-column>
        </el-table>
      </div>
      <template #footer>
        <el-button @click="detailDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script>
import { ref, reactive, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { approvalView, RUNNING } from './approvalView'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getApprovalProcessList,
  startApprovalProcess,
  getApprovalNodeList,
  completeApprovalNode
} from '@/api/approval'
import { exportCsv, formatDateTime } from '@/utils/export'
import DemoOnlyBadge from '@/components/DemoOnlyBadge.vue'

const emptyStartForm = () => ({
  processName: '',
  businessType: 'QUOTA_ADJUST',
  businessId: '',
  priority: 'NORMAL'
})

export default {
  name: 'ApprovalList',
  components: { DemoOnlyBadge },
  setup() {
    const route = useRoute()
    const searchForm = reactive({
      businessType: '',
      status: route.query.status === RUNNING ? RUNNING : ''
    })

    const processList = ref([])
    const loading = ref(true)
    const submitting = ref(false)

    const pagination = reactive({
      currentPage: 1,
      pageSize: 10,
      total: 0
    })

    const currentProcess = ref(null)
    const currentNodes = ref([])
    const nodesLoading = ref(false)
    const nodesError = ref('')
    const detailDialogVisible = ref(false)

    const startDialogVisible = ref(false)
    const startFormRef = ref(null)
    const startForm = ref(emptyStartForm())

    const opinionDialogVisible = ref(false)
    const opinionTitle = ref('')
    const approveOpinion = ref('')
    const opinionTarget = ref(null)

    const businessTypeOptions = [
      { value: 'QUOTA_CREATE', label: '额度申请' },
      { value: 'QUOTA_ADJUST', label: '额度调整' },
      { value: 'QUOTA_OCCUPY', label: '额度占用' },
      { value: 'QUOTA_FREEZE', label: '额度冻结' },
      { value: 'QUOTA_UNFREEZE', label: '额度解冻' },
      { value: 'RISK_HANDLE', label: '风险处理' }
    ]

    const statusOptions = [
      { value: RUNNING, label: '进行中' },
      { value: 'COMPLETED', label: '已完成' },
      { value: 'REJECTED', label: '已驳回' },
      { value: 'TERMINATED', label: '已终止' }
    ]

    const nodeStatusOptions = [
      { value: 'PENDING', label: '待处理' },
      { value: 'PROCESSING', label: '处理中' },
      { value: 'COMPLETED', label: '已完成' },
      { value: 'SKIPPED', label: '已跳过' }
    ]

    const startRules = {
      processName: [{ required: true, message: '请输入流程名称', trigger: 'blur' }],
      businessType: [{ required: true, message: '请选择业务类型', trigger: 'change' }],
      businessId: [{ required: true, message: '请输入业务ID', trigger: 'blur' }]
    }

    const getProcessListData = async () => {
      loading.value = true
      try {
        const params = {
          page: pagination.currentPage,
          size: pagination.pageSize
        }
        if (searchForm.businessType) params.businessType = searchForm.businessType
        if (searchForm.status) params.status = searchForm.status
        const response = await getApprovalProcessList(params)
        processList.value = (response.data?.list || []).map(approvalView)
        pagination.total = (response.data && response.data.total) || 0
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        loading.value = false
      }
    }

    const handleSearch = () => {
      pagination.currentPage = 1
      getProcessListData()
    }

    const handleReset = () => {
      searchForm.businessType = ''
      searchForm.status = ''
      pagination.currentPage = 1
      getProcessListData()
    }

    let nodesRequest = 0
    const handleView = async (row) => {
      const request = ++nodesRequest
      nodesLoading.value = true
      nodesError.value = ''
      currentProcess.value = row
      currentNodes.value = []
      detailDialogVisible.value = true
      try {
        const response = await getApprovalNodeList(row.processId)
        if (request !== nodesRequest) return
        if (Array.isArray(response.data)) currentNodes.value = response.data
        else nodesError.value = '未返回节点数据'
      } catch (error) {
        if (request === nodesRequest) nodesError.value = '节点加载失败，请重新打开详情'
      } finally {
        if (request === nodesRequest) nodesLoading.value = false
      }
    }

    const canApprove = (row) => row.processStatus === RUNNING

    const openOpinionDialog = (row, title) => {
      opinionTarget.value = row
      opinionTitle.value = title
      approveOpinion.value = ''
      opinionDialogVisible.value = true
    }

    const handleApprove = (row) => openOpinionDialog(row, '审批通过')
    const handleReject = (row) => openOpinionDialog(row, '审批驳回')

    const handleOpinionSubmit = async () => {
      if (!opinionTarget.value) return
      submitting.value = true
      try {
        const response = await getApprovalNodeList(opinionTarget.value.processId)
        const nodes = Array.isArray(response.data) ? response.data : []
        const activeNode = nodes.find(node => node.nodeStatus !== 'COMPLETED') || nodes[0]
        if (!activeNode) {
          ElMessage.warning('未找到待处理的审批节点')
          return
        }
        const approved = opinionTitle.value === '审批通过'
        await completeApprovalNode(activeNode.nodeId, {
          approveResult: approved ? 'APPROVED' : 'REJECTED',
          approveOpinion: approveOpinion.value
        })
        ElMessage.success(approved ? '审批已通过' : '审批已驳回')
        opinionDialogVisible.value = false
        getProcessListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        submitting.value = false
      }
    }

    const handleStartProcess = () => {
      startForm.value = emptyStartForm()
      startDialogVisible.value = true
    }

    const handleStartSubmit = async () => {
      if (!startFormRef.value) return
      const valid = await startFormRef.value.validate().catch(() => false)
      if (!valid) return
      submitting.value = true
      try {
        await startApprovalProcess(startForm.value)
        ElMessage.success('审批流程已发起')
        startDialogVisible.value = false
        getProcessListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        submitting.value = false
      }
    }

    const handleExport = () => {
      const ok = exportCsv(
        '审批流程',
        [
          { label: '流程编号', prop: 'processId' },
          { label: '流程名称', prop: 'processName' },
          { label: '业务类型', formatter: row => getBusinessTypeLabel(row.businessType) },
          { label: '业务ID', prop: 'businessId' },
          { label: '当前节点', prop: 'currentNode' },
          { label: '状态', formatter: row => getStatusLabel(row.processStatus) },
          { label: '发起时间', formatter: row => formatDateTime(row.startTime) }
        ],
        processList.value
      )
      if (!ok) ElMessage.warning('当前没有可导出的数据')
    }

    const handleSizeChange = (size) => {
      pagination.pageSize = size
      pagination.currentPage = 1
      getProcessListData()
    }

    const handleCurrentChange = (page) => {
      pagination.currentPage = page
      getProcessListData()
    }

    const getCurrentStep = () => currentNodes.value.filter(node => node.nodeStatus === 'COMPLETED').length

    const getNodeDescription = (node) => {
      if (node.endTime) return formatDateTime(node.endTime)
      return node.assigneeName || node.assigneeType || '—'
    }

    const getBusinessTypeLabel = (type) => {
      const option = businessTypeOptions.find(item => item.value === type)
      return option ? option.label : (type || '—')
    }

    const getStatusTagType = (status) => {
      switch (status) {
        case 'RUNNING': return 'primary'
        case 'COMPLETED': return 'success'
        case 'TERMINATED': return 'info'
        default: return 'info'
      }
    }

    const getStatusLabel = (status) => {
      const option = statusOptions.find(item => item.value === status)
      return option ? option.label : (status || '—')
    }

    const getNodeStatusTagType = (status) => {
      switch (status) {
        case 'PENDING': return 'warning'
        case 'PROCESSING': return 'primary'
        case 'COMPLETED': return 'success'
        case 'SKIPPED': return 'info'
        default: return 'info'
      }
    }

    const getNodeStatusLabel = (status) => {
      const option = nodeStatusOptions.find(item => item.value === status)
      return option ? option.label : (status || '—')
    }

    const getNodeResultLabel = (result) => {
      switch (result) {
        case 'APPROVED': return '通过'
        case 'REJECTED': return '驳回'
        default: return result || '—'
      }
    }

    onMounted(() => {
      getProcessListData()
    })

    return {
      searchForm,
      processList,
      loading,
      submitting,
      pagination,
      currentProcess,
      currentNodes,
      nodesLoading,
      nodesError,
      detailDialogVisible,
      startDialogVisible,
      startFormRef,
      startForm,
      opinionDialogVisible,
      opinionTitle,
      approveOpinion,
      businessTypeOptions,
      statusOptions,
      startRules,
      handleSearch,
      handleReset,
      handleView,
      canApprove,
      handleApprove,
      handleReject,
      handleOpinionSubmit,
      handleStartProcess,
      handleStartSubmit,
      handleExport,
      handleSizeChange,
      handleCurrentChange,
      getCurrentStep,
      getNodeDescription,
      getBusinessTypeLabel,
      getStatusTagType,
      getStatusLabel,
      getNodeStatusTagType,
      getNodeStatusLabel,
      getNodeResultLabel,
      formatDateTime
    }
  }
}
</script>

<style>
.el-overlay.approval-detail-overlay {
  background: var(--dialog-backdrop);
}
</style>

<style lang="scss" scoped>
.approval-list-container {
  .reject-action:not(.is-disabled) {
    --el-button-bg-color: var(--danger-subtle);
    --el-button-border-color: var(--danger-fg);
    --el-button-text-color: var(--danger-fg);
    --el-button-hover-bg-color: var(--danger-fg);
    --el-button-hover-border-color: var(--danger-fg);
    --el-button-hover-text-color: var(--on-solid);
    --el-button-active-bg-color: var(--danger-fg);
    --el-button-active-text-color: var(--on-solid);
  }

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

  .process-detail-content {
    .el-steps {
      margin-bottom: 20px;
    }

    .el-descriptions {
      margin-top: 10px;
      margin-bottom: 20px;
    }
  }
}
</style>
