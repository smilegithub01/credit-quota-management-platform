<template>
  <div
    class="quota-composite-bar"
    :class="{
      'is-compact': compact,
      'is-overlimit': isOverLimit
    }"
  >
    <div class="qcb-header">
      <div class="qcb-title">
        <span class="qcb-rate num">{{ displayRate }}</span>
        <span class="qcb-badge" :class="`qcb-badge--${waterlineLevel}`">
          {{ waterlineLabel }}
        </span>
      </div>
      <div v-if="!compact" class="qcb-summary num">
        <span>限额 {{ formatCompact(nominalAmount) }}</span>
      </div>
      <div v-else-if="mitigantAmount > 0" class="qcb-mini-mitigant num">
        缓释 {{ formatCompact(mitigantAmount) }}
      </div>
    </div>

    <div
      class="qcb-track"
      role="progressbar"
      :aria-valuenow="Math.min(100, Math.round(exposurePct))"
      aria-valuemin="0"
      aria-valuemax="100"
      :aria-label="tooltipSummary"
      :title="tooltipSummary"
    >
      <!-- 低风险缓释抵扣段 -->
      <div
        v-if="mitigantBarWidth > 0"
        class="qcb-seg qcb-seg--mitigant"
        :style="{ width: mitigantBarWidth + '%' }"
      />
      <!-- 敞口占用段（超占态全红高亮） -->
      <div
        v-if="exposureBarWidth > 0"
        class="qcb-seg"
        :class="exposureSegClass"
        :style="{ width: exposureBarWidth + '%' }"
      />

      <!-- 60% 关注线 / 80% 预警线刻度 -->
      <span class="qcb-tick qcb-tick--watch" style="left: 60%" title="60% 关注线" />
      <span class="qcb-tick qcb-tick--alert" style="left: 80%" title="80% 预警线" />
    </div>

    <div v-if="showLegend" class="qcb-legend num">
      <span class="qcb-legend-item">
        <i class="qcb-dot qcb-dot--exposure" :class="`is-${waterlineLevel}`" />
        敞口 {{ formatCompact(exposureAmount) }}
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

    const exposurePct = computed(() => {
      if (nominalAmount.value <= 0) {
        return exposureAmount.value > 0 ? 100 : 0
      }
      return (exposureAmount.value / nominalAmount.value) * 100
    })

    const mitigantPct = computed(() => {
      if (nominalAmount.value <= 0 || mitigantAmount.value <= 0) return 0
      return (mitigantAmount.value / nominalAmount.value) * 100
    })

    const waterlineLevel = computed(() => {
      if (isOverLimit.value) return 'overlimit'
      if (exposurePct.value >= WATERLINE_THRESHOLDS.WARN_MAX) return 'alert'
      if (exposurePct.value >= WATERLINE_THRESHOLDS.NORMAL_MAX) return 'watch'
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

    // 三段条宽度：超占态全红高亮铺满整条轨道
    const exposureBarWidth = computed(() => {
      if (isOverLimit.value) return 100
      return Math.min(100, Math.max(0, exposurePct.value))
    })

    const mitigantBarWidth = computed(() => {
      if (isOverLimit.value) return 0
      const remain = Math.max(0, 100 - exposureBarWidth.value)
      return Math.min(remain, Math.max(0, mitigantPct.value))
    })

    const exposureSegClass = computed(() => {
      if (isOverLimit.value) return 'qcb-seg--overlimit'
      if (waterlineLevel.value === 'alert') return 'qcb-seg--alert'
      if (waterlineLevel.value === 'watch') return 'qcb-seg--watch'
      return 'qcb-seg--normal'
    })

    const displayRate = computed(() => {
      if (nominalAmount.value <= 0) {
        return exposureAmount.value > 0 ? '>100%' : '0.0%'
      }
      return `${exposurePct.value.toFixed(1)}%`
    })

    const formatCompact = (val) => formatCompactRmb(val)

    const tooltipSummary = computed(() => {
      const parts = [
        `名义限额 ${formatCompact(nominalAmount.value)}`,
        `低风险缓释抵扣 ${formatCompact(mitigantAmount.value)}`,
        `敞口占用 ${formatCompact(exposureAmount.value)} (${displayRate.value})`
      ]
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
      frozenAmount,
      effectiveAvailable,
      isOverLimit,
      exposurePct,
      waterlineLevel,
      waterlineLabel,
      exposureBarWidth,
      mitigantBarWidth,
      exposureSegClass,
      displayRate,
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
  color: var(--ld-ink-900);
}

.is-overlimit .qcb-rate {
  color: var(--ft-coral);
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
  background: var(--ft-emerald-bg);
  color: var(--ft-emerald);
  border-color: var(--ft-emerald-border);
}

.qcb-badge--watch {
  background: var(--ft-amber-bg);
  color: var(--ft-amber);
  border-color: var(--ft-amber-border);
}

.qcb-badge--alert,
.qcb-badge--overlimit {
  background: var(--ft-coral-bg);
  color: var(--ft-coral);
  border-color: var(--ft-coral-border);
}

.qcb-summary,
.qcb-mini-mitigant {
  font-size: 11px;
  color: var(--ld-ink-500);
  white-space: nowrap;
}

.qcb-mini-mitigant {
  color: var(--ft-emerald);
}

.qcb-track {
  position: relative;
  display: flex;
  align-items: stretch;
  width: 100%;
  height: 10px;
  border-radius: 999px;
  background: #f1f5f9;
  border: 1px solid var(--ft-border);
  overflow: hidden;
  box-sizing: border-box;
}

.is-compact .qcb-track {
  height: 8px;
}

.is-overlimit .qcb-track {
  background: var(--ft-coral-bg);
  border-color: var(--ft-coral);
  box-shadow: 0 0 0 1px rgba(220, 38, 38, 0.16);
}

.qcb-seg {
  height: 100%;
  transition: width 0.25s ease;
}

.qcb-seg--mitigant {
  background: linear-gradient(90deg, #10b981 0%, #059669 100%);
  order: 2;
  flex-shrink: 0;
  min-width: 2px;
}

.qcb-seg--normal {
  background: var(--ft-primary);
  order: 1;
}

.qcb-seg--watch {
  background: var(--ft-amber);
  order: 1;
}

.qcb-seg--alert {
  background: #ea580c;
  order: 1;
}

.qcb-seg--overlimit {
  background: var(--ft-coral);
  order: 1;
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
  background: rgba(217, 119, 6, 0.72);
}

.qcb-tick--alert {
  background: rgba(220, 38, 38, 0.8);
}

.qcb-legend {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 12px;
  font-size: 11.5px;
  color: var(--ld-ink-700);
}

.qcb-legend-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
}

.qcb-legend-item--muted {
  color: var(--ld-ink-500);
}

.qcb-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 999px;
}

.qcb-dot--exposure {
  background: var(--ft-primary);
}

.qcb-dot--exposure.is-watch {
  background: var(--ft-amber);
}

.qcb-dot--exposure.is-alert {
  background: #ea580c;
}

.qcb-dot--exposure.is-overlimit {
  background: var(--ft-coral);
}

.qcb-dot--mitigant {
  background: #10b981;
}

.qcb-dot--track {
  background: #e2e8f0;
  border: 1px solid var(--ft-border-strong);
}
</style>
