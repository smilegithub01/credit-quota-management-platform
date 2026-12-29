<template>
  <div v-if="modelValue && !canDock" class="copilot-backdrop" @click="close" aria-hidden="true"></div>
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
      <div class="cp-head-actions" @click.capture="hideActionTips">
        <el-tooltip ref="dockTip" :persistent="false" :hide-after="0" :enterable="false" v-if="canDock" :content="docked ? '改为悬浮抽屉' : '停靠为常驻栏'" placement="bottom">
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
        <el-tooltip ref="expandTip" :persistent="false" :hide-after="0" :enterable="false" v-if="!isMobile" :content="isExpanded ? '还原宽度' : '加宽显示'" placement="bottom">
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
        <el-tooltip ref="clearTip" :persistent="false" :hide-after="0" :enterable="false" content="清空对话" placement="bottom">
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

    <CopilotMessageList
      ref="msgListRef"
      :messages="messages"
      :quick-rule-prompts="quickRulePrompts"
      @retry="retryMessage"
      @select="sendMessage"
    />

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
import { useRoute } from 'vue-router'
import { getDashboardSummary } from '@/api/dashboard'
import { streamAiChat, explainWithAi } from '@/api/ai'
import { aiContext } from '@/utils/aiContext'
import CopilotMessageList from './ai/CopilotMessageList.vue'
import ReviewDraftModal from './ai/ReviewDraftModal.vue'
import {
  getPageLabel,
  detectCaliber,
  getQuickRulePrompts,
  isRuleQuestion,
  buildCopilotContextPayload
} from '@/utils/aiRulePrompts'

const MAX_INPUT_LEN = 500

export default {
  name: 'AiCopilotDrawer',
  components: { CopilotMessageList, ReviewDraftModal },
  props: {
    modelValue: { type: Boolean, default: false },
    activeRoleView: { type: String, default: 'handler' },
    isMobile: { type: Boolean, default: false },
    canDock: { type: Boolean, default: false },
    docked: { type: Boolean, default: false }
  },
  emits: ['update:modelValue', 'toggle-dock'],
  setup(props, { emit }) {
    const route = useRoute()
    const msgListRef = ref(null)
    const scrollEl = () => (msgListRef.value ? msgListRef.value.$el : null)
    const draft = ref('')
    const loading = ref(false)
    const isExpanded = ref(false)
    const dockTip = ref(null)
    const expandTip = ref(null)
    const clearTip = ref(null)
    const hideActionTips = () => {
      for (const tip of [dockTip, expandTip, clearTip]) tip.value?.onClose()
    }
    watch(() => route.fullPath, hideActionTips)
    const contextChangedNotice = ref(false)
    const draftModalOpen = ref(false)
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
      const el = scrollEl()
      if (!el) return true
      return el.scrollHeight - el.scrollTop - el.clientHeight < 80
    }

    const scrollToBottom = async (force = false) => {
      const shouldScroll = force || isNearBottom()
      await nextTick()
      const el = scrollEl()
      if (shouldScroll && el) {
        el.scrollTop = el.scrollHeight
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

    const resetMessages = () => {
      abortActiveStream()
      contextChangedNotice.value = false
      messages.value = [initialGreeting()]
      scrollToBottom(true)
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
      msgListRef,
      draft,
      loading,
      isExpanded,
      dockTip,
      expandTip,
      clearTip,
      hideActionTips,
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
      stopGeneration,
      resetMessages,
      sendMessage,
      retryMessage,
      handleSubmit
    }
  }
}
</script>

<style lang="scss" scoped src="./AiCopilotDrawer.scss"></style>
