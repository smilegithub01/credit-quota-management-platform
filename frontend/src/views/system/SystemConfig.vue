<template>
  <div class="system-config-container">
    <div class="search-area">
      <el-form :model="searchForm" inline label-width="90px">
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="参数分组">
              <el-input v-model="searchForm.paramGroup" placeholder="请输入参数分组" clearable @keyup.enter="handleSearch" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="参数代码">
              <el-input v-model="searchForm.paramCode" placeholder="请输入参数代码" clearable @keyup.enter="handleSearch" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="参数名称">
              <el-input v-model="searchForm.paramName" placeholder="请输入参数名称" clearable @keyup.enter="handleSearch" />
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
      <el-button type="primary" @click="handleCreate">
        <el-icon><Plus /></el-icon>
        新增参数
      </el-button>
      <el-button @click="handleExport">
        <el-icon><Download /></el-icon>
        导出
      </el-button>
    </div>

    <div class="table-area">
      <el-table :data="pagedList" v-loading="loading" stripe style="width: 100%" empty-text="暂无数据">
        <el-table-column prop="paramId" label="参数ID" width="180" show-overflow-tooltip />
        <el-table-column prop="paramGroup" label="分组" width="120" />
        <el-table-column prop="paramCode" label="参数代码" width="150" show-overflow-tooltip />
        <el-table-column prop="paramName" label="参数名称" min-width="150" show-overflow-tooltip />
        <el-table-column prop="paramValue" label="参数值" min-width="160" show-overflow-tooltip />
        <el-table-column prop="dataType" label="数据类型" width="100" />
        <el-table-column prop="status" label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'">
              {{ row.status === 'ACTIVE' ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="sortOrder" label="排序" width="80" align="center" />
        <el-table-column label="更新时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.updatedTime || row.createdTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="handleView(row)">查看</el-button>
            <el-button size="small" type="primary" @click="handleEdit(row)">编辑</el-button>
            <el-button size="small" type="danger" @click="handleDelete(row)">删除</el-button>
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

    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新增参数配置' : (dialogMode === 'edit' ? '编辑参数配置' : '参数配置详情')"
      width="600px"
      destroy-on-close
    >
      <el-form ref="configFormRef" :model="currentConfig" :rules="configRules" label-width="100px">
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="参数分组" prop="paramGroup">
              <el-input v-model="currentConfig.paramGroup" :disabled="isViewMode" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="参数代码" prop="paramCode">
              <el-input v-model="currentConfig.paramCode" :disabled="dialogMode !== 'create'" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="参数名称" prop="paramName">
          <el-input v-model="currentConfig.paramName" :disabled="isViewMode" />
        </el-form-item>
        <el-form-item label="参数值" prop="paramValue">
          <el-input v-model="currentConfig.paramValue" type="textarea" :rows="3" :disabled="isViewMode" />
        </el-form-item>
        <el-form-item label="参数描述">
          <el-input v-model="currentConfig.paramDesc" type="textarea" :rows="2" :disabled="isViewMode" />
        </el-form-item>
        <el-row :gutter="20">
          <el-col :span="8">
            <el-form-item label="数据类型">
              <el-select v-model="currentConfig.dataType" :disabled="isViewMode" style="width: 100%">
                <el-option v-for="item in dataTypeOptions" :key="item" :label="item" :value="item" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="状态">
              <el-select v-model="currentConfig.status" :disabled="isViewMode" style="width: 100%">
                <el-option label="启用" value="ACTIVE" />
                <el-option label="停用" value="INACTIVE" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="排序">
              <el-input-number v-model="currentConfig.sortOrder" :min="0" :controls="false" :disabled="isViewMode" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">{{ isViewMode ? '关闭' : '取消' }}</el-button>
        <el-button v-if="!isViewMode" type="primary" :loading="submitting" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getSystemConfig, createSystemConfig, updateSystemConfig, deleteSystemConfig } from '@/api/system'
import { exportCsv, formatDateTime } from '@/utils/export'

const emptyConfig = () => ({
  paramId: '',
  paramGroup: '',
  paramCode: '',
  paramName: '',
  paramValue: '',
  paramDesc: '',
  dataType: 'STRING',
  status: 'ACTIVE',
  sortOrder: 0
})

export default {
  name: 'SystemConfig',
  setup() {
    const searchForm = reactive({
      paramGroup: '',
      paramCode: '',
      paramName: ''
    })

    const configList = ref([])
    const loading = ref(false)
    const submitting = ref(false)

    const pagination = reactive({
      currentPage: 1,
      pageSize: 10
    })

    const dialogVisible = ref(false)
    const dialogMode = ref('create')
    const currentConfig = ref(emptyConfig())
    const configFormRef = ref(null)

    const dataTypeOptions = ['STRING', 'NUMBER', 'DATE', 'JSON']

    const isViewMode = computed(() => dialogMode.value === 'view')

    const configRules = {
      paramGroup: [{ required: true, message: '请输入参数分组', trigger: 'blur' }],
      paramCode: [{ required: true, message: '请输入参数代码', trigger: 'blur' }],
      paramName: [{ required: true, message: '请输入参数名称', trigger: 'blur' }],
      paramValue: [{ required: true, message: '请输入参数值', trigger: 'blur' }]
    }

    const filteredList = computed(() => {
      return configList.value.filter(item => {
        if (searchForm.paramGroup && !String(item.paramGroup || '').includes(searchForm.paramGroup)) return false
        if (searchForm.paramCode && !String(item.paramCode || '').includes(searchForm.paramCode)) return false
        if (searchForm.paramName && !String(item.paramName || '').includes(searchForm.paramName)) return false
        return true
      })
    })

    const pagedList = computed(() => {
      const start = (pagination.currentPage - 1) * pagination.pageSize
      return filteredList.value.slice(start, start + pagination.pageSize)
    })

    const getConfigListData = async () => {
      loading.value = true
      try {
        const response = await getSystemConfig()
        configList.value = Array.isArray(response.data) ? response.data : []
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        loading.value = false
      }
    }

    const handleSearch = () => {
      pagination.currentPage = 1
    }

    const handleReset = () => {
      searchForm.paramGroup = ''
      searchForm.paramCode = ''
      searchForm.paramName = ''
      pagination.currentPage = 1
    }

    const handleCreate = () => {
      dialogMode.value = 'create'
      currentConfig.value = emptyConfig()
      dialogVisible.value = true
    }

    const handleEdit = (row) => {
      dialogMode.value = 'edit'
      currentConfig.value = { ...emptyConfig(), ...row }
      dialogVisible.value = true
    }

    const handleView = (row) => {
      dialogMode.value = 'view'
      currentConfig.value = { ...emptyConfig(), ...row }
      dialogVisible.value = true
    }

    const handleDelete = async (row) => {
      try {
        await ElMessageBox.confirm(`确定要删除参数 "${row.paramName}" 吗？`, '删除确认', {
          confirmButtonText: '确定',
          cancelButtonText: '取消',
          type: 'warning'
        })
      } catch (error) {
        return
      }
      try {
        await deleteSystemConfig(row.paramId)
        ElMessage.success('删除成功')
        getConfigListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      }
    }

    const handleSave = async () => {
      if (!configFormRef.value) return
      const valid = await configFormRef.value.validate().catch(() => false)
      if (!valid) return
      submitting.value = true
      try {
        const payload = { ...currentConfig.value }
        if (dialogMode.value === 'create') {
          delete payload.paramId
          await createSystemConfig(payload)
          ElMessage.success('创建成功')
        } else {
          await updateSystemConfig(payload.paramId, payload)
          ElMessage.success('更新成功')
        }
        dialogVisible.value = false
        getConfigListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        submitting.value = false
      }
    }

    const handleExport = () => {
      const ok = exportCsv(
        '系统参数配置',
        [
          { label: '参数ID', prop: 'paramId' },
          { label: '分组', prop: 'paramGroup' },
          { label: '参数代码', prop: 'paramCode' },
          { label: '参数名称', prop: 'paramName' },
          { label: '参数值', prop: 'paramValue' },
          { label: '数据类型', prop: 'dataType' },
          { label: '状态', prop: 'status' },
          { label: '排序', prop: 'sortOrder' }
        ],
        filteredList.value
      )
      if (!ok) ElMessage.warning('当前没有可导出的数据')
    }

    const handleSizeChange = (size) => {
      pagination.pageSize = size
      pagination.currentPage = 1
    }

    const handleCurrentChange = (page) => {
      pagination.currentPage = page
    }

    onMounted(() => {
      getConfigListData()
    })

    return {
      searchForm,
      configList,
      loading,
      submitting,
      pagination,
      filteredList,
      pagedList,
      dialogVisible,
      dialogMode,
      currentConfig,
      configFormRef,
      dataTypeOptions,
      configRules,
      isViewMode,
      handleSearch,
      handleReset,
      handleCreate,
      handleEdit,
      handleView,
      handleDelete,
      handleSave,
      handleExport,
      handleSizeChange,
      handleCurrentChange,
      formatDateTime
    }
  }
}
</script>

<style lang="scss" scoped>
.system-config-container {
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
