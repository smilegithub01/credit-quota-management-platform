<template>
  <div class="preflight-page">
    <header class="pf-header">
      <div class="pf-header-left">
        <div class="pf-title-row">
          <h1 class="pf-title">业务前试算与规则预检</h1>
          <span class="pf-mode-badge">试算模式（无副作用）</span>
        </div>
        <p class="pf-subtitle">Pre-flight Credit Quota Check &amp; Rule-Data Traceability Workbench</p>
      </div>
      <div class="pf-header-right">
        <el-button size="small" type="primary" plain @click="simulatorOpen = true">沙箱推演</el-button>
        <span class="pf-meta-pill">只读校验 · 不锁库</span>
      </div>
    </header>

    <div class="workbench-grid">
      <!-- 左栏：试算业务要素 -->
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
                  <small class="opt-code">{{ c.customerId }}</small>
                </div>
              </el-option>
            </el-select>
            <div class="field-caption" v-if="form.customerId">客户编号：{{ form.customerId }}</div>
          </el-form-item>

          <el-form-item label="授信产品">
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
                :label="p.productName"
                :value="p.productCode"
              >
                <div class="opt-row">
                  <span>{{ p.productName }}</span>
                  <small :class="p.status === 'INACTIVE' ? 'opt-off' : 'opt-on'">
                    {{ p.status === 'INACTIVE' ? '已停用' : '启用中' }}
                  </small>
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
                  @click="setPreOccupy(true)"
                >
                  是
                </button>
                <button
                  type="button"
                  :class="{ 'is-active': !form.preOccupy && form.actionType !== 'PRE_OCCUPY' }"
                  @click="setPreOccupy(false)"
                >
                  否
                </button>
              </div>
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
            <el-button type="primary" class="btn-run" :loading="loading" @click="runCheck">
              <el-icon><Promotion /></el-icon>
              <span>立即执行预检试算</span>
            </el-button>
            <el-button class="btn-reset" @click="resetForm">重置条件</el-button>
          </div>
        </el-form>
      </aside>

      <!-- 中栏：结论横幅 + 规则与数据对账明细 -->
      <main class="pane-center">
        <template v-if="!result">
          <div class="pf-card empty-card">
            <div class="empty-icon-wrap">
              <el-icon><Aim /></el-icon>
            </div>
            <h3>等待发起业务前预检试算</h3>
            <p>在左侧配置客户、授信产品与拟申请金额，点击“立即执行预检试算”，即可获得逐条规则对账与三层额度链路卡点分析。</p>
            <div class="empty-chips">
              <span>余额与共享上限联动</span>
              <span>产品规则实时校验</span>
              <span>零副作用不锁库</span>
            </div>
          </div>
        </template>

        <template v-else>
          <!-- 结论横幅 -->
          <section class="verdict-banner" :class="`verdict--${result.verdict.toLowerCase()}`">
            <div class="verdict-icon-box">
              <el-icon v-if="result.verdict === 'PASS'"><CircleCheckFilled /></el-icon>
              <el-icon v-else-if="result.verdict === 'WARN'"><WarningFilled /></el-icon>
              <el-icon v-else><WarningFilled /></el-icon>
            </div>
            <div class="verdict-content">
              <div class="verdict-pill-line">
                <span class="verdict-pill">
                  预检结果：
                  <template v-if="result.blockCount">{{ result.blockCount }} 项阻断 · </template>
                  <template v-if="result.warnCount">{{ result.warnCount }} 项提示 · </template>
                  {{ result.passCount }} 项通过
                </span>
              </div>
              <div class="verdict-headline">{{ result.summary }}</div>
              <div class="verdict-sub">
                目标对象：{{ result.customerName || result.customerId }} · {{ result.productName || result.productType }}
                <template v-if="result.quotaId">（额度 #{{ result.quotaId }}）</template>
              </div>
              <div class="verdict-links">
                <button type="button" class="link-btn" @click="$router.push('/query')">查看额度全景</button>
                <span class="link-sep">|</span>
                <button type="button" class="link-btn" @click="exportReport">导出试算明细</button>
              </div>
            </div>
          </section>

          <!-- 规则与数据对账明细 -->
          <section class="pf-card recon-card">
            <div class="card-head recon-head">
              <div>
                <div class="card-title-wrap">
                  <el-icon class="card-icon"><Document /></el-icon>
                  <h3>规则与数据对账明细</h3>
                </div>
                <p class="card-sub">规则触发与数据溯源比对表（共 {{ result.rules.length }} 项规则）</p>
              </div>
              <div class="max-pass-chip" v-if="result.maxPassingAmount !== null && result.maxPassingAmount !== undefined">
                最大可通过 <b class="tabular">¥{{ formatMoney(result.maxPassingAmount) }}</b>
              </div>
            </div>

            <div class="table-scroll">
              <table class="recon-table">
                <thead>
                  <tr>
                    <th class="col-rule">规则项</th>
                    <th class="col-cur">当前真实数据</th>
                    <th class="col-thr">规则阈值 / 来源</th>
                    <th class="col-proj">试算后结果</th>
                    <th class="col-status">结论</th>
                  </tr>
                </thead>
                <tbody>
                  <tr
                    v-for="rule in result.rules"
                    :key="rule.ruleCode"
                    :class="`row--${rule.status.toLowerCase()}`"
                  >
                    <td>
                      <div class="rule-name">{{ rule.ruleName }}</div>
                      <div class="rule-msg">{{ rule.message }}</div>
                    </td>
                    <td class="tabular cell-strong">{{ rule.currentValue }}</td>
                    <td class="cell-muted">{{ rule.thresholdAndSource }}</td>
                    <td class="tabular cell-proj">{{ rule.projectedValue }}</td>
                    <td class="col-status">
                      <span class="status-pill" :class="`pill--${rule.status.toLowerCase()}`">
                        <span class="dot"></span>
                        {{ statusLabel(rule.status) }}
                      </span>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </section>
        </template>
      </main>

      <!-- 右栏：卡点定位与可行解法 -->
      <aside class="pf-card pane-right">
        <div class="card-head">
          <div class="card-title-wrap">
            <el-icon class="card-icon"><QuestionFilled /></el-icon>
            <h3>卡点定位与可行解法</h3>
          </div>
        </div>

        <template v-if="!result">
          <div class="right-placeholder">
            试算完成后，这里将可视化呈现“集团 → 客户 → 产品”三层额度树卡点，并给出可一键回填的可行解法。
          </div>
        </template>

        <template v-else>
          <div class="sub-block" v-if="result.hierarchyTrace && result.hierarchyTrace.length">
            <div class="sub-label">(a) 卡点层级定位（额度树剖析）</div>
            <div class="tree-wrap">
              <div
                v-for="(node, idx) in result.hierarchyTrace"
                :key="node.quotaId"
                class="tree-step"
                :style="{ paddingLeft: `${idx * 16}px` }"
              >
                <div v-if="idx > 0" class="tree-elbow"></div>
                <div
                  class="tree-node"
                  :class="[`tnode--${node.status.toLowerCase()}`, { 'is-target': node.targetNode }]"
                >
                  <div class="tnode-line">
                    <el-icon class="tnode-icon">
                      <CircleCheck v-if="node.status === 'PASS'" />
                      <WarningFilled v-else />
                    </el-icon>
                    <span class="tnode-title">
                      {{ levelLabel(node.quotaLevel) }}（{{ formatCompactRmb(node.availableQuota) }}）
                    </span>
                  </div>
                  <div class="tnode-meta">
                    <span>{{ node.customerName || node.customerId }}</span>
                    <span class="tnode-state">{{ node.targetNode ? '当前目标' : `#${node.quotaId}` }} · {{ statusLabel(node.status) }}</span>
                  </div>
                  <div class="tnode-note" v-if="node.status !== 'PASS'">{{ node.note }}</div>
                </div>
              </div>
            </div>
          </div>

          <div class="sub-block">
            <div class="sub-label">(b) 可行解法推荐</div>
            <div v-if="!result.suggestions || !result.suggestions.length" class="pass-tip-card">
              <el-icon><CircleCheckFilled /></el-icon>
              <span>当前试算全部硬性规则通过，可直接发起正式业务。</span>
            </div>

            <div
              v-for="(s, i) in result.suggestions"
              :key="i"
              class="sol-card"
              :class="s.type === 'FILL_AMOUNT' ? 'sol--blue' : 'sol--amber'"
            >
              <span class="sol-tag">
                推荐方案 {{ String.fromCharCode(65 + i) }} · {{ suggestionTypeLabel(s.type) }}
              </span>
              <div class="sol-title">{{ s.title }}</div>
              <p class="sol-detail">{{ s.detail }}</p>
              <el-button
                v-if="s.type === 'FILL_AMOUNT' && s.recommendedAmount"
                type="primary"
                size="small"
                class="sol-btn-blue"
                @click="applyFillAmount(s.recommendedAmount)"
              >
                一键回填
              </el-button>
              <el-button
                v-else-if="s.type === 'GROUP_TRANSFER'"
                size="small"
                class="sol-btn-amber"
                @click="goTransferPreview"
              >
                发起调剂预演
              </el-button>
            </div>
          </div>
        </template>

        <div class="footer-note">
          <el-icon><InfoFilled /></el-icon>
          <span>预检为无副作用试算，不锁定或扣减真实额度</span>
        </div>
      </aside>
    </div>

    <el-drawer
      v-model="simulatorOpen"
      title="情景沙箱推演与临界反推"
      size="min(860px, 92vw)"
      append-to-body
    >
      <ScenarioSimulator />
    </el-drawer>
  </div>
