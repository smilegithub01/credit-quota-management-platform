<template>
  <div
    class="quota-composite-bar"
    :class="{
      'is-compact': compact,
      'is-overlimit': isEffectiveOverLimit
    }"
  >
    <div class="qcb-header">
      <div class="qcb-title">
        <span class="qcb-rate tabular-nums">{{ displayRate }}</span>
        <span v-if="ghostVal > 0" class="qcb-ghost-rate tabular-nums" :class="{ 'is-danger': isGhostOverLimit }">
          → {{ projectedRate }}
        </span>
        <span class="qcb-badge" :class="`qcb-badge--${waterlineLevel}`">
          {{ waterlineLabel }}
        </span>
      </div>
      <div v-if="!compact" class="qcb-summary tabular-nums">
        <span>限额 {{ formatCompact(nominalAmount) }}</span>
      </div>
      <div v-else-if="mitigantAmount > 0" class="qcb-mini-mitigant tabular-nums">
        缓释 {{ formatCompact(mitigantAmount) }}
      </div>
    </div>

    <div
      class="qcb-track"
      role="progressbar"
      :aria-valuenow="Math.min(100, Math.round(projectedExposurePct))"
      aria-valuemin="0"
      aria-valuemax="100"
      :aria-label="tooltipSummary"
      :title="tooltipSummary"
    >
      <!-- 敞口占用段（超占态全红高亮） -->
      <div
        v-if="exposureBarWidth > 0"
        class="qcb-seg"
        :class="exposureSegClass"
        :style="{ width: exposureBarWidth + '%' }"
      />
      <!-- 幽灵增量预演段（拟投放斜纹半透明段，触红线/超限时转 danger 红） -->
      <div
        v-if="ghostBarWidth > 0"
        class="qcb-seg qcb-seg--ghost"
        :class="{ 'qcb-seg--ghost-danger': isGhostOverLimit }"
        :style="{ width: ghostBarWidth + '%' }"
      />
      <!-- 低风险缓释抵扣段 -->
      <div
        v-if="mitigantBarWidth > 0"
        class="qcb-seg qcb-seg--mitigant"
        :style="{ width: mitigantBarWidth + '%' }"
      />

      <!-- 60% 关注线 / 80% 预警线刻度 -->
      <span class="qcb-tick qcb-tick--watch" style="left: 60%" title="60% 关注线" />
      <span class="qcb-tick qcb-tick--alert" style="left: 80%" title="80% 预警线" />
    </div>

    <div v-if="showLegend" class="qcb-legend tabular-nums">
      <span class="qcb-legend-item">
        <i class="qcb-dot qcb-dot--exposure" :class="`is-${waterlineLevel}`" />
        敞口 {{ formatCompact(exposureAmount) }}
      </span>
      <span v-if="ghostVal > 0" class="qcb-legend-item" :class="{ 'qcb-legend-item--danger': isGhostOverLimit }">
        <i class="qcb-dot qcb-dot--ghost" :class="{ 'is-danger': isGhostOverLimit }" />
        拟投放 {{ formatCompact(ghostVal) }}
      </span>
      <span class="qcb-legend-item">
        <i class="qcb-dot qcb-dot--mitigant" />
        缓释 {{ formatCompact(mitigantAmount) }}
      </span>
      <span class="qcb-legend-item">
        <i class="qcb-dot qcb-dot--track" />
        可用 {{ formatCompact(effectiveAvailable) }}
      </span>
      <span v-if="frozenAmount > 0" class="qcb-legend-item qcb-legend-item--muted">
        冻结 {{ formatCompact(frozenAmount) }}
      </span>
    </div>
  </div>
</template>

<script>
import { computed } from 'vue'
import { WATERLINE_THRESHOLDS, formatCompactRmb } from '@/utils/quotaCalc'

function toSafeNumber(value, fallback = 0) {
  if (value === null || value === undefined || value === '') return fallback
  const num = Number(value)
  return Number.isFinite(num) ? num : fallback
}

