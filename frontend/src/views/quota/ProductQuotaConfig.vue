<template>
  <div class="product-quota-config">
    <div class="page-head">
      <div>
        <h2 class="page-head__title">产品额度配置</h2>
        <p class="page-head__desc">配置全行授信产品目录、循环属性、适用层级、默认期限与单笔用信上限规则，实时生效于额度占用与预占校验</p>
      </div>
      <div class="page-head__actions">
        <DemoOnlyBadge title="产品配置修改会影响演示账本校验" />
        <el-button type="primary" @click="handleCreate">
          <el-icon><Plus /></el-icon>新增产品配置
        </el-button>
      </div>
    </div>

    <div class="search-area">
      <el-form :model="searchForm" inline label-width="80px">
        <el-form-item label="关键词">
          <el-input v-model="searchForm.keyword" placeholder="产品代码 / 名称" clearable @keyup.enter="loadData" />
        </el-form-item>
        <el-form-item label="产品大类">
          <el-select v-model="searchForm.category" placeholder="全部大类" clearable style="width: 160px">
            <el-option v-for="c in categoryOptions" :key="c.value" :label="c.label" :value="c.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="searchForm.status" placeholder="全部状态" clearable style="width: 130px">
            <el-option label="启用" value="ACTIVE" />
            <el-option label="停用" value="INACTIVE" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="loadData">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div class="table-area">
      <el-table :data="list" v-loading="loading" stripe style="width: 100%" empty-text="暂无产品配置">
        <el-table-column prop="productCode" label="产品代码" width="165" show-overflow-tooltip />
        <el-table-column prop="productName" label="产品名称" min-width="130" />
        <el-table-column prop="category" label="产品大类" width="120">
          <template #default="{ row }">
            <el-tag size="small" effect="plain">{{ getCategoryLabel(row.category) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="循环属性" width="95" align="center">
          <template #default="{ row }">
            <el-tag :type="row.revolving ? 'success' : 'warning'" size="small">
              {{ row.revolving ? '循环额度' : '非循环' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="适用层级" min-width="165">
          <template #default="{ row }">
            <el-tag
              v-for="lv in (row.applicableLevels || [])"
              :key="lv"
              size="small"
              type="info"
              style="margin-right: 4px"
            >{{ getLevelLabel(lv) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="默认期限" width="95" align="center">
          <template #default="{ row }">{{ row.defaultTermMonths || 12 }} 个月</template>
        </el-table-column>
        <el-table-column label="单笔上限" width="105" align="right">
          <template #default="{ row }">
            {{ row.maxSingleRatio >= 1 ? '不限制' : (Math.round((row.maxSingleRatio || 1) * 100) + '%') }}
          </template>
        </el-table-column>
        <el-table-column label="预占 / 担保" width="130" align="center">
          <template #default="{ row }">
            <span>{{ row.allowPreOccupy ? '可预占' : '禁预占' }}</span>
            <span style="margin: 0 4px; color: var(--border-strong, #CBD5E1)">|</span>
            <span>{{ row.guaranteeRequired ? '需担保' : '免强担保' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="95" align="center">
          <template #default="{ row }">
            <el-switch
              :model-value="row.status === 'ACTIVE'"
              @change="(val) => handleStatusChange(row, val)"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="140" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="handleEdit(row)">编辑</el-button>
            <el-button link type="danger" size="small" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog
      v-model="dialogVisible"
      :title="dialogMode === 'create' ? '新增产品额度配置' : '编辑产品额度配置'"
      width="620px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="115px">
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="产品代码" prop="productCode">
              <el-input v-model="form.productCode" :disabled="dialogMode === 'edit'" placeholder="如 SUPPLY_CHAIN" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="产品名称" prop="productName">
              <el-input v-model="form.productName" placeholder="如 供应链融资" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="产品大类" prop="category">
              <el-select v-model="form.category" style="width: 100%">
                <el-option v-for="c in categoryOptions" :key="c.value" :label="c.label" :value="c.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="默认期限(月)" prop="defaultTermMonths">
              <el-input-number v-model="form.defaultTermMonths" :min="1" :max="120" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="12">
            <el-form-item label="单笔上限比例" prop="maxSingleRatio">
              <el-input-number v-model="form.maxSingleRatio" :min="0.05" :max="1" :step="0.05" :precision="2" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="排序权重" prop="sortOrder">
              <el-input-number v-model="form.sortOrder" :min="1" :max="999" style="width: 100%" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="适用层级" prop="applicableLevels">
          <el-checkbox-group v-model="form.applicableLevels">
            <el-checkbox label="GROUP">集团层级</el-checkbox>
            <el-checkbox label="CUSTOMER">客户层级</el-checkbox>
            <el-checkbox label="PRODUCT">产品层级</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-row :gutter="16">
          <el-col :span="8">
            <el-form-item label="循环额度">
              <el-switch v-model="form.revolving" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="允许预占">
              <el-switch v-model="form.allowPreOccupy" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="强制担保">
              <el-switch v-model="form.guaranteeRequired" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="业务规则说明">
          <el-input v-model="form.description" type="textarea" :rows="2" placeholder="描述该产品的适用场景与风控要点" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <DemoOnlyBadge title="保存会更改产品配置" />
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getProductQuotas,
  createProductQuota,
  updateProductQuota,
  updateProductQuotaStatus,
  deleteProductQuota
} from '@/api/productQuota'

const categoryOptions = [
  { value: 'COMPREHENSIVE', label: '综合授信' },
  { value: 'LOAN', label: '贷款类' },
  { value: 'TRADE', label: '贸易融资类' },
  { value: 'GUARANTEE', label: '担保承诺类' }
]

const searchForm = reactive({
  keyword: '',
  category: '',
  status: ''
})

const list = ref([])
const loading = ref(false)
const saving = ref(false)
const dialogVisible = ref(false)
const dialogMode = ref('create')
const formRef = ref(null)

const emptyForm = () => ({
  productCode: '',
  productName: '',
  category: 'LOAN',
  revolving: true,
  applicableLevels: ['CUSTOMER', 'PRODUCT'],
  defaultTermMonths: 12,
  maxSingleRatio: 1.0,
  allowPreOccupy: true,
  guaranteeRequired: false,
  status: 'ACTIVE',
  sortOrder: 10,
  description: ''
})

const form = ref(emptyForm())

const rules = {
  productCode: [{ required: true, message: '请输入产品代码', trigger: 'blur' }],
  productName: [{ required: true, message: '请输入产品名称', trigger: 'blur' }],
  category: [{ required: true, message: '请选择产品大类', trigger: 'change' }],
  applicableLevels: [{ required: true, message: '请至少选择一个适用层级', trigger: 'change' }]
}

const getCategoryLabel = (val) => (categoryOptions.find((c) => c.value === val) || {}).label || val
const getLevelLabel = (lv) => ({ GROUP: '集团', CUSTOMER: '客户', PRODUCT: '产品' }[lv] || lv)

const loadData = async () => {
  loading.value = true
  try {
    const res = await getProductQuotas({
      keyword: searchForm.keyword || undefined,
      category: searchForm.category || undefined,
      status: searchForm.status || undefined
    })
    list.value = res.data || []
  } catch (e) {
    // 拦截器处理
  } finally {
    loading.value = false
  }
}

const handleReset = () => {
  searchForm.keyword = ''
  searchForm.category = ''
  searchForm.status = ''
  loadData()
}

const handleCreate = () => {
  dialogMode.value = 'create'
  form.value = emptyForm()
  dialogVisible.value = true
}

const handleEdit = (row) => {
  dialogMode.value = 'edit'
  form.value = {
    ...row,
    applicableLevels: Array.isArray(row.applicableLevels) ? [...row.applicableLevels] : ['CUSTOMER', 'PRODUCT']
  }
  dialogVisible.value = true
}

const handleSave = async () => {
  if (!formRef.value) return
  try {
    await formRef.value.validate()
    saving.value = true
    if (dialogMode.value === 'create') {
      await createProductQuota(form.value)
      ElMessage.success('产品额度配置创建成功')
    } else {
      await updateProductQuota(form.value.productCode, form.value)
      ElMessage.success('产品额度配置更新成功')
    }
    dialogVisible.value = false
    loadData()
  } catch (e) {
    // 校验或请求异常
  } finally {
    saving.value = false
  }
}

const handleStatusChange = async (row, enabled) => {
  const targetStatus = enabled ? 'ACTIVE' : 'INACTIVE'
  try {
    await updateProductQuotaStatus(row.productCode, targetStatus)
    row.status = targetStatus
    ElMessage.success(`已${enabled ? '启用' : '停用'} ${row.productName}`)
  } catch (e) {
    // 拦截器处理
  }
}

const handleDelete = async (row) => {
  try {
    await ElMessageBox.confirm(`确认删除产品配置 "${row.productName}" 吗？`, '提示', { type: 'warning' })
    await deleteProductQuota(row.productCode)
    ElMessage.success('删除成功')
    loadData()
  } catch (e) {
    // 取消或拦截器处理
  }
}

onMounted(loadData)
</script>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
}
.page-head__title {
  margin: 0 0 4px;
  font-size: 20px;
}
.page-head__desc {
  margin: 0;
  color: var(--muted);
  font-size: 13px;
}
.search-area {
  background: var(--surface, #FFFFFF);
  padding: 16px 16px 0;
  border-radius: 8px;
  margin-bottom: 16px;
}
.table-area {
  background: var(--surface, #FFFFFF);
  padding: 16px;
  border-radius: 8px;
}
</style>
