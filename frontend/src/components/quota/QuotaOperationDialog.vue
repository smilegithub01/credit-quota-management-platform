<template>
  <el-dialog
    :model-value="modelValue"
    :title="title"
    width="460px"
    destroy-on-close
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-alert type="info" :closable="false" show-icon :title="tip" style="margin-bottom: 16px" />
    <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
      <el-form-item v-if="needsAmount" :label="$t('message.quota.adjustmentAmount')" prop="amount">
        <el-input-number v-model="form.amount" :precision="2" :controls="false" style="width: 100%" />
      </el-form-item>
      <el-form-item v-if="needsAmount" :label="operation === 'distribute' ? '目标子客户ID' : '业务关联号'" prop="referenceId">
        <el-input v-model="form.referenceId" :placeholder="operation === 'distribute' ? '必填，集团成员客户编号' : '可选'" />
      </el-form-item>
      <el-form-item label="备注" prop="remarks">
        <el-input v-model="form.remarks" type="textarea" :rows="2" placeholder="可选" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">{{ $t('message.common.cancel') }}</el-button>
      <DemoOnlyBadge title="确认将修改演示账本数据" />
      <el-button type="primary" :loading="operating" @click="submit">{{ $t('message.common.confirm') }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, reactive, computed, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  adjustQuota,
  occupyQuota,
  releaseQuota,
  freezeQuota,
  unfreezeQuota,
  enableQuota,
  disableQuota,
  distributeGroupQuota
} from '@/api/quota'
import { OPERATION_META } from '@/views/quota/quotaMeta'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  operation: { type: String, default: '' },
  row: { type: Object, default: null }
})
const emit = defineEmits(['update:modelValue', 'success'])

const formRef = ref(null)
const form = reactive({ amount: 0, referenceId: '', remarks: '' })
const rules = {
  amount: [{ required: true, message: '请输入金额', trigger: 'blur' }]
}
const operating = ref(false)

const meta = computed(() => OPERATION_META[props.operation] || {})
const title = computed(() => meta.value.title || '额度操作')
const tip = computed(() => meta.value.tip || '')
const needsAmount = computed(() => !!meta.value.needsAmount)

watch(() => props.modelValue, (visible) => {
  if (visible) {
    form.amount = 0
    form.referenceId = ''
    form.remarks = ''
  }
})

const handlers = {
  adjust: adjustQuota,
  occupy: occupyQuota,
  release: releaseQuota,
  freeze: freezeQuota,
  unfreeze: unfreezeQuota,
  enable: enableQuota,
  disable: disableQuota,
  distribute: distributeGroupQuota
}

const submit = async () => {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid || !props.row) return
  operating.value = true
  try {
    const payload = {
      quotaId: props.row.quotaId,
      customerId: props.row.customerId,
      quotaType: props.row.quotaType,
      amount: form.amount,
      referenceId: form.referenceId,
      remarks: form.remarks
    }
    const response = await handlers[props.operation](payload)
    const result = response.data || {}
    if (result.success === false) {
      ElMessage.warning(result.message || '操作未成功')
    } else {
      ElMessage.success('操作成功')
      emit('update:modelValue', false)
      emit('success')
    }
  } catch (error) {
    // 错误提示由 request 拦截器统一处理
  } finally {
    operating.value = false
  }
}
</script>