export default {
  name: 'QuotaCompositeBar',
  props: {
    // 向后兼容现有字段：totalQuota / usedQuota / availableQuota / frozenQuota
    totalQuota: { type: [Number, String], default: 0 },
    usedQuota: { type: [Number, String], default: 0 },
    availableQuota: { type: [Number, String], default: null },
    frozenQuota: { type: [Number, String], default: 0 },
    // 新四元列扩展字段（缺失时平滑按 mitigantDeducted = 0 渲染）
    nominalLimit: { type: [Number, String], default: null },
    mitigantDeducted: { type: [Number, String], default: 0 },
    exposureUsed: { type: [Number, String], default: null },
    // 拟投放金额：渲染幽灵增量预演段（斜纹半透明，触红线/超限时转 danger 红）
    ghostAmount: { type: [Number, String], default: 0 },
    // 展示控制
    compact: { type: Boolean, default: false },
    showLegend: { type: Boolean, default: false }
  },
  setup(props) {
    const nominalAmount = computed(() => {
      const raw = props.nominalLimit !== null && props.nominalLimit !== undefined && props.nominalLimit !== ''
        ? props.nominalLimit
        : props.totalQuota
      return Math.max(0, toSafeNumber(raw, 0))
    })

    const mitigantAmount = computed(() => Math.max(0, toSafeNumber(props.mitigantDeducted, 0)))

    const exposureAmount = computed(() => {
      const raw = props.exposureUsed !== null && props.exposureUsed !== undefined && props.exposureUsed !== ''
        ? props.exposureUsed
        : props.usedQuota
      return Math.max(0, toSafeNumber(raw, 0))
    })

    const ghostVal = computed(() => Math.max(0, toSafeNumber(props.ghostAmount, 0)))

    const frozenAmount = computed(() => Math.max(0, toSafeNumber(props.frozenQuota, 0)))

    const effectiveAvailable = computed(() => {
      if (props.availableQuota !== null && props.availableQuota !== undefined && props.availableQuota !== '') {
        return Math.max(0, toSafeNumber(props.availableQuota, 0))
      }
      return Math.max(0, nominalAmount.value - exposureAmount.value - frozenAmount.value)
    })

    const isOverLimit = computed(() => {
      if (nominalAmount.value <= 0) {
        return exposureAmount.value > 0
      }
      return exposureAmount.value > nominalAmount.value
    })

    const projectedExposure = computed(() => exposureAmount.value + ghostVal.value)

    const exposurePct = computed(() => {
      if (nominalAmount.value <= 0) {
        return exposureAmount.value > 0 ? 100 : 0
      }
      return (exposureAmount.value / nominalAmount.value) * 100
    })

    const projectedExposurePct = computed(() => {
      if (nominalAmount.value <= 0) {
        return projectedExposure.value > 0 ? 100 : 0
      }
      return (projectedExposure.value / nominalAmount.value) * 100
    })

    // 幽灵段触红线（>= 80% 预警红线）或超限（> 100%）时转 --danger 红
    const isGhostOverLimit = computed(() => {
      if (ghostVal.value <= 0) return false
      if (nominalAmount.value <= 0) return projectedExposure.value > 0
      return projectedExposure.value > nominalAmount.value || projectedExposurePct.value >= WATERLINE_THRESHOLDS.WARN_MAX
    })

    const isEffectiveOverLimit = computed(() => {
      if (isOverLimit.value) return true
      if (ghostVal.value <= 0) return false
      if (nominalAmount.value <= 0) return projectedExposure.value > 0
      return projectedExposure.value > nominalAmount.value
    })

    const mitigantPct = computed(() => {
      if (nominalAmount.value <= 0 || mitigantAmount.value <= 0) return 0
      return (mitigantAmount.value / nominalAmount.value) * 100
    })

    const ghostPct = computed(() => {
      if (ghostVal.value <= 0) return 0
      if (nominalAmount.value <= 0) return 100
      return (ghostVal.value / nominalAmount.value) * 100
    })

    const waterlineLevel = computed(() => {
      if (isEffectiveOverLimit.value) return 'overlimit'
      const pct = ghostVal.value > 0 ? projectedExposurePct.value : exposurePct.value
      if (pct >= WATERLINE_THRESHOLDS.WARN_MAX) return 'alert'
      if (pct >= WATERLINE_THRESHOLDS.NORMAL_MAX) return 'watch'
      return 'normal'
    })

    const waterlineLabel = computed(() => {
      switch (waterlineLevel.value) {
        case 'overlimit': return '超占'
        case 'alert': return '预警'
        case 'watch': return '关注'
        default: return '正常'
      }
    })

    // 三段条宽度：既有超占态全红高亮铺满整条轨道；有幽灵预演段时截断于 100% 轨道内
    const exposureBarWidth = computed(() => {
      if (isOverLimit.value) return 100
      return Math.min(100, Math.max(0, exposurePct.value))
    })

    const ghostBarWidth = computed(() => {
      if (isOverLimit.value || ghostVal.value <= 0) return 0
      const remain = Math.max(0, 100 - exposureBarWidth.value)
      return Math.min(remain, Math.max(0, ghostPct.value))
    })

    const mitigantBarWidth = computed(() => {
      if (isOverLimit.value) return 0
      const remain = Math.max(0, 100 - exposureBarWidth.value - ghostBarWidth.value)
      return Math.min(remain, Math.max(0, mitigantPct.value))
    })

    const exposureSegClass = computed(() => {
      if (isOverLimit.value) return 'qcb-seg--overlimit'
      if (exposurePct.value >= WATERLINE_THRESHOLDS.WARN_MAX) return 'qcb-seg--alert'
      if (exposurePct.value >= WATERLINE_THRESHOLDS.NORMAL_MAX) return 'qcb-seg--watch'
      return 'qcb-seg--normal'
    })

    const displayRate = computed(() => {
      if (nominalAmount.value <= 0) {
        return exposureAmount.value > 0 ? '>100%' : '0.0%'
      }
      return `${exposurePct.value.toFixed(1)}%`
    })

    const projectedRate = computed(() => {
      if (nominalAmount.value <= 0) {
        return projectedExposure.value > 0 ? '>100%' : '0.0%'
      }
      return `${projectedExposurePct.value.toFixed(1)}%`
    })

    const formatCompact = (val) => formatCompactRmb(val)

    const tooltipSummary = computed(() => {
      const parts = [
        `名义限额 ${formatCompact(nominalAmount.value)}`,
        `低风险缓释抵扣 ${formatCompact(mitigantAmount.value)}`,
        `敞口占用 ${formatCompact(exposureAmount.value)} (${displayRate.value})`
      ]
      if (ghostVal.value > 0) {
        const tag = projectedExposure.value > nominalAmount.value ? '超限' : (isGhostOverLimit.value ? '触预警线' : '预演')
        parts.push(`拟投放 ${formatCompact(ghostVal.value)} → ${projectedRate.value}(${tag})`)
      }
      if (frozenAmount.value > 0) {
        parts.push(`冻结 ${formatCompact(frozenAmount.value)}`)
      }
      parts.push(`可用 ${formatCompact(effectiveAvailable.value)}`)
      return parts.join(' ｜ ')
    })

    return {
      nominalAmount,
      mitigantAmount,
      exposureAmount,
      ghostVal,
      frozenAmount,
      effectiveAvailable,
      isOverLimit,
      isGhostOverLimit,
      isEffectiveOverLimit,
      exposurePct,
      projectedExposurePct,
      waterlineLevel,
      waterlineLabel,
      exposureBarWidth,
      ghostBarWidth,
      mitigantBarWidth,
      exposureSegClass,
      displayRate,
      projectedRate,
      tooltipSummary,
      formatCompact
    }
  }
}
</script>

