<template>
  <el-popover
    placement="bottom-start"
    :width="276"
    trigger="click"
    popper-class="ai-source-popover"
  >
    <template #reference>
      <button
        type="button"
        class="ai-source-badge"
        :class="`is-${normalizedMode}`"
        :aria-label="`来源：${badgeLabel}，点击查看详情`"
      >
        <span class="ai-source-dot" aria-hidden="true"></span>
        <span>{{ badgeLabel }}</span>
        <span v-if="citationText" class="ai-source-ref mono">[{{ citationText }}]</span>
      </button>
    </template>

    <div class="ai-src-detail">
      <div class="ai-src-head">
        <b>{{ badgeLabel }}</b>
        <span v-if="meta.ruleVersion" class="ai-src-ver mono">{{ meta.ruleVersion }}</span>
      </div>
      <div class="ai-src-rows">
        <div class="ai-src-row">
          <span>来源模式</span>
          <b class="mono">{{ modeText }}</b>
        </div>
        <div v-if="citationText" class="ai-src-row">
          <span>引用出处</span>
          <b class="ai-src-ref mono">[{{ citationText }}]</b>
        </div>
        <div v-if="meta.provider" class="ai-src-row">
          <span>提供方</span>
          <b>{{ meta.provider }}</b>
        </div>
        <div v-if="meta.model" class="ai-src-row">
          <span>模型</span>
          <b class="mono">{{ meta.model }}</b>
        </div>
        <div v-if="meta.snapshotAt" class="ai-src-row">
          <span>快照时点</span>
          <b class="tabular">{{ formattedTime }}</b>
        </div>
        <div v-if="meta.latencyMs !== null && meta.latencyMs !== undefined" class="ai-src-row">
          <span>耗时</span>
          <b class="tabular">{{ meta.latencyMs }} ms</b>
        </div>
        <div v-if="meta.degradeReason" class="ai-src-row is-warn">
          <span>降级原因</span>
          <b class="mono">{{ meta.degradeReason }}</b>
        </div>
        <div v-if="!hasSourceMeta" class="ai-src-tip">
          未收到后端 sourceMeta 元数据，按保守口径标记为来源未知。
        </div>
      </div>
      <div v-if="showRetry || showRefresh" class="ai-src-actions">
        <el-button
          v-if="showRetry"
          size="small"
          type="warning"
          plain
          @click="$emit('retry')"
        >
          重试实时解读
        </el-button>
        <el-button
          v-if="showRefresh"
          size="small"
          plain
          @click="$emit('refresh')"
        >
          强制刷新
        </el-button>
      </div>
    </div>
  </el-popover>
</template>

<script>
import { computed } from 'vue'

const MODE_LABELS = {
  llm: 'AI 解读',
  rule: '规则模板',
  policy: '实时策略库',
  cache: '缓存结果',
  fallback: '降级兜底',
  unknown: '来源未知'
}

export default {
  name: 'SourceBadge',
  props: {
    sourceMeta: {
      type: Object,
      default: null
    },
    citation: {
      type: String,
      default: ''
    }
  },
  emits: ['retry', 'refresh'],
  setup(props) {
    const hasSourceMeta = computed(() => Boolean(props.sourceMeta && props.sourceMeta.mode))
    const meta = computed(() => props.sourceMeta || {})

    const normalizedMode = computed(() => {
      const m = String(meta.value.mode || '').toLowerCase()
      if (m === 'llm' || m === 'rule' || m === 'policy' || m === 'cache' || m === 'fallback') {
        return m
      }
      return 'unknown'
    })

    const badgeLabel = computed(() => MODE_LABELS[normalizedMode.value] || '来源未知')
    const modeText = computed(() => (hasSourceMeta.value ? normalizedMode.value : 'unknown'))
    const citationText = computed(() => String(props.citation || meta.value.citation || meta.value.sourceRef || '').trim())

    const showRetry = computed(() => normalizedMode.value === 'fallback' || normalizedMode.value === 'unknown')
    const showRefresh = computed(() => normalizedMode.value === 'cache')

    const formattedTime = computed(() => {
      const raw = meta.value.snapshotAt
      if (!raw) return '-'
      const dt = new Date(raw)
      if (Number.isNaN(dt.getTime())) return String(raw)
      return dt.toLocaleString('zh-CN', {
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        second: '2-digit',
        hour12: false
      })
    })

    return {
      hasSourceMeta,
      meta,
      normalizedMode,
      badgeLabel,
      modeText,
      citationText,
      showRetry,
      showRefresh,
      formattedTime
    }
  }
}
</script>

