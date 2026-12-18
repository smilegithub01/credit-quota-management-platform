<template>
  <div class="preflight-page">
    <div class="page-head">
      <div>
        <h2 class="page-head__title">业务前试算与规则预检</h2>
        <p class="page-head__desc">无副作用 Dry-run 校验：实时联动额度余额、多层管控共享上限与产品配置规则</p>
      </div>
      <div class="page-head__badges">
        <span class="pill pill--soft">只读试算 · 不锁库</span>
        <span class="pill pill--soft">零真实额度变更</span>
      </div>
    </div>

    <div class="workbench-grid">
      <!-- 左栏：试算业务要素 -->
      <section class="pane pane-form">
        <div class="pane-head">
          <h3>试算业务要素</h3>
          <span class="pane-sub">输入拟发起业务参数</span>
        </div>

        <el-form :model="form" label-position="top" class="pf-form">
          <el-form-item label="客户选择" required>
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
                :label="`${c.customerName || c.customerId}（${c.customerId}）`"
                :value="c.customerId"
              />
            </el-select>
          </el-form-item>

          <el-form-item label="产品配置">
            <el-select
              v-model="form.productType"
              filterable
              allow-create
              default-first-option
              clearable
              placeholder="选择授信产品（可选）"
              style="width: 100%"
            >
              <el-option
                v-for="p in productOptions"
                :key="p.productCode"
                :label="`${p.productName} (${p.status === 'INACTIVE' ? '已停用' : '启用中'})`"
                :value="p.productCode"
              />
            </el-select>
          </el-form-item>

          <el-form-item label="指定额度ID（可选）">
            <el-input-number
              v-model="form.quotaId"
              :controls="false"
              :min="1"
              placeholder="留空自动匹配客户/产品额度"
              style="width: 100%"
            />
          </el-form-item>

          <el-form-item label="拟执行动作" required>
            <el-select v-model="form.actionType" style="width: 100%">
              <el-option label="正式占用 (OCCUPY)" value="OCCUPY" />
              <el-option label="额度预占 (PRE_OCCUPY)" value="PRE_OCCUPY" />
              <el-option label="释放额度 (RELEASE)" value="RELEASE" />
              <el-option label="冻结额度 (FREEZE)" value="FREEZE" />
              <el-option label="额度调整 (ADJUST)" value="ADJUST" />
            </el-select>
          </el-form-item>

          <el-form-item label="试算金额（元）" required>
            <el-input-number
              v-model="form.amount"
              :min="0.01"
              :step="100000"
              :precision="2"
              style="width: 100%"
            />
          </el-form-item>

          <div class="form-row-2">
            <el-form-item label="期限（月）">
              <el-input-number
                v-model="form.termMonths"
                :min="1"
                :max="360"
                :controls="false"
                placeholder="如 12"
                style="width: 100%"
              />
            </el-form-item>
            <el-form-item label="担保方式">
              <el-select v-model="form.guaranteeMode" clearable placeholder="未指定" style="width: 100%">
                <el-option label="信用" value="CREDIT" />
                <el-option label="保证" value="GUARANTEE" />
                <el-option label="抵押" value="MORTGAGE" />
                <el-option label="质押" value="PLEDGE" />
              </el-select>
            </el-form-item>
          </div>

          <el-form-item v-if="form.actionType === 'OCCUPY'">
            <el-checkbox v-model="form.preOccupy">按预占规则校验（同时检查预占开关）</el-checkbox>
          </el-form-item>

          <div class="form-actions">
            <el-button type="primary" class="btn-primary" :loading="loading" @click="runCheck">
              立即执行预检试算
            </el-button>
            <el-button @click="resetForm">重置条件</el-button>
          </div>
        </el-form>
      </section>

      <!-- 中栏：结论横幅 + 规则与数据对账明细 -->
      <section class="pane pane-center">
        <div v-if="!result" class="empty-state">
          <el-icon class="empty-icon"><Aim /></el-icon>
          <h4>等待发起预检试算</h4>
          <p>在左侧选择客户、产品与拟申请金额，点击“立即执行预检试算”即可查看逐条规则对账与层级卡点。</p>
        </div>

        <template v-else>
          <div class="verdict-banner" :class="`verdict--${result.verdict.toLowerCase()}`">
            <div class="verdict-main">
              <span class="verdict-badge">{{ verdictLabel(result.verdict) }}</span>
              <span class="verdict-title">{{ result.summary }}</span>
            </div>
            <div class="verdict-stats">
              <span class="stat-chip stat--pass">通过 {{ result.passCount }}</span>
              <span class="stat-chip stat--warn">提示 {{ result.warnCount }}</span>
              <span class="stat-chip stat--block">阻断 {{ result.blockCount }}</span>
            </div>
          </div>

          <div class="pane-head table-head">
            <div>
              <h3>规则与数据对账明细</h3>
              <span class="pane-sub">
                目标：{{ result.customerName || result.customerId }} · {{ result.productName || result.productType }}
                <template v-if="result.quotaId">（额度 #{{ result.quotaId }}）</template>
              </span>
            </div>
            <span v-if="result.maxPassingAmount !== null && result.maxPassingAmount !== undefined" class="max-pass">
              最大可通过：<b>¥{{ formatMoney(result.maxPassingAmount) }}</b>
            </span>
          </div>

          <div class="table-wrap">
            <table class="recon-table">
              <thead>
                <tr>
                  <th>规则项</th>
                  <th>当前真实数据</th>
                  <th>规则阈值 / 来源</th>
                  <th>试算后结果</th>
                  <th>结论</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="rule in result.rules" :key="rule.ruleCode">
                  <td>
                    <div class="rule-name">{{ rule.ruleName }}</div>
                    <div class="rule-msg">{{ rule.message }}</div>
                  </td>
                  <td class="mono">{{ rule.currentValue }}</td>
                  <td class="muted">{{ rule.thresholdAndSource }}</td>
                  <td class="mono">{{ rule.projectedValue }}</td>
                  <td>
                    <span class="status-pill" :class="`pill--${rule.status.toLowerCase()}`">
                      {{ statusLabel(rule.status) }}
                    </span>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </template>
      </section>

      <!-- 右栏：卡点定位与可行解法 -->
      <section class="pane pane-right">
        <div class="pane-head">
          <h3>卡点定位与可行解法</h3>
          <span class="pane-sub">三层额度链路追踪</span>
        </div>

        <div v-if="!result" class="right-empty">
          试算完成后，这里将展示集团 → 客户 → 产品管控链路及可执行调剂建议。
        </div>

        <template v-else>
          <div class="trace-list" v-if="result.hierarchyTrace && result.hierarchyTrace.length">
            <div
              v-for="(node, idx) in result.hierarchyTrace"
              :key="node.quotaId"
              class="trace-node"
              :class="[`node--${node.status.toLowerCase()}`, { 'is-target': node.targetNode }]"
            >
              <div class="trace-top">
                <span class="trace-level">{{ levelLabel(node.quotaLevel) }}</span>
                <span class="trace-id">#{{ node.quotaId }}</span>
                <span class="status-pill" :class="`pill--${node.status.toLowerCase()}`">
                  {{ statusLabel(node.status) }}
                </span>
              </div>
              <div class="trace-name">
                {{ node.customerName || node.customerId }}
                <small v-if="node.targetNode" class="target-tag">当前目标</small>
              </div>
              <div class="trace-metrics">
                <span>可用 <b>¥{{ formatMoney(node.availableQuota) }}</b></span>
                <span>试算后 <b>¥{{ formatMoney(node.projectedAvailableQuota) }}</b></span>
              </div>
              <div class="trace-note">{{ node.note }}</div>
              <div v-if="idx < result.hierarchyTrace.length - 1" class="trace-connector">↓</div>
            </div>
          </div>

          <div class="suggestions-block">
            <h4 class="sub-heading">可行解法与建议</h4>
            <div v-if="!result.suggestions || !result.suggestions.length" class="no-suggestion">
              当前试算无阻塞项，无需调整参数。
            </div>
            <div v-for="(s, i) in result.suggestions" :key="i" class="suggestion-card">
              <div class="suggestion-title">{{ s.title }}</div>
              <p class="suggestion-detail">{{ s.detail }}</p>
              <el-button
                v-if="s.type === 'FILL_AMOUNT' && s.recommendedAmount"
                type="primary"
                size="small"
                class="btn-fill"
                @click="applyFillAmount(s.recommendedAmount)"
              >
                {{ s.actionLabel || '一键回填金额并重算' }}
              </el-button>
            </div>
          </div>
        </template>

        <div class="pane-footer-note">
          预检为无副作用试算，不锁定或扣减真实额度
        </div>
      </section>
    </div>
  </div>
