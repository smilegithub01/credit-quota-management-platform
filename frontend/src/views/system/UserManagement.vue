<template>
  <div class="user-management-container">
    <div class="search-area">
      <el-form :model="searchForm" inline label-width="90px">
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="用户名">
              <el-input v-model="searchForm.username" placeholder="请输入用户名" clearable @keyup.enter="handleSearch" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="真实姓名">
              <el-input v-model="searchForm.realName" placeholder="请输入真实姓名" clearable @keyup.enter="handleSearch" />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item label="状态">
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
      <el-button type="primary" @click="handleCreate">
        <el-icon><Plus /></el-icon>
        新增用户
      </el-button>
      <el-button @click="handleExport">
        <el-icon><Download /></el-icon>
        导出
      </el-button>
    </div>

    <div class="table-area">
      <el-table :data="pagedList" v-loading="loading" stripe style="width: 100%" empty-text="暂无数据">
        <el-table-column prop="userId" label="用户ID" width="90" />
        <el-table-column prop="username" label="用户名" width="130" />
        <el-table-column prop="realName" label="真实姓名" width="120" />
        <el-table-column prop="email" label="邮箱" min-width="180" show-overflow-tooltip />
        <el-table-column prop="phone" label="手机号" width="130" />
        <el-table-column label="角色" min-width="180">
          <template #default="{ row }">
            <el-tag
              v-for="role in row.roles || []"
              :key="role"
              size="small"
              style="margin-right: 4px;"
            >{{ getRoleLabel(role) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="getStatusTagType(row.status)">{{ getStatusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="160">
          <template #default="{ row }">{{ formatDateTime(row.createdTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <el-button size="small" @click="handleView(row)">查看</el-button>
            <el-button size="small" type="primary" @click="handleEdit(row)">编辑</el-button>
            <el-button size="small" @click="handleResetPassword(row)">重置密码</el-button>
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
      :title="dialogMode === 'create' ? '新增用户' : (dialogMode === 'edit' ? '编辑用户' : '用户详情')"
      width="560px"
      destroy-on-close
    >
      <el-form ref="userFormRef" :model="currentUser" :rules="userRules" label-width="100px">
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="用户名" prop="username">
              <el-input v-model="currentUser.username" :disabled="dialogMode !== 'create'" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="真实姓名" prop="realName">
              <el-input v-model="currentUser.realName" :disabled="isViewMode" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="邮箱" prop="email">
              <el-input v-model="currentUser.email" :disabled="isViewMode" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="手机号" prop="phone">
              <el-input v-model="currentUser.phone" :disabled="isViewMode" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="状态" prop="status">
              <el-select v-model="currentUser.status" :disabled="isViewMode" style="width: 100%">
                <el-option label="激活" value="ACTIVE" />
                <el-option label="停用" value="INACTIVE" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="角色">
              <el-select v-model="currentUser.roles" multiple :disabled="isViewMode" style="width: 100%">
                <el-option v-for="role in roleOptions" :key="role.roleCode" :label="role.roleName" :value="role.roleCode" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item v-if="dialogMode === 'create'" label="初始密码" prop="password">
          <el-input v-model="currentUser.password" type="password" show-password placeholder="至少 6 位" />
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
import { getUserList, createUser, updateUser, deleteUser, resetUserPassword, getRoleList } from '@/api/system'
import { exportCsv, formatDateTime } from '@/utils/export'

const emptyUser = () => ({
  userId: null,
  username: '',
  realName: '',
  email: '',
  phone: '',
  status: 'ACTIVE',
  roles: [],
  password: ''
})

export default {
  name: 'UserManagement',
  setup() {
    const searchForm = reactive({
      username: '',
      realName: '',
      status: ''
    })

    const userList = ref([])
    const roleOptions = ref([])
    const loading = ref(false)
    const submitting = ref(false)

    const pagination = reactive({
      currentPage: 1,
      pageSize: 10
    })

    const dialogVisible = ref(false)
    const dialogMode = ref('create')
    const currentUser = ref(emptyUser())
    const userFormRef = ref(null)

    const statusOptions = [
      { value: 'ACTIVE', label: '激活' },
      { value: 'INACTIVE', label: '停用' }
    ]

    const isViewMode = computed(() => dialogMode.value === 'view')

    const userRules = {
      username: [
        { required: true, message: '请输入用户名', trigger: 'blur' },
        { min: 3, max: 20, message: '用户名长度 3-20 个字符', trigger: 'blur' }
      ],
      realName: [{ required: true, message: '请输入真实姓名', trigger: 'blur' }],
      email: [{ type: 'email', message: '请输入正确的邮箱地址', trigger: 'blur' }],
      phone: [{ pattern: /^1[3-9]\d{9}$/, message: '请输入正确的手机号码', trigger: 'blur' }],
      status: [{ required: true, message: '请选择用户状态', trigger: 'change' }],
      password: [
        { required: true, message: '请输入初始密码', trigger: 'blur' },
        { min: 6, max: 20, message: '密码长度 6-20 个字符', trigger: 'blur' }
      ]
    }

    const filteredList = computed(() => {
      return userList.value.filter(item => {
        if (searchForm.username && !String(item.username || '').includes(searchForm.username)) return false
        if (searchForm.realName && !String(item.realName || '').includes(searchForm.realName)) return false
        if (searchForm.status && item.status !== searchForm.status) return false
        return true
      })
    })

    const pagedList = computed(() => {
      const start = (pagination.currentPage - 1) * pagination.pageSize
      return filteredList.value.slice(start, start + pagination.pageSize)
    })

    const getUserListData = async () => {
      loading.value = true
      try {
        const response = await getUserList()
        userList.value = Array.isArray(response.data) ? response.data : []
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        loading.value = false
      }
    }

    const getRoleOptions = async () => {
      try {
        const response = await getRoleList()
        roleOptions.value = Array.isArray(response.data) ? response.data : []
      } catch (error) {
        roleOptions.value = []
      }
    }

    const handleSearch = () => {
      pagination.currentPage = 1
    }

    const handleReset = () => {
      searchForm.username = ''
      searchForm.realName = ''
      searchForm.status = ''
      pagination.currentPage = 1
    }

    const handleCreate = () => {
      dialogMode.value = 'create'
      currentUser.value = emptyUser()
      dialogVisible.value = true
    }

    const handleEdit = (row) => {
      dialogMode.value = 'edit'
      currentUser.value = { ...emptyUser(), ...row, roles: [...(row.roles || [])] }
      dialogVisible.value = true
    }

    const handleView = (row) => {
      dialogMode.value = 'view'
      currentUser.value = { ...emptyUser(), ...row, roles: [...(row.roles || [])] }
      dialogVisible.value = true
    }

    const handleDelete = async (row) => {
      try {
        await ElMessageBox.confirm(`确定要删除用户 "${row.realName || row.username}" 吗？`, '删除确认', {
          confirmButtonText: '确定',
          cancelButtonText: '取消',
          type: 'warning'
        })
      } catch (error) {
        return
      }
      try {
        await deleteUser(row.userId)
        ElMessage.success('删除成功')
        getUserListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      }
    }

    const handleSave = async () => {
      if (!userFormRef.value) return
      const valid = await userFormRef.value.validate().catch(() => false)
      if (!valid) return
      submitting.value = true
      try {
        const payload = {
          realName: currentUser.value.realName,
          email: currentUser.value.email,
          phone: currentUser.value.phone,
          status: currentUser.value.status,
          roles: currentUser.value.roles
        }
        if (dialogMode.value === 'create') {
          await createUser({
            ...payload,
            username: currentUser.value.username,
            password: currentUser.value.password
          })
          ElMessage.success('创建成功')
        } else {
          await updateUser(currentUser.value.userId, payload)
          ElMessage.success('更新成功')
        }
        dialogVisible.value = false
        getUserListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        submitting.value = false
      }
    }

    const handleResetPassword = (row) => {
      ElMessageBox.prompt(`为用户 "${row.username}" 设置新密码`, '重置密码', {
        confirmButtonText: '确定',
        cancelButtonText: '取消',
        inputPattern: /^.{6,20}$/,
        inputErrorMessage: '密码长度需为 6-20 个字符'
      }).then(async ({ value }) => {
        try {
          await resetUserPassword(row.userId, { newPassword: value })
          ElMessage.success('密码重置成功')
        } catch (error) {
          // 错误提示由 request 拦截器统一处理
        }
      }).catch(() => {
        // 取消操作
      })
    }

    const handleExport = () => {
      const ok = exportCsv(
        '用户列表',
        [
          { label: '用户ID', prop: 'userId' },
          { label: '用户名', prop: 'username' },
          { label: '真实姓名', prop: 'realName' },
          { label: '邮箱', prop: 'email' },
          { label: '手机号', prop: 'phone' },
          { label: '角色', formatter: row => (row.roles || []).map(getRoleLabel).join('、') },
          { label: '状态', formatter: row => getStatusLabel(row.status) },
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

    const getRoleLabel = (roleCode) => {
      const role = roleOptions.value.find(item => item.roleCode === roleCode)
      return role ? role.roleName : roleCode
    }

    const getStatusTagType = (status) => {
      switch (status) {
        case 'ACTIVE': return 'success'
        case 'INACTIVE': return 'info'
        default: return 'info'
      }
    }

    const getStatusLabel = (status) => {
      const option = statusOptions.find(item => item.value === status)
      return option ? option.label : (status || '-')
    }

    onMounted(() => {
      getUserListData()
      getRoleOptions()
    })

    return {
      searchForm,
      userList,
      roleOptions,
      loading,
      submitting,
      pagination,
      filteredList,
      pagedList,
      dialogVisible,
      dialogMode,
      currentUser,
      userFormRef,
      statusOptions,
      userRules,
      isViewMode,
      handleSearch,
      handleReset,
      handleCreate,
      handleEdit,
      handleView,
      handleDelete,
      handleSave,
      handleResetPassword,
      handleExport,
      handleSizeChange,
      handleCurrentChange,
      getRoleLabel,
      getStatusTagType,
      getStatusLabel,
      formatDateTime
    }
  }
}
</script>

<style lang="scss" scoped>
.user-management-container {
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
