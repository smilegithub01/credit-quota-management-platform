<template>
  <div class="preflight-page">
    <header class="pf-header">
      <div class="pf-header-left">
        <div class="pf-title-row">
          <h1 class="pf-title">业务前试算与规则预检</h1>
          <span class="pf-mode-badge">试算模式（只试算不落授信）</span>
          <DemoOnlyBadge label="可新增授信落单仅用于演示" title="预检仅进行规则与余额只读校验，不写入真实授信账本" />
        </div>
        <p class="pf-subtitle">双层限额（客户限额 + 授信额度）· 预占 / 审批预留 / 可新增授信试算（只试算不落授信）</p>
      </div>
      <div class="pf-header-right">
        <span style="display:inline-flex;align-items:center;gap:6px">
          <el-button size="small" type="primary" plain @click="simulatorOpen = true">沙箱推演</el-button>
          <DemoOnlyBadge label="仅用于演示" title="沙箱推演仅做模拟测算，不落真实账本" />
        </span>
        <span class="pf-meta-pill">只读校验 · 不锁库</span>
      </div>
    </header>

    <div class="workbench-grid">
      <PreflightInputPanel
        :form="form"
        :customer-options="customerOptions"
        :product-options="productOptions"
        :selected-product-label="selectedProductLabel"
        :today-str="todayStr"
        :loading="loading"
        @set-pre-occupy="setPreOccupy"
        @set-exposure-basis="setExposureBasis"
        @run-check="runCheck"
        @reset-form="resetForm"
      />

      <PreflightResultPanel
        :result="result"
        :snapshot-no="snapshotNo"
        :active-exposure-basis="activeExposureBasis"
        :ghost-bar-data="ghostBarData"
        :margin-metrics="marginMetrics"
        :primary-bottleneck-rule="primaryBottleneckRule"
        :bottleneck-count="bottleneckCount"
        :loading="loading"
        :consistency-warnings="availableMismatchWarnings"
        @view-panorama="$router.push('/query')"
        @export-html="exportPrintableHtml"
        @export-csv="exportReport"
        @export-json="exportJsonReport"
        @supplement-margin="applySupplementMargin"
        @select-candidate="applySelectCandidate"
      />

      <PreflightAiPanel
        :result="result"
        :snapshot-no="snapshotNo"
        :primary-bottleneck-rule="primaryBottleneckRule"
        :bottleneck-count="bottleneckCount"
        :remediation-cards="remediationCards"
        :ranked-nexus-actions="rankedNexusActions"
        @apply-remediation="applyRemediation"
        @fill-amount="applyFillAmount"
        @supplement-margin="applySupplementMargin"
        @go-transfer-preview="goTransferPreview"
        @run-nexus-action="runNexusAction"
      />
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
import DemoOnlyBadge from '@/components/DemoOnlyBadge.vue'
import PreflightInputPanel from './components/PreflightInputPanel.vue'
import PreflightResultPanel from './components/PreflightResultPanel.vue'
import PreflightAiPanel from './components/PreflightAiPanel.vue'
import {
  toRatioPct,
  formatMoney,
  exportPreflightCsv,
  exportPreflightJson,
  exportPreflightPrintableHtml
} from './components/preflightUtils'