</template>

<script>
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getAllCustomers } from '@/api/customer'
import { getProductQuotas } from '@/api/productQuota'
import { preflightCheck } from '@/api/quota'
import { aiContext, setLastPreflightSnapshot } from '@/utils/aiContext'
import ScenarioSimulator from '@/components/ai/ScenarioSimulator.vue'

export default {
  name: 'PreflightCheck',
  components: { ScenarioSimulator },
  setup() {
    const router = useRouter()
    const loading = ref(false)
    const simulatorOpen = ref(false)
    const customerOptions = ref([])
    const productOptions = ref([])
    const result = ref(null)

    const todayStr = new Date().toISOString().slice(0, 10)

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

    const selectedProductLabel = computed(() => {
      const match = productOptions.value.find(p => p.productCode === form.productType)
      return match ? `${match.productName} (${match.productCode})` : form.productType
    })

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
        // 下拉数据加载失败不阻塞手动输入
      }
    }

    const setPreOccupy = (val) => {
      form.preOccupy = val
      if (val && form.actionType === 'OCCUPY') {
        form.actionType = 'PRE_OCCUPY'
      } else if (!val && form.actionType === 'PRE_OCCUPY') {
        form.actionType = 'OCCUPY'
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
        setLastPreflightSnapshot(payload, res.data)
      } catch (err) {
        ElMessage.error(err?.message || '预检试算请求失败')
      } finally {
        loading.value = false
      }
    }

    const applyFillAmount = async (amt) => {
      form.amount = Number(amt)
      ElMessage.success(`已回填推荐金额 ¥${formatMoney(amt)}，正在重新试算`)
      await runCheck()
    }

    const goTransferPreview = () => {
      router.push('/quota')
    }

    const exportReport = () => {
      if (!result.value) return
      const rows = [
        ['规则项', '当前真实数据', '规则阈值/来源', '试算后结果', '结论', '说明'],
        ...(result.value.rules || []).map(r => [
          r.ruleName,
          r.currentValue,
          r.thresholdAndSource,
          r.projectedValue,
          statusLabel(r.status),
          r.message
        ])
      ]
      const csv = '\uFEFF' + rows.map(row => row.map(cell => `"${String(cell || '').replace(/"/g, '""')}"`).join(',')).join('\n')
      const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' })
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = `preflight-check-${todayStr}.csv`
      a.click()
      URL.revokeObjectURL(url)
    }

    const resetForm = () => {
      Object.assign(form, defaultForm())
      if (customerOptions.value.length > 0) {
        form.customerId = customerOptions.value[0].customerId
      }
      result.value = null
    }

    const formatMoney = (val) => {
      const num = Number(val || 0)
      return num.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
    }

    const formatCompactRmb = (val) => {
      const num = Number(val || 0)
      if (Math.abs(num) >= 100000000) return `¥${(num / 100000000).toFixed(2)}亿`
      if (Math.abs(num) >= 10000) return `¥${(num / 10000).toFixed(2)}万`
      return `¥${formatMoney(num)}`
    }

    const statusLabel = (s) => ({ PASS: '通过', WARN: '需关注', BLOCK: '阻断' }[s] || s)
    const levelLabel = (l) => ({ GROUP: '集团总额度', CUSTOMER: '客户授信', PRODUCT: '子额度' }[l] || l || '额度')
    const suggestionTypeLabel = (t) => ({
      FILL_AMOUNT: '调减金额',
      GROUP_TRANSFER: '额度调剂',
      CONFIG: '规则配置',
      STATUS: '状态恢复',
      GUARANTEE: '补充担保',
      TERM: '期限调整'
    }[t] || '调整建议')

    const consumePendingFill = async () => {
      const amt = aiContext.pendingFillAmount
      if (amt !== null && amt !== undefined && Number(amt) > 0) {
        aiContext.pendingFillAmount = null
        await applyFillAmount(amt)
      }
    }

    watch(
      () => aiContext.pendingFillAmount,
      () => {
        consumePendingFill()
      }
    )

    onMounted(async () => {
      await loadOptions()
      await consumePendingFill()
    })

    return {
      loading,
      simulatorOpen,
      todayStr,
      customerOptions,
      productOptions,
      selectedProductLabel,
      form,
      result,
      setPreOccupy,
      runCheck,
      applyFillAmount,
      goTransferPreview,
      exportReport,
      resetForm,
      formatMoney,
      formatCompactRmb,
      statusLabel,
      levelLabel,
      suggestionTypeLabel
    }
  }
}
</script>

