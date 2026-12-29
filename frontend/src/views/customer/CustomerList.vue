<template>
  <div class="customer-list-container">
    <div class="search-area">
      <el-form :model="searchForm" inline label-width="80px">
        <el-row :gutter="20">
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item :label="$t('message.customer.customerName')">
              <el-input
                v-model="searchForm.keyword"
                :placeholder="$t('message.common.pleaseInput') + $t('message.customer.customerName')"
                clearable
                @keyup.enter="handleSearch"
              />
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item :label="$t('message.customer.customerType')">
              <el-select
                v-model="searchForm.customerType"
                :placeholder="$t('message.common.pleaseSelect')"
                clearable
              >
                <el-option v-for="item in customerTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item :label="$t('message.customer.status')">
              <el-select v-model="searchForm.status" :placeholder="$t('message.common.pleaseSelect')" clearable>
                <el-option v-for="item in customerStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :xs="24" :sm="12" :md="6">
            <el-form-item>
              <el-button type="primary" @click="handleSearch">{{ $t('message.common.search') }}</el-button>
              <el-button @click="handleReset">{{ $t('message.common.reset') }}</el-button>
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
    </div>

    <div class="top-operation" style="display:flex;align-items:center;gap:12px;flex-wrap:wrap">
      <span style="display:inline-flex;align-items:center;gap:6px">
        <el-button type="primary" @click="handleCreate">
          <el-icon><Plus /></el-icon>
          {{ $t('message.common.add') }}
        </el-button>
        <DemoOnlyBadge label="仅用于演示" title="客户主数据归属 CRM / 核心系统，本入口仅用于演示" />
      </span>
      <span style="display:inline-flex;align-items:center;gap:6px">
        <el-button @click="handleExport">
          <el-icon><Download /></el-icon>
          {{ $t('message.common.export') }}
        </el-button>
        <DemoOnlyBadge label="仅用于演示" title="导出当前页记录用于演示核对" />
      </span>
    </div>

    <div class="table-area">
      <el-table class="responsive-table" :data="customerList" v-loading="loading" stripe style="width: 100%">
        <el-table-column type="expand" width="44">
          <template #default="{ row }">
            <el-descriptions :column="2" size="small">
              <el-descriptions-item :label="$t('message.customer.legalRepresentative')">{{ displayText(row.legalRepresentative) }}</el-descriptions-item>
              <el-descriptions-item :label="$t('message.common.createTime')">{{ formatDateTime(row.createdTime) }}</el-descriptions-item>
            </el-descriptions>
          </template>
        </el-table-column>
        <el-table-column label="客户名称 / 编号" min-width="170">
          <template #default="{ row }">
            {{ displayText(row.customerName) }}
            <span class="cell-secondary">{{ displayText(row.customerId) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="类型 / 等级" width="106">
          <template #default="{ row }">
            {{ getCustomerTypeLabel(row.customerType) }}
            <span class="cell-secondary">{{ displayText(row.customerLevel) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="所属集团 / 角色" min-width="134">
          <template #default="{ row }">
            <div>{{ getParentGroupName(row.customerId) }}</div>
            <el-tag size="small" :type="getGroupRoleTagType(row.customerId)">
              {{ getGroupRoleLabel(row.customerId) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="registeredCapital" :label="$t('message.customer.registeredCapital')" min-width="150" align="right">
          <template #default="{ row }">
            <el-tooltip
              v-if="!hasCapital(row.registeredCapital)"
              content="注册资本未采集或原值为 0"
              placement="top"
            >
              <span class="data-missing">—</span>
            </el-tooltip>
            <span v-else class="tabular">¥{{ formatCurrency(row.registeredCapital) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="phone" :label="$t('message.customer.phone')" width="118">
          <template #default="{ row }">{{ displayText(row.phone) }}</template>
        </el-table-column>
        <el-table-column prop="status" :label="$t('message.customer.status')" width="88">
          <template #default="{ row }">
            <el-tag :type="getStatusTagType(row.status)">{{ getStatusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="$t('message.common.operate')" width="150">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="handleView(row)">{{ $t('message.common.view') }}</el-button>
            <el-button link type="primary" size="small" @click="handleEdit(row)">{{ $t('message.common.edit') }}</el-button>
            <el-button link type="danger" size="small" @click="handleDelete(row)">{{ $t('message.common.delete') }}</el-button>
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

    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="720px" destroy-on-close>
      <el-descriptions v-if="isViewMode" :column="2" border>
        <el-descriptions-item label="客户编号">{{ displayText(customerForm.customerId) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('message.customer.customerName')">{{ displayText(customerForm.customerName) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('message.customer.customerType')">{{ getCustomerTypeLabel(customerForm.customerType) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('message.customer.customerLevel')">{{ displayText(customerForm.customerLevel) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('message.customer.businessLicense')">{{ displayText(customerForm.businessLicenseNo) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('message.customer.registeredCapital')">
          <span v-if="hasCapital(customerForm.registeredCapital)">¥{{ formatCurrency(customerForm.registeredCapital) }}</span>
          <span v-else class="data-missing" title="注册资本未采集或原值为 0">—</span>
        </el-descriptions-item>
        <el-descriptions-item :label="$t('message.customer.registeredDate')">{{ formatDate(customerForm.registeredDate) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('message.customer.legalRepresentative')">{{ displayText(customerForm.legalRepresentative) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('message.customer.industryType')">{{ displayText(customerForm.industryType) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('message.customer.phone')">{{ displayText(customerForm.phone) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('message.customer.status')">{{ getStatusLabel(customerForm.status) }}</el-descriptions-item>
        <el-descriptions-item label="所在省市">{{ displayText(customerForm.province) }}</el-descriptions-item>
        <el-descriptions-item v-if="showParentGroup" label="所属集团">{{ getParentGroupName(customerForm.customerId) }}</el-descriptions-item>
        <el-descriptions-item :label="$t('message.customer.address')">{{ displayText(customerForm.address) }}</el-descriptions-item>
      </el-descriptions>
      <el-form v-else ref="customerFormRef" :model="customerForm" :rules="customerRules" label-width="110px">
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="客户编号" prop="customerId">
              <el-input v-model="customerForm.customerId" :disabled="dialogMode !== 'create'" placeholder="如 CUST0001" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="$t('message.customer.customerName')" prop="customerName">
              <el-input v-model="customerForm.customerName" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item :label="$t('message.customer.customerType')" prop="customerType">
              <el-select v-model="customerForm.customerType" style="width: 100%">
                <el-option v-for="item in customerTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="$t('message.customer.customerLevel')" prop="customerLevel">
              <el-input v-model="customerForm.customerLevel" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item :label="$t('message.customer.businessLicense')" prop="businessLicenseNo">
              <el-input v-model="customerForm.businessLicenseNo" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="$t('message.customer.registeredCapital')" prop="registeredCapital">
              <el-input-number v-model="customerForm.registeredCapital" :min="0" :precision="2" :controls="false" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item :label="$t('message.customer.registeredDate')" prop="registeredDate">
              <el-date-picker
                v-model="customerForm.registeredDate"
                type="date"
                value-format="YYYY-MM-DDTHH:mm:ss"
                style="width: 100%"
              />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="$t('message.customer.legalRepresentative')" prop="legalRepresentative">
              <el-input v-model="customerForm.legalRepresentative" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item :label="$t('message.customer.industryType')" prop="industryType">
              <el-input v-model="customerForm.industryType" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="$t('message.customer.phone')" prop="phone">
              <el-input v-model="customerForm.phone" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item :label="$t('message.customer.status')" prop="status">
              <el-select v-model="customerForm.status" style="width: 100%">
                <el-option v-for="item in customerStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="所在省市">
              <el-input v-model="customerForm.province" placeholder="省 / 市" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item
          v-if="showParentGroup"
          label="所属集团"
        >
          <el-select
            v-model="selectedParentGroupId"
            clearable
            filterable
            placeholder="留空则为独立客户"
            style="width: 100%"
          >
            <el-option
              v-for="grp in groupOptions"
              :key="grp.customerId"
              :label="`${grp.customerName} (${grp.customerId})${grp.isDemo ? ' [演练]' : ''}`"
              :value="grp.customerId"
            />
          </el-select>
        </el-form-item>
        <el-form-item :label="$t('message.customer.address')" prop="address">
          <el-input v-model="customerForm.address" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">{{ $t('message.common.close') }}</el-button>
        <DemoOnlyBadge v-if="!isViewMode" title="保存会更改演示客户数据" />
        <el-button v-if="!isViewMode" type="primary" :loading="saving" @click="handleSave">{{ $t('message.common.save') }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useI18n } from 'vue-i18n'
import { getCustomerList, createCustomer, updateCustomer, deleteCustomer, getGroupOptions, getCustomerGroupRoles, bindCustomerParentGroup } from '@/api/customer'
import { requiredText } from '@/utils/formValidation'
import { displayText, exportCsv, formatDate, formatDateTime } from '@/utils/export'
import { clearCustomerNameCache } from '@/api/risk'

const emptyForm = () => ({
  customerId: '',
  customerName: '',
  customerType: 'ENTERPRISE',
  customerLevel: '',
  businessLicenseNo: '',
  registeredCapital: 0,
  registeredDate: '',
  legalRepresentative: '',
  industryType: '',
  province: '',
  city: '',
  address: '',
  phone: '',
  status: 'NORMAL'
})

import { hasCapital } from '@/utils/ledgerView'
import DemoOnlyBadge from '@/components/DemoOnlyBadge.vue'

export default {
  name: 'CustomerList',
  components: { DemoOnlyBadge },
  setup() {
    const { t } = useI18n()

    const searchForm = reactive({
      keyword: '',
      customerType: '',
      status: ''
    })

    const customerList = ref([])
    const loading = ref(true)
    const saving = ref(false)

    const pagination = reactive({
      currentPage: 1,
      pageSize: 10,
      total: 0
    })

    const customerTypeOptions = [
      { value: 'ENTERPRISE', label: '企业' },
      { value: 'INDIVIDUAL', label: '个人' },
      { value: 'FINANCIAL', label: '金融机构' },
      { value: 'GOVERNMENT', label: '政府机构' },
      { value: 'GROUP', label: '集团' }
    ]

    const customerStatusOptions = [
      { value: 'NORMAL', label: '正常' },
      { value: 'FROZEN', label: '冻结' },
      { value: 'CANCELLED', label: '注销' }
    ]

    const dialogVisible = ref(false)
    const dialogMode = ref('create')
    const customerFormRef = ref(null)
    const customerForm = ref(emptyForm())
    const groupOptions = ref([])
    const customerRoleMap = ref({})
    const selectedParentGroupId = ref('')

    const isViewMode = computed(() => dialogMode.value === 'view')
    const showParentGroup = computed(() => ['ENTERPRISE', 'FINANCIAL', 'GOVERNMENT'].includes(customerForm.value.customerType))
    const dialogTitle = computed(() => {
      if (dialogMode.value === 'create') return t('message.customer.createCustomer')
      if (dialogMode.value === 'edit') return t('message.customer.editCustomer')
      return t('message.customer.customerName')
    })

    const customerRules = {
      customerId: [requiredText('请输入客户编号')],
      customerName: [requiredText('请输入客户名称')],
      customerType: [{ required: true, message: '请选择客户类型', trigger: 'change' }],
      status: [{ required: true, message: '请选择客户状态', trigger: 'change' }]
    }

    const getCustomerListData = async () => {
      loading.value = true
      try {
        const params = {
          page: pagination.currentPage,
          size: pagination.pageSize
        }
        if (searchForm.keyword) params.keyword = searchForm.keyword
        if (searchForm.customerType) params.customerType = searchForm.customerType
        if (searchForm.status) params.status = searchForm.status
        const response = await getCustomerList(params)
        customerList.value = (response.data && response.data.list) || []
        pagination.total = (response.data && response.data.total) || 0
        await loadGroupMeta()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        loading.value = false
      }
    }

    const handleSearch = () => {
      pagination.currentPage = 1
      getCustomerListData()
    }

    const handleReset = () => {
      Object.keys(searchForm).forEach(key => {
        searchForm[key] = ''
      })
      pagination.currentPage = 1
      getCustomerListData()
    }

    const loadGroupMeta = async () => {
      try {
        const [optRes, roleRes] = await Promise.all([
          getGroupOptions({ includeDemo: true }),
          getCustomerGroupRoles({ includeDemo: true })
        ])
        groupOptions.value = (optRes && optRes.data) || []
        customerRoleMap.value = (roleRes && roleRes.data) || {}
      } catch (e) {
        // 集团元信息失败不阻塞主列表
      }
    }

    const getGroupRoleLabel = (cid) => {
      const info = customerRoleMap.value[cid]
      return displayText(info?.groupRoleLabel)
    }

    const getGroupRoleTagType = (cid) => {
      const role = customerRoleMap.value[cid]?.groupRole
      if (role === 'GROUP') return 'primary'
      if (role === 'MEMBER') return 'success'
      return 'info'
    }

    const getParentGroupName = (cid) => {
      const info = customerRoleMap.value[cid]
      if (!info || !info.parentGroupId) return '—'
      return displayText(info.parentGroupName || info.parentGroupId)
    }

    const handleCreate = () => {
      dialogMode.value = 'create'
      customerForm.value = emptyForm()
      selectedParentGroupId.value = ''
      loadGroupMeta()
      dialogVisible.value = true
    }

    const handleView = (row) => {
      dialogMode.value = 'view'
      customerForm.value = { ...row }
      dialogVisible.value = true
    }

    const handleEdit = (row) => {
      dialogMode.value = 'edit'
      customerForm.value = { ...emptyForm(), ...row, registeredDate: row.registeredDate || '' }
      selectedParentGroupId.value = customerRoleMap.value[row.customerId]?.parentGroupId || ''
      loadGroupMeta()
      dialogVisible.value = true
    }

    const handleDelete = async (row) => {
      try {
        await ElMessageBox.confirm(`确定要删除客户 "${row.customerName}" 吗？`, '删除确认', {
          confirmButtonText: '确定',
          cancelButtonText: '取消',
          type: 'warning'
        })
      } catch (error) {
        return
      }
      try {
        await deleteCustomer(row.customerId)
        ElMessage.success('删除成功')
        clearCustomerNameCache()
        getCustomerListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      }
    }

    const handleSave = async () => {
      if (!customerFormRef.value) return
      const valid = await customerFormRef.value.validate().catch(() => false)
      if (!valid) return
      saving.value = true
      try {
        const payload = { ...customerForm.value }
        if (dialogMode.value === 'create') {
          await createCustomer(payload)
          ElMessage.success('创建成功')
        } else {
          await updateCustomer(payload.customerId, payload)
          ElMessage.success('更新成功')
        }
        if (payload.customerType !== 'GROUP' && payload.customerType !== 'INDIVIDUAL') {
          await bindCustomerParentGroup(payload.customerId, {
            parentCustomerId: selectedParentGroupId.value || null,
            relationshipType: 'CONTROL',
            controlRatio: 100
          })
        }
        clearCustomerNameCache()
        dialogVisible.value = false
        getCustomerListData()
      } catch (error) {
        // 错误提示由 request 拦截器统一处理
      } finally {
        saving.value = false
      }
    }

    const handleExport = () => {
      const ok = exportCsv(
        '客户列表',
        [
          { label: '客户编号', prop: 'customerId' },
          { label: '客户名称', prop: 'customerName' },
          { label: '客户类型', formatter: row => getCustomerTypeLabel(row.customerType) },
          { label: '客户等级', prop: 'customerLevel' },
          { label: '注册资本', formatter: row => (!hasCapital(row.registeredCapital) ? '—' : formatCurrency(row.registeredCapital)) },
          { label: '法定代表人', prop: 'legalRepresentative' },
          { label: '联系电话', prop: 'phone' },
          { label: '状态', formatter: row => getStatusLabel(row.status) },
          { label: '创建时间', formatter: row => formatDateTime(row.createdTime) }
        ],
        customerList.value
      )
      if (!ok) ElMessage.warning('当前没有可导出的数据')
    }

    const handleSizeChange = (size) => {
      pagination.pageSize = size
      pagination.currentPage = 1
      getCustomerListData()
    }

    const handleCurrentChange = (page) => {
      pagination.currentPage = page
      getCustomerListData()
    }

    const getCustomerTypeLabel = (type) => {
      const option = customerTypeOptions.find(item => item.value === type)
      return option ? option.label : displayText(type)
    }

    const getStatusTagType = (status) => {
      switch (status) {
        case 'NORMAL': return 'success'
        case 'FROZEN': return 'warning'
        case 'CANCELLED': return 'danger'
        default: return 'info'
      }
    }

    const getStatusLabel = (status) => {
      const option = customerStatusOptions.find(item => item.value === status)
      return option ? option.label : displayText(status)
    }

    const formatCurrency = (value) => {
      const num = Number(value || 0)
      return num.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
    }

    onMounted(() => {
      getCustomerListData()
    })

    return {
      searchForm,
      hasCapital,
      displayText,
      showParentGroup,
      formatDate,
      customerList,
      loading,
      saving,
      pagination,
      customerTypeOptions,
      customerStatusOptions,
      dialogVisible,
      dialogMode,
      dialogTitle,
      isViewMode,
      customerForm,
      groupOptions,
      selectedParentGroupId,
      getGroupRoleLabel,
      getGroupRoleTagType,
      getParentGroupName,
      customerFormRef,
      customerRules,
      handleSearch,
      handleReset,
      handleCreate,
      handleView,
      handleEdit,
      handleDelete,
      handleSave,
      handleExport,
      handleSizeChange,
      handleCurrentChange,
      getCustomerTypeLabel,
      getStatusTagType,
      getStatusLabel,
      formatCurrency,
      formatDateTime
    }
  }
}
</script>

<style lang="scss" scoped>
.customer-list-container {
  .search-area {
    background: var(--surface, #FFFFFF);
    padding: 20px;
    border-radius: 4px;
    box-shadow: 0 2px 12px 0 rgba(0, 0, 0, 0.1);
    margin-bottom: 20px;
  }

  .top-operation {
    margin-bottom: 20px;
  }

  .table-area {
    background: var(--surface, #FFFFFF);
    padding: 20px;
    border-radius: 4px;
    box-shadow: 0 2px 12px 0 rgba(0, 0, 0, 0.1);
  }

  .pagination-area {
    margin-top: 20px;
    text-align: right;
  }
}
  .data-missing {
    color: var(--muted, #5A6577);
    font-size: 12px;
    font-style: normal;
    cursor: help;
  }
</style>
