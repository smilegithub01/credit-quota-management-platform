<template>
  <section class="ai-insight-bar" :class="{ 'is-collapsed': collapsed }" aria-label="主动风险洞察">
    <!-- 失败/超时静默降级单行 -->
    <div v-if="loadFailed && !items.length" class="ib-fallback-line">
      <span class="ib-fallback-dot" aria-hidden="true"></span>
      <span>监测摘要暂未刷新</span>
      <button type="button" class="ib-link-btn" @click="fetchInsights(true)">重试</button>
    </div>

    <!-- 正常 / 加载态 -->
    <template v-else>
      <div class="ib-head">
        <div class="ib-head-left">
          <span class="ib-title">智能监测摘要</span>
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
          <el-button size="small" link @click="locateWarning">定位预警</el-button>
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
        <div v-else class="ib-list">
          <div
            v-for="item in visibleItems"
            :key="item.id"
            class="ib-item"
            :class="`sev--${(item.severity || 'INFO').toLowerCase()}`"
          >
            <span class="ib-sev-pill">{{ severityLabel(item.severity) }}</span>
            <div class="ib-item-text">
              <RichAiText
                :content="item.summary"
                :facts="facts"
                :snapshot-at="snapshotAt"
              />
            </div>
            <button
              v-if="item.suggestedPrompt"
              type="button"
              class="ib-ask-chip"
              @click="askPrompt(item.suggestedPrompt)"
            >
              追问
            </button>
          </div>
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

    const visibleItems = computed(() => items.value.slice(0, 3))
    const snapshotAt = computed(() => (sourceMeta.value && sourceMeta.value.snapshotAt) || '')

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
        // 丢弃过期响应（防 filterHash 竞态）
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

    const locateWarning = () => {
      const path = props.customerId
        ? `/risk/warning?customerId=${encodeURIComponent(props.customerId)}`
        : '/risk/warning'
      router.push(path).catch(() => {})
    }

    const askPrompt = (promptText) => {
      openCopilotWithPrompt(promptText)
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
      severityLabel,
      toggleCollapsed,
      fetchInsights,
      locateWarning,
      askPrompt,
      askAi
    }
  }
}
</script>

<style scoped>
.ai-insight-bar {
  margin-bottom: 16px;
  border: 1px solid var(--ft-border);
  border-radius: 12px;
  background: var(--ft-surface);
  box-shadow: var(--ld-shadow-1);
  padding: 10px 14px;
}

.ib-fallback-line {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--ld-ink-500);
}

.ib-fallback-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--ft-amber);
}

.ib-link-btn {
  border: none;
  background: transparent;
  color: var(--ft-primary);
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

.ib-title {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ld-ink-900);
  white-space: nowrap;
}

.ib-collapsed-preview {
  font-size: 12px;
  color: var(--ld-ink-500);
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
  border: 1px solid var(--ft-border);
  background: var(--ft-surface-subtle);
  color: var(--ld-ink-500);
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  cursor: pointer;
}

.ib-toggle-btn:hover {
  color: var(--ld-ink-900);
  border-color: var(--ft-border-strong);
}

.ib-body {
  margin-top: 9px;
  padding-top: 9px;
  border-top: 1px solid #f1f5f9;
}

.ib-loading {
  font-size: 12px;
  color: var(--ld-ink-400);
}

.ib-list {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.ib-item {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 6px 8px;
  border-radius: 8px;
  background: var(--ft-surface-subtle);
  border: 1px solid #f1f5f9;
}

.ib-item.sev--critical {
  background: var(--ft-coral-bg);
  border-color: var(--ft-coral-border);
}
.ib-item.sev--warn {
  background: var(--ft-amber-bg);
  border-color: var(--ft-amber-border);
}

.ib-sev-pill {
  flex-shrink: 0;
  font-size: 10.5px;
  font-weight: 700;
  padding: 1px 6px;
  border-radius: 999px;
  margin-top: 2px;
  background: #e2e8f0;
  color: var(--ld-ink-700);
}

.ib-item.sev--critical .ib-sev-pill {
  background: #fee2e2;
  color: var(--ft-coral);
}
.ib-item.sev--warn .ib-sev-pill {
  background: #fef3c7;
  color: var(--ft-amber);
}

.ib-item-text {
  flex: 1;
  min-width: 0;
}

.ib-ask-chip {
  flex-shrink: 0;
  border: 1px solid var(--ft-primary-border);
  background: var(--ft-surface);
  color: var(--ft-primary);
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  cursor: pointer;
}

.ib-ask-chip:hover {
  background: var(--ft-primary-soft);
}
</style>