<style scoped>
.preflight-page {
  max-width: 1520px;
  margin: 0 auto;
  color: #0f172a;
}

.pf-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 18px;
  flex-wrap: wrap;
}

.pf-title-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.pf-title {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: #0f172a;
}

.pf-mode-badge {
  display: inline-flex;
  align-items: center;
  padding: 3px 10px;
  border-radius: 999px;
  background: #f1f5f9;
  border: 1px solid #e2e8f0;
  color: #475569;
  font-size: 12px;
  font-weight: 600;
}

.pf-subtitle {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: #64748b;
}

.pf-header-right {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.pf-meta-pill {
  display: inline-flex;
  align-items: center;
  padding: 5px 12px;
  border-radius: 999px;
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  color: #2563eb;
  font-size: 12px;
  font-weight: 600;
}

/* 平衡三栏桌面布局 */
.workbench-grid {
  display: grid;
  grid-template-columns: minmax(244px, 268px) minmax(0, 1fr) minmax(240px, 264px);
  gap: 14px;
  align-items: start;
}

@media (max-width: 1360px) {
  .workbench-grid {
    grid-template-columns: 272px minmax(0, 1fr);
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

.pf-card {
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 12px;
  padding: 16px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
  box-sizing: border-box;
  min-width: 0;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 14px;
}

.card-title-wrap {
  display: flex;
  align-items: center;
  gap: 7px;
}

.card-icon {
  color: #2563eb;
  font-size: 16px;
}

.card-head h3 {
  margin: 0;
  font-size: 14.5px;
  font-weight: 700;
  color: #0f172a;
}

.head-hint-icon {
  color: #94a3b8;
  font-size: 15px;
  cursor: help;
}

.card-sub {
  margin: 3px 0 0 23px;
  font-size: 12px;
  color: #64748b;
}

.pf-form :deep(.el-form-item) {
  margin-bottom: 14px;
}

.pf-form :deep(.el-form-item__label) {
  font-size: 12.5px;
  font-weight: 600;
  color: #334155;
  line-height: 1.4;
  margin-bottom: 5px;
  padding: 0;
}

.field-caption {
  margin-top: 4px;
  font-size: 11.5px;
  color: #94a3b8;
  line-height: 1.3;
}

.wan-hint {
  color: #2563eb;
  font-weight: 500;
}

.opt-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.opt-code { color: #94a3b8; font-size: 11.5px; }
.opt-on { color: #059669; font-size: 11.5px; }
.opt-off { color: #dc2626; font-size: 11.5px; }

.amount-input :deep(input) {
  text-align: left;
  font-variant-numeric: tabular-nums;
  font-weight: 600;
  color: #0f172a;
}

.form-row-split {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 104px;
  gap: 10px;
}

.seg-toggle {
  display: grid;
  grid-template-columns: 1fr 1fr;
  width: 100%;
  background: #f1f5f9;
  border-radius: 8px;
  padding: 3px;
  border: 1px solid #e2e8f0;
  height: 32px;
}

.seg-toggle button {
  border: none;
  background: transparent;
  border-radius: 6px;
  font-size: 12.5px;
  font-weight: 500;
  color: #64748b;
  cursor: pointer;
  transition: all 140ms ease;
}

.seg-toggle button.is-active {
  background: #ffffff;
  color: #0f172a;
  font-weight: 600;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.08);
}

.readonly-date :deep(.el-input__wrapper) {
  background: #f8fafc;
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
  background: #2563eb;
  border-color: #2563eb;
}

.btn-reset {
  flex-shrink: 0;
  border-color: #e2e8f0;
  color: #475569;
}

/* 中栏 */
.pane-center {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.empty-card {
  text-align: center;
  padding: 72px 24px;
}

.empty-icon-wrap {
  width: 56px;
  height: 56px;
  border-radius: 16px;
  background: #eff6ff;
  color: #2563eb;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 26px;
  margin-bottom: 14px;
}

.empty-card h3 {
  margin: 0 0 8px;
  font-size: 16px;
  font-weight: 700;
  color: #0f172a;
}

.empty-card p {
  margin: 0 auto;
  max-width: 400px;
  font-size: 13px;
  color: #64748b;
  line-height: 1.65;
}

.empty-chips {
  display: flex;
  justify-content: center;
  gap: 8px;
  margin-top: 18px;
  flex-wrap: wrap;
}

.empty-chips span {
  font-size: 12px;
  color: #475569;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  padding: 4px 10px;
  border-radius: 999px;
}

/* 结论横幅 */
.verdict-banner {
  border-radius: 12px;
  padding: 18px 20px;
  display: flex;
  align-items: flex-start;
  gap: 14px;
  border: 1px solid transparent;
}

.verdict--block {
  background: #fef2f2;
  border-color: #fecaca;
}
.verdict--warn {
  background: #fffbeb;
  border-color: #fde68a;
}
.verdict--pass {
  background: #ecfdf5;
  border-color: #a7f3d0;
}

.verdict-icon-box {
  width: 40px;
  height: 40px;
  border-radius: 10px;
  background: #ffffff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
  flex-shrink: 0;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.05);
}

.verdict--block .verdict-icon-box { color: #dc2626; }
.verdict--warn .verdict-icon-box { color: #d97706; }
.verdict--pass .verdict-icon-box { color: #059669; }

.verdict-content {
  flex: 1;
  min-width: 0;
}

.verdict-pill {
  display: inline-flex;
  align-items: center;
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
  margin-bottom: 6px;
}

.verdict--block .verdict-pill { background: #fee2e2; color: #b91c1c; }
.verdict--warn .verdict-pill { background: #fef3c7; color: #b45309; }
.verdict--pass .verdict-pill { background: #d1fae5; color: #047857; }

.verdict-headline {
  font-size: 14.5px;
  font-weight: 700;
  color: #0f172a;
  line-height: 1.45;
}

.verdict-sub {
  margin-top: 4px;
  font-size: 12.5px;
  color: #475569;
}

.verdict-links {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 10px;
}

.link-btn {
  border: none;
  background: transparent;
  padding: 0;
  font-size: 12.5px;
  font-weight: 600;
  color: #2563eb;
  cursor: pointer;
}

.link-btn:hover { text-decoration: underline; }
.link-sep { color: #cbd5e1; font-size: 12px; }

/* 对账明细表 */
.recon-card {
  padding: 18px 0 0;
  overflow: hidden;
}

.recon-head {
  padding: 0 18px 12px;
  margin-bottom: 0;
  border-bottom: 1px solid #f1f5f9;
}

.max-pass-chip {
  font-size: 12px;
  color: #475569;
  background: #eff6ff;
  border: 1px solid #dbeafe;
  padding: 4px 10px;
  border-radius: 999px;
  white-space: nowrap;
}

.max-pass-chip b {
  color: #2563eb;
  margin-left: 2px;
}

.table-scroll {
  overflow-x: auto;
}

.recon-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12.5px;
  table-layout: auto;
}

.recon-table th {
  text-align: left;
  background: #f8fafc;
  color: #475569;
  font-size: 11.5px;
  font-weight: 600;
  padding: 9px 10px;
  border-bottom: 1px solid #e2e8f0;
  white-space: nowrap;
}

.recon-table td {
  padding: 10px;
  border-bottom: 1px solid #f1f5f9;
  vertical-align: top;
  word-break: break-word;
}

.col-rule { min-width: 120px; }
.col-cur { min-width: 88px; }
.col-thr { min-width: 100px; }
.col-proj { min-width: 88px; }

.recon-table tr:last-child td {
  border-bottom: none;
}

.row--block td { background: #fef2f2; }
.row--warn td { background: #fffbeb; }
.row--pass td { background: #ffffff; }
.row--pass:hover td { background: #f8fafc; }

.rule-name {
  font-weight: 600;
  color: #0f172a;
}

.rule-msg {
  font-size: 11.5px;
  color: #64748b;
  margin-top: 3px;
  line-height: 1.4;
}

.tabular { font-variant-numeric: tabular-nums; }
.cell-strong { font-weight: 600; color: #0f172a; }
.cell-muted { font-size: 12.5px; color: #475569; }
.cell-proj { font-weight: 500; color: #1e293b; }
.col-status { white-space: nowrap; }

.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 600;
  white-space: nowrap;
}

.status-pill .dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.pill--pass { background: #ecfdf5; color: #059669; }
.pill--warn { background: #fffbeb; color: #d97706; }
.pill--block { background: #fef2f2; color: #dc2626; }

/* 右栏 */
.right-placeholder {
  font-size: 12.5px;
  color: #64748b;
  line-height: 1.65;
  padding: 18px 0;
}

.sub-block {
  margin-bottom: 16px;
}

.sub-label {
  font-size: 12px;
  font-weight: 700;
  color: #334155;
  margin-bottom: 10px;
}

.tree-wrap {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.tree-step {
  position: relative;
}

.tree-elbow {
  position: absolute;
  left: 6px;
  top: -8px;
  width: 10px;
  height: 22px;
  border-left: 1.5px dashed #cbd5e1;
  border-bottom: 1.5px dashed #cbd5e1;
  border-bottom-left-radius: 6px;
}

.tree-node {
  border-radius: 10px;
  padding: 9px 11px;
  border: 1px solid #e2e8f0;
  background: #f8fafc;
}

.tnode--pass {
  background: #ecfdf5;
  border-color: #a7f3d0;
}
.tnode--warn {
  background: #fffbeb;
  border-color: #fde68a;
}
.tnode--block {
  background: #fef2f2;
  border-color: #fca5a5;
}

.tnode-line {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  font-weight: 700;
  color: #0f172a;
}

.tnode--pass .tnode-icon { color: #059669; }
.tnode--warn .tnode-icon { color: #d97706; }
.tnode--block .tnode-icon { color: #dc2626; }

.tnode-meta {
  display: flex;
  justify-content: space-between;
  gap: 6px;
  margin-top: 3px;
  font-size: 11px;
  color: #64748b;
}

.tnode-state {
  font-weight: 600;
  white-space: nowrap;
}

.tnode-note {
  margin-top: 4px;
  font-size: 11px;
  color: #b91c1c;
}

.pass-tip-card {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 12px;
  border-radius: 10px;
  background: #ecfdf5;
  border: 1px solid #a7f3d0;
  color: #047857;
  font-size: 12.5px;
  line-height: 1.5;
}

.sol-card {
  border-radius: 10px;
  padding: 12px;
  margin-bottom: 10px;
  border: 1px solid transparent;
}

.sol--blue {
  background: #eff6ff;
  border-color: #bfdbfe;
}
.sol--amber {
  background: #fffbeb;
  border-color: #fde68a;
}

.sol-tag {
  display: inline-block;
  font-size: 10.5px;
  font-weight: 700;
  padding: 2px 7px;
  border-radius: 999px;
  margin-bottom: 6px;
}

.sol--blue .sol-tag { background: #dbeafe; color: #1d4ed8; }
.sol--amber .sol-tag { background: #fef3c7; color: #b45309; }

.sol-title {
  font-size: 13px;
  font-weight: 700;
  color: #0f172a;
  margin-bottom: 4px;
}

.sol-detail {
  margin: 0 0 10px;
  font-size: 12px;
  color: #475569;
  line-height: 1.5;
}

.sol-btn-blue {
  background: #2563eb;
  border-color: #2563eb;
  font-weight: 600;
}

.sol-btn-amber {
  background: #ffffff;
  border-color: #f59e0b;
  color: #b45309;
  font-weight: 600;
}

.sol-btn-amber:hover {
  background: #fef3c7;
  border-color: #d97706;
  color: #92400e;
}

.footer-note {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 14px;
  padding: 9px 11px;
  border-radius: 8px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  font-size: 11.5px;
  color: #64748b;
}
</style>
