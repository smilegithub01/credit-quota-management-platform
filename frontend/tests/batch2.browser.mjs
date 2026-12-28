// 传入构建目录，用 Playwright 的本地路由夹具验证页面，禁止连接外部服务。
import { createRequire } from 'node:module'
import { readFile } from 'node:fs/promises'
import { extname, join } from 'node:path'
import assert from 'node:assert/strict'

const { chromium } = createRequire(import.meta.url)('playwright')
const root = process.argv[2] || 'dist'
const browser = await chromium.launch({ headless: true })
const page = await browser.newPage({ viewport: { width: 1800, height: 1100 } })
page.setDefaultTimeout(8000)
const errors = []
const writes = []
const user = { id: 1, username: 'local', realName: '测试', roles: ['ADMIN'] }
const active = {
  customerId: 'C1', quotaId: 3, quotaType: 'WORKING_CAPITAL', quotaLevel: 'PRODUCT',
  totalQuota: 30000000, usedQuota: 8000000, frozenQuota: 1000000, availableQuota: 21000000,
  quotaStatus: 'ACTIVE', includedInTotal: true
}
const inactive = {
  ...active, quotaId: 22, customerId: 'CUT22', totalQuota: 550000000, availableQuota: 0,
  quotaStatus: 'INACTIVE', includedInTotal: false, exclusionReason: 'INACTIVE'
}
const filterBasis = {
  asOfDate: '2026-12-28', totalRowCount: 2, includedRowCount: 1, excludedRowCount: 1,
  excludedByReason: { INACTIVE: 1, EXPIRED: 0, FROZEN: 0, CHILD_DUPLICATE: 0, OTHER: 0 },
  formulaVersion: 'v1', canonicalNote: '有效顶层额度'
}
const summary = { ...active, filterBasis }
let ruleRequest = 0
let releaseRules
let pending = new Promise(resolve => { releaseRules = resolve })
page.on('pageerror', e => errors.push(e.message))

await page.route('**/*', async route => {
  const req = route.request()
  const { hostname, pathname, searchParams } = new URL(req.url())
  if (hostname !== '127.0.0.1') return route.abort()
  if (pathname.startsWith('/api/')) {
    if (req.method() !== 'GET') writes.push(pathname)
    let data = []
    if (pathname.endsWith('/auth/login')) data = { token: 'fixture', user }
    if (pathname.endsWith('/auth/me')) data = user
    if (pathname.endsWith('/dashboard/summary')) data = summary
    if (pathname.endsWith('/quotas')) {
      data = searchParams.has('page')
        ? { total: 2, list: [active, inactive], summary, pageSummary: summary }
        : [active, inactive]
    }
    if (pathname.endsWith('/quotas/expiring')) data = [active]
    if (pathname.endsWith('/customers')) {
      data = { total: 1, list: [{ customerId: 'C1', customerName: '本地客户', registeredCapital: 0 }] }
    }
    if (pathname.endsWith('/fusion/rules')) {
      ruleRequest++
      await pending
      if (ruleRequest > 1) data = [{ ruleCode: 'LIVE_ONLY', ruleName: '实时测试策略', enabled: true }]
    }
    if (pathname.endsWith('/quotas/preflight-check')) {
      data = {
        customerId: 'C1', quotaId: 3, verdict: 'PASS', decision: 'PASS', passCount: 1,
        productType: 'WORKING_CAPITAL', summary: '批复层未校验（模型缺口）',
        layerResults: [{ layerCode: 'APPROVAL', layerName: '批复', status: 'MODEL_GAP', note: '缺少批复余额' }],
        rules: [], candidates: [], hierarchyTrace: []
      }
    }
    if (pathname.endsWith('/demo/status')) data = { demoWriteEnabled: false, actions: [], businessSystems: [] }
    return route.fulfill({ json: { code: 200, message: 'ok', data } })
  }
  const file = join(root, pathname === '/' ? 'index.html' : pathname)
  const types = { '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html; charset=utf-8', '.svg': 'image/svg+xml' }
  try {
    await route.fulfill({ body: await readFile(file), contentType: types[extname(file)] || 'application/octet-stream' })
  } catch {
    await route.abort()
  }
})

const visit = async path => page.goto('http://127.0.0.1:9901/#/' + path)
try {
  await visit('login')
  await page.locator('input').first().fill('local')
  await page.locator('input[type=password]').fill('fixture')
  await page.locator('.login-button').click()
  await page.waitForURL('**/#/dashboard')
  await visit('quota')
  await page.getByText('停用 · 贡献 0').first().waitFor()
  // Element Plus 的合计行在数据行之后更新。
  const footer = page.locator('.el-table__footer').first()
  await footer.getByText('¥21,000,000.00', { exact: true }).first().waitFor()
  assert.match(await footer.innerText(), /30,000,000.00/)
  assert.match(await footer.innerText(), /21,000,000.00/)
  assert.doesNotMatch(await footer.innerText(), /580,000,000/)
  assert.match(await page.locator('.table-caliber-bar').innerText(), /纳入 1，排除 1/)
  await page.locator('.demo-only-banner').first().waitFor()
  console.log('PASS 额度台账明细、脚注、页小计、写入口标识')

  await visit('lifecycle')
  await page.getByText(/台账共 2 笔/).first().waitFor()
  await page.locator('.kpi-card__value').nth(2).filter({ hasText: '1笔' }).waitFor()
  const cards = await page.locator('.kpi-card__value').allTextContents()
  assert.deepEqual(cards.map(t => t.trim()), ['1笔', '0笔', '1笔', '— / —'])
  console.log('PASS 生命周期计数、缺失分配模式')

  await visit('rules')
  await page.getByText('加载中…', { exact: true }).first().waitFor()
  assert.equal(await page.locator('.offline-banner').count(), 0)
  assert.equal(await page.getByText('CP_GATE_BLOCK').count(), 0)
  releaseRules()
  await page.getByText('策略库未返回记录').waitFor()
  pending = new Promise(resolve => { releaseRules = resolve })
  await page.locator('.offline-banner button').click()
  await page.getByText('加载中…', { exact: true }).first().waitFor()
  assert.equal(await page.locator('.offline-banner').count(), 0)
  releaseRules()
  await page.getByText('LIVE_ONLY').waitFor()
  console.log('PASS 规则页初载、空结果、重试、实时策略')

  await visit('customer')
  await page.locator('.data-missing').first().waitFor()
  await page.getByRole('button', { name: '查看', exact: true }).first().click()
  await page.locator('.el-dialog .data-missing').waitFor()
  console.log('PASS 注册资本 0 在列表和详情均为数据缺失')

  await visit('preflight')
  await page.getByPlaceholder('留空自动匹配').fill('3')
  await page.getByText('立即执行预检试算').first().click()
  await page.locator('.recon-table--layers').getByText('未校验', { exact: true }).waitFor()
  assert.match(await page.locator('.verdict-headline').innerText(), /模型缺口/)
  console.log('PASS 预检结论及批复层缺口')

  await page.locator('.role-pill:visible').filter({ hasText: '管理员' }).first().click()
  await page.waitForURL('**/#/quota/product-config')
  await visit('demo')
  await page.getByText('演示写入未启用').first().waitFor()
  for (const name of ['重置演示数据', '一键造数']) {
    assert.equal(await page.getByRole('button', { name }).first().isDisabled(), true)
  }
  assert.ok(!writes.some(path => path.includes('/demo/')))
  assert.deepEqual(errors, [])
  console.log('PASS 演示写入默认关闭，未发起造数请求', new Date().toISOString())
} finally {
  await browser.close()
}
