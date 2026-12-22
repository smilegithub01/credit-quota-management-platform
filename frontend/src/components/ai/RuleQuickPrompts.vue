<template>
  <section class="rule-quick-card" aria-label="业务规则速问">
    <div class="rq-head">
      <span class="rq-title">业务规则速问</span>
      <span class="rq-sub">点击即问 · 只读口径参考</span>
    </div>
    <div class="rq-list">
      <button
        v-for="item in prompts"
        :key="item.id"
        type="button"
        class="rq-chip"
        @click="$emit('select', item.label)"
      >
        <span class="rq-tag">{{ item.shortTag }}</span>
        <span class="rq-text">{{ item.label }}</span>
      </button>
    </div>
  </section>
</template>

<script>
export default {
  name: 'RuleQuickPrompts',
  props: {
    prompts: {
      type: Array,
      default: () => []
    }
  },
  emits: ['select']
}
</script>

<style scoped>
.rule-quick-card {
  margin-top: 4px;
  padding: 10px 12px;
  border-radius: 10px;
  border: 1px solid var(--border);
  background: var(--surface-sunken);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.rq-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.rq-title {
  font-size: 12px;
  font-weight: 600;
  color: var(--text);
}

.rq-sub {
  font-size: 10.5px;
  color: var(--muted);
}

.rq-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.rq-chip {
  width: 100%;
  text-align: left;
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 7px 9px;
  border-radius: 7px;
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text);
  font-size: 12px;
  line-height: 1.35;
  cursor: pointer;
  transition: border-color 140ms ease, background-color 140ms ease, color 140ms ease;
}

.rq-chip:hover {
  border-color: var(--ai-border);
  background: var(--ai-bg);
}

.rq-tag {
  flex-shrink: 0;
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 10px;
  font-weight: 600;
  color: var(--ai);
  background: var(--ai-bg);
  border: 1px solid var(--ai-border);
  white-space: nowrap;
}

.rq-text {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
}
</style>
