<template>
  <span v-if="!fact" class="ai-fact-fallback">{{ fallbackText }}</span>
  <el-popover
    v-else
    placement="top"
    :width="276"
    trigger="click"
    popper-class="ai-fact-popover"
  >
    <template #reference>
      <button
        type="button"
        class="ai-fact-capsule tabular"
        :title="`${fact.label}：点击查看计算口径与来源`"
      >
        <span class="ai-fact-val">{{ fact.displayValue || fact.rawValue }}</span>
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
          <code class="ai-fact-code">{{ fact.formula }}</code>
        </div>
        <div v-if="fact.source" class="ai-fact-row">
          <span>数据来源</span>
          <b class="ai-fact-src">{{ fact.source }}</b>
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
  vertical-align: baseline;
  padding: 0 6px;
  margin: 0 1px;
  border-radius: 5px;
  border: 1px solid var(--ft-primary-border);
  background: var(--ft-primary-soft);
  color: var(--ft-primary-hover);
  font-size: 0.94em;
  font-weight: 600;
  line-height: 1.5;
  cursor: pointer;
  transition: background 120ms ease, border-color 120ms ease;
}

.ai-fact-capsule:hover {
  background: var(--ld-brand-100);
  border-color: var(--ld-brand-500);
}

.ai-fact-fallback {
  color: var(--ld-ink-700);
  font-weight: 500;
}

.ai-fact-detail {
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 12px;
  color: var(--ld-ink-700);
}

.ai-fact-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 6px;
  border-bottom: 1px solid var(--ft-border);
  color: var(--ld-ink-900);
}

.ai-fact-unit {
  font-size: 10.5px;
  color: var(--ld-ink-500);
  background: var(--ft-surface-subtle);
  border: 1px solid var(--ft-border);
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
  color: var(--ld-ink-500);
  flex-shrink: 0;
}

.ai-fact-row b {
  color: var(--ld-ink-900);
  font-weight: 600;
  text-align: right;
  word-break: break-all;
}

.ai-fact-code {
  font-size: 10.5px;
  background: #f1f5f9;
  color: var(--ld-ink-900);
  padding: 1px 5px;
  border-radius: 4px;
  word-break: break-all;
  text-align: right;
}

.ai-fact-src {
  font-size: 11px;
  font-weight: 500;
}

.ai-fact-actions {
  display: flex;
  justify-content: flex-end;
  padding-top: 4px;
  border-top: 1px solid var(--ft-border);
}

.tabular { font-variant-numeric: tabular-nums; }
.mono { font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace; font-size: 11px; }
</style>