<style scoped>
.ai-source-badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid var(--border, #e5e8ee);
  background: var(--surface, #ffffff);
  color: var(--muted, #5a6577);
  font-size: 11px;
  font-weight: 600;
  line-height: 1.4;
  cursor: pointer;
  white-space: nowrap;
  transition: opacity 140ms ease, border-color 140ms ease;
}

.ai-source-badge:hover {
  opacity: 0.92;
  border-color: var(--ai, #5b4ce6);
}

.ai-source-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  flex-shrink: 0;
  background: var(--muted, #5a6577);
}

.ai-source-ref {
  font-size: 10px;
  color: var(--ai, #5b4ce6);
}

.ai-source-badge.is-llm {
  color: var(--ai, #5b4ce6);
  border-color: var(--ai, #5b4ce6);
  background: var(--surface, #ffffff);
}
.ai-source-badge.is-llm .ai-source-dot {
  background: var(--ai, #5b4ce6);
}

.ai-source-badge.is-rule {
  background: var(--track, #e9edf2);
  color: var(--text, var(--ld-ink-700, #0b1221));
  border-color: var(--border, var(--ld-paper-300, #e5e8ee));
}
.ai-source-badge.is-rule .ai-source-dot {
  background: var(--mitigation, #0f766e);
}

.ai-source-badge.is-policy {
  background: var(--mitigation-bg, var(--track, #e9edf2));
  color: var(--mitigation, var(--text, #0b1221));
  border-color: var(--mitigation, var(--border, #e5e8ee));
}
.ai-source-badge.is-policy .ai-source-dot {
  background: var(--mitigation, #0f766e);
}

.ai-source-badge.is-cache {
  background: var(--bg, var(--ft-surface-subtle, #f7f8fa));
  color: var(--muted, var(--ld-ink-500, #5a6577));
  border-color: var(--border, var(--ft-border, #e5e8ee));
}
.ai-source-badge.is-cache .ai-source-dot {
  background: var(--muted, #5a6577);
}

.ai-source-badge.is-fallback {
  background: var(--bg, #f7f8fa);
  color: var(--warn, var(--ft-amber, #d97706));
  border-color: var(--warn, var(--ft-amber-border, #d97706));
}
.ai-source-badge.is-fallback .ai-source-dot {
  background: var(--warn, var(--ft-amber, #d97706));
}

.ai-source-badge.is-unknown {
  background: var(--surface, var(--ft-surface, #ffffff));
  color: var(--warn, var(--ft-amber, #d97706));
  border-color: var(--warn, var(--ft-amber, #d97706));
  border-style: dashed;
}
.ai-source-badge.is-unknown .ai-source-dot {
  background: var(--warn, var(--ft-amber, #d97706));
}

.ai-src-detail {
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 12px;
  color: var(--text, var(--ld-ink-700, #0b1221));
}

.ai-src-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 6px;
  border-bottom: 1px solid var(--border, var(--ft-border, #e5e8ee));
  color: var(--text, var(--ld-ink-900, #0b1221));
}

.ai-src-ver {
  font-size: 10.5px;
  color: var(--muted, var(--ld-ink-500, #5a6577));
  background: var(--bg, var(--ft-surface-subtle, #f7f8fa));
  border: 1px solid var(--border, var(--ft-border, #e5e8ee));
  padding: 1px 6px;
  border-radius: 999px;
}

.ai-src-rows {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.ai-src-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  font-size: 11.5px;
}

.ai-src-row span {
  color: var(--muted, var(--ld-ink-500, #5a6577));
  flex-shrink: 0;
}

.ai-src-row b {
  color: var(--text, var(--ld-ink-900, #0b1221));
  font-weight: 600;
  text-align: right;
  word-break: break-all;
}

.ai-src-ref {
  color: var(--ai, #5b4ce6);
}

.ai-src-row.is-warn b {
  color: var(--warn, var(--ft-amber, #d97706));
}

.ai-src-tip {
  font-size: 11px;
  color: var(--warn, var(--ft-amber, #d97706));
  background: var(--bg, #f7f8fa);
  border: 1px solid var(--warn, var(--ft-amber-border, #d97706));
  border-radius: 6px;
  padding: 5px 8px;
  line-height: 1.45;
}

.ai-src-actions {
  display: flex;
  justify-content: flex-end;
  gap: 6px;
  padding-top: 4px;
  border-top: 1px solid var(--border, var(--ft-border, #e5e8ee));
}

.tabular { font-variant-numeric: tabular-nums; }
.mono { font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace; font-size: 11px; }
</style>
