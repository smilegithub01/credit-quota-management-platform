<template>
  <section class="ai-insight-bar" :class="{ 'is-collapsed': collapsed }" aria-label="AI 主动风险洞察">
    <!-- 失败/超时静默降级单行 -->
    <div v-if="loadFailed && !items.length" class="ib-fallback-line">
      <span class="ib-fallback-dot" aria-hidden="true"></span>
      <span>监测摘要暂未刷新</span>
      <button type="button" class="ib-link-btn" @click="fetchInsights(true)">重试</button>
    </div>

    <!-- 正常 / 加载 / 真实空态 -->
    <template v-else>
      <div class="ib-head">
        <div class="ib-head-left">
          <span class="ib-ai-dot nexus-ai-pulse" aria-hidden="true"></span>
          <span class="ib-title">智能监测洞察</span>
          <span
            v-if="warningCount !== null"
            class="ib-warning-pill tabular"
            :title="warningCaliber || '存量未结预警与工作台、预警中心同源'"
          >
            存量预警 {{ warningCount }} · 预占超时 {{ holdTimeoutCount ?? '—' }}
          </span>
          <SourceBadge
            :source-meta="sourceMeta"
            @refresh="fetchInsights(true)"
            @retry="fetchInsights(true)"
          />
          <span v-if="collapsed && items.length" class="ib-collapsed-preview">
            {{ items[0].title }}（共 {{ items.length }} 条）
          </span>
        </div>
        <div class="ib-head-actions">
          <el-button size="small" link @click="locateWarning">{{ isLedgerScope ? '查看台账' : '定位预警' }}</el-button>
          <el-button size="small" type="primary" link @click="askAi">让 AI 解读</el-button>
          <button
            type="button"
            class="ib-toggle-btn"
            @click="toggleCollapsed"
            :aria-expanded="String(!collapsed)"
          >
            {{ collapsed ? '展开 ▾' : '收起 ▴' }}
          </button>
        </div>
      </div>

      <div v-show="!collapsed" class="ib-body">
        <div v-if="loading && !items.length" class="ib-loading">正在汇总实时事实快照…</div>
        <div v-else-if="!visibleItems.length" class="ib-empty">
          暂无实时异常洞察，当前快照未检出需干预项。
        </div>
        <div v-else class="ib-grid">
          <article
            v-for="item in visibleItems"
            :key="item.id"
            class="ib-card"
            :class="`sev--${(item.severity || 'INFO').toLowerCase()}`"
          >
            <div class="ib-card-top">
              <span class="ib-sev-pill">{{ severityLabel(item.severity) }}</span>
              <span v-if="item.ruleCode" class="ib-rule-code mono">{{ item.ruleCode }}</span>
            </div>

            <dl class="ib-four-stage">
              <div class="ib-stage">
                <dt>异常</dt>
                <dd>{{ item.anomaly || item.title || '—' }}</dd>
              </div>
              <div class="ib-stage">
                <dt>归因</dt>
                <dd>
                  <RichAiText
                    :content="item.attribution || item.cause || item.summary || '—'"
                    :facts="facts"
                    :snapshot-at="snapshotAt"
                  />
                </dd>
              </div>
              <div v-if="item.impactText" class="ib-stage">
                <dt>量化影响</dt>
                <dd class="tabular">{{ item.impactText }}</dd>
              </div>
            </dl>

            <div class="ib-card-actions">
              <button
                type="button"
                class="ib-action-btn is-primary"
                @click="triggerPrimaryAction(item)"
              >
                {{ item.actionLabel || (item.suggestedPrompt ? 'AI 深入追问' : '定位预警') }}
              </button>
              <button
                v-if="item.actionPath || propsHasCustomer"
                type="button"
                class="ib-action-btn"
                @click="navigateAction(item)"
              >
                查看明细
              </button>
            </div>
          </article>
        </div>
      </div>
    </template>
  </section>
</template>