<style scoped>
.quota-composite-bar {
  display: flex;
  flex-direction: column;
  gap: 6px;
  width: 100%;
  font-variant-numeric: tabular-nums;
}

.quota-composite-bar.is-compact {
  gap: 4px;
}

.qcb-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  line-height: 1.2;
}

.qcb-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.qcb-rate {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text);
}

.is-overlimit .qcb-rate {
  color: var(--danger);
}

.qcb-ghost-rate {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--exposure-solid);
}

.qcb-ghost-rate.is-danger {
  color: var(--danger);
}

.qcb-badge {
  display: inline-flex;
  align-items: center;
  padding: 1px 6px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  border: 1px solid transparent;
  white-space: nowrap;
}

.qcb-badge--normal {
  background: var(--mitigation-bg);
  color: var(--mitigation-solid);
  border-color: var(--mitigation-border);
}

.qcb-badge--watch {
  background: var(--warn-bg);
  color: var(--warn);
  border-color: var(--warn-border);
}

.qcb-badge--alert,
.qcb-badge--overlimit {
  background: var(--danger-bg);
  color: var(--danger);
  border-color: var(--danger-border);
}

.qcb-summary,
.qcb-mini-mitigant {
  font-size: 11px;
  color: var(--muted);
  white-space: nowrap;
}

