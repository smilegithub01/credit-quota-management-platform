<template>
  <div v-if="modelValue && isMobile" class="copilot-backdrop" @click="close" aria-hidden="true"></div>
  <aside
    v-if="modelValue"
    class="copilot-panel"
    :class="{ 'is-mobile': isMobile, 'is-expanded': !isMobile && isExpanded, 'is-docked': docked && !isMobile }"
    aria-label="UQMS 智能协驾"
  >
    <div class="cp-head">
      <div class="cp-title">
        <span class="cp-logo"><el-icon><MagicStick /></el-icon></span>
        <b>UQMS 协驾</b>
        <span class="cp-context">{{ contextLabel }}</span>
        <span class="cp-page-ctx" :title="dynamicContextText">当前页：{{ dynamicContextText }}</span>
        <span class="cp-caliber-tag" :class="currentCaliber === '演练' ? 'is-sim' : 'is-ledger'">{{ currentCaliber }}</span>
      </div>
      <div class="cp-head-actions">
        <el-tooltip v-if="!isMobile" :content="docked ? '改为悬浮抽屉' : '停靠为常驻栏'" placement="bottom">
          <button
            type="button"
            class="cp-icon-btn"
            @click="toggleDock"
            :aria-label="docked ? '改为悬浮抽屉' : '停靠为常驻栏'"
          >
            <svg viewBox="0 0 16 16" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round" aria-hidden="true">
              <rect x="2" y="2.5" width="12" height="11" rx="1.5" />
              <line v-if="!docked" x1="10" y1="2.5" x2="10" y2="13.5" stroke-dasharray="2 2" />
              <rect v-else x="10" y="2.5" width="4" height="11" rx="1" fill="currentColor" fill-opacity="0.25" />
            </svg>
          </button>
        </el-tooltip>
        <el-tooltip v-if="!isMobile" :content="isExpanded ? '还原宽度' : '加宽显示'" placement="bottom">
          <button
            type="button"
            class="cp-icon-btn"
            @click="toggleExpand"
            :aria-label="isExpanded ? '还原宽度' : '加宽显示'"
          >
            <svg v-if="!isExpanded" viewBox="0 0 16 16" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path d="M10 2h4v4M6 14H2v-4M14 2l-4.5 4.5M2 14l4.5-4.5" />
            </svg>
            <svg v-else viewBox="0 0 16 16" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <path d="M14 6h-4V2M2 10h4v4M10 6l4-4M6 10l-4 4" />
            </svg>
          </button>
        </el-tooltip>
        <el-tooltip content="清空对话" placement="bottom">
          <button type="button" class="cp-icon-btn" @click="resetMessages" aria-label="清空对话">
            <el-icon><RefreshRight /></el-icon>
          </button>
        </el-tooltip>
        <button type="button" class="cp-icon-btn" @click="close" aria-label="收起协驾">
          <el-icon><Close /></el-icon>
        </button>
      </div>
    </div>

    <div class="cp-readonly-bar">
      <el-icon><InfoFilled /></el-icon>
      <span>只读规则协驾 · 依据真实接口数据响应（不锁库）</span>
    </div>

    <!-- 页面/筛选变更提示条（不清空历史对话） -->
    <div v-if="contextChangedNotice" class="cp-stale-bar">
      <span>当前页面筛选或视图已切换，以下历史回答基于先前上下文。</span>
      <button type="button" class="cp-stale-dismiss" @click="dismissContextNotice">知道了</button>
    </div>

    <div ref="scrollRef" class="cp-messages">
      <div
        v-for="(msg, idx) in messages"
        :key="msg.id || idx"
        class="cp-msg"
        :class="`is-${msg.sender}`"
      >
        <template v-if="msg.sender === 'user'">
          <div class="cp-bubble-user">{{ msg.text }}</div>
        </template>
        <template v-else>
          <span class="cp-ai-avatar"><el-icon><MagicStick /></el-icon></span>
          <div class="cp-ai-body">
            <div class="cp-source-row">
              <SourceBadge
                v-if="msg.showSourceBadge"
                :source-meta="msg.sourceMeta"
                @retry="retryMessage(msg)"
                @refresh="retryMessage(msg)"
              />
              <span v-if="msg.truncated" class="cp-source-note">已截断</span>
              <span v-if="msg.aborted" class="cp-source-note">（已中断）</span>
              <button v-if="msg.interrupted" type="button" class="cp-retry-inline" @click="retryMessage(msg)">重试</button>
              <button
                v-if="msg.content"
                type="button"
                class="cp-copy-btn"
                @click="copyReply(msg)"
              >{{ copiedMsgId === msg.id ? '已复制' : '复制回复' }}</button>
            </div>

            <StepTracePanel
              v-if="msg.steps && msg.steps.length"
              :steps="msg.steps"
              :status="msg.traceStatus || 'done'"
              :total-ms="msg.sourceMeta ? msg.sourceMeta.latencyMs : null"
              :hit-summary="msg.hitSummary || ''"
            />

            <div class="cp-bubble-ai">
              <RichAiText
                :content="msg.content"
                :facts="msg.facts || []"
                :unverified-numbers="msg.unverifiedNumbers || []"
                :snapshot-at="msg.sourceMeta ? msg.sourceMeta.snapshotAt : ''"
              />
            </div>

            <!-- Generative UI：真实预检结论卡片（严格映射 PreflightCheckResponseDTO） -->
            <div
              v-if="msg.card && msg.card.type === 'preflight'"
              class="cp-card"
              :class="`verdict--${(msg.card.verdict || 'PASS').toLowerCase()}`"
            >
              <div class="cp-card-top">
                <b>{{ msg.card.title }}</b>
                <span class="cp-verdict-pill">{{ verdictLabel(msg.card.verdict) }}</span>
              </div>
              <div class="cp-card-meta">
                通过 {{ msg.card.passCount }} · 提示 {{ msg.card.warnCount }} · 阻断 {{ msg.card.blockCount }}
              </div>
              <div v-if="msg.card.allocationMode" class="cp-card-mode">
                管控模式：{{ msg.card.allocationMode === 'PRE_ALLOCATED' ? '预分配（不重复扣减上级余额）' : '共享上限（级联校验祖先余额）' }}
              </div>
              <div v-if="msg.card.maxPassingAmount !== null && msg.card.maxPassingAmount !== undefined" class="cp-card-row">
                <span>最大可通过金额</span>
                <b class="tabular">¥{{ formatMoney(msg.card.maxPassingAmount) }}</b>
              </div>
              <div v-if="msg.card.fillAmount" class="cp-card-actions">
                <el-button size="small" type="primary" @click="applyFill(msg.card.fillAmount)">
                  回填 ¥{{ formatMoney(msg.card.fillAmount) }} 重算
                </el-button>
              </div>
            </div>

            <!-- Generative UI：真实三层链路穿透卡（hierarchyTrace） -->
            <div v-if="msg.card && msg.card.type === 'trace'" class="cp-card cp-card--neutral">
              <div class="cp-card-top">
                <b>三层额度链路追踪</b>
              </div>
              <div v-for="node in msg.card.nodes" :key="node.quotaId" class="cp-trace-row">
                <span class="cp-trace-level">{{ levelLabel(node.quotaLevel) }}</span>
                <span class="cp-trace-name">{{ node.customerName || node.customerId }}</span>
                <span class="cp-trace-val tabular">可用 ¥{{ formatMoney(node.availableQuota) }}</span>
                <span class="cp-dot" :class="`dot--${(node.status || 'PASS').toLowerCase()}`"></span>
              </div>
            </div>

            <!-- Generative UI：真实工作台汇总卡（/api/v1/dashboard/summary） -->
            <div v-if="msg.card && msg.card.type === 'summary'" class="cp-card cp-card--neutral">
              <div class="cp-card-top">
                <b>实时工作台汇总</b>
              </div>
              <div class="cp-kv-grid">
                <div><small>客户总数</small><b class="tabular">{{ msg.card.customerCount }}</b></div>
                <div><small>待审批</small><b class="tabular">{{ msg.card.pendingApprovals }}</b></div>
                <div><small>未处理预警</small><b class="tabular">{{ msg.card.unhandledWarnings }}</b></div>
                <div><small>整体使用率</small><b class="tabular">{{ msg.card.usageRate }}</b></div>
              </div>
              <div class="cp-card-actions">
                <el-button size="small" @click="router.push('/preflight')">去预检试算</el-button>
                <el-button size="small" @click="router.push(isLedgerScope ? '/quota' : '/risk/warning')">{{ isLedgerScope ? '查看台账' : '看风险预警' }}</el-button>
              </div>
            </div>
          </div>
        </template>
      </div>

      <RuleQuickPrompts
        v-if="messages.length <= 1"
        :prompts="quickRulePrompts"
        @select="sendMessage"
      />
    </div>

    <div class="cp-foot">
      <div class="cp-chips">
        <button
          v-for="chip in starterChips"
          :key="chip"
          type="button"
          class="cp-chip"
          @click="sendMessage(chip)"
        >
          {{ chip }}
        </button>
        <button
          type="button"
          class="cp-chip cp-chip-draft"
          @click="draftModalOpen = true"
        >
          生成审查意见草稿
        </button>
      </div>
      <form class="cp-input-box" @submit.prevent="handleSubmit">
        <input
          v-model="draft"
          type="text"
          class="cp-input"
          :maxlength="MAX_INPUT_LEN + 20"
          placeholder="问规则口径、当前态势或最近预检…"
        />
        <button
          v-if="loading"
          type="button"
          class="cp-stop-btn"
          @click="stopGeneration"
          aria-label="停止生成"
        >
          停止生成
        </button>
        <button
          v-else
          type="submit"
          class="cp-send-btn"
          :disabled="!draft.trim() || draft.length > MAX_INPUT_LEN"
          aria-label="发送"
        >
          <el-icon><Top /></el-icon>
        </button>
      </form>
      <div class="cp-input-meta">
        <span class="cp-disclaimer">内容仅作只读参考，不替代正式审批与风控核验；不执行额度扣减或锁库。</span>
        <span
          class="cp-char-count tabular"
          :class="{ 'is-over': draft.length > MAX_INPUT_LEN }"
        >
          {{ draft.length > MAX_INPUT_LEN ? `已超限 ${draft.length}/${MAX_INPUT_LEN}` : `${draft.length}/${MAX_INPUT_LEN}` }}
        </span>
      </div>
    </div>

    <ReviewDraftModal
      v-model="draftModalOpen"
      :default-template="draftDefaultTemplate"
      :analysis-context="latestAiContent"
      @apply="onDraftApplied"
    />
  </aside>
