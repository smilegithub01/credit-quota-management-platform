<template>
  <div class="filter-basis-note" :class="hasBasis ? 'is-synced' : 'is-pending'" role="note" :title="diagnosticTitle">
    <span class="fbn-dot" />
    <span class="fbn-text">{{ displayText }}</span>
  </div>
</template>

<script>
import { computed } from 'vue'
import { filterBasisText } from '@/utils/ledgerView'

export default {
  name: 'FilterBasisNote',
  props: {
    basis: {
      type: Object,
      default: null
    },
    prefix: {
      type: String,
      default: '过滤口径'
    }
  },
  setup(props) {
    const basisText = computed(() => filterBasisText(props.basis))
    const hasBasis = computed(() => Boolean(basisText.value))
    const displayText = computed(() => `${props.prefix}：${basisText.value || '数据缺失'}`)
    const diagnosticTitle = computed(() => props.basis?.formulaVersion ? `口径版本：${props.basis.formulaVersion}` : '')
    return { hasBasis, displayText, diagnosticTitle }
  }
}
</script>

<style scoped>
.filter-basis-note {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px;
  font-variant-numeric: tabular-nums;
  border-radius: 6px;
  font-size: 12px;
  line-height: 1.4;
  border: 1px solid var(--border, #E5E8EE);
  background: var(--surface-sunken, var(--bg, #F7F8FA));
  color: var(--muted, #5A6577);
  max-width: 100%;
  word-break: break-word;
}

.fbn-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  flex-shrink: 0;
  background: var(--muted, #5A6577);
}

.filter-basis-note.is-synced {
  border-color: var(--active-border);
  background: var(--active-bg);
  color: var(--text-regular, var(--text, #0B1221));
}

.filter-basis-note.is-synced .fbn-dot {
  background: var(--accent-fg);
}

.filter-basis-note.is-pending {
  border-style: dashed;
}

.filter-basis-note.is-pending .fbn-dot {
  background: var(--warn, #D97706);
}
</style>
