import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

const load = async path => {
  const code = await readFile(new URL(path, import.meta.url))
  return import('data:text/javascript;base64,' + code.toString('base64'))
}
const { enumLabel, operatorLabel } = await load('../src/utils/enumLabels.js')
const { filterBasisText } = await load('../src/utils/ledgerView.js')
const { customerTypeBars } = await load('../src/views/dashboard/dashboardView.js')

test('UQMS-09 技术枚举映射为中文，未知值不透出原文', () => {
  assert.equal(enumLabel('warningType', 'FINANCIAL'), '财务预警')
  assert.equal(enumLabel('warningType', 'CONCENTRATION'), '集中度预警')
  assert.equal(enumLabel('quotaStatus', 'ACTIVE'), '生效中')
  assert.equal(enumLabel('quotaType', 'COMPREHENSIVE'), '综合授信')
  assert.equal(enumLabel('businessType', 'QUOTA_FREEZE'), '额度冻结')
  assert.equal(enumLabel('warningType', 'SOME_NEW_CODE'), '—')
  assert.equal(enumLabel('quotaStatus', ''), '—')
})

test('UQMS-09 脚注主文案不含版本串，客户类型 GROUP 汉化', () => {
  const text = filterBasisText({
    asOfDate: '2026-12-29', canonicalNote: '仅计有效顶层额度', formulaVersion: 'v1-five-word-2026-12-22',
    totalRowCount: 3, includedRowCount: 2, excludedRowCount: 1, excludedByReason: { INACTIVE: 1 }
  })
  assert.ok(text && !text.includes('v1-five-word'))
  assert.equal(customerTypeBars({ GROUP: 4, ENTERPRISE: 11 })[0].name, '集团')
})

test('UQMS-10 操作人 admin 显示为系统管理员（admin）', () => {
  assert.equal(operatorLabel('admin'), '系统管理员（admin）')
  assert.equal(operatorLabel(''), '—')
  assert.equal(operatorLabel('李峰'), '李峰')
})
