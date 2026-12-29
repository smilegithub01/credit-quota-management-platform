<template>
  <el-dialog
    :model-value="visible"
    :title="mode === 'create' ? '新建额度' : '编辑额度'"
    width="680px"
    destroy-on-close
    @update:model-value="$emit('update:visible', $event)"
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
      <el-row :gutter="20">
        <el-col :span="12">
          <el-form-item :label="$t('message.quota.quotaLevel')" prop="quotaLevel">
            <el-select v-model="form.quotaLevel" style="width: 100%">
              <el-option v-for="item in quotaLevelOptions" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item :label="$t('message.quota.quotaStatus')" prop="quotaStatus">
            <el-select v-model="form.quotaStatus" style="width: 100%">
              <el-option v-for="item in quotaStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
        </el-col>
      </el-row>
      <el-row :gutter="20">
        <el-col :span="12">
          <el-form-item :label="form.quotaLevel === 'GROUP' ? '所属集团' : $t('message.quota.customer')" prop="customerId">
            <el-select
              v-if="form.quotaLevel === 'GROUP'"
              v-model="form.customerId"
              :disabled="mode !== 'create'"
              filterable
              clearable
              placeholder="请选择集团客户节点"
              style="width: 100%"
            >
              <el-option
                v-for="grp in groupOptions"
                :key="grp.customerId"
                :label="`${grp.customerName} (${grp.customerId})${grp.isDemo ? ' [演练]' : ''}`"
                :value="grp.customerId"
              />
            </el-select>
            <el-select
              v-else-if="mode === 'create'"
              v-model="form.customerId"
              filterable remote clearable
              placeholder="输入客户编号或名称"
              :remote-method="searchCustomers"
              :loading="searching"
              :no-data-text="searchFailed ? '客户查询失败，请重试' : '未找到客户'"
              style="width: 100%"
              @visible-change="open => open && searchCustomers('')"
            >
              <el-option
                v-for="customer in customers"
                :key="customer.customerId"
                :label="customer.customerName ? `${customer.customerName} (${customer.customerId})` : customer.customerId"
                :value="customer.customerId"
              />
            </el-select>
            <el-input v-else :model-value="form.customerId" disabled />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item :label="$t('message.quota.quotaType')" prop="quotaType">
            <el-select v-model="form.quotaType" :disabled="mode !== 'create'" style="width: 100%">
              <el-option v-for="item in quotaTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
        </el-col>
      </el-row>
      <el-row :gutter="20">
        <el-col :span="12">
          <el-form-item :label="$t('message.quota.totalQuota')" prop="totalQuota">
            <el-input v-model="form.totalQuota" inputmode="decimal" placeholder="请输入大于 0 的金额" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item :label="$t('message.quota.currency')" prop="currency">
            <el-select v-model="form.currency" style="width: 100%">
              <el-option label="人民币 CNY" value="CNY" />
              <el-option label="美元 USD" value="USD" />
              <el-option label="欧元 EUR" value="EUR" />
            </el-select>
          </el-form-item>
        </el-col>
      </el-row>
      <el-row :gutter="20">
        <el-col :span="12">
          <el-form-item :label="$t('message.quota.effectiveDate')" prop="effectiveDate">
            <el-date-picker v-model="form.effectiveDate" type="date" value-format="YYYY-MM-DDTHH:mm:ss" style="width: 100%" />
          </el-form-item>
        </el-col>
        <el-col :span="12">
          <el-form-item :label="$t('message.quota.expireDate')" prop="expireDate">
            <el-date-picker v-model="form.expireDate" type="date" value-format="YYYY-MM-DDTHH:mm:ss" style="width: 100%" />
          </el-form-item>
        </el-col>
      </el-row>
      <el-form-item label="父额度ID(可选)" prop="parentQuotaId">
        <el-input-number v-model="form.parentQuotaId" :min="1" :controls="false" placeholder="关联上级额度ID（实现多层管控）" style="width: 100%" />
      </el-form-item>
      <el-form-item label="额度管理员" prop="quotaManager">
        <el-input v-model="form.quotaManager" />
      </el-form-item>
      <el-form-item prop="guaranteeInfo">
        <template #label>
          <span class="guarantee-form-label">
            担保信息
            <el-tag size="small" type="info" effect="plain" class="caliber-inline-tag">备注，不抵扣</el-tag>
          </span>
        </template>
        <el-input
          v-model="form.guaranteeInfo"
          type="textarea"
          :rows="2"
          placeholder="仅作批复备注说明，不冲减敞口占用（低风险缓释请在缓释台账维护）"
        />
      </el-form-item>
      <el-form-item label="风控措施" prop="riskControlMeasures">
        <el-input v-model="form.riskControlMeasures" type="textarea" :rows="2" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="$emit('update:visible', false)">{{ $t('message.common.cancel') }}</el-button>
      <DemoOnlyBadge title="确认将修改演示账本数据" />
      <el-button type="primary" :loading="saving" @click="$emit('save')">{{ $t('message.common.save') }}</el-button>
    </template>
  </el-dialog>
</template>

<script>
import { ref, watch } from 'vue'
import { getCustomerList } from '@/api/customer'

export default {
  name: 'QuotaFormDialog',
  props: {
    visible: { type: Boolean, default: false },
    mode: { type: String, default: 'create' },
    form: { type: Object, required: true },
    rules: { type: Object, default: () => ({}) },
    quotaLevelOptions: { type: Array, default: () => [] },
    quotaStatusOptions: { type: Array, default: () => [] },
    quotaTypeOptions: { type: Array, default: () => [] },
    groupOptions: { type: Array, default: () => [] },
    saving: { type: Boolean, default: false }
  },
  emits: ['update:visible', 'save'],
  setup(props) {
    const formRef = ref(null)
    const customers = ref([])
    const searching = ref(false)
    const searchFailed = ref(false)
    let searchId = 0
    const searchCustomers = async query => {
      const id = ++searchId
      searching.value = true
      searchFailed.value = false
      try {
        const { data } = await getCustomerList({ keyword: query.trim(), page: 1, size: 30 })
        if (id === searchId) customers.value = (data?.list || []).filter(row => row.customerId)
      } catch {
        if (id !== searchId) return
        customers.value = []
        searchFailed.value = true
      } finally {
        if (id === searchId) searching.value = false
      }
    }
    watch(() => props.visible, () => {
      ++searchId
      customers.value = []
      searching.value = false
      searchFailed.value = false
    })
    watch(() => props.form.quotaLevel === 'GROUP', () => {
      if (props.visible && props.mode === 'create') props.form.customerId = ''
    })
    return { formRef, customers, searching, searchFailed, searchCustomers }
  },
  methods: {
    validate() {
      return this.formRef?.validate()
    }
  }
}
</script>

<style scoped>
.guarantee-form-label { display: inline-flex; align-items: center; gap: 4px; line-height: 1.2; flex-wrap: wrap; justify-content: flex-end; }
.caliber-inline-tag { font-size: 10.5px; height: 18px; line-height: 16px; padding: 0 5px; margin-left: 4px; vertical-align: middle; }
</style>