.qcb-mini-mitigant {
  color: var(--mitigation-solid);
}

.qcb-track {
  position: relative;
  display: flex;
  align-items: stretch;
  width: 100%;
  height: 10px;
  border-radius: 999px;
  background: var(--track);
  border: 1px solid var(--border);
  overflow: hidden;
  box-sizing: border-box;
}

.is-compact .qcb-track {
  height: 8px;
}

.is-overlimit .qcb-track {
  background: var(--danger-bg);
  border-color: var(--danger);
  box-shadow: 0 0 0 1px var(--danger-border);
}

.qcb-seg {
  height: 100%;
  transition: width 0.25s ease;
}

.qcb-seg--normal {
  background: var(--exposure);
  order: 1;
}

.qcb-seg--watch {
  background: var(--warn);
  order: 1;
}

.qcb-seg--alert,
.qcb-seg--overlimit {
  background: var(--danger);
  order: 1;
}

.qcb-seg--ghost {
  order: 2;
  flex-shrink: 0;
  background-color: var(--ghost-stripe-bg);
  background-image: repeating-linear-gradient(
    -45deg,
    var(--ghost-stripe) 0,
    var(--ghost-stripe) 3px,
    transparent 3px,
    transparent 6px
  );
  border-left: 1px dashed var(--exposure-solid);
}

.qcb-seg--ghost-danger {
  background-color: var(--ghost-danger-bg);
  background-image: repeating-linear-gradient(
    -45deg,
    var(--ghost-danger-stripe) 0,
    var(--ghost-danger-stripe) 3px,
    transparent 3px,
    transparent 6px
  );
  border-left-color: var(--danger);
}

.qcb-seg--mitigant {
  background: var(--mitigation);
  order: 3;
  flex-shrink: 0;
  min-width: 2px;
}

.qcb-tick {
  position: absolute;
  top: 0;
  bottom: 0;
  width: 1px;
  pointer-events: none;
  z-index: 2;
}

.qcb-tick--watch {
  background: var(--warn);
  opacity: 0.72;
}

.qcb-tick--alert {
  background: var(--danger);
  opacity: 0.85;
}

.qcb-legend {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 12px;
  font-size: 11.5px;
  color: var(--muted);
}

.qcb-legend-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
}

.qcb-legend-item--muted {
  color: var(--muted);
  opacity: 0.85;
}

.qcb-legend-item--danger {
  color: var(--danger);
  font-weight: 600;
}

.qcb-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 999px;
}

.qcb-dot--exposure {
  background: var(--exposure);
}

.qcb-dot--exposure.is-watch {
  background: var(--warn);
}

.qcb-dot--exposure.is-alert,
.qcb-dot--exposure.is-overlimit {
  background: var(--danger);
}

.qcb-dot--ghost {
  background-color: var(--ghost-stripe-bg);
  background-image: repeating-linear-gradient(
    -45deg,
    var(--ghost-stripe) 0,
    var(--ghost-stripe) 2px,
    transparent 2px,
    transparent 4px
  );
  border: 1px solid var(--exposure-solid);
}

.qcb-dot--ghost.is-danger {
  background-color: var(--ghost-danger-bg);
  background-image: repeating-linear-gradient(
    -45deg,
    var(--ghost-danger-stripe) 0,
    var(--ghost-danger-stripe) 2px,
    transparent 2px,
    transparent 4px
  );
  border-color: var(--danger);
}

.qcb-dot--mitigant {
  background: var(--mitigation);
}

.qcb-dot--track {
  background: var(--track);
  border: 1px solid var(--border-strong);
}
</style>
