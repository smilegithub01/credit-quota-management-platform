import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

const load = async path => {
  const code = await readFile(new URL(path, import.meta.url))
  return import('data:text/javascript;base64,' + code.toString('base64'))
}
const { requiredText, totalQuotaError } = await load('../src/utils/formValidation.js')
const { displayText, formatMoney, formatDate } = await load('../src/utils/export.js')

test('UQMS-07 总额度空、零、负数、非金额与超分位均显式报错', () => {
  for (const value of ['', ' ', 0, '0.00', -500, 'abc', '1e2', '0.009', 'Infinity']) {
    assert.ok(totalQuotaError(value), String(value))
  }
  assert.equal(totalQuotaError('0.01'), '')
  assert.equal(totalQuotaError(1000000), '')
  assert.equal(totalQuotaError('1234.50'), '')
})

test('UQMS-13 必填校验 blur 与 change 双触发，补填即清', () => {
  const rule = requiredText('请输入客户名称')
  assert.deepEqual(rule.trigger, ['blur', 'change'])
  assert.equal(rule.whitespace, true)
})

test('UQMS-13 空值统一为 —，金额与日期占位一致', () => {
  for (const value of ['', ' ', '-', null, undefined]) assert.equal(displayText(value), '—')
  assert.equal(displayText(' CUST0001 '), 'CUST0001')
  assert.equal(formatMoney(''), '—')
  assert.equal(formatMoney(0), '0.00')
  assert.equal(formatDate(null), '—')
})
