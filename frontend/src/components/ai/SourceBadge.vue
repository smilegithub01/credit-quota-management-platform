<template>
  <el-popover
    placement="bottom-start"
    :width="268"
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
      </button>
    </template>

    <div class="ai-src-detail">
      <div class="ai-src-head">
        <b>{{ badgeLabel }}</b>
        <span v-if="meta.ruleVersion" class="ai-src-ver">{{ meta.ruleVersion }}</span>
      </div>
      <div class="ai-src-rows">
        <div class="ai-src-row">
          <span>来源模式</span>
          <b class="mono">{{ modeText }}</b>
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
  llm: '实时模型',
  rule: '确定性规则',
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
    }
  },
  emits: ['retry', 'refresh'],
  setup(props) {
    const hasSourceMeta = computed(() => Boolean(props.sourceMeta && props.sourceMeta.mode))
    const meta = computed(() => props.sourceMeta || {})

    const normalizedMode = computed(() => {
      const m = String(meta.value.mode || '').toLowerCase()
      if (m === 'llm' || m === 'rule' || m === 'cache' || m === 'fallback') {
        return m
      }
      return 'unknown'
    })

    const badgeLabel = computed(() => MODE_LABELS[normalizedMode.value] || '来源未知')
    const modeText = computed(() => (hasSourceMeta.value ? normalizedMode.value : 'unknown'))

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
  border: 1px solid transparent;
  font-size: 11px;
  font-weight: 600;
  line-height: 1.4;
  cursor: pointer;
  white-space: nowrap;
  transition: opacity 140ms ease, box-shadow 140ms ease;
}

.ai-source-badge:hover {
  opacity: 0.92;
  box-shadow: var(--ld-shadow-1);
}

.ai-source-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  flex-shrink: 0;
}

.ai-source-badge.is-llm {
  background: var(--ft-primary-soft);
  color: var(--ft-primary-hover);
  border-color: var(--ft-primary-border);
}
.ai-source-badge.is-llm .ai-source-dot {
  background: var(--ft-primary);
}

.ai-source-badge.is-rule {
  background: #f1f5f9;
  color: var(--ld-ink-700);
  border-color: var(--ld-paper-300);
}
.ai-source-badge.is-rule .ai-source-dot {
  background: var(--ld-ink-500);
}

.ai-source-badge.is-cache {
  background: var(--ft-surface-subtle);
  color: var(--ld-ink-500);
  border-color: var(--ft-border);
}
.ai-source-badge.is-cache .ai-source-dot {
  background: var(--ld-ink-400);
}

.ai-source-badge.is-fallback {
  background: var(--ft-amber-bg);
  color: var(--ft-amber);
  border-color: var(--ft-amber-border);
}
.ai-source-badge.is-fallback .ai-source-dot {
  background: var(--ft-amber);
}

.ai-source-badge.is-unknown {
  background: var(--ft-surface);
  color: var(--ft-amber);
  border-color: var(--ft-amber);
  border-style: dashed;
}
.ai-source-badge.is-unknown .ai-source-dot {
  background: var(--ft-amber);
}

.ai-src-detail {
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 12px;
  color: var(--ld-ink-700);
}

.ai-src-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 6px;
  border-bottom: 1px solid var(--ft-border);
  color: var(--ld-ink-900);
}

.ai-src-ver {
  font-size: 10.5px;
  color: var(--ld-ink-500);
  background: var(--ft-surface-subtle);
  border: 1px solid var(--ft-border);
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
  color: var(--ld-ink-500);
  flex-shrink: 0;
}

.ai-src-row b {
  color: var(--ld-ink-900);
  font-weight: 600;
  text-align: right;
  word-break: break-all;
}

.ai-src-row.is-warn b {
  color: var(--ft-amber);
}

.ai-src-tip {
  font-size: 11px;
  color: var(--ft-amber);
  background: var(--ft-amber-bg);
  border: 1px solid var(--ft-amber-border);
  border-radius: 6px;
  padding: 5px 8px;
  line-height: 1.45;
}

.ai-src-actions {
  display: flex;
  justify-content: flex-end;
  gap: 6px;
  padding-top: 4px;
  border-top: 1px solid var(--ft-border);
}

.tabular { font-variant-numeric: tabular-nums; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace; font-size: 11px; }
</style>
