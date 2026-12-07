<template>
  <div class="stat-cards">
    <div
      v-for="item in items"
      :key="item.label"
      class="stat-card"
      :class="'tone-' + (item.tone || 'brand')"
    >
      <span class="stat-card__icon">
        <el-icon><component :is="item.icon || 'DataLine'" /></el-icon>
      </span>
      <div class="stat-card__body">
        <span class="stat-card__label">{{ item.label }}</span>
        <span class="stat-card__value">
          {{ item.value }}
          <small v-if="item.unit">{{ item.unit }}</small>
        </span>
        <span v-if="item.hint" class="stat-card__hint">{{ item.hint }}</span>
      </div>
    </div>
  </div>
</template>

<script>
export default {
  name: 'StatCards',
  props: {
    items: {
      type: Array,
      default: () => []
    }
  }
}
</script>

<style lang="scss" scoped>
.stat-cards {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.stat-card {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 16px 18px;
  background: var(--ld-paper-0);
  border: 1px solid var(--ld-paper-200);
  border-radius: var(--ld-radius-md);
  box-shadow: var(--ld-shadow-1);
  position: relative;
  overflow: hidden;
  &::after {
    content: '';
    position: absolute;
    left: 0;
    top: 0;
    bottom: 0;
    width: 3px;
    background: var(--stat-accent, var(--ld-brand-700));
  }
  &__icon {
    flex: none;
    width: 36px;
    height: 36px;
    border-radius: 8px;
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: 18px;
    color: var(--stat-accent, var(--ld-brand-700));
    background: var(--stat-tint, var(--ld-brand-50));
  }
  &__body {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.25;
  }
  &__label {
    font-size: 12px;
    color: var(--ld-ink-500);
    letter-spacing: 0.02em;
  }
  &__value {
    margin-top: 4px;
    font-size: 22px;
    font-weight: 650;
    color: var(--ld-ink-900);
    font-variant-numeric: tabular-nums;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    small {
      margin-left: 3px;
      font-size: 12px;
      font-weight: 500;
      color: var(--ld-ink-500);
    }
  }
  &__hint {
    margin-top: 4px;
    font-size: 11px;
    color: var(--ld-ink-400);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  &.tone-success { --stat-accent: #1f7a4d; --stat-tint: #eaf5ef; }
  &.tone-warning { --stat-accent: #a86413; --stat-tint: #fbf3e9; }
  &.tone-danger  { --stat-accent: #b3261e; --stat-tint: #fbecea; }
  &.tone-info    { --stat-accent: #3d8a9c; --stat-tint: #e9f3f6; }
}

@media (max-width: 767px) {
  .stat-cards { grid-template-columns: repeat(2, 1fr); gap: 10px; }
  .stat-card { padding: 12px; gap: 10px; }
  .stat-card__value { font-size: 18px; }
}
</style>
