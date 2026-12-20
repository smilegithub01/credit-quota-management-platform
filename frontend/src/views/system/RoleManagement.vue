<template>
  <div class="role-management-container">
    <div class="search-area">
      <el-form :model="searchForm" inline label-width="90px">
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="角色名称">
              <el-input v-model="searchForm.roleName" placeholder="请输入角色名称" clearable @keyup.enter="handleSearch" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="角色编码">
              <el-input v-model="searchForm.roleCode" placeholder="请输入角色编码" clearable @keyup.enter="handleSearch" />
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
        新增角色
      </el-button>
      <el-button @click="handleExport">
        <el-icon><Download /></el-icon>
        导出
      </el-button>
    </div>

    <div class="table-area">
      <el-table :data="pagedList" v-loading="loading" stripe style="width: 100%" empty-text="暂无数据">
        <el-table-column prop="roleId" label="角色ID" width="90" />
        <el-table-column prop="roleName" label="角色名称" width="150" />
        <el-table-column prop="roleCode" label="角色编码" width="150" />
        <el-table-column prop="description" label="描述" min-width="200" show-overflow-tooltip />
        <el-table-column prop="permissions" label="权限" min-width="240" show-overflow-tooltip>
          <template #default="{ row }">
            <el-tag
              v-for="permission in splitPermissions(row.permissions)"
              :key="permission"
              size="small"
              style="margin-right: 4px; margin-bottom: 4px;"
            >{{ permission }}</el-tag>
            <span v-if="!splitPermissions(row.permissions).length">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'">
              {{ row.status === 'ACTIVE' ? '激活' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.createdTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="220" fixed="right">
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
      :title="dialogMode === 'create' ? '新增角色' : (dialogMode === 'edit' ? '编辑角色' : '角色详情')"
      width="560px"
      destroy-on-close
    >
      <el-form ref="roleFormRef" :model="currentRole" :rules="roleRules" label-width="100px">
        <el-form-item label="角色名称" prop="roleName">
          <el-input v-model="currentRole.roleName" :disabled="isViewMode" />
        </el-form-item>
        <el-form-item label="角色编码" prop="roleCode">
          <el-input v-model="currentRole.roleCode" :disabled="dialogMode !== 'create'" placeholder="大写字母/数字/下划线" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="currentRole.description" type="textarea" :rows="3" :disabled="isViewMode" />
        </el-form-item>
        <el-form-item label="权限">
          <el-input
            v-model="currentRole.permissions"
            type="textarea"
            :rows="3"
            :disabled="isViewMode"
            placeholder="多个权限用英文逗号分隔，如 customer:view,quota:edit"
          />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="currentRole.status" :disabled="isViewMode" style="width: 100%">
            <el-option label="激活" value="ACTIVE" />
            <el-option label="停用" value="INACTIVE" />
          </el-select>
        </el-form-item>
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
import { getRoleList, createRole, updateRole, deleteRole } from '@/api/system'
import { exportCsv, formatDateTime } from '@/utils/export'

const emptyRole = () => ({
  roleId: null,
  roleCode: '',
  roleName: '',
  description: '',
  permissions: '',
  status: 'ACTIVE'
})

export default {
  name: 'RoleManagement',
  setup() {
    const searchForm = reactive({
      roleName: '',
      roleCode: ''
    })

    const roleList = ref([])
    const loading = ref(false)
    const submitting = ref(false)

    const pagination = reactive({
      currentPage: 1,
      pageSize: 10
    })

    const dialogVisible = ref(false)
    const dialogMode = ref('create')
    const currentRole = ref(emptyRole())
    const roleFormRef = ref(null)

    const isViewMode = computed(() => dialogMode.value === 'view')

    const roleRules = {
      roleName: [
        { required: true, message: '请输入角色名称', trigger: 'blur' },
        { min: 2, max: 20, message: '角色名称长度 2-20 个字符', trigger: 'blur' }
      ],
      roleCode: [
        { required: true, message: '请输入角色编码', trigger: 'blur' },
        { pattern: /^[A-Z][A-Z0-9_]*$/, message: '角色编码必须以大写字母开头，仅含大写字母、数字和下划线', trigger: 'blur' }
      ]
    }

    const filteredList = computed(() => {
      return roleList.value.filter(item => {
        if (searchForm.roleName && !String(item.roleName || '').includes(searchForm.roleName)) return false
        if (searchForm.roleCode && !String(item.roleCode || '').includes(searchForm.roleCode)) return false
        return true
      })
    })

    const pagedList = computed(() => {
      const start = (pagination.currentPage - 1) * pagination.pageSize
      return filteredList.value.slice(start, start + pagination.pageSize)
    })

    const getRoleListData = async () => {
      loading.value = true
      try {
        const response = await getRoleList()
        roleList.value = Array.isArray(response.data) ? response.data : []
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
      searchForm.roleName = ''
      searchForm.roleCode = ''
      pagination.currentPage = 1
    }

    const handleCreate = () => {
      dialogMode.value = 'create'
      currentRole.value = emptyRole()
      dialogVisible.value = true
    }

    const handleEdit = (row) => {
      dialogMode.value = 'edit'
      currentRole.value = { ...emptyRole(), ...row }
      dialogVisible.value = true
    }

    const handleView = (row) => {
      dialogMode.value = 'view'
      currentRole.value = { ...emptyRole(), ...row }
      dialogVisible.value = true
    }

    const handleDelete = async (row) => {
      try {
        await ElMessageBox.confirm(`确定要删除角色 "${row.roleName}" 吗？`, '删除确认', {
          confirmButtonText: '确定',
          cancelButtonText: '取消',
          type: 'warning'
        })
      } catch (error) {
        return
      }
      try {
        await deleteRole(row.roleId)
        ElMessage.success('删除成功')
        getRoleListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      }
    }

    const handleSave = async () => {
      if (!roleFormRef.value) return
      const valid = await roleFormRef.value.validate().catch(() => false)
      if (!valid) return
      submitting.value = true
      try {
        const payload = {
          roleCode: currentRole.value.roleCode,
          roleName: currentRole.value.roleName,
          description: currentRole.value.description,
          permissions: currentRole.value.permissions,
          status: currentRole.value.status
        }
        if (dialogMode.value === 'create') {
          await createRole(payload)
          ElMessage.success('创建成功')
        } else {
          await updateRole(currentRole.value.roleId, payload)
          ElMessage.success('更新成功')
        }
        dialogVisible.value = false
        getRoleListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        submitting.value = false
      }
    }

    const handleExport = () => {
      const ok = exportCsv(
        '角色列表',
        [
          { label: '角色ID', prop: 'roleId' },
          { label: '角色名称', prop: 'roleName' },
          { label: '角色编码', prop: 'roleCode' },
          { label: '描述', prop: 'description' },
          { label: '权限', prop: 'permissions' },
          { label: '创建时间', formatter: row => formatDateTime(row.createdTime) }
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

    const splitPermissions = (permissions) => {
      if (!permissions) return []
      return String(permissions).split(',').map(item => item.trim()).filter(Boolean)
    }

    onMounted(() => {
      getRoleListData()
    })

    return {
      searchForm,
      roleList,
      loading,
      submitting,
      pagination,
      filteredList,
      pagedList,
      dialogVisible,
      dialogMode,
      currentRole,
      roleFormRef,
      roleRules,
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
      splitPermissions,
      formatDateTime
    }
  }
}
</script>

<style lang="scss" scoped>
.role-management-container {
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
