<template>
  <aside class="pf-card pane-form">
    <div class="card-head">
      <div class="card-title-wrap">
        <el-icon class="card-icon"><Operation /></el-icon>
        <h3>试算业务要素</h3>
      </div>
      <el-tooltip content="试算参数不会修改真实台账" placement="top">
        <el-icon class="head-hint-icon"><InfoFilled /></el-icon>
      </el-tooltip>
    </div>

    <el-form :model="form" label-position="top" class="pf-form">
      <el-form-item label="客户名称" required>
        <el-select
          v-model="form.customerId"
          filterable
          allow-create
          default-first-option
          clearable
          placeholder="选择或输入客户编号"
          style="width: 100%"
        >
          <el-option
            v-for="c in customerOptions"
            :key="c.customerId"
            :label="`${c.customerName || c.customerId}`"
            :value="c.customerId"
          >
            <div class="opt-row">
              <span>{{ c.customerName || c.customerId }}</span>
              <small class="opt-code mono-code">{{ c.customerId }}</small>
            </div>
          </el-option>
        </el-select>
        <div class="field-caption" v-if="form.customerId">客户编号：{{ form.customerId }}</div>
      </el-form-item>

      <el-form-item label="授信产品">
        <el-select
          v-model="form.productType"
          filterable
          default-first-option
          clearable
          placeholder="选择授信产品（可选）"
          style="width: 100%"
        >
          <el-option
            v-for="p in productOptions"
            :key="p.productCode"
            :label="p.productName"
            :value="p.productCode"
          >
            <div class="opt-row">
              <span>{{ p.productName }}</span>
              <span class="opt-meta">
                <small class="opt-code mono-code">{{ p.productCode }}</small>
                <small :class="p.status === 'INACTIVE' ? 'opt-off' : 'opt-on'">
                  {{ p.status === 'INACTIVE' ? '已停用' : '启用中' }}
                </small>
              </span>
            </div>
          </el-option>
        </el-select>
        <div class="field-caption" v-if="selectedProductLabel">
          授信产品：{{ selectedProductLabel }}
        </div>
      </el-form-item>

      <el-form-item label="业务动作" required>
        <el-select v-model="form.actionType" style="width: 100%">
          <el-option label="额度占用（提款预检）" value="OCCUPY" />
          <el-option label="额度预占（事前锁定）" value="PRE_OCCUPY" />
          <el-option label="额度释放（还款还原）" value="RELEASE" />
          <el-option label="额度冻结（风险管控）" value="FREEZE" />
          <el-option label="额度调整（授信变更）" value="ADJUST" />
        </el-select>
      </el-form-item>

      <el-form-item label="拟申请金额（元）" required>
        <el-input-number
          v-model="form.amount"
          :min="0.01"
          :step="100000"
          :precision="2"
          :controls="false"
          placeholder="输入试算金额"
          style="width: 100%"
          class="amount-input"
        />
        <div class="field-caption tabular">
          折合 CNY {{ formatMoney(form.amount) }}
          <span v-if="Number(form.amount) >= 10000" class="wan-hint">
            （{{ formatCompactRmb(form.amount) }}）
          </span>
        </div>
      </el-form-item>

      <div class="form-row-split">
        <el-form-item label="授信期限">
          <el-input-number
            v-model="form.termMonths"
            :min="1"
            :max="360"
            placeholder="12"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="是否预占">
          <div class="seg-toggle">
            <button
              type="button"
              :class="{ 'is-active': form.preOccupy || form.actionType === 'PRE_OCCUPY' }"
              @click="$emit('set-pre-occupy', true)"
            >
              是
            </button>
            <button
              type="button"
              :class="{ 'is-active': !form.preOccupy && form.actionType !== 'PRE_OCCUPY' }"
              @click="$emit('set-pre-occupy', false)"
            >
              否
            </button>
          </div>
        </el-form-item>
      </div>

      <el-form-item label="敞口口径">
        <div class="seg-toggle" role="group" aria-label="敞口口径切换">
          <button
            type="button"
            :class="{ 'is-active': form.exposureBasis === 'CONFIRMED_ONLY' }"
            @click="$emit('set-exposure-basis', 'CONFIRMED_ONLY')"
          >
            仅实缴
          </button>
          <button
            type="button"
            :class="{ 'is-active': form.exposureBasis === 'WITH_EXPECTED' }"
            @click="$emit('set-exposure-basis', 'WITH_EXPECTED')"
          >
            含预计缓释
          </button>
        </div>
        <div class="field-caption">
          {{ form.exposureBasis === 'CONFIRMED_ONLY' ? 'CONFIRMED_ONLY：仅计入已确认实缴保证金' : 'WITH_EXPECTED：计入含预计/在途缓释金额' }}
        </div>
      </el-form-item>

      <div class="form-row-margin">
        <el-form-item label="保证金（元）">
          <el-input-number
            v-model="form.marginAmount"
            :min="0"
            :step="100000"
            :precision="2"
            :controls="false"
            placeholder="可选"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="最低比例(%)">
          <el-input-number
            v-model="form.minMarginRatioPct"
            :min="0"
            :max="100"
            :step="5"
            :precision="2"
            :controls="false"
            placeholder="如 30"
            style="width: 100%"
          />
        </el-form-item>
      </div>

      <el-form-item label="担保方式">
        <el-select v-model="form.guaranteeMode" clearable placeholder="未指定" style="width: 100%">
          <el-option label="信用 / 无担保" value="CREDIT" />
          <el-option label="连带责任保证" value="GUARANTEE" />
          <el-option label="房地产/资产抵押" value="MORTGAGE" />
          <el-option label="存单/票据质押" value="PLEDGE" />
        </el-select>
      </el-form-item>

      <el-form-item label="指定额度ID（可选）">
        <el-input-number
          v-model="form.quotaId"
          :controls="false"
          :min="1"
          placeholder="留空自动匹配"
          style="width: 100%"
        />
      </el-form-item>

      <el-form-item label="测算基准日">
        <el-input :model-value="todayStr" readonly class="readonly-date" />
      </el-form-item>

      <div class="form-actions">
        <el-button type="primary" class="btn-run" :loading="loading" @click="$emit('run-check')">
          <el-icon><Promotion /></el-icon>
          <span>立即执行预检试算</span>
        </el-button>
        <el-button class="btn-reset" @click="$emit('reset-form')">重置条件</el-button>
      </div>
    </el-form>
  </aside>
