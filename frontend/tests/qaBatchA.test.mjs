import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import test from 'node:test'

const loadView = async path => {
  const code = await readFile(new URL('../src/views/' + path + '.js', import.meta.url))
  return import('data:text/javascript;base64,' + code.toString('base64'))
}
const { approvalView, pendingApprovalRoute } = await loadView('approval/approvalView')
const { riskDistribution, customerTypeBars, dashboardDate, defaultTodoTab } =
  await loadView('dashboard/dashboardView')

test('UQMS-03 终态不再显示原节点或处理人，不用更新时间代填结束时间', () => {
  for (const processStatus of ['COMPLETED', 'TERMINATED', 'REJECTED']) {
    const raw = { processStatus, currentNode: '风控复核', currentAssignee: '甲', updatedTime: '2026-11-20T12:00' }
    const view = approvalView(raw)
    assert.equal(view.terminal, true)
    assert.equal(view.currentNode, '流程已结束')
    assert.equal(view.currentAssignee, '—')
    assert.equal(view.endTime, undefined)
    assert.equal(raw.currentNode, '风控复核')
    const endTime = '2026-11-18T12:00'
    assert.equal(approvalView({ ...raw, endTime }).endTime, endTime)
  }
})

test('UQMS-03 进行中流程保留节点，待办路由带进行中筛选', () => {
  assert.deepEqual(pendingApprovalRoute, { path: '/approval', query: { status: 'RUNNING' } })
  const row = { processStatus: 'RUNNING', currentNode: '风控复核', currentAssignee: '甲' }
  assert.deepEqual(approvalView(row), { ...row, terminal: false })
})

test('UQMS-04 客户结构最大值只填满条形槽，计数另列，缺失不补零', () => {
  assert.deepEqual(customerTypeBars({ ENTERPRISE: 12000, INDIVIDUAL: 3000 }), [
    { name: '企业', count: 12000, width: '100%' },
    { name: '个人', count: 3000, width: '25%' }
  ])
  assert.equal(customerTypeBars({ ENTERPRISE: 0 })[0].width, '0%')
  assert.deepEqual(customerTypeBars({ ENTERPRISE: null }), [])
})

test('UQMS-14 风险分布的中心总数、扇区和图例均基于同一组监控指标', () => {
  const risk = riskDistribution({ LOW: 6, MEDIUM: 2, HIGH: 1, CRITICAL: 1 })
  assert.equal(risk.total, 10)
  assert.deepEqual(risk.items.map(item => [item.count, item.percent]), [
    [6, '60.0%'], [2, '20.0%'], [1, '10.0%'], [1, '10.0%']
  ])
  assert.match(risk.background, /0% 60%.*60% 80%.*80% 90%.*90% 100%/)
  const other = riskDistribution({ LOW: 0, MEDIUM: 0, HIGH: 0, CRITICAL: 0, OTHER: 1 })
  assert.equal(other.total, 1)
  assert.equal(other.items.at(-1).percent, '100.0%')
})

test('UQMS-14 风险缺项和真实全零分开处理，分母为零不显示虚构百分比', () => {
  assert.equal(riskDistribution(null), null)
  assert.equal(riskDistribution({ LOW: 4 }), null)
  assert.equal(riskDistribution({ LOW: 0, MEDIUM: null, HIGH: 0, CRITICAL: 0 }), null)
  const empty = riskDistribution({ LOW: 0, MEDIUM: 0, HIGH: 0, CRITICAL: 0 })
  assert.equal(empty.total, 0)
  assert.ok(empty.items.every(item => item.percent === '—'))
  assert.equal(empty.background, 'var(--track)')
})

test('UQMS-14 默认选择有待办的页签，两边都有时保留复核优先', () => {
  assert.equal(defaultTodoTab(0, 7), 'alert')
  assert.equal(defaultTodoTab(null, 1), 'alert')
  assert.equal(defaultTodoTab(2, 0), 'review')
  assert.equal(defaultTodoTab(2, 1), 'review')
  assert.equal(defaultTodoTab(0, 0), 'review')
})

test('UQMS-14 日期和星期之间保留一个空格', () => {
  assert.equal(dashboardDate(new Date(2026, 11, 29)), '2026年12月29日 星期二')
})