<script>
import { ref, computed, watch, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import SourceBadge from './SourceBadge.vue'
import RichAiText from './RichAiText.vue'
import { getAiInsights } from '@/api/ai'
import { openCopilotWithPrompt } from '@/utils/aiContext'
import { isLedgerScope } from '@/utils/navScope'

const STORAGE_KEY = 'uqms.insightBar.collapsed'

export default {
  name: 'InsightBar',
  components: { SourceBadge, RichAiText },
  props: {
    page: {
      type: String,
      default: 'dashboard'
    },
    customerId: {
      type: String,
      default: ''
    },
    filterHash: {
      type: String,
      default: ''
    },
    warningCount: {
      type: Number,
      default: null
    },
    holdTimeoutCount: {
      type: Number,
      default: 0
    },
    warningCaliber: {
      type: String,
      default: ''
    }
  },
  setup(props) {
    const router = useRouter()
    const loading = ref(false)
    const loadFailed = ref(false)
    const items = ref([])
    const facts = ref([])
    const sourceMeta = ref(null)
    const collapsed = ref(localStorage.getItem(STORAGE_KEY) === '1')
    let activeReqSeq = 0

    const visibleItems = computed(() => items.value.slice(0, 3).map(item => ({
      ...item,
      impactText: [item.impact, item.quantifiedImpact]
        .map(value => String(value ?? '').trim())
        .find(value => !['', '—', '-', '未返回量化值'].includes(value))
    })))
    const snapshotAt = computed(() => (sourceMeta.value && sourceMeta.value.snapshotAt) || '')
    const propsHasCustomer = computed(() => Boolean(props.customerId))

    const severityLabel = (sev) => ({
      CRITICAL: '高危',
      WARN: '关注',
      INFO: '平稳'
    }[sev] || '提示')

    const toggleCollapsed = () => {
      collapsed.value = !collapsed.value
      try {
        localStorage.setItem(STORAGE_KEY, collapsed.value ? '1' : '0')
      } catch (_) {
        // 忽略存储限制
      }
    }

    const fetchInsights = async (refresh = false) => {
      const reqSeq = ++activeReqSeq
      const currentHash = props.filterHash
      loading.value = true
      loadFailed.value = false
      try {
        const res = await getAiInsights({
          page: props.page,
          customerId: props.customerId || undefined,
          filterHash: currentHash || undefined,
          refresh
        })
        if (reqSeq !== activeReqSeq || currentHash !== props.filterHash) {
          return
        }
        const data = (res && res.data) || {}
        items.value = Array.isArray(data.items) ? data.items : []
        facts.value = Array.isArray(data.facts) ? data.facts : []
        sourceMeta.value = data.sourceMeta || null
      } catch (_) {
        if (reqSeq !== activeReqSeq) return
        loadFailed.value = true
      } finally {
        if (reqSeq === activeReqSeq) {
          loading.value = false
        }
      }
    }

    const safeRoute = (rawPath) => {
      const path = String(rawPath || '')
      if (isLedgerScope && (path.startsWith('/risk') || path.startsWith('/postloan'))) {
        return props.customerId
          ? `/quota?customerId=${encodeURIComponent(props.customerId)}`
          : '/quota'
      }
      return path
    }

    const locateWarning = () => {
      const raw = props.customerId
        ? `/risk/warning?customerId=${encodeURIComponent(props.customerId)}`
        : '/risk/warning'
      router.push(safeRoute(raw)).catch(() => {})
    }

    const navigateAction = (item) => {
      if (item && item.actionPath) {
        router.push(safeRoute(item.actionPath)).catch(() => {})
        return
      }
      locateWarning()
    }

    const triggerPrimaryAction = (item) => {
      if (item && item.suggestedPrompt) {
        openCopilotWithPrompt(item.suggestedPrompt)
        return
      }
      if (item && item.actionPath) {
        router.push(safeRoute(item.actionPath)).catch(() => {})
        return
      }
      locateWarning()
    }

    const askAi = () => {
      const top = visibleItems.value[0]
      openCopilotWithPrompt((top && top.suggestedPrompt) || '总结当前全行额度态势')
    }

    watch(
      () => [props.page, props.customerId, props.filterHash],
      () => {
        fetchInsights(false)
      }
    )

    onMounted(() => {
      fetchInsights(false)
    })

    return {
      loading,
      loadFailed,
      items,
      visibleItems,
      facts,
      sourceMeta,
      snapshotAt,
      collapsed,
      propsHasCustomer,
      severityLabel,
      toggleCollapsed,
      fetchInsights,
      locateWarning,
      navigateAction,
      triggerPrimaryAction,
      askAi,
      isLedgerScope
    }
  }
}
</script>

<style scoped>
.ai-insight-bar {
  position: relative;
  overflow: hidden;
  margin-bottom: 16px;
  border: 1px solid var(--ai-border, var(--border, #e5e8ee));
  border-radius: 12px;
  background: linear-gradient(180deg, var(--ai-bg, transparent), var(--surface, #ffffff) 76px);
  box-shadow: var(--ld-shadow-1, 0 1px 2px rgba(11, 18, 33, 0.04));
  padding: 10px 14px;
  color: var(--text, var(--ld-ink-900, #0b1221));
}

.ai-insight-bar::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 1px;
  background: var(--ai-line, linear-gradient(90deg, transparent, var(--ai), transparent));
  pointer-events: none;
}

.ib-fallback-line {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--muted, var(--ld-ink-500, #5a6577));
}

.ib-fallback-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--warn, var(--ft-amber, #d97706));
}

.ib-link-btn {
  border: none;
  background: transparent;
  color: var(--exposure, var(--ft-primary, #1d4ed8));
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  padding: 0;
}

.ib-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.ib-head-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex: 1;
}

.ib-ai-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--ai, #5b4ce6);
  flex-shrink: 0;
}

.ib-title {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ai, #5b4ce6);
  white-space: nowrap;
}

.ib-warning-pill {
  font-size: 11px;
  font-weight: 600;
  color: var(--warn-text, #92400e);
  background: var(--track, #e9edf2);
  border: 1px solid var(--border, #e5e8ee);
  padding: 1px 8px;
  border-radius: 999px;
  white-space: nowrap;
}

.ib-collapsed-preview {
  font-size: 12px;
  color: var(--muted, var(--ld-ink-500, #5a6577));
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ib-head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.ib-toggle-btn {
  border: 1px solid var(--border, var(--ft-border, #e5e8ee));
  background: var(--track, var(--ft-surface-subtle, #e9edf2));
  color: var(--muted, var(--ld-ink-500, #5a6577));
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  cursor: pointer;
}

.ib-toggle-btn:hover {
  color: var(--text, var(--ld-ink-900, #0b1221));
}

.ib-body {
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px solid var(--border, var(--ft-border, #e5e8ee));
}

.ib-loading,
.ib-empty {
  font-size: 12px;
  color: var(--muted, var(--ld-ink-400, #5a6577));
  padding: 6px 2px;
}

.ib-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(260px, 1fr));
  gap: 10px;
}

.ib-card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--bg, var(--ft-surface-subtle, #f7f8fa));
  border: 1px solid var(--border, var(--ft-border, #e5e8ee));
  border-left-width: 3px;
}

.ib-card.sev--critical {
  border-left-color: var(--danger, var(--ft-coral, #dc2626));
}

.ib-card.sev--warn {
  border-left-color: var(--warn, var(--ft-amber, #d97706));
}

.ib-card.sev--info {
  border-left-color: var(--ai, #5b4ce6);
}

.ib-card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.ib-sev-pill {
  flex-shrink: 0;
  font-size: 10.5px;
  font-weight: 700;
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--track, #e9edf2);
  color: var(--text, #0b1221);
}

.ib-card.sev--critical .ib-sev-pill {
  color: var(--danger, #dc2626);
  border: 1px solid var(--danger, #dc2626);
  background: transparent;
}

.ib-card.sev--warn .ib-sev-pill {
  color: var(--warn, #d97706);
  border: 1px solid var(--warn, #d97706);
  background: transparent;
}

.ib-rule-code {
  font-size: 10.5px;
  color: var(--muted, #5a6577);
  border: 1px solid var(--border, #e5e8ee);
  padding: 0 5px;
  border-radius: 4px;
}

.ib-four-stage {
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.ib-stage {
  display: grid;
  grid-template-columns: max-content minmax(0, 1fr);
  gap: 6px;
  font-size: 12px;
  line-height: 1.45;
}

.ib-stage dt {
  color: var(--muted, var(--ld-ink-500, #5a6577));
  font-size: 11px;
  font-weight: 600;
  margin: 0;
}

.ib-stage dd {
  margin: 0;
  color: var(--text, var(--ld-ink-900, #0b1221));
  min-width: 0;
  overflow-wrap: anywhere;
  text-wrap: balance;
}

.ib-stage :deep(.rich-ai-text) {
  word-break: normal;
  text-wrap: balance;
}

.ib-card-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
  padding-top: 6px;
  border-top: 1px solid var(--border, var(--ft-border, #e5e8ee));
  margin-top: auto;
}

.ib-action-btn {
  border: 1px solid var(--border, var(--ft-border, #e5e8ee));
  background: var(--surface, var(--ft-surface, #ffffff));
  color: var(--text, var(--ld-ink-900, #0b1221));
  font-size: 11px;
  font-weight: 500;
  padding: 3px 9px;
  border-radius: 999px;
  cursor: pointer;
  transition: border-color 120ms ease, color 120ms ease;
}

.ib-action-btn:hover {
  border-color: var(--exposure, var(--ft-primary, #1d4ed8));
  color: var(--exposure, var(--ft-primary, #1d4ed8));
}

.ib-action-btn.is-primary {
  border-color: var(--ai, #5b4ce6);
  color: var(--ai, #5b4ce6);
}

.tabular { font-variant-numeric: tabular-nums; }
.mono { font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, monospace; }
</style>