</template>

<script>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getAllCustomers } from '@/api/customer'
import { getProductQuotas } from '@/api/productQuota'
import { preflightCheck } from '@/api/quota'

export default {
  name: 'PreflightCheck',
  setup() {
    const loading = ref(false)
    const customerOptions = ref([])
    const productOptions = ref([])
    const result = ref(null)

    const defaultForm = () => ({
      customerId: '',
      quotaId: undefined,
      productType: '',
      actionType: 'OCCUPY',
      amount: 1000000,
      termMonths: 12,
      guaranteeMode: '',
      preOccupy: false
    })

    const form = reactive(defaultForm())

    const loadOptions = async () => {
      try {
        const [customers, prodRes] = await Promise.allSettled([
          getAllCustomers(),
          getProductQuotas()
        ])
        if (customers.status === 'fulfilled' && Array.isArray(customers.value)) {
          customerOptions.value = customers.value
          if (!form.customerId && customerOptions.value.length > 0) {
            form.customerId = customerOptions.value[0].customerId
          }
        }
        if (prodRes.status === 'fulfilled' && prodRes.value && Array.isArray(prodRes.value.data)) {
          productOptions.value = prodRes.value.data
        }
      } catch (e) {
        // 选项加载失败不阻塞手动输入
      }
    }

    const runCheck = async () => {
      if (!form.customerId && !form.quotaId) {
        ElMessage.warning('请先选择客户编号或输入额度ID')
        return
      }
      if (!form.amount || Number(form.amount) <= 0) {
        ElMessage.warning('请输入大于 0 的试算金额')
        return
      }
      loading.value = true
      try {
        const payload = {
          customerId: form.customerId || undefined,
          quotaId: form.quotaId || undefined,
          productType: form.productType || undefined,
          actionType: form.actionType,
          amount: form.amount,
          termMonths: form.termMonths || undefined,
          guaranteeMode: form.guaranteeMode || undefined,
          preOccupy: form.actionType === 'PRE_OCCUPY' ? true : form.preOccupy
        }
        const res = await preflightCheck(payload)
        result.value = res.data || null
      } catch (err) {
        ElMessage.error(err?.message || '预检试算请求失败')
      } finally {
        loading.value = false
      }
    }

    const applyFillAmount = async (amt) => {
      form.amount = Number(amt)
      ElMessage.success(`已回填最大可通过金额 ¥${formatMoney(amt)}，正在重新试算`)
      await runCheck()
    }

    const resetForm = () => {
      Object.assign(form, defaultForm())
      result.value = null
    }

    const formatMoney = (val) => {
      const num = Number(val || 0)
      return num.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
    }

    const statusLabel = (s) => ({ PASS: '通过', WARN: '提示', BLOCK: '阻断' }[s] || s)
    const verdictLabel = (v) => ({ PASS: '预检通过', WARN: '关注提示', BLOCK: '预检阻断' }[v] || v)
    const levelLabel = (l) => ({ GROUP: '集团层', CUSTOMER: '客户层', PRODUCT: '产品层' }[l] || l || '额度')

    onMounted(loadOptions)

    return {
      loading,
      customerOptions,
      productOptions,
      form,
      result,
      runCheck,
      applyFillAmount,
      resetForm,
      formatMoney,
      statusLabel,
      verdictLabel,
      levelLabel
    }
  }
}
</script>

