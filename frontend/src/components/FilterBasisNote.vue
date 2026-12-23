<template>
  <div class="filter-basis-note" :class="hasBasis ? 'is-synced' : 'is-pending'" role="note">
    <span class="fbn-dot" />
    <span class="fbn-text">{{ displayText }}</span>
  </div>
</template>

<script>
import { computed } from 'vue'

export default {
  name: 'FilterBasisNote',
  props: {
    basis: {
      type: [Object, String],
      default: null
    },
    prefix: {
      type: String,
      default: '过滤口径'
    }
  },
  setup(props) {
    const hasBasis = computed(() => {
      if (!props.basis) return false
      if (typeof props.basis === 'string') return props.basis.trim().length > 0
      if (typeof props.basis === 'object') return Object.keys(props.basis).length > 0
      return false
    })

    const displayText = computed(() => {
      if (!hasBasis.value) {
        return `${props.prefix}：过滤口径待后端同步`
      }
      if (typeof props.basis === 'string') {
        return `${props.prefix}：${props.basis.trim()}`
      }
      const b = props.basis
      const parts = []
      if (b.rule || b.description || b.label) {
        parts.push(String(b.rule || b.description || b.label))
      }
      const hasCount = (v) => v !== null && v !== undefined && v !== '' && Number.isFinite(Number(v))
      if (hasCount(b.includedCount)) {
        parts.push(`纳入 ${Number(b.includedCount)} 行`)
      }
      if (hasCount(b.excludedCount)) {
        const reasons = []
        if (hasCount(b.inactiveExcluded ?? b.disabledExcluded)) {
          reasons.push(`停用 ${Number(b.inactiveExcluded ?? b.disabledExcluded)}`)
        }
        if (hasCount(b.expiredExcluded)) {
          reasons.push(`过期 ${Number(b.expiredExcluded)}`)
        }
        if (hasCount(b.childDedupExcluded ?? b.duplicateExcluded)) {
          reasons.push(`子项去重 ${Number(b.childDedupExcluded ?? b.duplicateExcluded)}`)
        }
        if (hasCount(b.otherExcluded) && Number(b.otherExcluded) > 0) {
          reasons.push(`其他 ${Number(b.otherExcluded)}`)
        }
        parts.push(
          reasons.length > 0
            ? `排除 ${Number(b.excludedCount)} 行（${reasons.join(' / ')}）`
            : `排除 ${Number(b.excludedCount)} 行`
        )
      }
      return parts.length > 0
        ? `${props.prefix}：${parts.join('；')}`
        : `${props.prefix}：过滤口径待后端同步`
    })

    return { hasBasis, displayText }
  }
}
</script>

<style scoped>
.filter-basis-note {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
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
  border-color: rgba(15, 118, 110, 0.25);
  background: rgba(15, 118, 110, 0.06);
  color: var(--text-regular, var(--text, #0B1221));
}

.filter-basis-note.is-synced .fbn-dot {
  background: var(--mitigation-solid, #0F766E);
}

.filter-basis-note.is-pending {
  border-style: dashed;
}

.filter-basis-note.is-pending .fbn-dot {
  background: var(--warn, #D97706);
}
</style>
