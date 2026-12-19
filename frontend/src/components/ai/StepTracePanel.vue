<template>
  <div v-if="steps && steps.length" class="ai-trace-panel" :class="`is-${panelStatus}`">
    <button
      type="button"
      class="ai-trace-summary"
      @click="expanded = !expanded"
      :aria-expanded="String(expanded)"
    >
      <span class="ai-trace-status-dot" aria-hidden="true"></span>
      <span class="ai-trace-summary-text">{{ summaryText }}</span>
      <span v-if="hitSummary" class="ai-trace-hit">{{ hitSummary }}</span>
      <span class="ai-trace-caret" :class="{ 'is-open': expanded }" aria-hidden="true">▾</span>
    </button>

    <div v-show="expanded" class="ai-trace-list">
      <div
        v-for="(item, idx) in steps"
        :key="`${item.step || idx}-${idx}`"
        class="ai-trace-row"
        :class="`step--${item.status || 'done'}`"
      >
        <span class="ai-step-icon" aria-hidden="true">{{ iconFor(item.status) }}</span>
        <span class="ai-step-label">{{ item.label || item.step }}</span>
        <span v-if="item.reason" class="ai-step-reason">{{ item.reason }}</span>
        <span v-if="item.latencyMs !== null && item.latencyMs !== undefined" class="ai-step-ms tabular">
          {{ item.latencyMs }}ms
        </span>
      </div>
    </div>
  </div>
</template>

<script>
import { ref, computed, watch } from 'vue'

export default {
  name: 'StepTracePanel',
  props: {
    steps: {
      type: Array,
      default: () => []
    },
    status: {
      type: String,
      default: 'done'
    },
    totalMs: {
      type: Number,
      default: null
    },
    hitSummary: {
      type: String,
      default: ''
    },
    defaultExpanded: {
      type: Boolean,
      default: false
    }
  },
  setup(props) {
    const expanded = ref(props.status === 'running' || props.defaultExpanded)

    watch(
      () => props.status,
      (next, prev) => {
        if (next === 'running') {
          expanded.value = true
        } else if (prev === 'running' && (next === 'done' || next === 'degraded')) {
          expanded.value = false
        }
      }
    )

    const panelStatus = computed(() => {
      if (props.status === 'running') return 'running'
      if (props.status === 'error' || props.steps.some((s) => s.status === 'error')) return 'error'
      if (props.status === 'degraded' || props.steps.some((s) => s.status === 'degraded')) return 'degraded'
      return 'done'
    })

    const durationLabel = computed(() => {
      if (props.totalMs !== null && props.totalMs !== undefined) {
        return `${(props.totalMs / 1000).toFixed(2)}s`
      }
      const sum = props.steps.reduce((acc, s) => acc + (Number(s.latencyMs) || 0), 0)
      return sum > 0 ? `${(sum / 1000).toFixed(2)}s` : ''
    })

    const summaryText = computed(() => {
      const count = props.steps.length
      if (props.status === 'running') {
        return `正在执行核查（第 ${count} 步）…`
      }
      if (durationLabel.value) {
        return `已完成 ${count} 步核查 · 耗时 ${durationLabel.value}`
      }
      return `已完成 ${count} 步核查`
    })

    const iconFor = (status) => {
      if (status === 'running') return '◌'
      if (status === 'error') return '✕'
      if (status === 'degraded' || status === 'skipped') return '!'
      return '✓'
    }

    return {
      expanded,
      panelStatus,
      summaryText,
      iconFor
    }
  }
}
</script>

<style scoped>
.ai-trace-panel {
  border: 1px solid var(--ft-border);
  border-radius: 8px;
  background: var(--ft-surface-subtle);
  overflow: hidden;
  font-size: 11.5px;
}

.ai-trace-summary {
  width: 100%;
  border: none;
  background: transparent;
  padding: 6px 10px;
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--ld-ink-700);
  font-size: 11.5px;
  font-weight: 500;
  cursor: pointer;
  text-align: left;
}

.ai-trace-summary:hover {
  background: #f1f5f9;
}

.ai-trace-status-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex-shrink: 0;
  background: var(--ft-emerald);
}

.ai-trace-panel.is-running .ai-trace-status-dot {
  background: var(--ft-primary);
}
.ai-trace-panel.is-degraded .ai-trace-status-dot {
  background: var(--ft-amber);
}
.ai-trace-panel.is-error .ai-trace-status-dot {
  background: var(--ft-coral);
}

.ai-trace-summary-text {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-trace-hit {
  color: var(--ld-ink-500);
  font-size: 10.5px;
  white-space: nowrap;
}

.ai-trace-caret {
  color: var(--ld-ink-400);
  font-size: 11px;
  transition: transform 140ms ease;
}

.ai-trace-caret.is-open {
  transform: rotate(180deg);
}

.ai-trace-list {
  border-top: 1px solid var(--ft-border);
  background: var(--ft-surface);
  padding: 6px 10px;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.ai-trace-row {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--ld-ink-700);
  line-height: 1.4;
}

.ai-step-icon {
  width: 14px;
  text-align: center;
  font-weight: 700;
  flex-shrink: 0;
  color: var(--ft-emerald);
}

.ai-trace-row.step--running .ai-step-icon {
  color: var(--ft-primary);
}
.ai-trace-row.step--degraded .ai-step-icon,
.ai-trace-row.step--skipped .ai-step-icon {
  color: var(--ft-amber);
}
.ai-trace-row.step--error .ai-step-icon {
  color: var(--ft-coral);
}

.ai-step-label {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-step-reason {
  font-size: 10.5px;
  color: var(--ft-amber);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  white-space: nowrap;
}

.ai-step-ms {
  font-size: 10.5px;
  color: var(--ld-ink-400);
  white-space: nowrap;
}

.tabular { font-variant-numeric: tabular-nums; }
</style>
