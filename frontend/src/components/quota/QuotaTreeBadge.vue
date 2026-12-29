<template>
  <span class="qtb" :class="`qtb--${tone}`">{{ text }}</span>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  kind: { type: String, default: 'level' }, // level | allocation | status
  label: { type: String, default: '' },
  allocation: { type: String, default: '' },
  status: { type: String, default: '' }
})

const tone = computed(() => {
  if (props.kind === 'level') return 'level'
  if (props.kind === 'allocation') return 'allocation'
  if (props.kind === 'status') {
    return { ACTIVE: 'active', FROZEN: 'frozen', INACTIVE: 'inactive', EXPIRED: 'inactive' }[props.status] || 'neutral'
  }
  return 'neutral'
})

const text = computed(() => {
  if (props.kind === 'level') {
    return ({ GROUP: '集团', CUSTOMER: '客户', PRODUCT: '产品' })[props.label] || props.label || '-'
  }
  if (props.kind === 'allocation') {
    return props.allocation === 'PRE_ALLOCATED' ? '预分配' : '共享上限'
  }
  return props.status || '-'
})
</script>

<style scoped>
.qtb {
  display: inline-flex;
  align-items: center;
  height: 20px;
  padding: 0 7px;
  border-radius: 999px;
  border: 1px solid transparent;
  font-size: 12px;
  font-weight: 600;
  line-height: 1;
  white-space: nowrap;
  flex: none;
  font-variant-numeric: tabular-nums;
}

.qtb--level {
  background: var(--ai-bg);
  color: var(--ai);
  border-color: var(--ai-border);
}

.qtb--allocation {
  background: var(--surface-sunken);
  color: var(--text-regular);
  border-color: var(--border-strong);
  font-weight: 500;
}

.qtb--active {
  background: var(--success-subtle);
  color: var(--success-fg);
  border-color: var(--status-ok-ring);
}

.qtb--frozen {
  background: var(--attention-subtle);
  color: var(--attention-fg);
  border-color: var(--warn-border);
}

.qtb--inactive {
  background: var(--danger-bg);
  color: var(--danger);
  border-color: var(--danger-border);
}

.qtb--neutral {
  background: var(--surface-sunken);
  color: var(--text-subtle);
  border-color: var(--border);
}
</style>