</template>

<script>
import { ref, reactive, computed, watch, nextTick, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getDashboardSummary } from '@/api/dashboard'
import { streamAiChat, explainWithAi } from '@/api/ai'
import { isLedgerScope } from '@/utils/navScope'
import { aiContext, requestFillAmount } from '@/utils/aiContext'
import SourceBadge from './ai/SourceBadge.vue'
import StepTracePanel from './ai/StepTracePanel.vue'
import RichAiText from './ai/RichAiText.vue'
import ReviewDraftModal from './ai/ReviewDraftModal.vue'
import RuleQuickPrompts from './ai/RuleQuickPrompts.vue'
import {
  getPageLabel,
  detectCaliber,
  getQuickRulePrompts,
  isRuleQuestion,
  buildCopilotContextPayload
} from '@/utils/aiRulePrompts'

const MAX_INPUT_LEN = 500

function formatMoney(val) {
  const num = Number(val || 0)
  return num.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

export default {
  name: 'AiCopilotDrawer',
  components: { SourceBadge, StepTracePanel, RichAiText, ReviewDraftModal, RuleQuickPrompts },
  props: {
    modelValue: { type: Boolean, default: false },
    activeRoleView: { type: String, default: 'handler' },
    isMobile: { type: Boolean, default: false },
    docked: { type: Boolean, default: false }
  },
  emits: ['update:modelValue', 'toggle-dock'],
  setup(props, { emit }) {
    const route = useRoute()
    const router = useRouter()
    const scrollRef = ref(null)
    const draft = ref('')
    const loading = ref(false)
    const isExpanded = ref(false)
    const contextChangedNotice = ref(false)
    const draftModalOpen = ref(false)
    const copiedMsgId = ref('')
    let copyTimer = null
    const sessionId = `sess_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`
    let activeController = null
    let activeAiMsg = null
    let msgSeq = 1

    const initialGreeting = () => ({
      id: `greet_${msgSeq++}`,
      sender: 'ai',
      showSourceBadge: false,
      sourceMeta: null,
      steps: [],
      traceStatus: 'done',
      hitSummary: '',
      facts: [],
      unverifiedNumbers: [],
      content: '你好，我是 **UQMS 规则协驾**。当前基于真实后端接口与预检响应（`sideEffect=false`）提供只读诊断，不编造未查询的数据。',
      truncated: false,
      aborted: false,
      interrupted: false,
      question: '',
      card: null
    })

    const messages = ref([initialGreeting()])

    const contextLabel = computed(() => {
      const map = {
        handler: '经办岗',
        approver: '审批岗',
        risk: '风控岗',
        admin: '管理员'
      }
      return map[props.activeRoleView] || '经办岗'
    })

    const activeCustomerId = computed(() => String(route.query.customerId || '').trim())

    const currentPageName = computed(() => getPageLabel(route.path))
    const currentCaliber = computed(() => detectCaliber(route))
    const quickRulePrompts = computed(() => getQuickRulePrompts(route.path))

    const dynamicContextText = computed(() => {
      const pageName = currentPageName.value
      return activeCustomerId.value ? `${pageName} · 客户 ${activeCustomerId.value}` : pageName
    })

    const starterChips = computed(() => {
      if (route.path === '/preflight') {
        return ['解释最近一次预检结果', '说明预检规则口径']
      }
      return ['总结当前全行额度态势', '说明预检规则口径']
    })

    const isNearBottom = () => {
      const el = scrollRef.value
      if (!el) return true
      return el.scrollHeight - el.scrollTop - el.clientHeight < 80
    }

    const scrollToBottom = async (force = false) => {
      const shouldScroll = force || isNearBottom()
      await nextTick()
      if (shouldScroll && scrollRef.value) {
        scrollRef.value.scrollTop = scrollRef.value.scrollHeight
      }
    }

    const abortActiveStream = () => {
      if (activeController) {
        activeController.abort()
        activeController = null
      }
      if (activeAiMsg && activeAiMsg.traceStatus === 'running') {
        activeAiMsg.aborted = true
        activeAiMsg.traceStatus = 'degraded'
        if (!activeAiMsg.content) {
          activeAiMsg.content = '请求已被新提问中断。'
        }
      }
      activeAiMsg = null
    }

    const close = () => emit('update:modelValue', false)
    const toggleExpand = () => { isExpanded.value = !isExpanded.value }
    const toggleDock = () => emit('toggle-dock')
    const dismissContextNotice = () => { contextChangedNotice.value = false }

    const onKeydown = (e) => {
      if (e.key === 'Escape' && props.modelValue) {
        close()
      }
    }

    onMounted(() => window.addEventListener('keydown', onKeydown))
    onUnmounted(() => {
      window.removeEventListener('keydown', onKeydown)
      abortActiveStream()
    })

    watch(
      () => `${route.path}|${activeCustomerId.value}`,
      () => {
        if (messages.value.length > 1) {
          contextChangedNotice.value = true
        }
      }
    )

    const stopGeneration = () => {
      abortActiveStream()
      loading.value = false
    }

    const copyReply = async (msg) => {
      const text = String((msg && msg.content) || '').trim()
      if (!text) return
      try {
        if (navigator.clipboard && navigator.clipboard.writeText) {
          await navigator.clipboard.writeText(text)
        } else {
          const ta = document.createElement('textarea')
          ta.value = text
          ta.setAttribute('readonly', '')
          ta.style.position = 'fixed'
          ta.style.opacity = '0'
          document.body.appendChild(ta)
          ta.select()
          document.execCommand('copy')
          document.body.removeChild(ta)
        }
        copiedMsgId.value = msg.id
        if (copyTimer) clearTimeout(copyTimer)
        copyTimer = setTimeout(() => { copiedMsgId.value = '' }, 1600)
      } catch (_) {
        // 剪贴板权限受限时静默忽略
      }
    }

    const resetMessages = () => {
      abortActiveStream()
      contextChangedNotice.value = false
      messages.value = [initialGreeting()]
      scrollToBottom(true)
    }

    const verdictLabel = (v) => ({ PASS: '预检通过', WARN: '需关注', BLOCK: '预检阻断' }[v] || v)
    const levelLabel = (l) => ({ GROUP: '集团层', CUSTOMER: '客户层', PRODUCT: '产品层' }[l] || l || '额度')

    const applyFill = (amount) => {
      requestFillAmount(amount)
      if (route.path !== '/preflight') {
        router.push('/preflight')
      }
    }

    const upsertStep = (msg, stepData) => {
      const idx = msg.steps.findIndex((s) => s.step === stepData.step)
      if (idx >= 0) {
        msg.steps[idx] = { ...msg.steps[idx], ...stepData }
      } else {
        msg.steps.push({ ...stepData })
      }
    }

    const resolveIntentAndContext = async (q) => {
      const baseCtx = buildCopilotContextPayload({
        route,
        roleView: props.activeRoleView,
        customerId: activeCustomerId.value
      })
      if (q.includes('态势') || q.includes('汇总') || q.includes('总览') || q.includes('待办')) {
        try {
          const res = await getDashboardSummary()
          const d = res.data || {}
          const total = Number(d.totalQuota || 0)
          const used = Number(d.usedQuota || 0)
          const rate = total > 0 ? `${((used / total) * 100).toFixed(1)}%` : '0.0%'
          return {
            intent: 'summary',
            contextData: {
              ...baseCtx,
              totalQuota: total,
              usedQuota: used,
              usageRate: rate,
              customerCount: d.customerCount ?? 0,
              pendingApprovals: d.pendingApprovals ?? 0,
              unhandledWarnings: d.unhandledWarnings ?? 0
            },
            card: {
              type: 'summary',
              customerCount: d.customerCount ?? 0,
              pendingApprovals: d.pendingApprovals ?? 0,
              unhandledWarnings: d.unhandledWarnings ?? 0,
              usageRate: rate
            }
          }
        } catch (_) {
          return { intent: 'summary', contextData: { ...baseCtx }, card: null }
        }
      }

      if (q.includes('预检结果') || q.includes('解释') || q.includes('卡点')) {
        const res = aiContext.lastPreflightResult
        if (!res) {
          return { intent: 'preflight', contextData: { ...baseCtx }, card: null }
        }
        const fillSug = (res.suggestions || []).find((s) => s.type === 'FILL_AMOUNT' && s.recommendedAmount)
        const primaryCard = {
          type: 'preflight',
          title: `${res.customerName || res.customerId || '目标客户'} · ${res.productName || res.productType || ''}`,
          verdict: res.verdict,
          passCount: res.passCount ?? 0,
          warnCount: res.warnCount ?? 0,
          blockCount: res.blockCount ?? 0,
          allocationMode: res.allocationMode,
          maxPassingAmount: res.maxPassingAmount,
          fillAmount: fillSug ? fillSug.recommendedAmount : null
        }
        const card = (Array.isArray(res.hierarchyTrace) && res.hierarchyTrace.length > 0 && q.includes('卡点'))
          ? { type: 'trace', nodes: res.hierarchyTrace }
          : primaryCard
        return {
          intent: 'preflight',
          contextData: {
            ...baseCtx,
            customerId: res.customerId || baseCtx.customerId,
            verdict: res.verdict,
            passCount: res.passCount ?? 0,
            warnCount: res.warnCount ?? 0,
            blockCount: res.blockCount ?? 0,
            allocationMode: res.allocationMode,
            maxPassingAmount: res.maxPassingAmount,
            rules: (res.rules || []).map((r) => ({
              ruleCode: r.ruleCode,
              ruleName: r.ruleName,
              status: r.status,
              currentValue: r.currentValue,
              thresholdValue: r.thresholdValue
            }))
          },
          card
        }
      }

      if (isRuleQuestion(q)) {
        return {
          intent: 'rules',
          contextData: {
            ...baseCtx,
            rulesReference: [
              'PRODUCT_SINGLE_RATIO',
              'PRE_ALLOCATED',
              'SHARED',
              'CP_HARD_BLOCK',
              'HARD_BLOCK',
              'SOFT_WARN',
              'WHITELIST',
              'STORY_VS_SIM',
              'MAKER_CHECKER',
              'PASS/WARN/BLOCK',
              'quota_lock_id_{quotaId}'
            ]
          },
          card: null
        }
      }

      return {
        intent: 'general',
        contextData: {
          ...baseCtx
        },
        card: null
      }
    }

    const sendMessage = async (text) => {
      const clean = (text || '').trim()
      if (!clean || clean.length > MAX_INPUT_LEN) return

      abortActiveStream()
      const controller = new AbortController()
      activeController = controller

      messages.value.push({ id: `u_${msgSeq++}`, sender: 'user', text: clean })

      const aiMsg = reactive({
        id: `a_${msgSeq++}`,
        sender: 'ai',
        question: clean,
        showSourceBadge: true,
        sourceMeta: null,
        steps: [],
        traceStatus: 'running',
        hitSummary: '',
        facts: [],
        unverifiedNumbers: [],
        content: '',
        truncated: false,
        aborted: false,
        interrupted: false,
        card: null
      })
      activeAiMsg = aiMsg
      messages.value.push(aiMsg)
      loading.value = true
      await scrollToBottom(true)

      try {
        const { intent, contextData, card } = await resolveIntentAndContext(clean)
        if (controller.signal.aborted) return
        aiMsg.card = card

        const result = await streamAiChat({
          question: clean,
          intent,
          roleView: props.activeRoleView,
          contextData,
          sessionId,
          signal: controller.signal,
          onEvent: (eventName, payload) => {
            if (controller.signal.aborted) return
            if (eventName === 'step' && payload && payload.step) {
              upsertStep(aiMsg, payload)
              scrollToBottom()
            } else if (eventName === 'facts' && payload) {
              aiMsg.facts = Array.isArray(payload.facts) ? payload.facts : []
              if (payload.snapshotAt && !aiMsg.sourceMeta) {
                aiMsg.sourceMeta = { snapshotAt: payload.snapshotAt }
              }
            } else if (eventName === 'delta' && payload && payload.content) {
              aiMsg.content += payload.content
              scrollToBottom()
            } else if (eventName === 'verify' && payload) {
              aiMsg.unverifiedNumbers = Array.isArray(payload.unverifiedNumbers)
                ? payload.unverifiedNumbers
                : []
              const refCount = Number(payload.verifiedRefs || 0)
              const unverifiedCount = aiMsg.unverifiedNumbers.length
              aiMsg.hitSummary = unverifiedCount > 0
                ? `已核验 ${refCount} · 待核验 ${unverifiedCount}`
                : `已核验 ${refCount}`
            } else if (eventName === 'error' && payload) {
              if (payload.fallback === false || payload.interrupted === true) {
                // 兼容 PR #26 断流契约：已发送 delta 后断流时保留已有内容，不覆盖为模板
                aiMsg.interrupted = true
                aiMsg.aborted = true
                aiMsg.traceStatus = 'error'
                aiMsg.sourceMeta = {
                  ...(aiMsg.sourceMeta || {}),
                  mode: (aiMsg.sourceMeta && aiMsg.sourceMeta.mode) || 'llm',
                  degradeReason: payload.reason || payload.code || 'STREAM_INTERRUPTED'
                }
              } else {
                if (!aiMsg.sourceMeta || !aiMsg.sourceMeta.mode) {
                  aiMsg.sourceMeta = {
                    mode: 'fallback',
                    provider: 'uqms-rule-engine',
                    ruleVersion: 'v1.0',
                    degradeReason: payload.reason || payload.code || 'STREAM_ERROR'
                  }
                }
                aiMsg.traceStatus = 'degraded'
              }
            } else if (eventName === 'done' && payload) {
              const isInterrupted = Boolean(payload.interrupted || aiMsg.interrupted)
              aiMsg.sourceMeta = payload.sourceMeta || aiMsg.sourceMeta
              aiMsg.truncated = Boolean(payload.truncated)
              aiMsg.unverifiedNumbers = Array.isArray(payload.unverifiedNumbers)
                ? payload.unverifiedNumbers
                : aiMsg.unverifiedNumbers
              if (isInterrupted) {
                aiMsg.interrupted = true
                aiMsg.aborted = true
                aiMsg.traceStatus = 'error'
                if (!aiMsg.content && payload.fullText) {
                  aiMsg.content = payload.fullText
                }
              } else {
                aiMsg.content = payload.fullText !== undefined ? payload.fullText : aiMsg.content
                aiMsg.traceStatus = (aiMsg.sourceMeta && aiMsg.sourceMeta.mode === 'fallback')
                  ? 'degraded'
                  : 'done'
              }
              scrollToBottom()
            }
          }
        })

        if (result && !result.ok && !result.aborted) {
          aiMsg.traceStatus = 'degraded'
          if (!aiMsg.content) {
            try {
              const expRes = await explainWithAi({
                question: clean,
                intent,
                roleView: props.activeRoleView,
                contextData
              })
              const d = expRes && expRes.data
              const expText = typeof d === 'string'
                ? d
                : (d && (d.explanation || d.answer || d.content || d.message || d.summary || d.text)) || ''
              if (expText) {
                aiMsg.content = expText
                if (d && d.sourceMeta) {
                  aiMsg.sourceMeta = d.sourceMeta
                } else {
                  aiMsg.sourceMeta = {
                    ...(aiMsg.sourceMeta || {}),
                    mode: (d && d.mode) || 'fallback',
                    provider: (d && d.provider) || 'uqms-explain-fallback',
                    degradeReason: result.reason || 'STREAM_FALLBACK_EXPLAIN'
                  }
                }
                if (d && Array.isArray(d.facts)) {
                  aiMsg.facts = d.facts
                }
              } else {
                aiMsg.content = '流式解读暂不可用，请点击来源徽章重试或稍后再试。'
              }
            } catch (_) {
              aiMsg.content = '流式解读暂不可用，请点击来源徽章重试或稍后再试。'
            }
          }
        }
      } finally {
        if (activeController === controller) {
          activeController = null
          activeAiMsg = null
          loading.value = false
        }
        await scrollToBottom()
      }
    }

    const draftDefaultTemplate = computed(() => {
      if (route.path && route.path.includes('/risk/warning')) return 'warning'
      return 'monitoring'
    })

    const latestAiContent = computed(() => {
      for (let i = messages.length - 1; i >= 0; i -= 1) {
        const m = messages[i]
        if (m && m.sender === 'ai' && m.content && !String(m.id || '').startsWith('greet_')) {
          return String(m.content).slice(0, 600)
        }
      }
      return ''
    })

    const onDraftApplied = (payload) => {
      if (payload && payload.text) {
        draft.value = payload.text.slice(0, MAX_INPUT_LEN)
      }
    }

    const retryMessage = (msg) => {
      if (msg && msg.question) {
        sendMessage(msg.question)
      }
    }

    const handleSubmit = async () => {
      const text = draft.value
      if (!text.trim() || text.length > MAX_INPUT_LEN) return
      draft.value = ''
      await sendMessage(text)
    }

    watch(
      () => aiContext.pendingPrompt,
      async (val) => {
        if (val) {
          aiContext.pendingPrompt = ''
          await sendMessage(val)
        }
      }
    )

    return {
      MAX_INPUT_LEN,
      router,
      scrollRef,
      draft,
      loading,
      isExpanded,
      contextChangedNotice,
      draftModalOpen,
      draftDefaultTemplate,
      latestAiContent,
      onDraftApplied,
      messages,
      contextLabel,
      currentCaliber,
      quickRulePrompts,
      dynamicContextText,
      starterChips,
      close,
      toggleExpand,
      toggleDock,
      dismissContextNotice,
      copiedMsgId,
      stopGeneration,
      copyReply,
      resetMessages,
      sendMessage,
      retryMessage,
      handleSubmit,
      applyFill,
      formatMoney,
      verdictLabel,
      levelLabel,
      isLedgerScope
    }
  }
}
</script>

<style scoped>
.copilot-backdrop {
  position: fixed;
  top: 56px;
  left: 0;
  right: 0;
  bottom: 0;
  background: var(--el-mask-color);
  z-index: 1190;
}

.copilot-panel {
  position: fixed;
  top: 56px;
  right: 0;
  bottom: 0;
  width: min(500px, 42vw);
  min-width: 360px;
  max-width: 100vw;
  background: var(--glass-surface);
  backdrop-filter: var(--glass-blur);
  -webkit-backdrop-filter: var(--glass-blur);
  border-left: 1px solid var(--border);
  color: var(--text);
  display: flex;
  flex-direction: column;
  z-index: 1200;
  box-shadow: -8px 0 24px rgba(7, 11, 20, 0.16);
  transition: width 180ms ease, background-color 160ms ease, border-color 160ms ease;
}

.copilot-panel.is-expanded {
  width: min(720px, 60vw);
}

.copilot-panel.is-docked {
  position: static;
  top: auto;
  right: auto;
  bottom: auto;
  height: 100%;
  width: 380px;
  min-width: 340px;
  max-width: none;
  z-index: auto;
  box-shadow: none;
  flex: none;
}

.copilot-panel.is-docked.is-expanded {
  width: 520px;
}

.copilot-panel.is-mobile {
  width: min(100vw, 480px);
  min-width: 0;
  box-shadow: -8px 0 28px rgba(7, 11, 20, 0.22);
}

@media (max-width: 640px) {
  .copilot-panel,
  .copilot-panel.is-expanded,
  .copilot-panel.is-mobile {
    width: 100vw;
    min-width: 0;
  }
}

.cp-head {
  position: relative;
  overflow: hidden;
  height: 48px;
  padding: 0 14px;
  border-bottom: 1px solid var(--border);
  background: var(--glass-surface);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-shrink: 0;
}

.cp-head::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 1px;
  background: var(--ai-line);
  pointer-events: none;
}

