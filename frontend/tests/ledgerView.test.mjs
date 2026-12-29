import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'

const code = await readFile(new URL('../src/utils/ledgerView.js', import.meta.url))
const { filterBasisText, contributionLabel, pageFooter, hasCapital, lifecycleStats, moneyText } =
  await import(`data:text/javascript;base64,${code.toString('base64')}`)

const basis = {
  totalRowCount: 6, includedRowCount: 2, excludedRowCount: 4,
  excludedByReason: { INACTIVE: 1, FROZEN: 1, EXPIRED: 1, CHILD_DUPLICATE: 1, OTHER: 0 },
  canonicalNote: '仅计有效顶层额度', formulaVersion: 'v1', asOfDate: '2026-12-28'
}
for (const part of ['共 6 行', '纳入 2', '排除 4', '停用 1', '冻结 1', '过期 1', '子项去重 1', basis.asOfDate]) {
  assert.ok(filterBasisText(basis).includes(part), part)
}
assert.ok(!filterBasisText(basis).includes('v1'), 'UQMS-09 版本串不进主文案')
assert.equal(filterBasisText({ ...basis, includedRowCount: 3 }), null)
assert.equal(filterBasisText({ ...basis, excludedByReason: { INACTIVE: 3 } }), null)
assert.equal(filterBasisText({}), null)
assert.equal(contributionLabel({ includedInTotal: false, exclusionReason: 'INACTIVE' }), '停用 · 贡献 0')
assert.equal(contributionLabel({}), '—')

const columns = ['quotaId', 'totalQuota', 'usedQuota', 'frozenQuota', 'availableQuota'].map(property => ({ property }))
assert.deepEqual(pageFooter(columns, {
  totalQuota: 30000000, usedQuota: 8000000, frozenQuota: 1000000, availableQuota: 21000000
}), ['本页合计', '¥30,000,000.00', '¥8,000,000.00', '¥1,000,000.00', '¥21,000,000.00'])
assert.deepEqual(pageFooter(columns, { totalQuota: 0 }), ['本页合计', '¥0.00', '—', '—', '—'])
assert.deepEqual(pageFooter(columns, null), ['本页合计', '—', '—', '—', '—'])

assert.equal(moneyText('10500.19'), '¥10,500.19')
for (const value of [null, undefined, '', ' ', 'NaN']) assert.equal(moneyText(value), '—')
assert.equal(pageFooter(columns, null, '客户合计')[0], '客户合计')

const rows = Array.from({ length: 201 }, () => ({ includedInTotal: true, allocationMode: 'SHARED' }))
rows.push({ includedInTotal: true, allocationMode: 'PRE_ALLOCATED', frozenQuota: 100 })
for (const exclusionReason of ['EXPIRED', 'FROZEN', 'INACTIVE', 'CHILD_DUPLICATE']) {
  rows.push({ includedInTotal: false, exclusionReason })
}
assert.deepEqual(lifecycleStats(rows), { activeCount: 202, frozenCount: 1, sharedCount: 201, preAllocCount: 1 })
assert.equal(lifecycleStats(null).activeCount, '—')
assert.equal(lifecycleStats([{ includedInTotal: true }]).sharedCount, '—')
for (const value of [null, undefined, 0, '0.00', '', 'invalid']) assert.equal(hasCapital(value), false)
assert.equal(hasCapital('123.45'), true)
console.log('PASS ledgerView · 过滤脚注、行贡献、本页合计、生命周期、注册资本')
