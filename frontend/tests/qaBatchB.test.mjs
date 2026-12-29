import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

const code = await readFile(new URL('../src/views/preflight/components/preflightUtils.js', import.meta.url))
const { preflightAmountError, preflightDisabledReason } = await import('data:text/javascript;base64,' + code.toString('base64'))

test('UQMS-06 负数、零、空值、非金额与超出分位的输入保留原文并阻止试算', () => {
  for (const amount of ['-500', -0.01, 0, '0.00', '', ' ', undefined, null, 'NaN', 'Infinity', '1e2', '0.009']) {
    const form = { customerId: 'C1', amount }
    assert.ok(preflightAmountError(amount))
    assert.equal(preflightDisabledReason(form, false), preflightAmountError(amount))
    assert.equal(form.amount, amount)
  }
})

test('UQMS-06 补正即时清错，客户或指定额度满足其一即可，执行中提示等待', () => {
  const form = { amount: '-500' }
  assert.match(preflightDisabledReason(form), /大于 0/)
  form.amount = '0.01'
  assert.equal(preflightAmountError(form.amount), '')
  assert.match(preflightDisabledReason(form), /客户或输入指定额度ID/)
  form.quotaId = 3
  assert.equal(preflightDisabledReason(form), '')
  assert.match(preflightDisabledReason(form, true), /正在执行/)
  assert.equal(preflightDisabledReason({ customerId: 'C1', amount: 1000000 }), '')
})