.cp-title {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 13.5px;
  color: var(--text);
  min-width: 0;
  flex: 1;
}

.cp-logo {
  width: 26px;
  height: 26px;
  border-radius: 7px;
  background: linear-gradient(135deg, var(--ai), var(--exposure-solid));
  color: var(--on-solid);
  box-shadow: 0 0 0 3px var(--ai-ring);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.cp-context {
  font-size: 11px;
  font-weight: 600;
  color: var(--text-regular);
  background: var(--surface-sunken);
  border: 1px solid var(--border);
  padding: 2px 7px;
  border-radius: 999px;
  white-space: nowrap;
}

.cp-page-ctx {
  font-size: 11px;
  color: var(--muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  min-width: 0;
}

.cp-caliber-tag {
  flex-shrink: 0;
  font-size: 10px;
  font-weight: 600;
  padding: 1px 6px;
  border-radius: 999px;
  border: 1px solid var(--border);
  white-space: nowrap;
}

.cp-caliber-tag.is-ledger {
  color: var(--mitigation);
  background: var(--mitigation-bg);
  border-color: var(--border);
}

.cp-caliber-tag.is-sim {
  color: var(--warn-text);
  background: var(--warn-bg);
  border-color: var(--warn-border);
}

.cp-head-actions {
  display: flex;
  gap: 4px;
  flex-shrink: 0;
}

.cp-icon-btn {
  width: 28px;
  height: 28px;
  border: none;
  background: transparent;
  color: var(--muted);
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.cp-icon-btn:hover {
  background: var(--surface-hover);
  color: var(--text);
}

.cp-readonly-bar {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 7px 14px;
  font-size: 11.5px;
  color: var(--ai);
  background: var(--ai-bg);
  border-bottom: 1px solid var(--ai-border);
  flex-shrink: 0;
}

.cp-stale-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 14px;
  font-size: 11.5px;
  color: var(--warn-text);
  background: var(--warn-bg);
  border-bottom: 1px solid var(--warn-border);
  flex-shrink: 0;
}

.cp-stale-dismiss {
  border: none;
  background: transparent;
  color: var(--warn-text);
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
}

.cp-messages {
  flex: 1;
  overflow-y: auto;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  background: var(--surface);
}

.cp-msg.is-user {
  display: flex;
  justify-content: flex-end;
}

.cp-bubble-user {
  max-width: 85%;
  padding: 8px 12px;
  border-radius: 14px 14px 4px 14px;
  background: var(--exposure-solid);
  color: var(--on-solid);
  font-size: 12.5px;
  line-height: 1.5;
}

.cp-msg.is-ai {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}

.cp-ai-avatar {
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: var(--ai-bg);
  color: var(--ai);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  margin-top: 2px;
}

.cp-ai-body {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.cp-source-row {
  display: flex;
  align-items: center;
  gap: 6px;
}

.cp-source-note {
  font-size: 10.5px;
  color: var(--warn-text);
}

.cp-retry-inline {
  border: 1px solid var(--warn-border);
  background: var(--warn-bg);
  color: var(--warn-text);
  font-size: 10.5px;
  font-weight: 500;
  padding: 1px 7px;
  border-radius: 999px;
  cursor: pointer;
}

.cp-retry-inline:hover {
  filter: brightness(1.06);
}

.cp-bubble-ai {
  min-width: 0;
  color: var(--text);
}

.cp-card {
  border-radius: 10px;
  padding: 10px 12px;
  border: 1px solid var(--border);
  background: var(--surface-sunken);
  color: var(--text);
  font-size: 12px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.cp-card.verdict--pass {
  background: var(--mitigation-bg);
  border-color: var(--mitigation-border);
}
.cp-card.verdict--warn {
  background: var(--warn-bg);
  border-color: var(--warn-border);
}
.cp-card.verdict--block {
  background: var(--danger-bg);
  border-color: var(--danger-border);
}

.cp-card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: var(--text);
}

.cp-verdict-pill {
  font-size: 10.5px;
  font-weight: 700;
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--surface);
  color: var(--text-regular);
  border: 1px solid var(--border);
  white-space: nowrap;
}

.cp-card-meta,
.cp-card-mode {
  font-size: 11.5px;
  color: var(--muted);
}

.cp-card-row {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: var(--text-regular);
}

.cp-trace-row {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  color: var(--text-regular);
}

.cp-trace-level {
  font-weight: 700;
  color: var(--exposure-solid);
  font-size: 10.5px;
}

.cp-trace-name {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.cp-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex-shrink: 0;
}
.dot--pass { background: var(--mitigation-solid); }
.dot--warn { background: var(--warn); }
.dot--block { background: var(--danger); }

.cp-kv-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.cp-kv-grid div {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 8px;
  padding: 6px 8px;
  display: flex;
  flex-direction: column;
}
.cp-kv-grid small { font-size: 10.5px; color: var(--muted); }
.cp-kv-grid b { font-size: 14px; color: var(--text); }

.cp-card-actions {
  display: flex;
  gap: 6px;
  margin-top: 2px;
}

.cp-foot {
  padding: 10px 12px 10px;
  border-top: 1px solid var(--border);
  background: var(--surface-sunken);
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex-shrink: 0;
}

.cp-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.cp-chip {
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text-regular);
  font-size: 11px;
  padding: 4px 9px;
  border-radius: 999px;
  cursor: pointer;
  transition: all 120ms ease;
}

.cp-chip:hover {
  border-color: var(--exposure-solid);
  color: var(--exposure-solid);
  background: var(--active-bg);
}

.cp-input-box {
  display: flex;
  align-items: center;
  gap: 6px;
  border: 1px solid var(--border);
  border-radius: 10px;
  padding: 4px 4px 4px 10px;
  background: var(--surface);
}

.cp-input-box:focus-within {
  border-color: var(--exposure-solid);
  box-shadow: 0 0 0 3px var(--active-bg);
}

.cp-input {
  flex: 1;
  min-width: 0;
  border: none;
  outline: none;
  font-size: 12.5px;
  color: var(--text);
  background: transparent;
}

.cp-input::placeholder {
  color: var(--muted);
}

.cp-send-btn {
  width: 28px;
  height: 28px;
  border: none;
  border-radius: 7px;
  background: var(--exposure-solid);
  color: var(--on-solid);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  flex-shrink: 0;
}

.cp-send-btn:disabled {
  background: var(--border);
  color: var(--muted);
  cursor: not-allowed;
}

.cp-copy-btn {
  margin-left: auto;
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--muted);
  font-size: 10.5px;
  font-weight: 500;
  padding: 1px 8px;
  border-radius: 999px;
  cursor: pointer;
  white-space: nowrap;
}

.cp-copy-btn:hover {
  border-color: var(--exposure-solid);
  color: var(--exposure-solid);
}

.cp-stop-btn {
  height: 28px;
  padding: 0 10px;
  border: 1px solid var(--danger-border);
  border-radius: 7px;
  background: var(--danger-bg);
  color: var(--danger);
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
}

.cp-stop-btn:hover {
  filter: brightness(1.05);
}

.cp-input-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.cp-disclaimer {
  font-size: 11px;
  color: var(--muted);
  line-height: 1.35;
}

.cp-char-count {
  font-size: 10.5px;
  color: var(--muted);
  white-space: nowrap;
}

.cp-char-count.is-over {
  color: var(--danger);
  font-weight: 600;
}

.tabular { font-variant-numeric: tabular-nums; }
.cp-chip-draft {
  color: var(--ai);
  border-color: var(--ai-border);
  background: var(--ai-bg);
  font-weight: 600;
}
</style>
