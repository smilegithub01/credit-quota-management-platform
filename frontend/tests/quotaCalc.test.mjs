import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const srcPath = path.resolve(__dirname, '../src/utils/quotaCalc.js')
const code = fs.readFileSync(srcPath, 'utf8')
const mod = await import(`data:text/javascript;base64,${Buffer.from(code).toString('base64')}`)

const {
  WATERLINE_THRESHOLDS,
  MIN_TOTAL_QUOTA,
  calculateScenario,
  reverseCalculate,
  getWaterlineLevel,
  normalizeBaseline
} = mod

const YI = 1e8 // 1 亿（元）
const ONE_PERCENT_YI = 0.01 * YI // 0.01 亿 = 100 万元

// 1. 水位配置常量与阈值
assert.equal(WATERLINE_THRESHOLDS.NORMAL_MAX, 60)
assert.equal(WATERLINE_THRESHOLDS.WARN_MAX, 80)
assert.equal(getWaterlineLevel(59.9).level, 'normal')
assert.equal(getWaterlineLevel(60).level, 'watch')
assert.equal(getWaterlineLevel(79.9).level, 'watch')
assert.equal(getWaterlineLevel(80).level, 'alert')
assert.equal(getWaterlineLevel(100.1).level, 'overlimit')

// 2. 正向测算（正常与差值箭头）
const baseline = { totalQuota: 10 * YI, usedQuota: 5 * YI }
const s1 = calculateScenario(baseline, { totalDeltaPct: 20, usedDeltaAmount: 1 * YI })
assert.equal(s1.totalQuota, 12 * YI)
assert.equal(s1.usedQuota, 6 * YI)
assert.equal(s1.availableQuota, 6 * YI)
assert.equal(s1.usageRate, 50)
assert.equal(s1.overLimit, false)
assert.equal(s1.waterline.level, 'normal')
assert.equal(s1.arrows.total, 'up')
assert.equal(s1.arrows.used, 'up')
assert.equal(s1.arrows.available, 'up')
assert.equal(s1.arrows.rate, 'flat')

// 3. 超额占用（>100%）
const sOver = calculateScenario(baseline, { totalDeltaPct: -50, usedDeltaAmount: 2 * YI })
assert.equal(sOver.totalQuota, 5 * YI)
assert.equal(sOver.usedQuota, 7 * YI)
assert.equal(sOver.availableQuota, 0)
assert.equal(sOver.usageRate, 140)
assert.equal(sOver.overLimit, true)
assert.equal(sOver.overLimitAmount, 2 * YI)
assert.equal(sOver.waterline.level, 'overlimit')

// 4. 30% / 60% / 80% 临界反推（误差 <= 0.01 亿）
for (const target of [30, 60, 80]) {
  const revTotal = reverseCalculate(baseline, { targetRate: target, fixed: 'total' })
  assert.equal(revTotal.fixed, 'total')
  assert.ok(Math.abs(revTotal.usedQuota - baseline.totalQuota * (target / 100)) <= ONE_PERCENT_YI)
  assert.ok(Math.abs(revTotal.usageRate - target) <= 0.05)

  const revUsed = reverseCalculate(baseline, { targetRate: target, fixed: 'used' })
  assert.equal(revUsed.fixed, 'used')
  const expectedTotal = baseline.usedQuota / (target / 100)
  assert.ok(Math.abs(revUsed.totalQuota - expectedTotal) <= ONE_PERCENT_YI)
  assert.ok(Math.abs(revUsed.deltaTotalAmount - (expectedTotal - baseline.totalQuota)) <= ONE_PERCENT_YI)
}

// 5. 非法 / 0 总额与负已用钳制
const zeroBase = normalizeBaseline({ totalQuota: 0, usedQuota: -500 })
assert.equal(zeroBase.clamped, true)
assert.equal(zeroBase.totalQuota, MIN_TOTAL_QUOTA)
assert.equal(zeroBase.usedQuota, 0)

const badForward = calculateScenario(
  { totalQuota: -100, usedQuota: 'not-a-number' },
  { totalDeltaPct: -90, totalDeltaAmount: -999999, usedDeltaAmount: -500 }
)
assert.equal(badForward.clamped, true)
assert.equal(badForward.totalQuota, MIN_TOTAL_QUOTA)
assert.equal(badForward.usedQuota, 0)
assert.equal(badForward.overLimit, false)
assert.ok(Number.isFinite(badForward.usageRate))

const badReverse = reverseCalculate({ totalQuota: 0, usedQuota: 0 }, { targetRate: 0, fixed: 'used' })
assert.equal(badReverse.clamped, true)
assert.equal(badReverse.totalQuota, MIN_TOTAL_QUOTA)
assert.ok(Number.isFinite(badReverse.usageRate))

// 6. 五词公式：占用 = 名义 − 低风险缓释，可用 = max(0, 限额 − 占用 − 冻结占用)
const fiveWordBase = normalizeBaseline({
  totalQuota: 10 * YI,
  nominalUsed: 6 * YI,
  mitigantDeducted: 1.5 * YI,
  frozenQuota: 0.5 * YI
})
assert.equal(fiveWordBase.usedQuota, 4.5 * YI)
assert.equal(fiveWordBase.availableQuota, 5 * YI)
assert.equal(fiveWordBase.overLimit, false)

const fiveWordScenario = calculateScenario(fiveWordBase, { usedDeltaAmount: 1 * YI })
assert.equal(fiveWordScenario.usedQuota, 5.5 * YI)
assert.equal(fiveWordScenario.availableQuota, 4 * YI)

const fiveWordClamped = normalizeBaseline({
  totalQuota: 10 * YI,
  nominalUsed: 9 * YI,
  mitigantDeducted: 0,
  frozenQuota: 2 * YI
})
assert.equal(fiveWordClamped.availableQuota, 0)
assert.equal(fiveWordClamped.overLimit, true)
assert.equal(fiveWordClamped.overLimitAmount, 1 * YI)

console.log('quotaCalc tests passed: 6/6 groups OK')