export default {
  name: 'PreflightCheck',
  components: {
    ScenarioSimulator,
    DemoOnlyBadge,
    PreflightInputPanel,
    PreflightResultPanel,
    PreflightAiPanel
  },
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
      exposureBasis: 'CONFIRMED_ONLY',
      marginAmount: undefined,
      minMarginRatioPct: undefined,
      preOccupy: false
    })

    const form = reactive(defaultForm())

    const selectedProductLabel = computed(() => {
      const match = productOptions.value.find(p => p.productCode === form.productType)
      return match ? `${match.productName} (${match.productCode})` : form.productType
    })

    const snapshotNo = computed(() => {
      if (!result.value) return ''
      return result.value.snapshotNo || result.value.snapshot_no || ''
    })

    const activeExposureBasis = computed(() => (
      (result.value && (result.value.exposureBasis || result.value.exposureBasisMode)) ||
      form.exposureBasis ||
      'CONFIRMED_ONLY'
    ))

    const marginMetrics = computed(() => {
      if (!result.value) return { visible: false }
      const r = result.value
      const ms = r.mitigantSummary || r.marginSummary || {}
      const amount = Number(r.requestAmount || form.amount || 0)

      const backendActualPct = toRatioPct(
        r.actualMarginRatio !== undefined
          ? r.actualMarginRatio
          : (r.marginRatio !== undefined ? r.marginRatio : ms.actualMarginRatio)
      )
      const backendRequiredPct = toRatioPct(
        r.minMarginRatio !== undefined
          ? r.minMarginRatio
          : (r.requiredMarginRatio !== undefined ? r.requiredMarginRatio : ms.minMarginRatio)
      )

      const userMargin = form.marginAmount !== undefined && form.marginAmount !== null ? Number(form.marginAmount) : null
      const userRequiredPct = form.minMarginRatioPct !== undefined && form.minMarginRatioPct !== null ? Number(form.minMarginRatioPct) : null
      const requiredPct = backendRequiredPct !== null ? backendRequiredPct : userRequiredPct
      const currentMargin = Number(
        r.marginAmount !== undefined
          ? r.marginAmount
          : (ms.confirmedMarginAmount !== undefined ? ms.confirmedMarginAmount : (userMargin !== null ? userMargin : 0))
      )
      const actualPct = backendActualPct !== null
        ? backendActualPct
        : (amount > 0 && userMargin !== null ? (userMargin / amount) * 100 : null)

      if (requiredPct === null && actualPct === null) {
        return { visible: false }
      }

      const safeReqPct = requiredPct !== null ? requiredPct : 0
      const safeActPct = actualPct !== null ? actualPct : 0
      const requiredMargin = Math.ceil(amount * (safeReqPct / 100) * 100) / 100
      const shortfallAmount = Math.max(0, Math.round((requiredMargin - currentMargin) * 100) / 100)
      const isBelow = safeReqPct > 0 && safeActPct + 0.0001 < safeReqPct

      return {
        visible: true,
        actualPct: safeActPct,
        requiredPct: safeReqPct,
        currentMargin,
        requiredMargin,
        shortfallAmount,
        isBelow
      }
    })

    const remediationCards = computed(() => {
      if (!result.value || result.value.verdict !== 'BLOCK') return []
      const cards = []
      const existingTypes = new Set((result.value.suggestions || []).map(s => s.type))

      if (
        marginMetrics.value.visible &&
        marginMetrics.value.isBelow &&
        marginMetrics.value.shortfallAmount > 0 &&
        !existingTypes.has('SUPPLEMENT_MARGIN')
      ) {
        cards.push({
          key: 'supplement-margin',
          kind: 'SUPPLEMENT_MARGIN',
          tag: '破局建议 · 保证金补足',
          title: `补充保证金 ¥${formatMoney(marginMetrics.value.shortfallAmount)}`,
          detail: `当前保证金比例 ${marginMetrics.value.actualPct.toFixed(2)}% 低于最低阈值 ${marginMetrics.value.requiredPct.toFixed(2)}%，补足至 ¥${formatMoney(marginMetrics.value.requiredMargin)} 后可重新预检。`,
          targetMargin: marginMetrics.value.requiredMargin,
          actionLabel: '一键补足并重新预检'
        })
      }

      if (activeExposureBasis.value === 'CONFIRMED_ONLY') {
        cards.push({
          key: 'switch-with-expected',
          kind: 'SWITCH_BASIS',
          tag: '破局建议 · 口径对比',
          title: '切换为「含预计缓释 WITH_EXPECTED」重算',
          detail: '若存在已批复但在途的缓释/预计保证金，可切换敞口口径对比测算可用差额。',
          actionLabel: '切换口径并重检'
        })
      }

      return cards
    })

    const bottleneckRules = computed(() => {
      const rules = (result.value && Array.isArray(result.value.rules)) ? result.value.rules : []
      const blocks = rules.filter(r => r.status === 'BLOCK')
      if (blocks.length > 0) return blocks
      return rules.filter(r => r.status === 'WARN')
    })

    const bottleneckCount = computed(() => bottleneckRules.value.length)
    const primaryBottleneckRule = computed(() => bottleneckRules.value[0] || null)

    const ghostBarData = computed(() => {
      if (!result.value) return null
      const trace = Array.isArray(result.value.hierarchyTrace) ? result.value.hierarchyTrace : []
      const node = trace.find(n => n.targetNode) || trace[trace.length - 1] || null
      if (!node) return null
      const totalQuota = Number(node.totalQuota ?? node.exposureLimitAmt ?? node.nominalLimit ?? 0)
      const availableQuota = Number(node.availableExposure ?? node.availableQuota ?? node.available ?? 0)
      const frozenQuota = Number(node.frozenQuota ?? 0)
      const mitigantDeducted = Number(node.mitigantDeducted ?? 0)
      const usedQuota = node.usedQuota !== undefined && node.usedQuota !== null
        ? Number(node.usedQuota)
        : Math.max(0, totalQuota - availableQuota - frozenQuota)
      const exposureUsed = node.exposureUsed !== undefined && node.exposureUsed !== null
        ? Number(node.exposureUsed)
        : (node.exposureOccupied !== undefined && node.exposureOccupied !== null ? Number(node.exposureOccupied) : usedQuota)
      if (totalQuota <= 0 && availableQuota <= 0) return null
      return {
        quotaId: node.quotaId,
        level: node.quotaLevel,
        totalQuota: totalQuota || (availableQuota + usedQuota + frozenQuota),
        nominalLimit: node.nominalLimit ?? node.exposureLimitAmt ?? totalQuota,
        usedQuota,
        exposureUsed,
        mitigantDeducted,
        frozenQuota,
        availableQuota,
        ghostAmount: Math.max(0, Number(result.value.requestAmount || form.amount || 0))
      }
    })

    const availableMismatchWarnings = computed(() => {
      if (!result.value) return []
      const r = result.value
      const byQuota = new Map()
      const record = (quotaId, source, rawVal) => {
        if (quotaId === null || quotaId === undefined || quotaId === '') return
        if (rawVal === null || rawVal === undefined || rawVal === '') return
        const num = Number(rawVal)
        if (!Number.isFinite(num)) return
        const key = String(quotaId)
        if (!byQuota.has(key)) byQuota.set(key, [])
        byQuota.get(key).push({ source, value: num })
      }

      record(r.quotaId, '顶层结论', r.availableExposure ?? r.availableQuota)
      if (Array.isArray(r.hierarchyTrace)) {
        r.hierarchyTrace.forEach(n => record(n.quotaId, '层级链路', n.availableExposure ?? n.availableQuota))
      }
      if (Array.isArray(r.layerResults)) {
        r.layerResults.forEach(l => record(l.quotaId, `四层明细(${l.layerCode || 'LAYER'})`, l.availableExposure ?? l.available))
      }
      if (Array.isArray(r.candidates)) {
        r.candidates.forEach(c => record(c.quotaId, '候选列表', c.availableExposure ?? c.available))
      }

      const warnings = []
      byQuota.forEach((entries, quotaId) => {
        if (entries.length < 2) return
        const base = entries[0]
        const diffs = entries.filter(e => Math.abs(e.value - base.value) > 0.01)
        if (diffs.length > 0) {
          const detail = entries.map(e => `${e.source}: ¥${formatMoney(e.value)}`).join(' vs ')
          warnings.push(`额度 #${quotaId} 可用口径不一致：${detail}`)
        }
      })
      return warnings
    })

    watch(availableMismatchWarnings, (warns) => {
      if (warns.length > 0) {
        console.warn('[Preflight consistency check] 检测到同页可用口径不一致：', warns)
      }
    })

    const rankedNexusActions = computed(() => {
      if (!result.value || result.value.verdict === 'PASS') return []
      const actions = []
      const reqAmt = Number(result.value.requestAmount || form.amount || 0)
      const maxPass = result.value.maxPassingAmount !== null && result.value.maxPassingAmount !== undefined
        ? Number(result.value.maxPassingAmount)
        : null
      const existingTypes = new Set((result.value.suggestions || []).map(s => s.type))

      if (maxPass !== null && maxPass > 0 && maxPass < reqAmt && !existingTypes.has('FILL_AMOUNT')) {
        const remain = Math.max(0, Math.round((reqAmt - maxPass) * 100) / 100)
        actions.push({
          key: 'nexus-split',
          kind: 'SPLIT_FILL',
          tone: 'blue',
          tag: '错峰分笔',
          title: `首笔回填 ¥${formatMoney(maxPass)}`,
          detail: `当前规则引擎测算最大可通过 ¥${formatMoney(maxPass)}，剩余 ¥${formatMoney(remain)} 建议待释放或增额后再发起。`,
          amount: maxPass,
          actionLabel: '回填首笔并重检'
        })
      }

      if (result.value.verdict === 'BLOCK' || result.value.verdict === 'WARN') {
        const gap = maxPass !== null && reqAmt > maxPass
          ? Math.round((reqAmt - maxPass) * 100) / 100
          : null
        actions.push({
          key: 'nexus-temp-limit',
          kind: 'TEMP_LIMIT',
          tone: 'amber',
          tag: '临时限额',
          title: gap && gap > 0 ? `申请临时限额补口 ¥${formatMoney(gap)}` : '前往申请临时限额',
          detail: gap && gap > 0
            ? `拟申请金额较当前可通过额度超出 ¥${formatMoney(gap)}，可预填客户与差额发起临时限额审批。`
            : '若确需按全额落地，可携带当前客户与产品要素发起临时限额审批流程。',
          gapAmount: gap,
          actionLabel: '带参前往审批流程'
        })
      }

      return actions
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

    const setExposureBasis = (basis) => { form.exposureBasis = basis }

    const setPreOccupy = (val) => {
      form.preOccupy = val
      if (val && form.actionType === 'OCCUPY') {
        form.actionType = 'PRE_OCCUPY'
      } else if (!val && form.actionType === 'PRE_OCCUPY') {
        form.actionType = 'OCCUPY'
      }
    }

    const runCheck = async () => {
      if (loading.value) return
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
          exposureBasis: form.exposureBasis,
          marginAmount: form.marginAmount !== undefined && form.marginAmount !== null ? form.marginAmount : undefined,
          minMarginRatio: form.minMarginRatioPct !== undefined && form.minMarginRatioPct !== null
            ? Number((form.minMarginRatioPct / 100).toFixed(4))
            : undefined,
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

    const applySupplementMargin = async (targetMargin) => {
      form.marginAmount = Number(Number(targetMargin).toFixed(2))
      ElMessage.success(`已回填目标保证金 ¥${formatMoney(form.marginAmount)}，正在重新预检`)
      await runCheck()
    }

    const applySelectCandidate = async (candidate) => {
      if (loading.value) return
      if (!candidate || candidate.quotaId === undefined || candidate.quotaId === null) return
      form.quotaId = Number(candidate.quotaId)
      if (candidate.productType) {
        form.productType = candidate.productType
      }
      ElMessage.success(`已选用候选额度 #${candidate.quotaId}，正在重新预检`)
      await runCheck()
    }

    const applyRemediation = async (card) => {
      if (card.kind === 'SUPPLEMENT_MARGIN') {
        await applySupplementMargin(card.targetMargin)
      } else if (card.kind === 'SWITCH_BASIS') {
        form.exposureBasis = 'WITH_EXPECTED'
        ElMessage.info('已切换为「含预计缓释 WITH_EXPECTED」口径，正在重新预检')
        await runCheck()
      }
    }

    const runNexusAction = async (item) => {
      if (!item) return
      if (item.kind === 'SPLIT_FILL' && item.amount) {
        await applyFillAmount(item.amount)
      } else if (item.kind === 'TEMP_LIMIT') {
        router.push({
          path: '/approval',
          query: {
            action: 'TEMP_LIMIT',
            customerId: form.customerId || undefined,
            productType: form.productType || undefined,
            amount: item.gapAmount && item.gapAmount > 0 ? String(item.gapAmount) : String(form.amount || '')
          }
        })
      }
    }

    const goTransferPreview = () => { router.push('/quota') }

    const notifySnapshotFallback = () => {
      if (!snapshotNo.value) {
        ElMessage.info('后端暂未返回 snapshotNo，已使用本地时间戳生成核对单')
      }
    }

    const exportReport = () => {
      if (!result.value) return
      notifySnapshotFallback()
      exportPreflightCsv({
        result: result.value,
        form,
        snapshotNo: snapshotNo.value,
        activeExposureBasis: activeExposureBasis.value,
        todayStr
      })
    }

    const exportJsonReport = () => {
      if (!result.value) return
      notifySnapshotFallback()
      exportPreflightJson({
        result: result.value,
        form,
        snapshotNo: snapshotNo.value,
        activeExposureBasis: activeExposureBasis.value,
        marginMetrics: marginMetrics.value,
        todayStr
      })
    }

    const exportPrintableHtml = () => {
      if (!result.value) return
      notifySnapshotFallback()
      exportPreflightPrintableHtml({
        result: result.value,
        form,
        snapshotNo: snapshotNo.value,
        activeExposureBasis: activeExposureBasis.value,
        marginMetrics: marginMetrics.value,
        todayStr
      })
    }

    const resetForm = () => {
      Object.assign(form, defaultForm())
      if (customerOptions.value.length > 0) {
        form.customerId = customerOptions.value[0].customerId
      }
      result.value = null
    }

    const consumePendingFill = async () => {
      const amt = aiContext.pendingFillAmount
      if (amt !== null && amt !== undefined && Number(amt) > 0) {
        aiContext.pendingFillAmount = null
        await applyFillAmount(amt)
      }
    }

    watch(() => aiContext.pendingFillAmount, () => { consumePendingFill() })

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
      snapshotNo,
      activeExposureBasis,
      marginMetrics,
      remediationCards,
      bottleneckCount,
      primaryBottleneckRule,
      ghostBarData,
      availableMismatchWarnings,
      rankedNexusActions,
      runNexusAction,
      setExposureBasis,
      setPreOccupy,
      runCheck,
      applyFillAmount,
      applySupplementMargin,
      applySelectCandidate,
      applyRemediation,
      goTransferPreview,
      exportReport,
      exportJsonReport,
      exportPrintableHtml,
      resetForm
    }
  }
}
</script>