<style scoped>
.preflight-page {
  min-height: calc(100vh - 96px);
  padding: 16px 20px 24px;
  background: #F5F7FA;
  color: #1E293B;
}

.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}

.page-head__title {
  margin: 0;
  font-size: 20px;
  font-weight: 700;
  color: #0F172A;
}

.page-head__desc {
  margin: 4px 0 0;
  font-size: 13px;
  color: #64748B;
}

.page-head__badges {
  display: flex;
  gap: 8px;
}

.pill--soft {
  display: inline-flex;
  align-items: center;
  padding: 4px 10px;
  border-radius: 999px;
  background: #EFF6FF;
  border: 1px solid #DBEAFE;
  color: #2563EB;
  font-size: 12px;
  font-weight: 500;
}

.workbench-grid {
  display: grid;
  grid-template-columns: 296px minmax(0, 1fr) 312px;
  gap: 16px;
  align-items: start;
}

@media (max-width: 1260px) {
  .workbench-grid {
    grid-template-columns: 276px minmax(0, 1fr);
  }
  .pane-right {
    grid-column: 1 / -1;
  }
}

@media (max-width: 860px) {
  .workbench-grid {
    grid-template-columns: 1fr;
  }
}

.pane {
  background: #FFFFFF;
  border: 1px solid #E2E8F0;
  border-radius: 12px;
  padding: 16px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.pane-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 14px;
}

