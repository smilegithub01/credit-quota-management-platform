/**
 * 纯确定性额度情景测算与临界反推引擎（0ms、0 LLM 成本、无副作用）。
 * 所有金额参数保持统一单位（默认：元），百分比参数以百分数表示（例如 60 表示 60%）。
 */

export const WATERLINE_THRESHOLDS = {
  NORMAL_MAX: 60, // < 60% 正常
  WARN_MAX: 80 // 60%–80% 关注，>= 80% 预警，> 100% 超额
}

export const MIN_TOTAL_QUOTA = 0.01
export const MIN_TARGET_RATE = 0.01
export const MAX_TARGET_RATE = 200

function toFiniteNumber(value, fallback = 0) {
  const num = Number(value)
  return Number.isFinite(num) ? num : fallback
}

function round2(value) {
  return Math.round((value + Number.EPSILON) * 100) / 100
}

function getArrow(delta) {
  if (Math.abs(delta) < 0.005) return 'flat'
  return delta > 0 ? 'up' : 'down'
}

/**
 * 根据使用率（百分数，如 72.5）返回水位等级配置。
 */
export function getWaterlineLevel(usageRate) {
  const rate = toFiniteNumber(usageRate, 0)
  if (rate > 100) {
    return { level: 'overlimit', label: '超额预警', color: 'var(--ft-coral)' }
  }
  if (rate >= WATERLINE_THRESHOLDS.WARN_MAX) {
    return { level: 'alert', label: '预警', color: 'var(--ft-coral)' }
  }
  if (rate >= WATERLINE_THRESHOLDS.NORMAL_MAX) {
    return { level: 'watch', label: '关注', color: 'var(--ft-amber)' }
  }
  return { level: 'normal', label: '正常', color: 'var(--ft-emerald)' }
}

/**
 * 规范化并钳制基准快照，防止 <= 0 总额或 < 0 已用导致除零或崩溃。
 */
export function normalizeBaseline(baseline = {}) {
  const rawTotal = toFiniteNumber(baseline.totalQuota, 0)
  const hasNominal = baseline.nominalUsed !== undefined && baseline.nominalUsed !== null
  const rawMitigant = toFiniteNumber(baseline.mitigantDeducted, 0)
  const rawFrozen = toFiniteNumber(baseline.frozenQuota, 0)
  const rawUsed = hasNominal
    ? toFiniteNumber(baseline.nominalUsed, 0) - Math.max(0, rawMitigant)
    : toFiniteNumber(baseline.usedQuota, 0)

  const totalClamped = rawTotal <= 0
  const usedClamped = rawUsed < 0

  const totalQuota = totalClamped ? MIN_TOTAL_QUOTA : round2(rawTotal)
  const mitigantDeducted = rawMitigant < 0 ? 0 : round2(rawMitigant)
  const frozenQuota = rawFrozen < 0 ? 0 : round2(rawFrozen)
  // 五词口径：占用 = 名义 − 低风险缓释；可用 = max(0, 限额 − 占用 − 冻结占用)
  const usedQuota = usedClamped ? 0 : round2(rawUsed)
  const occupiedPlusFrozen = round2(usedQuota + frozenQuota)
  const overLimit = occupiedPlusFrozen > totalQuota
  const overLimitAmount = overLimit ? round2(occupiedPlusFrozen - totalQuota) : 0
  const availableQuota = overLimit ? 0 : round2(Math.max(0, totalQuota - usedQuota - frozenQuota))
  const usageRate = round2((usedQuota / totalQuota) * 100)

  return {
    totalQuota,
    usedQuota,
    mitigantDeducted,
    frozenQuota,
    availableQuota,
    usageRate,
    overLimit,
    overLimitAmount,
    waterline: getWaterlineLevel(usageRate),
    clamped: totalClamped || usedClamped,
    totalClamped,
    usedClamped,
    snapshotAt: baseline.snapshotAt || ''
  }
}

/**
 * 正向测算：支持总额百分比调整、总额金额增减与用信金额增减。
 */
export function calculateScenario(baseline = {}, adjustments = {}) {
  const base = normalizeBaseline(baseline)
  const totalDeltaPct = toFiniteNumber(adjustments.totalDeltaPct, 0)
  const totalDeltaAmount = toFiniteNumber(adjustments.totalDeltaAmount, 0)
  const usedDeltaAmount = toFiniteNumber(adjustments.usedDeltaAmount, 0)

  const rawTotal = base.totalQuota * (1 + totalDeltaPct / 100) + totalDeltaAmount
  const rawUsed = base.usedQuota + usedDeltaAmount

  const totalClamped = rawTotal <= 0
  const usedClamped = rawUsed < 0

  const totalQuota = totalClamped ? MIN_TOTAL_QUOTA : round2(rawTotal)
  const usedQuota = usedClamped ? 0 : round2(rawUsed)
  const occupiedPlusFrozen = round2(usedQuota + base.frozenQuota)
  const overLimit = occupiedPlusFrozen > totalQuota
  const overLimitAmount = overLimit ? round2(occupiedPlusFrozen - totalQuota) : 0
  const availableQuota = overLimit ? 0 : round2(Math.max(0, totalQuota - usedQuota - base.frozenQuota))
  const usageRate = round2((usedQuota / totalQuota) * 100)

  const totalDelta = round2(totalQuota - base.totalQuota)
  const usedDelta = round2(usedQuota - base.usedQuota)
  const availableDelta = round2(availableQuota - base.availableQuota)
  const rateDelta = round2(usageRate - base.usageRate)

  return {
    mode: 'forward',
    totalQuota,
    usedQuota,
    availableQuota,
    usageRate,
    overLimit,
    overLimitAmount,
    waterline: getWaterlineLevel(usageRate),
    clamped: base.clamped || totalClamped || usedClamped,
    totalClamped: base.totalClamped || totalClamped,
    usedClamped: base.usedClamped || usedClamped,
    deltas: {
      totalDelta,
      usedDelta,
      availableDelta,
      rateDelta
    },
    arrows: {
      total: getArrow(totalDelta),
      used: getArrow(usedDelta),
      available: getArrow(availableDelta),
      rate: getArrow(rateDelta)
    },
    inputs: {
      totalDeltaPct: round2(totalDeltaPct),
      totalDeltaAmount: round2(totalDeltaAmount),
      usedDeltaAmount: round2(usedDeltaAmount)
    }
  }
}