<style scoped>
.preflight-page {
  max-width: 1520px;
  margin: 0 auto;
  color: var(--text, #0B1221);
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
  color: var(--text, #0B1221);
}

.pf-mode-badge {
  display: inline-flex;
  align-items: center;
  padding: 3px 10px;
  border-radius: 999px;
  background: var(--track, #E9EDF2);
  border: 1px solid var(--border, #E5E8EE);
  color: var(--muted, #5A6577);
  font-size: 12px;
  font-weight: 600;
}

.pf-subtitle {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: var(--muted, #5A6577);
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
  background: rgba(29, 78, 216, 0.10);
  border: 1px solid rgba(29, 78, 216, 0.28);
  color: var(--exposure-solid, #1D4ED8);
  font-size: 12px;
  font-weight: 600;
}

.workbench-grid {
  display: grid;
  grid-template-columns: minmax(244px, 268px) minmax(0, 1fr) minmax(240px, 264px);
  gap: 14px;
  align-items: start;
}

@media (max-width: 1366px) {
  .workbench-grid {
    grid-template-columns: minmax(240px, 264px) minmax(0, 1fr);
  }
  .workbench-grid > :last-child {
    grid-column: 1 / -1;
  }
}

@media (max-width: 860px) {
  .workbench-grid {
    grid-template-columns: 1fr;
  }
}
</style>
