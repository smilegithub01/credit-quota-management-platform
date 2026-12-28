<template>
  <div class="operation-logs-container">
    <div class="top-operation">
      <el-button @click="getLogListData">
        <el-icon><Refresh /></el-icon>
        刷新
      </el-button>
      <el-button type="danger" @click="handleClear">
        <el-icon><Delete /></el-icon>
        清空日志
      </el-button>
    </div>

    <div class="table-area">
      <el-table :data="logList" v-loading="loading" stripe style="width: 100%" empty-text="暂无日志">
        <el-table-column prop="logId" label="日志ID" width="100" />
        <el-table-column prop="operator" label="操作人" width="130" />
        <el-table-column prop="method" label="请求方法" width="100">
          <template #default="{ row }">
            <el-tag size="small" :type="getMethodTagType(row.method)">{{ row.method }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="path" label="请求路径" min-width="260" show-overflow-tooltip />
        <el-table-column prop="source" label="认证来源" width="140" show-overflow-tooltip />
        <el-table-column prop="changeSummary" label="操作与请求变更（脱敏）" min-width="300" show-overflow-tooltip />
        <el-table-column prop="ip" label="IP地址" width="140" />
        <el-table-column prop="statusCode" label="状态码" width="90" align="center">
          <template #default="{ row }">
            <el-tag size="small" :type="row.statusCode < 400 ? 'success' : 'danger'">{{ row.statusCode }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="durationMs" label="耗时(ms)" width="100" align="right" />
        <el-table-column label="操作时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdTime) }}</template>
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
  </div>
</template>

<script>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getOperationLogList, clearOperationLogs } from '@/api/system'
import { formatDateTime } from '@/utils/export'

export default {
  name: 'OperationLogs',
  setup() {
    const logList = ref([])
    const loading = ref(false)

    const pagination = reactive({
      currentPage: 1,
      pageSize: 20,
      total: 0
    })

    const getLogListData = async () => {
      loading.value = true
      try {
        const response = await getOperationLogList({
          page: pagination.currentPage,
          size: pagination.pageSize
        })
        logList.value = (response.data && response.data.list) || []
        pagination.total = (response.data && response.data.total) || 0
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        loading.value = false
      }
    }

    const handleClear = async () => {
      try {
        await ElMessageBox.confirm('确定要清空全部操作日志吗？此操作不可恢复。', '清空确认', {
          confirmButtonText: '确定清空',
          cancelButtonText: '取消',
          type: 'warning'
        })
      } catch (error) {
        return
      }
      try {
        await clearOperationLogs()
        ElMessage.success('操作日志已清空')
        pagination.currentPage = 1
        getLogListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      }
    }

    const handleSizeChange = (size) => {
      pagination.pageSize = size
      pagination.currentPage = 1
      getLogListData()
    }

    const handleCurrentChange = (page) => {
      pagination.currentPage = page
      getLogListData()
    }

    const getMethodTagType = (method) => {
      switch (method) {
        case 'GET': return 'success'
        case 'POST': return 'primary'
        case 'PUT': return 'warning'
        case 'DELETE': return 'danger'
        default: return 'info'
      }
    }

    onMounted(() => {
      getLogListData()
    })

    return {
      logList,
      loading,
      pagination,
      getLogListData,
      handleClear,
      handleSizeChange,
      handleCurrentChange,
      getMethodTagType,
      formatDateTime
    }
  }
}
</script>

<style lang="scss" scoped>
.operation-logs-container {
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