/**
 * 临界反推：
 * - fixed === 'total'：固定授信总额，反推目标使用率下的已用目标值与可新增/需压降空间。
 * - fixed === 'used'：固定已用额度，反推达到目标使用率所需的授信总额上限与差额。
 */
export function reverseCalculate(baseline = {}, options = {}) {
  const base = normalizeBaseline(baseline)
  const fixed = options.fixed === 'used' ? 'used' : 'total'
  const rawRate = toFiniteNumber(options.targetRate, WATERLINE_THRESHOLDS.WARN_MAX)
  const rateClamped = rawRate < MIN_TARGET_RATE || rawRate > MAX_TARGET_RATE
  const targetRate = round2(Math.min(MAX_TARGET_RATE, Math.max(MIN_TARGET_RATE, rawRate)))

  if (fixed === 'total') {
    const totalQuota = base.totalQuota
    const targetUsedQuota = round2(totalQuota * (targetRate / 100))
    const deltaUsedAmount = round2(targetUsedQuota - base.usedQuota)
    const occupiedPlusFrozen = round2(targetUsedQuota + base.frozenQuota)
    const overLimit = occupiedPlusFrozen > totalQuota
    const overLimitAmount = overLimit ? round2(occupiedPlusFrozen - totalQuota) : 0
    const availableQuota = overLimit ? 0 : round2(Math.max(0, totalQuota - targetUsedQuota - base.frozenQuota))

    return {
      mode: 'reverse',
      fixed: 'total',
      targetRate,
      totalQuota,
      usedQuota: targetUsedQuota,
      availableQuota,
      usageRate: round2((targetUsedQuota / totalQuota) * 100),
      deltaTotalAmount: 0,
      deltaUsedAmount,
      overLimit,
      overLimitAmount,
      waterline: getWaterlineLevel(targetRate),
      clamped: base.clamped || rateClamped
    }
  }

  // fixed === 'used'
  const usedQuota = base.usedQuota
  const totalClamped = usedQuota <= 0
  const targetTotalQuota = totalClamped ? MIN_TOTAL_QUOTA : round2(usedQuota / (targetRate / 100))
  const deltaTotalAmount = round2(targetTotalQuota - base.totalQuota)
  const occupiedPlusFrozen = round2(usedQuota + base.frozenQuota)
  const overLimit = occupiedPlusFrozen > targetTotalQuota
  const overLimitAmount = overLimit ? round2(occupiedPlusFrozen - targetTotalQuota) : 0
  const availableQuota = overLimit ? 0 : round2(Math.max(0, targetTotalQuota - usedQuota - base.frozenQuota))
  const actualRate = round2((usedQuota / targetTotalQuota) * 100)

  return {
    mode: 'reverse',
    fixed: 'used',
    targetRate,
    totalQuota: targetTotalQuota,
    usedQuota,
    availableQuota,
    usageRate: actualRate,
    deltaTotalAmount,
    deltaUsedAmount: 0,
    overLimit,
    overLimitAmount,
    waterline: getWaterlineLevel(actualRate),
    clamped: base.clamped || rateClamped || totalClamped
  }
}

/**
 * 金额紧凑格式化（支持负号与 亿 / 万 / 元）。
 */
export function formatCompactRmb(value) {
  const num = toFiniteNumber(value, 0)
  const sign = num < 0 ? '-' : ''
  const abs = Math.abs(num)
  if (abs >= 1e8) return `${sign}¥${(abs / 1e8).toFixed(2)}亿`
  if (abs >= 1e4) return `${sign}¥${(abs / 1e4).toFixed(2)}万`
  return `${sign}¥${abs.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
}

/**
 * 差值格式化（amount 或 percent）。
 */
export function formatDelta(value, unit = 'amount') {
  const num = toFiniteNumber(value, 0)
  if (Math.abs(num) < 0.005) return '持平'
  const prefix = num > 0 ? '+' : ''
  if (unit === 'percent') {
    return `${prefix}${num.toFixed(1)}%`
  }
  return `${num > 0 ? '+' : ''}${formatCompactRmb(num)}`
}
