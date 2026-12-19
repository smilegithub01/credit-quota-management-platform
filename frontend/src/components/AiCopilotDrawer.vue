<template>
  <div v-if="modelValue && isMobile" class="copilot-backdrop" @click="close" aria-hidden="true"></div>
  <aside v-if="modelValue" class="copilot-panel" :class="{ 'is-mobile': isMobile, 'is-expanded': !isMobile && isExpanded }" aria-label="UQMS 智能协驾">
    <div class="cp-head">
      <div class="cp-title">
        <span class="cp-logo"><el-icon><MagicStick /></el-icon></span>
        <b>UQMS 协驾</b>
        <span class="cp-context">{{ contextLabel }}</span>
      </div>
      <div class="cp-head-actions">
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

    <div ref="scrollRef" class="cp-messages">
      <div
        v-for="(msg, idx) in messages"
        :key="idx"
        class="cp-msg"
        :class="`is-${msg.sender}`"
      >
        <template v-if="msg.sender === 'user'">
          <div class="cp-bubble-user">{{ msg.text }}</div>
        </template>
        <template v-else>
          <span class="cp-ai-avatar"><el-icon><MagicStick /></el-icon></span>
          <div class="cp-ai-body">
            <div v-if="msg.source" class="cp-source-row">
              <span
                class="cp-source-badge"
                :class="msg.source === 'llm' ? 'is-llm' : 'is-template'"
              >
                {{ msg.source === 'llm' ? 'AI 解读' : '规则模板' }}
              </span>
              <span v-if="msg.truncated" class="cp-source-note">已截断</span>
            </div>
            <div class="cp-bubble-ai" v-html="msg.html"></div>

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
                <el-button size="small" @click="router.push('/risk/warning')">看风险预警</el-button>
              </div>
            </div>
          </div>
        </template>
      </div>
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
      </div>
      <form class="cp-input-box" @submit.prevent="handleSubmit">
        <input
          v-model="draft"
          type="text"
          class="cp-input"
          placeholder="问规则口径、当前态势或最近预检…"
        />
        <button type="submit" class="cp-send-btn" :disabled="!draft.trim() || loading" aria-label="发送">
          <el-icon><Top /></el-icon>
        </button>
      </form>
    </div>
  </aside>
</template>

<script>
import { ref, computed, watch, nextTick, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getDashboardSummary } from '@/api/dashboard'
import { explainWithAi } from '@/api/ai'
import { aiContext, requestFillAmount } from '@/utils/aiContext'

