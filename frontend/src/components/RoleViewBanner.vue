<template>
  <section
    class="role-banner"
    :class="`is-${roleConfig.accent}`"
    role="region"
    :aria-label="`当前岗位视角：${roleConfig.label}`"
  >
    <div class="role-banner__main">
      <div class="role-banner__title-row">
        <span class="role-banner__pill">
          <span class="role-banner__dot"></span>
          {{ roleConfig.label }}
        </span>
        <span class="role-banner__mode">{{ roleConfig.modeTag }}</span>
        <span class="role-banner__cap">{{ roleConfig.capabilityLabel }}</span>
        <span v-if="statusPillText" class="role-banner__status">{{ statusPillText }}</span>
        <span class="role-banner__hint">仅切换视图焦点，不改变实际权限</span>
      </div>
      <p v-if="!compact" class="role-banner__desc">{{ roleConfig.description }}</p>
      <div v-if="!compact" class="role-banner__metrics">
        <span class="role-banner__metrics-label">重点关注：</span>
        <span
          v-for="metric in roleConfig.focusMetrics"
          :key="metric"
          class="role-banner__metric-tag"
        >
          {{ metric }}
        </span>
      </div>
    </div>

    <div class="role-banner__actions">
      <button
        v-for="action in quickActions"
        :key="action.path"
        type="button"
        class="role-banner__btn"
        :class="{ 'is-primary': action.primary, 'is-current': currentPath === action.path }"
        @click="$router.push(action.path)"
      >
        {{ action.label }}
      </button>
      <button
        type="button"
        class="role-banner__toggle"
        :title="compact ? '展开岗位说明' : '收起岗位说明'"
        @click="compact = !compact"
      >
        {{ compact ? '展开' : '收起' }}
      </button>
    </div>
  </section>
</template>

<script>
import { ref, computed } from 'vue'
import { useRoute } from 'vue-router'
import { currentRoleConfig, currentQuickActions } from '@/utils/roleView'
import { isLedgerScope } from '@/utils/navScope'

export default {
  name: 'RoleViewBanner',
  props: {
    pendingApprovals: { type: Number, default: 0 },
    unhandledWarnings: { type: Number, default: 0 }
  },
  setup(props) {
    const route = useRoute()
    const compact = ref(false)
    const currentPath = computed(() => route.path)

    const statusPillText = computed(() => {
      const key = currentRoleConfig.value.key
      if (key === 'approver') {
        return `待我审批 ${props.pendingApprovals} 件`
      }
      if (key === 'risk' && !isLedgerScope) {
        return `未处理预警 ${props.unhandledWarnings} 件`
      }
      return ''
    })

    return {
      compact,
      currentPath,
      roleConfig: currentRoleConfig,
      quickActions: currentQuickActions,
      statusPillText
    }
  }
}
</script>

<style scoped>
.role-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 16px;
  margin-bottom: 16px;
  border-radius: 10px;
  background: var(--ft-surface, #ffffff);
  border: 1px solid var(--ft-border, #e2e8f0);
  border-left: 3px solid var(--ft-primary, #2563eb);
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03);
}

.role-banner.is-amber {
  border-left-color: #d97706;
}

.role-banner.is-red {
  border-left-color: #dc2626;
}

.role-banner.is-slate {
  border-left-color: #475569;
}

.role-banner__main {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.role-banner__title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.role-banner__pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  font-weight: 700;
  color: var(--ld-ink-900, #0f172a);
}

.role-banner__dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--ft-primary, #2563eb);
}

.is-amber .role-banner__dot {
  background: #d97706;
}

.is-red .role-banner__dot {
  background: #dc2626;
}

.is-slate .role-banner__dot {
  background: #475569;
}

.role-banner__mode {
  font-size: 11px;
  font-weight: 600;
  padding: 1px 7px;
  border-radius: 999px;
  background: #eff6ff;
  color: #1d4ed8;
  border: 1px solid #bfdbfe;
}

.is-amber .role-banner__mode {
  background: #fffbeb;
  color: #b45309;
  border-color: #fde68a;
}

.is-red .role-banner__mode {
  background: #fef2f2;
  color: #b91c1c;
  border-color: #fecaca;
}

.is-slate .role-banner__mode {
  background: #f1f5f9;
  color: #334155;
  border-color: #cbd5e1;
}

.role-banner__status {
  font-size: 11px;
  font-weight: 600;
  padding: 1px 7px;
  border-radius: 999px;
  background: #fef3c7;
  color: #92400e;
  font-variant-numeric: tabular-nums;
}

.is-red .role-banner__status {
  background: #fee2e2;
  color: #991b1b;
}

.role-banner__cap {
  font-size: 11px;
  font-weight: 600;
  padding: 1px 7px;
  border-radius: 4px;
  background: var(--ft-surface-subtle, #f8fafc);
  color: var(--ld-ink-700, #334155);
  border: 1px solid var(--ft-border, #cbd5e1);
}

.role-banner__hint {
  font-size: 11px;
  color: var(--ld-ink-400, #94a3b8);
}

.role-banner__desc {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.45;
  color: var(--ld-ink-500, #64748b);
}

.role-banner__metrics {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 2px;
}

.role-banner__metrics-label {
  font-size: 11px;
  color: var(--ld-ink-400, #94a3b8);
}

.role-banner__metric-tag {
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--ft-surface-subtle, #f8fafc);
  border: 1px solid var(--ft-border, #e2e8f0);
  color: var(--ld-ink-700, #334155);
}

.role-banner__actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  flex-shrink: 0;
}

.role-banner__btn {
  height: 30px;
  padding: 0 11px;
  border-radius: 6px;
  border: 1px solid var(--ft-border, #cbd5e1);
  background: var(--ft-surface, #ffffff);
  color: var(--ld-ink-700, #334155);
  font-size: 12px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  transition: all 140ms ease;
}

.role-banner__btn:hover {
  border-color: var(--ft-primary, #2563eb);
  color: var(--ft-primary, #2563eb);
}

.role-banner__btn.is-primary {
  background: var(--ft-primary, #2563eb);
  border-color: var(--ft-primary, #2563eb);
  color: #ffffff;
}

.role-banner__btn.is-primary:hover {
  opacity: 0.92;
  color: #ffffff;
}

.role-banner__btn.is-current {
  box-shadow: 0 0 0 2px rgba(37, 99, 235, 0.2);
}

.role-banner__toggle {
  border: none;
  background: transparent;
  color: var(--ld-ink-400, #94a3b8);
  font-size: 11.5px;
  cursor: pointer;
  padding: 4px 6px;
}

.role-banner__toggle:hover {
  color: var(--ld-ink-700, #334155);
}

@media (max-width: 767px) {
  .role-banner {
    flex-direction: column;
    align-items: flex-start;
    gap: 10px;
    padding: 12px;
  }
}
</style>
