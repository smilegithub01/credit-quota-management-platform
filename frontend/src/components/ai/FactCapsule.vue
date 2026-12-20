<template>
  <span v-if="!fact" class="ai-fact-fallback">{{ fallbackText }}</span>
  <el-popover
    v-else
    placement="top"
    :width="292"
    trigger="hover"
    :show-after="120"
    popper-class="ai-fact-popover"
  >
    <template #reference>
      <button
        type="button"
        class="ai-fact-capsule tabular"
        :title="`${fact.label}：悬停查看公式、口径与溯源`"
      >
        <span class="ai-fact-val">{{ fact.displayValue || fact.rawValue }}</span>
        <sup v-if="citationLabel" class="ai-fact-ref mono">[{{ citationLabel }}]</sup>
      </button>
    </template>

    <div class="ai-fact-detail">
      <div class="ai-fact-head">
        <b>{{ fact.label || fact.id }}</b>
        <span v-if="fact.unit" class="ai-fact-unit">{{ fact.unit }}</span>
      </div>
      <div class="ai-fact-rows">
        <div class="ai-fact-row">
          <span>精确原值</span>
          <b class="tabular mono">{{ rawValueText }}</b>
        </div>
        <div v-if="fact.formula" class="ai-fact-row">
          <span>口径公式</span>
          <code class="ai-fact-code mono">{{ fact.formula }}</code>
        </div>
        <div v-if="fact.source" class="ai-fact-row">
          <span>数据来源</span>
          <b class="ai-fact-src">{{ fact.source }}</b>
        </div>
        <div v-if="citationLabel" class="ai-fact-row">
          <span>溯源引用</span>
          <b class="ai-fact-ref-badge mono">[{{ citationLabel }}]</b>
        </div>
        <div v-if="snapshotAt" class="ai-fact-row">
          <span>统计时点</span>
          <b class="tabular">{{ formattedTime }}</b>
        </div>
      </div>
      <div v-if="fact.drillPath" class="ai-fact-actions">
        <el-button size="small" type="primary" link @click="navigateDrill">
          查看明细 →
        </el-button>
      </div>
    </div>
  </el-popover>
</template>

<script>
import { computed } from 'vue'
import { useRouter } from 'vue-router'

export default {
  name: 'FactCapsule',
  props: {
    fact: {
      type: Object,
      default: null
    },
    fallbackText: {
      type: String,
      default: '-'
    },
    snapshotAt: {
      type: String,
      default: ''
    }
  },
  emits: ['drill'],
  setup(props, { emit }) {
    const router = useRouter()

    const rawValueText = computed(() => {
      if (!props.fact) return ''
      const raw = props.fact.rawValue
      if (raw === null || raw === undefined) return String(props.fact.displayValue || '-')
      return String(raw)
    })

    const citationLabel = computed(() => {
      if (!props.fact) return ''
      return String(props.fact.citation || props.fact.sourceRef || props.fact.ref || '').trim()
    })

    const formattedTime = computed(() => {
      if (!props.snapshotAt) return ''
      const dt = new Date(props.snapshotAt)
      if (Number.isNaN(dt.getTime())) return String(props.snapshotAt)
      return dt.toLocaleString('zh-CN', {
        month: '2-digit',
        day: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
        second: '2-digit',
        hour12: false
      })
    })

    const navigateDrill = () => {
      const path = props.fact && props.fact.drillPath
      if (!path) return
      emit('drill', path)
      if (router) {
        router.push(path).catch(() => {})
      }
    }

    return {
      rawValueText,
      citationLabel,
      formattedTime,
      navigateDrill
    }
  }
}
</script>

<style scoped>
.ai-fact-capsule {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  vertical-align: baseline;
  padding: 0 6px;
  margin: 0 1px;
  border-radius: 5px;
  border: 1px solid var(--border, var(--ft-primary-border, #e5e8ee));
  background: var(--track, var(--ft-primary-soft, #e9edf2));
  color: var(--exposure, var(--ft-primary-hover, #1d4ed8));
  font-size: 0.94em;
  font-weight: 600;
  line-height: 1.5;
  cursor: pointer;
  transition: border-color 120ms ease, background 120ms ease;
}

.ai-fact-capsule:hover {
  border-color: var(--ai, #5b4ce6);
}

.ai-fact-ref {
  font-size: 0.72em;
  font-weight: 600;
  color: var(--ai, #5b4ce6);
  line-height: 1;
}

.ai-fact-fallback {
  color: var(--text, var(--ld-ink-700, #0b1221));
  font-weight: 500;
}

.ai-fact-detail {
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 12px;
  color: var(--text, var(--ld-ink-700, #0b1221));
}

.ai-fact-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 6px;
  border-bottom: 1px solid var(--border, var(--ft-border, #e5e8ee));
  color: var(--text, var(--ld-ink-900, #0b1221));
}

.ai-fact-unit {
  font-size: 10.5px;
  color: var(--muted, var(--ld-ink-500, #5a6577));
  background: var(--bg, var(--ft-surface-subtle, #f7f8fa));
  border: 1px solid var(--border, var(--ft-border, #e5e8ee));
  border-radius: 999px;
  padding: 1px 6px;
}

.ai-fact-rows {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ai-fact-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  font-size: 11.5px;
}

.ai-fact-row span {
  color: var(--muted, var(--ld-ink-500, #5a6577));
  flex-shrink: 0;
}

.ai-fact-row b {
  color: var(--text, var(--ld-ink-900, #0b1221));
  font-weight: 600;
  text-align: right;
  word-break: break-all;
}

.ai-fact-code {
  font-size: 10.5px;
  background: var(--bg, #f7f8fa);
  border: 1px solid var(--border, #e5e8ee);
  color: var(--text, var(--ld-ink-900, #0b1221));
  padding: 1px 5px;
  border-radius: 4px;
  word-break: break-all;
  text-align: right;
}

.ai-fact-ref-badge {
  color: var(--ai, #5b4ce6);
}

.ai-fact-src {
  font-size: 11px;
  font-weight: 500;
}

.ai-fact-actions {
  display: flex;
  justify-content: flex-end;
  padding-top: 4px;
  border-top: 1px solid var(--border, var(--ft-border, #e5e8ee));
}

.tabular { font-variant-numeric: tabular-nums; }
.mono { font-family: 'JetBrains Mono', ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace; font-size: 11px; }
</style>