</template>

<script>
import { formatMoney, formatCompactRmb } from './preflightUtils'

export default {
  name: 'PreflightInputPanel',
  props: {
    form: { type: Object, required: true },
    customerOptions: { type: Array, default: () => [] },
    productOptions: { type: Array, default: () => [] },
    selectedProductLabel: { type: String, default: '' },
    todayStr: { type: String, required: true },
    loading: { type: Boolean, default: false }
  },
  emits: ['set-pre-occupy', 'set-exposure-basis', 'run-check', 'reset-form'],
  setup() {
    return {
      formatMoney,
      formatCompactRmb
    }
  }
}
</script>

<style scoped src="./preflight.css"></style>
<style scoped>
.pf-form :deep(.el-form-item) {
  margin-bottom: 14px;
}

.pf-form :deep(.el-form-item__label) {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text, #0B1221);
  line-height: 1.4;
  margin-bottom: 5px;
  padding: 0;
}

.field-caption {
  margin-top: 4px;
  font-size: 11.5px;
  color: var(--muted, #5A6577);
  line-height: 1.3;
}

.wan-hint {
  color: var(--exposure-solid, #1D4ED8);
  font-weight: 500;
}

.opt-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.opt-meta { display: inline-flex; align-items: center; gap: 6px; }
.opt-code { color: var(--muted, #5A6577); font-size: 11px; }
.opt-on { color: var(--mitigation-solid, #0F766E); font-size: 11.5px; }
.opt-off { color: var(--danger, #DC2626); font-size: 11.5px; }

.amount-input :deep(input) {
  text-align: left;
  font-variant-numeric: tabular-nums;
  font-weight: 600;
  color: var(--text, #0B1221);
}

.form-row-split {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 104px;
  gap: 10px;
}

.form-row-margin {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.seg-toggle {
  display: grid;
  grid-template-columns: 1fr 1fr;
  width: 100%;
  background: var(--track, #E9EDF2);
  border-radius: 8px;
  padding: 3px;
  border: 1px solid var(--border, #E5E8EE);
  height: 32px;
}

.seg-toggle button {
  border: none;
  background: transparent;
  border-radius: 6px;
  font-size: 12.5px;
  font-weight: 500;
  color: var(--muted, #5A6577);
  cursor: pointer;
  transition: all 140ms ease;
}

.seg-toggle button.is-active {
  background: var(--surface, #FFFFFF);
  color: var(--text, #0B1221);
  font-weight: 600;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.08);
}

.readonly-date :deep(.el-input__wrapper) {
  background: var(--bg, #F7F8FA);
}

.form-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
  width: 100%;
  box-sizing: border-box;
}

.form-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.btn-run {
  flex: 1;
  min-width: 0;
  font-weight: 600;
  background: var(--exposure-solid, #1D4ED8);
  border-color: var(--exposure-solid, #1D4ED8);
}

.btn-reset {
  flex-shrink: 0;
  border-color: var(--border, #E5E8EE);
  color: var(--muted, #5A6577);
}
</style>