function escapeHtml(str) {
  return String(str || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

function formatInlineMarkdown(escapedText) {
  const codeTokens = []
  let out = escapedText.replace(/`([^`]+)`/g, (_, code) => {
    const idx = codeTokens.length
    codeTokens.push(`<code>${code}</code>`)
    return `\u0000CODE${idx}\u0000`
  })
  out = out.replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
  out = out.replace(/\u0000CODE(\d+)\u0000/g, (_, idx) => codeTokens[Number(idx)] || '')
  return out
}

function isTableSeparator(line) {
  return /^\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)+\|?\s*$/.test(line)
}

function splitTableRow(line) {
  let trimmed = line.trim()
  if (trimmed.startsWith('|')) trimmed = trimmed.slice(1)
  if (trimmed.endsWith('|')) trimmed = trimmed.slice(0, -1)
  return trimmed.split('|').map((cell) => cell.trim())
}

function renderSafeMarkdown(raw) {
  const normalized = String(raw || '').replace(/\r\n/g, '\n').replace(/\r/g, '\n')
  const lines = escapeHtml(normalized).split('\n')
  const blocks = []
  let i = 0

  while (i < lines.length) {
    const line = lines[i]
    const trimmed = line.trim()

    if (!trimmed) {
      i += 1
      continue
    }

    // 表格：| 表头 | 表头 | + 分隔行
    if (trimmed.includes('|') && i + 1 < lines.length && isTableSeparator(lines[i + 1].trim())) {
      const headers = splitTableRow(trimmed)
      i += 2
      const rows = []
      while (i < lines.length && lines[i].trim() && lines[i].trim().includes('|')) {
        rows.push(splitTableRow(lines[i]))
        i += 1
      }
      const thead = `<thead><tr>${headers.map((h) => `<th>${formatInlineMarkdown(h)}</th>`).join('')}</tr></thead>`
      const tbody = rows.length
        ? `<tbody>${rows.map((r) => `<tr>${headers.map((_, ci) => `<td>${formatInlineMarkdown(r[ci] || '')}</td>`).join('')}</tr>`).join('')}</tbody>`
        : ''
      blocks.push(`<div class="cp-md-table-wrap"><table class="cp-md-table">${thead}${tbody}</table></div>`)
      continue
    }

    // 标题：# / ## / ### / ####
    const headingMatch = trimmed.match(/^(#{1,4})\s+(.*)$/)
    if (headingMatch) {
      const level = headingMatch[1].length
      blocks.push(`<h4 class="cp-md-h cp-md-h${level}">${formatInlineMarkdown(headingMatch[2])}</h4>`)
      i += 1
      continue
    }

    // 分隔线
    if (/^(-{3,}|\*{3,})\s*$/.test(trimmed)) {
      blocks.push('<hr class="cp-md-hr"/>')
      i += 1
      continue
    }

    // 引用块
    if (trimmed.startsWith('&gt;')) {
      const quoteLines = []
      while (i < lines.length && lines[i].trim().startsWith('&gt;')) {
        quoteLines.push(formatInlineMarkdown(lines[i].trim().replace(/^&gt;\s?/, '')))
        i += 1
      }
      blocks.push(`<blockquote>${quoteLines.join('<br/>')}</blockquote>`)
      continue
    }

    // 无序列表
    if (/^[-*]\s+/.test(trimmed)) {
      const items = []
      while (i < lines.length && /^[-*]\s+/.test(lines[i].trim())) {
        items.push(`<li>${formatInlineMarkdown(lines[i].trim().replace(/^[-*]\s+/, ''))}</li>`)
        i += 1
      }
      blocks.push(`<ul>${items.join('')}</ul>`)
      continue
    }

    // 有序列表
    if (/^\d+[.)]\s+/.test(trimmed)) {
      const items = []
      while (i < lines.length && /^\d+[.)]\s+/.test(lines[i].trim())) {
        items.push(`<li>${formatInlineMarkdown(lines[i].trim().replace(/^\d+[.)]\s+/, ''))}</li>`)
        i += 1
      }
      blocks.push(`<ol>${items.join('')}</ol>`)
      continue
    }

    // 普通段落
    const paraLines = []
    while (i < lines.length) {
      const cur = lines[i].trim()
      if (
        !cur ||
        /^(#{1,4})\s+/.test(cur) ||
        /^(-{3,}|\*{3,})\s*$/.test(cur) ||
        cur.startsWith('&gt;') ||
        /^[-*]\s+/.test(cur) ||
        /^\d+[.)]\s+/.test(cur) ||
        (cur.includes('|') && i + 1 < lines.length && isTableSeparator(lines[i + 1].trim()))
      ) {
        break
      }
      paraLines.push(formatInlineMarkdown(cur))
      i += 1
    }
    if (paraLines.length) {
      blocks.push(`<p>${paraLines.join('<br/>')}</p>`)
    }
  }

  return blocks.join('')
}

function formatMoney(val) {
  const num = Number(val || 0)
  return num.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

export default {
  name: 'AiCopilotDrawer',
  props: {
    modelValue: { type: Boolean, default: false },
    activeRoleView: { type: String, default: 'handler' },
    isMobile: { type: Boolean, default: false }
  },
  emits: ['update:modelValue'],
  setup(props, { emit }) {
    const route = useRoute()
    const router = useRouter()
    const scrollRef = ref(null)
    const draft = ref('')
    const loading = ref(false)
    const isExpanded = ref(false)

    const initialGreeting = () => ({
      sender: 'ai',
      source: null,
      truncated: false,
      html: '你好，我是 <b>UQMS 规则协驾</b>。当前基于真实后端接口与预检响应（<code>sideEffect=false</code>）提供只读诊断，不编造未查询的数据。',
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

    const starterChips = computed(() => {
      if (route.path === '/preflight') {
        return ['解释最近一次预检结果', '说明预检规则口径']
      }
      return ['总结当前全行额度态势', '说明预检规则口径']
    })

    const scrollToBottom = async () => {
      await nextTick()
      if (scrollRef.value) {
        scrollRef.value.scrollTop = scrollRef.value.scrollHeight
      }
    }

    const close = () => emit('update:modelValue', false)
    const toggleExpand = () => { isExpanded.value = !isExpanded.value }

    const onKeydown = (e) => {
      if (e.key === 'Escape' && props.modelValue) {
        close()
      }
    }

    onMounted(() => window.addEventListener('keydown', onKeydown))
    onUnmounted(() => window.removeEventListener('keydown', onKeydown))

    const resetMessages = () => {
      messages.value = [initialGreeting()]
      scrollToBottom()
    }

    const verdictLabel = (v) => ({ PASS: '预检通过', WARN: '需关注', BLOCK: '预检阻断' }[v] || v)
    const levelLabel = (l) => ({ GROUP: '集团层', CUSTOMER: '客户层', PRODUCT: '产品层' }[l] || l || '额度')

    const applyFill = (amount) => {
      requestFillAmount(amount)
      if (route.path !== '/preflight') {
        router.push('/preflight')
      }
    }

    const requestExplain = async ({ question, intent, contextData, fallbackHtml, card }) => {
      try {
        const res = await explainWithAi({
          question,
          intent,
          roleView: props.activeRoleView,
          contextData: contextData || {}
        })
        const data = res.data || {}
        const source = data.source === 'llm' ? 'llm' : 'template'
        const html = data.explanation ? renderSafeMarkdown(data.explanation) : fallbackHtml
        return {
          html,
          source,
          truncated: Boolean(data.truncated),
          card: card || null
        }
      } catch (err) {
        return {
          html: fallbackHtml || `请求只读解读接口失败（${escapeHtml(err?.message || '已回退规则模板')}）。`,
          source: 'template',
          truncated: false,
          card: card || null
        }
      }
    }

    const buildReply = async (text) => {
      const q = text.trim()

      // 1) 真实全行态势汇总
      if (q.includes('态势') || q.includes('汇总') || q.includes('总览') || q.includes('待办')) {
        try {
          const res = await getDashboardSummary()
          const d = res.data || {}
          const total = Number(d.totalQuota || 0)
          const used = Number(d.usedQuota || 0)
          const rate = total > 0 ? `${((used / total) * 100).toFixed(1)}%` : '0.0%'
          const summaryCard = {
            type: 'summary',
            customerCount: d.customerCount ?? 0,
            pendingApprovals: d.pendingApprovals ?? 0,
            unhandledWarnings: d.unhandledWarnings ?? 0,
            usageRate: rate
          }
          const contextData = {
            totalQuota: total,
            usedQuota: used,
            usageRate: rate,
            customerCount: d.customerCount ?? 0,
            pendingApprovals: d.pendingApprovals ?? 0,
            unhandledWarnings: d.unhandledWarnings ?? 0
          }
          const fallbackHtml = `已拉取最新 <code>/api/v1/dashboard/summary</code>：全行授信总额 <b>¥${formatMoney(total)}</b>，已用 <b>¥${formatMoney(used)}</b>（使用率 <b>${rate}</b>）。`
          return await requestExplain({
            question: q,
            intent: 'summary',
            contextData,
            fallbackHtml,
            card: summaryCard
          })
        } catch (err) {
          return {
            html: `拉取工作台汇总失败（${escapeHtml(err?.message || '请确认已登录后端服务')}）。`,
            source: 'template',
            truncated: false,
            card: null
          }
        }
      }

      // 2) 解释最近一次真实预检响应（零编造）
      if (q.includes('预检结果') || q.includes('解释') || q.includes('卡点')) {
        const res = aiContext.lastPreflightResult
        if (!res) {
          return {
            html: '当前会话尚未收到真实预检响应。请先前往「业务前预检试算」执行一次试算，我再基于后端返回的 <code>rules[]</code>、<code>hierarchyTrace[]</code> 与 <code>suggestions[]</code> 逐项拆解。',
            source: 'template',
            truncated: false,
            card: null
          }
        }
        const blockRules = (res.rules || []).filter((r) => r.status === 'BLOCK')
        const warnRules = (res.rules || []).filter((r) => r.status === 'WARN')
        const fillSug = (res.suggestions || []).find((s) => s.type === 'FILL_AMOUNT' && s.recommendedAmount)
        const lines = []
        if (blockRules.length) {
          lines.push(`硬阻断项：<b>${blockRules.map((r) => escapeHtml(r.ruleName)).join('、')}</b>。`)
        }
        if (warnRules.length) {
          lines.push(`关注提示：<b>${warnRules.map((r) => escapeHtml(r.ruleName)).join('、')}</b>。`)
        }
        if (!lines.length) {
          lines.push('全部硬性规则均已通过，且无副作用（<code>sideEffect=false</code>）。')
        }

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

        const contextData = {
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
          })),
          hierarchyTrace: (res.hierarchyTrace || []).map((n) => ({
            quotaLevel: n.quotaLevel,
            availableQuota: n.availableQuota,
            status: n.status
          }))
        }

        return await requestExplain({
          question: q,
          intent: 'preflight',
          contextData,
          fallbackHtml: lines.join(''),
          card
        })
      }

      // 3) 系统真实规则口径说明
      if (q.includes('规则') || q.includes('口径') || q.includes('锁')) {
        const fallbackHtml = [
          '当前系统严格执行以下真实管控口径：',
          '<br/>1. <b>单笔比例上限</b>（<code>PRODUCT_SINGLE_RATIO</code>）：按 <code>totalQuota × maxSingleRatio</code> 与<b>单笔</b>申请金额比较，不累加历史已用。',
          '<br/>2. <b>层级联动</b>：<code>PRE_ALLOCATED</code>（存在 <code>GROUP_QUOTA_DISTRIBUTE</code> 流水）不重复扣减上级；<code>SHARED</code> 向上级联校验共享上限。',
          '<br/>3. <b>三态结论</b>：<code>PASS / WARN / BLOCK</code>；担保与期限为软提示（<code>WARN</code>）。',
          '<br/>4. <b>并发与事务</b>：正式交易统一使用额度维度锁 <code>quota_lock_id_{quotaId}</code> 并按 ID 升序加锁，异常路径强制回滚。'
        ].join('')
        return await requestExplain({
          question: q,
          intent: 'rules',
          contextData: {
            rulesReference: ['PRODUCT_SINGLE_RATIO', 'PRE_ALLOCATED', 'SHARED', 'PASS/WARN/BLOCK', 'quota_lock_id_{quotaId}']
          },
          fallbackHtml,
          card: null
        })
      }

      return await requestExplain({
        question: q,
        intent: 'general',
        contextData: aiContext.lastPreflightResult ? {
          verdict: aiContext.lastPreflightResult.verdict,
          passCount: aiContext.lastPreflightResult.passCount,
          warnCount: aiContext.lastPreflightResult.warnCount,
          blockCount: aiContext.lastPreflightResult.blockCount,
          maxPassingAmount: aiContext.lastPreflightResult.maxPassingAmount
        } : {},
        fallbackHtml: `已收到「${escapeHtml(q)}」。当前协驾仅提供基于真实接口与规则的只读诊断，你可以点击下方快捷指令，或按 <code>⌘K</code> 快速跳转业务页。`,
        card: null
      })
    }

    const sendMessage = async (text) => {
      const clean = (text || '').trim()
      if (!clean || loading.value) return
      messages.value.push({ sender: 'user', text: clean })
      loading.value = true
      await scrollToBottom()
      try {
        const reply = await buildReply(clean)
        messages.value.push({
          sender: 'ai',
          html: reply.html,
          source: reply.source || 'template',
          truncated: Boolean(reply.truncated),
          card: reply.card || null
        })
      } finally {
        loading.value = false
        await scrollToBottom()
      }
    }

    const handleSubmit = async () => {
      const text = draft.value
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
      router,
      scrollRef,
      draft,
      loading,
      isExpanded,
      messages,
      contextLabel,
      starterChips,
      close,
      toggleExpand,
      resetMessages,
      sendMessage,
      handleSubmit,
      applyFill,
      formatMoney,
      verdictLabel,
      levelLabel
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
  background: rgba(15, 23, 42, 0.18);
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
  background: #ffffff;
  border-left: 1px solid #e2e8f0;
  display: flex;
  flex-direction: column;
  z-index: 1200;
  box-shadow: -8px 0 24px rgba(15, 23, 42, 0.08);
  transition: width 180ms ease;
}

.copilot-panel.is-expanded {
  width: min(720px, 60vw);
}

.copilot-panel.is-mobile {
  width: min(100vw, 480px);
  min-width: 0;
  box-shadow: -8px 0 28px rgba(15, 23, 42, 0.12);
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
  height: 48px;
  padding: 0 14px;
  border-bottom: 1px solid #f1f5f9;
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-shrink: 0;
}

.cp-title {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 13.5px;
  color: #0f172a;
}

.cp-logo {
  width: 24px;
  height: 24px;
  border-radius: 6px;
  background: #eff6ff;
  color: #2563eb;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.cp-context {
  font-size: 11px;
  font-weight: 600;
  color: #475569;
  background: #f1f5f9;
  padding: 2px 7px;
  border-radius: 999px;
}

.cp-head-actions {
  display: flex;
  gap: 4px;
}

.cp-icon-btn {
  width: 28px;
  height: 28px;
  border: none;
  background: transparent;
  color: #64748b;
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.cp-icon-btn:hover {
  background: #f1f5f9;
  color: #0f172a;
}

.cp-readonly-bar {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 7px 14px;
  font-size: 11.5px;
  color: #1d4ed8;
  background: #eff6ff;
  border-bottom: 1px solid #dbeafe;
  flex-shrink: 0;
}

.cp-messages {
  flex: 1;
  overflow-y: auto;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.cp-msg.is-user {
  display: flex;
  justify-content: flex-end;
}

.cp-bubble-user {
  max-width: 85%;
  padding: 8px 12px;
  border-radius: 14px 14px 4px 14px;
  background: #0f172a;
  color: #ffffff;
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
  background: #eff6ff;
  color: #2563eb;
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

.cp-source-badge {
  display: inline-flex;
  align-items: center;
  font-size: 10.5px;
  font-weight: 600;
  padding: 1px 7px;
  border-radius: 999px;
  line-height: 1.5;
}

.cp-source-badge.is-llm {
  color: #1d4ed8;
  background: #dbeafe;
}

.cp-source-badge.is-template {
  color: #475569;
  background: #f1f5f9;
}

.cp-source-note {
  font-size: 10.5px;
  color: #b45309;
}

.cp-bubble-ai {
  font-size: 12.5px;
  color: #334155;
  line-height: 1.55;
  word-break: break-word;
  overflow-wrap: anywhere;
}

.cp-bubble-ai :deep(p) {
  margin: 4px 0;
}

.cp-bubble-ai :deep(p:first-child),
.cp-bubble-ai :deep(.cp-md-h:first-child) {
  margin-top: 0;
}

.cp-bubble-ai :deep(p:last-child),
.cp-bubble-ai :deep(ul:last-child),
.cp-bubble-ai :deep(ol:last-child),
.cp-bubble-ai :deep(.cp-md-table-wrap:last-child) {
  margin-bottom: 0;
}

.cp-bubble-ai :deep(.cp-md-h) {
  margin: 8px 0 4px;
  font-weight: 600;
  color: #0f172a;
  line-height: 1.4;
}

.cp-bubble-ai :deep(.cp-md-h1) { font-size: 13.5px; }
.cp-bubble-ai :deep(.cp-md-h2) { font-size: 13px; }
.cp-bubble-ai :deep(.cp-md-h3),
.cp-bubble-ai :deep(.cp-md-h4) { font-size: 12.5px; }

.cp-bubble-ai :deep(strong) {
  font-weight: 600;
  color: #0f172a;
}

.cp-bubble-ai :deep(ul),
.cp-bubble-ai :deep(ol) {
  margin: 4px 0;
  padding-left: 18px;
}

.cp-bubble-ai :deep(li) {
  margin: 2px 0;
}

.cp-bubble-ai :deep(blockquote) {
  margin: 5px 0;
  padding: 5px 9px;
  border-left: 3px solid #cbd5e1;
  background: #f8fafc;
  color: #475569;
  font-size: 12px;
  border-radius: 0 6px 6px 0;
}

.cp-bubble-ai :deep(.cp-md-hr) {
  border: none;
  border-top: 1px solid #e2e8f0;
  margin: 7px 0;
}

.cp-bubble-ai :deep(.cp-md-table-wrap) {
  width: 100%;
  max-width: 100%;
  overflow-x: auto;
  margin: 6px 0;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  background: #ffffff;
}

.cp-bubble-ai :deep(.cp-md-table) {
  width: 100%;
  border-collapse: collapse;
  font-size: 11px;
  line-height: 1.45;
  white-space: nowrap;
}

.cp-bubble-ai :deep(.cp-md-table th) {
  background: #f8fafc;
  color: #334155;
  font-weight: 600;
  text-align: left;
  padding: 5px 8px;
  border-bottom: 1px solid #e2e8f0;
}

.cp-bubble-ai :deep(.cp-md-table td) {
  padding: 4px 8px;
  color: #334155;
  border-bottom: 1px solid #f1f5f9;
  font-variant-numeric: tabular-nums;
}

.cp-bubble-ai :deep(.cp-md-table tbody tr:last-child td) {
  border-bottom: none;
}

.cp-bubble-ai :deep(code) {
  font-size: 11px;
  background: #f1f5f9;
  color: #1e293b;
  padding: 1px 4px;
  border-radius: 4px;
}

.cp-card {
  border-radius: 10px;
  padding: 10px 12px;
  border: 1px solid #e2e8f0;
  background: #f8fafc;
  font-size: 12px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.cp-card.verdict--pass { background: #ecfdf5; border-color: #a7f3d0; }
.cp-card.verdict--warn { background: #fffbeb; border-color: #fde68a; }
.cp-card.verdict--block { background: #fef2f2; border-color: #fecaca; }

.cp-card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: #0f172a;
}

.cp-verdict-pill {
  font-size: 10.5px;
  font-weight: 700;
  padding: 1px 7px;
  border-radius: 999px;
  background: #ffffff;
  color: #334155;
  white-space: nowrap;
}

.cp-card-meta,
.cp-card-mode {
  font-size: 11.5px;
  color: #475569;
}

.cp-card-row {
  display: flex;
  justify-content: space-between;
  font-size: 12px;
  color: #334155;
}

.cp-trace-row {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  color: #334155;
}

.cp-trace-level {
  font-weight: 700;
  color: #2563eb;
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
.dot--pass { background: #10b981; }
.dot--warn { background: #f59e0b; }
.dot--block { background: #ef4444; }

.cp-kv-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.cp-kv-grid div {
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 6px 8px;
  display: flex;
  flex-direction: column;
}
.cp-kv-grid small { font-size: 10.5px; color: #64748b; }
.cp-kv-grid b { font-size: 14px; color: #0f172a; }

.cp-card-actions {
  display: flex;
  gap: 6px;
  margin-top: 2px;
}

.cp-foot {
  padding: 10px 12px 12px;
  border-top: 1px solid #f1f5f9;
  background: #fcfcfd;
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
  border: 1px solid #e2e8f0;
  background: #ffffff;
  color: #475569;
  font-size: 11px;
  padding: 4px 9px;
  border-radius: 999px;
  cursor: pointer;
  transition: all 120ms ease;
}

.cp-chip:hover {
  border-color: #93c5fd;
  color: #2563eb;
  background: #eff6ff;
}

.cp-input-box {
  display: flex;
  align-items: center;
  gap: 6px;
  border: 1px solid #cbd5e1;
  border-radius: 10px;
  padding: 4px 4px 4px 10px;
  background: #ffffff;
}

.cp-input-box:focus-within {
  border-color: #2563eb;
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.12);
}

.cp-input {
  flex: 1;
  min-width: 0;
  border: none;
  outline: none;
  font-size: 12.5px;
  color: #0f172a;
  background: transparent;
}

.cp-send-btn {
  width: 28px;
  height: 28px;
  border: none;
  border-radius: 7px;
  background: #2563eb;
  color: #ffffff;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  flex-shrink: 0;
}

.cp-send-btn:disabled {
  background: #cbd5e1;
  cursor: not-allowed;
}

.tabular { font-variant-numeric: tabular-nums; }
</style>
