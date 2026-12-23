<template>
  <div class="cp-messages">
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
              @retry="$emit('retry', msg)"
              @refresh="$emit('retry', msg)"
            />
            <span v-if="msg.truncated" class="cp-source-note">已截断</span>
            <span v-if="msg.aborted" class="cp-source-note">（已中断）</span>
            <button v-if="msg.interrupted" type="button" class="cp-retry-inline" @click="$emit('retry', msg)">重试</button>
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
              <el-button size="small" @click="$router.push('/preflight')">去预检试算</el-button>
              <el-button size="small" @click="$router.push(ledgerScope ? '/quota' : '/risk/warning')">{{ ledgerScope ? '查看台账' : '看风险预警' }}</el-button>
            </div>
          </div>
        </div>
      </template>
    </div>

    <RuleQuickPrompts
      v-if="messages.length <= 1"
      :prompts="quickRulePrompts"
      @select="$emit('select', $event)"
    />
  </div>
</template>

<script>
import { isLedgerScope } from '@/utils/navScope'
import { requestFillAmount } from '@/utils/aiContext'
import SourceBadge from './SourceBadge.vue'
import StepTracePanel from './StepTracePanel.vue'
import RichAiText from './RichAiText.vue'
import RuleQuickPrompts from './RuleQuickPrompts.vue'

export default {
  name: 'CopilotMessageList',
  components: { SourceBadge, StepTracePanel, RichAiText, RuleQuickPrompts },
  props: {
    messages: { type: Array, default: () => [] },
    quickRulePrompts: { type: Array, default: () => [] }
  },
  emits: ['retry', 'select'],
  data() {
    return {
      copiedMsgId: '',
      copyTimer: null
    }
  },
  computed: {
    ledgerScope() {
      return isLedgerScope
    }
  },
  beforeUnmount() {
    if (this.copyTimer) clearTimeout(this.copyTimer)
  },
  methods: {
    formatMoney(val) {
      const num = Number(val || 0)
      return num.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
    },
    verdictLabel(v) {
      return { PASS: '预检通过', WARN: '需关注', BLOCK: '预检阻断' }[v] || v
    },
    levelLabel(l) {
      return { GROUP: '集团层', CUSTOMER: '客户层', PRODUCT: '产品层' }[l] || l || '额度'
    },
    applyFill(amount) {
      requestFillAmount(amount)
      if (this.$route.path !== '/preflight') {
        this.$router.push('/preflight')
      }
    },
    async copyReply(msg) {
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
        this.copiedMsgId = msg.id
        if (this.copyTimer) clearTimeout(this.copyTimer)
        this.copyTimer = setTimeout(() => { this.copiedMsgId = '' }, 1600)
      } catch (_) {
        // 剪贴板权限受限时静默忽略
      }
    }
  }
}
</script>

<style lang="scss" scoped src="./CopilotMessageList.scss"></style>