.pane-head h3 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: #0F172A;
}

.pane-sub {
  font-size: 12px;
  color: #64748B;
}

.form-row-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.form-actions {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 8px;
}

.btn-primary {
  width: 100%;
  background: #2563EB;
  border-color: #2563EB;
  font-weight: 600;
}

.btn-primary:hover {
  background: #1D4ED8;
  border-color: #1D4ED8;
}

.empty-state {
  text-align: center;
  padding: 72px 24px;
  color: #64748B;
}

.empty-icon {
  font-size: 38px;
  color: #93C5FD;
  margin-bottom: 10px;
}

.empty-state h4 {
  margin: 0 0 6px;
  color: #334155;
  font-size: 16px;
}

.empty-state p {
  margin: 0 auto;
  max-width: 360px;
  font-size: 13px;
  line-height: 1.6;
}

.verdict-banner {
  border-radius: 10px;
  padding: 14px 16px;
  margin-bottom: 16px;
  border: 1px solid transparent;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.verdict--pass {
  background: #ECFDF5;
  border-color: #A7F3D0;
}

.verdict--warn {
  background: #FFFBEB;
  border-color: #FDE68A;
}

.verdict--block {
  background: #FEF2F2;
  border-color: #FECACA;
}

.verdict-main {
  display: flex;
  align-items: center;
  gap: 10px;
  flex: 1;
  min-width: 220px;
}

.verdict-badge {
  padding: 3px 10px;
  border-radius: 6px;
  font-size: 12px;
  font-weight: 700;
  white-space: nowrap;
}

.verdict--pass .verdict-badge { background: #10B981; color: #FFFFFF; }
.verdict--warn .verdict-badge { background: #F59E0B; color: #FFFFFF; }
.verdict--block .verdict-badge { background: #EF4444; color: #FFFFFF; }

.verdict-title {
  font-size: 13.5px;
  font-weight: 500;
  color: #0F172A;
}

.verdict-stats {
  display: flex;
  gap: 6px;
}

.stat-chip {
  font-size: 12px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
  background: #FFFFFF;
}

.stat--pass { color: #059669; }
.stat--warn { color: #D97706; }
.stat--block { color: #DC2626; }

.table-head {
  align-items: center;
}

.max-pass {
  font-size: 12.5px;
  color: #475569;
  white-space: nowrap;
}

.max-pass b {
  color: #2563EB;
}

.table-wrap {
  overflow-x: auto;
  border: 1px solid #E2E8F0;
  border-radius: 8px;
}

.recon-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}

.recon-table th {
  text-align: left;
  background: #F8FAFC;
  color: #475569;
  font-weight: 600;
  padding: 10px 12px;
  border-bottom: 1px solid #E2E8F0;
  white-space: nowrap;
}

.recon-table td {
  padding: 10px 12px;
  border-bottom: 1px solid #F1F5F9;
  vertical-align: top;
}

.recon-table tr:last-child td {
  border-bottom: none;
}

.rule-name {
  font-weight: 600;
  color: #0F172A;
}

.rule-msg {
  font-size: 12px;
  color: #64748B;
  margin-top: 2px;
}

.mono {
  font-variant-numeric: tabular-nums;
  color: #1E293B;
}

.muted {
  color: #64748B;
  font-size: 12.5px;
}

.status-pill {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 600;
  white-space: nowrap;
}

.pill--pass { background: #ECFDF5; color: #059669; }
.pill--warn { background: #FFFBEB; color: #D97706; }
.pill--block { background: #FEF2F2; color: #DC2626; }

.right-empty {
  font-size: 13px;
  color: #64748B;
  padding: 24px 0;
  line-height: 1.6;
}

.trace-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 16px;
}

.trace-node {
  border: 1px solid #E2E8F0;
  border-radius: 10px;
  padding: 10px 12px;
  background: #F8FAFC;
  position: relative;
}

.trace-node.node--block {
  border-color: #FCA5A5;
  background: #FEF2F2;
}

.trace-node.node--warn {
  border-color: #FCD34D;
  background: #FFFBEB;
}

.trace-node.is-target {
  box-shadow: inset 3px 0 0 #2563EB;
}

.trace-top {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 4px;
}

.trace-level {
  font-size: 11px;
  font-weight: 700;
  color: #2563EB;
  background: #EFF6FF;
  padding: 1px 6px;
  border-radius: 4px;
}

.trace-id {
  font-size: 12px;
  color: #64748B;
  margin-right: auto;
}

.trace-name {
  font-size: 13px;
  font-weight: 600;
  color: #0F172A;
  margin-bottom: 4px;
}

.target-tag {
  margin-left: 6px;
  font-size: 11px;
  font-weight: 500;
  color: #2563EB;
}

.trace-metrics {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: #475569;
  font-variant-numeric: tabular-nums;
}

.trace-note {
  margin-top: 4px;
  font-size: 11.5px;
  color: #64748B;
}

.trace-connector {
  text-align: center;
  color: #94A3B8;
  font-size: 13px;
  margin-top: 6px;
  margin-bottom: -10px;
}

.sub-heading {
  margin: 0 0 10px;
  font-size: 13.5px;
  font-weight: 600;
  color: #0F172A;
}

.no-suggestion {
  font-size: 12.5px;
  color: #059669;
  background: #ECFDF5;
  border-radius: 8px;
  padding: 10px 12px;
}

.suggestion-card {
  border: 1px solid #DBEAFE;
  background: #F8FAFC;
  border-radius: 10px;
  padding: 10px 12px;
  margin-bottom: 10px;
}

.suggestion-title {
  font-size: 13px;
  font-weight: 600;
  color: #1E3A8A;
  margin-bottom: 4px;
}

.suggestion-detail {
  margin: 0 0 8px;
  font-size: 12px;
  color: #475569;
  line-height: 1.5;
}

.btn-fill {
  background: #2563EB;
  border-color: #2563EB;
}

.pane-footer-note {
  margin-top: 14px;
  padding-top: 10px;
  border-top: 1px dashed #CBD5E1;
  font-size: 11.5px;
  color: #64748B;
  text-align: center;
}
</style>
