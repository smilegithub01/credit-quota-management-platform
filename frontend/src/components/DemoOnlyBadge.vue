<template>
  <span v-if="mode === 'badge'" class="demo-only-badge" :title="title || text">
    <span class="demo-only-badge__dot" />
    {{ label }}
  </span>
  <div v-else class="demo-only-banner" role="note">
    <span class="demo-only-banner__tag">{{ label }}</span>
    <span class="demo-only-banner__text">{{ text }}</span>
  </div>
</template>

<script>
export default {
  name: 'DemoOnlyBadge',
  props: {
    mode: {
      type: String,
      default: 'badge',
      validator: (v) => ['badge', 'banner'].includes(v)
    },
    label: {
      type: String,
      default: '仅用于演示'
    },
    text: {
      type: String,
      default: '该入口仅用于演示，不写入真实账本，不产生授信。'
    },
    title: {
      type: String,
      default: ''
    }
  }
}
</script>

<style scoped>
.demo-only-badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--warn-text, #92400E);
  background: var(--warn-bg);
  border: 1px solid var(--warn-border);
  white-space: nowrap;
  vertical-align: middle;
}

.demo-only-badge__dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--warn, #d97706);
}

.demo-only-banner {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 14px;
  border-radius: 10px;
  background: var(--warn-bg);
  border: 1px solid var(--warn-border);
  color: var(--text-regular);
  font-size: 12.5px;
  line-height: 1.5;
  margin-bottom: 14px;
}

.demo-only-banner__tag {
  flex: none;
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: 6px;
  font-size: 11px;
  font-weight: 700;
  color: var(--warn-text, #92400E);
  background: var(--surface);
  border: 1px solid var(--warn-border);
  white-space: nowrap;
}

.demo-only-banner__text {
  color: var(--text);
}
</style>
