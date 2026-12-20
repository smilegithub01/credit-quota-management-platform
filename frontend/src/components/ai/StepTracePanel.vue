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
      <span v-if="hitSummary" class="ai-trace-hit mono">{{ hitSummary }}</span>
      <span v-if="totalDurationPill" class="ai-trace-total-ms tabular">{{ totalDurationPill }}</span>
      <span class="ai-trace-caret" :class="{ 'is-open': expanded }" aria-hidden="true">▾</span>
    </button>

    <div v-show="expanded" class="ai-trace-list">
      <div
        v-for="(item, idx) in steps"
        :key="`${item.step || idx}-${idx}`"
        class="ai-trace-row"
        :class="`step--${item.status || 'done'}`"
      >
        <span class="ai-step-idx tabular">{{ idx + 1 }}</span>
        <span class="ai-step-icon" aria-hidden="true">{{ iconFor(item.status) }}</span>
        <span class="ai-step-label">{{ item.label || item.step }}</span>
        <span v-if="ruleCodeFor(item)" class="ai-step-rule-chip mono">{{ ruleCodeFor(item) }}</span>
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

    const totalMsValue = computed(() => {
      if (props.totalMs !== null && props.totalMs !== undefined) {
        return Number(props.totalMs)
      }
      const sum = props.steps.reduce((acc, s) => acc + (Number(s.latencyMs) || 0), 0)
      return sum > 0 ? sum : null
    })

    const totalDurationPill = computed(() => {
      if (totalMsValue.value === null) return ''
      return totalMsValue.value >= 1000
        ? `${(totalMsValue.value / 1000).toFixed(2)}s`
        : `${totalMsValue.value}ms`
    })

    const summaryText = computed(() => {
      const count = props.steps.length
      if (props.status === 'running') {
        return `正在执行推理核查（第 ${count} 步）…`
      }
      return `已完成 ${count} 步推理核查`
    })

    const iconFor = (status) => {
      if (status === 'running') return '◌'
      if (status === 'error') return '✕'
      if (status === 'degraded' || status === 'skipped') return '!'
      return '✓'
    }

    const ruleCodeFor = (item) => item && (item.ruleCode || item.code || item.reason || '')

    return {
      expanded,
      panelStatus,
      summaryText,
      totalDurationPill,
      iconFor,
      ruleCodeFor
    }
  }
}
</script>

<style scoped>
.ai-trace-panel {
  border: 1px solid var(--border, var(--ft-border, #e5e8ee));
  border-radius: 10px;
  background: var(--bg, var(--ft-surface-subtle, #f7f8fa));
  overflow: hidden;
  font-size: 11.5px;
  color: var(--text, var(--ld-ink-900, #0b1221));
}

.ai-trace-summary {
  width: 100%;
  border: none;
  background: transparent;
  padding: 7px 10px;
  display: flex;
  align-items: center;
  gap: 7px;
  color: var(--text, var(--ld-ink-700, #0b1221));
  font-size: 11.5px;
  font-weight: 500;
  cursor: pointer;
  text-align: left;
  transition: background 120ms ease;
}

.ai-trace-summary:hover {
  background: var(--track, #e9edf2);
}

.ai-trace-status-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex-shrink: 0;
  background: var(--mitigation, var(--ft-emerald, #0f766e));
}

.ai-trace-panel.is-running .ai-trace-status-dot {
  background: var(--ai, #5b4ce6);
}
.ai-trace-panel.is-degraded .ai-trace-status-dot {
  background: var(--warn, var(--ft-amber, #d97706));
}
.ai-trace-panel.is-error .ai-trace-status-dot {
  background: var(--danger, var(--ft-coral, #dc2626));
}

.ai-trace-summary-text {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-trace-hit {
  color: var(--muted, var(--ld-ink-500, #5a6577));
  font-size: 10.5px;
  white-space: nowrap;
}

.ai-trace-total-ms {
  font-size: 10.5px;
  font-weight: 600;
  color: var(--muted, #5a6577);
  background: var(--surface, #ffffff);
  border: 1px solid var(--border, #e5e8ee);
  border-radius: 999px;
  padding: 0 7px;
  line-height: 1.5;
  white-space: nowrap;
}

.ai-trace-caret {
  color: var(--muted, var(--ld-ink-400, #5a6577));
  font-size: 11px;
  transition: transform 140ms ease;
}

.ai-trace-caret.is-open {
  transform: rotate(180deg);
}

.ai-trace-list {
  border-top: 1px solid var(--border, var(--ft-border, #e5e8ee));
  background: var(--surface, var(--ft-surface, #ffffff));
  padding: 7px 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ai-trace-row {
  display: flex;
  align-items: center;
  gap: 7px;
  color: var(--text, var(--ld-ink-700, #0b1221));
  line-height: 1.4;
}

.ai-step-idx {
  width: 16px;
  height: 16px;
  border-radius: 4px;
  background: var(--track, #e9edf2);
  color: var(--muted, #5a6577);
  font-size: 10px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.ai-step-icon {
  width: 14px;
  text-align: center;
  font-weight: 700;
  flex-shrink: 0;
  color: var(--mitigation, var(--ft-emerald, #0f766e));
}

.ai-trace-row.step--running .ai-step-icon {
  color: var(--ai, #5b4ce6);
}
.ai-trace-row.step--degraded .ai-step-icon,
.ai-trace-row.step--skipped .ai-step-icon {
  color: var(--warn, var(--ft-amber, #d97706));
}
.ai-trace-row.step--error .ai-step-icon {
  color: var(--danger, var(--ft-coral, #dc2626));
}

.ai-step-label {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-step-rule-chip {
  font-size: 10px;
  font-weight: 600;
  color: var(--ai, #5b4ce6);
  background: transparent;
  border: 1px solid var(--border, #e5e8ee);
  padding: 0 6px;
  border-radius: 4px;
  white-space: nowrap;
}

.ai-trace-row.step--error .ai-step-rule-chip {
  color: var(--danger, #dc2626);
  border-color: var(--danger, #dc2626);
}

.ai-trace-row.step--degraded .ai-step-rule-chip {
  color: var(--warn, #d97706);
  border-color: var(--warn, #d97706);
}

.ai-step-ms {
  font-size: 10px;
  font-weight: 600;
  color: var(--muted, var(--ld-ink-400, #5a6577));
  background: var(--bg, #f7f8fa);
  border: 1px solid var(--border, #e5e8ee);
  border-radius: 999px;
  padding: 0 6px;
  line-height: 1.5;
  white-space: nowrap;
}

.tabular { font-variant-numeric: tabular-nums; }
.mono { font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace; }
</style>
