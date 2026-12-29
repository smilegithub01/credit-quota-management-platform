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
  quotaStatus: 'ACTIVE', includedInTotal: true, mitigantDeducted: 0
}
const inactive = {
  ...active, quotaId: 22, customerId: 'CUT22', totalQuota: 550000000, availableQuota: 0,
  mitigantDeducted: null, quotaStatus: 'INACTIVE', includedInTotal: false, exclusionReason: 'INACTIVE'
}
const filterBasis = {
  asOfDate: '2026-12-28', totalRowCount: 2, includedRowCount: 1, excludedRowCount: 1,
  excludedByReason: { INACTIVE: 1, EXPIRED: 0, FROZEN: 0, CHILD_DUPLICATE: 0, OTHER: 0 },
  formulaVersion: 'v1', canonicalNote: '有效顶层额度'
}
const summary = { ...active, filterBasis }
const empty = {
  totalQuota: 0, usedQuota: 0, availableQuota: 0, frozenQuota: 0,
  filterBasis: {
    ...filterBasis, totalRowCount: 0, includedRowCount: 0, excludedRowCount: 0,
    excludedByReason: { ...filterBasis.excludedByReason, INACTIVE: 0 }
  }
}
const cutSummary = { ...empty, filterBasis: { ...filterBasis, totalRowCount: 1, includedRowCount: 0 } }
const activeSummary = { ...active, filterBasis: { ...empty.filterBasis, totalRowCount: 1, includedRowCount: 1 } }
let missingProduct = false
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
        ? { total: 2, list: [active, inactive], summary, pageSummary: summary, otherPagesSummary: empty, outsideFilterSummary: empty }
        : [active, inactive]
      if (searchParams.get('customerId') === 'CUT22') {
        data = { total: 1, list: [inactive], summary, pageSummary: cutSummary, otherPagesSummary: empty, outsideFilterSummary: activeSummary }
      }
    }
    if (pathname.endsWith('/views/groups')) {
      data = { ...summary, groups: [], singleSummary: summary, groupSummary: empty, multiGroupSummary: empty, unlinkedSummary: empty }
    }
    if (pathname.endsWith('/views/layers')) {
      data = { summary, quotas: [active, inactive], customers: [active, { ...inactive, ...empty }],
        levelSummaries: { PRODUCT: summary }, customerSummary: summary, missingCustomerSummary: empty }
    }
    if (pathname.endsWith('/views/customers/C1/drilldown')) {
      data = { customerId: 'C1', quotaSummary: activeSummary, quotaTree: [active] }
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
        requestAmount: 900000, rules: [], candidates: [],
        hierarchyTrace: [{ ...active, targetNode: true, requestedExposure: 700000, mitigantDeducted: 120000 }]
      }
    }
    if (pathname.endsWith('/quotas/preflight-check') && missingProduct) {
      data = { ...data, decision: 'BLOCK', verdict: 'BLOCK', quotaId: null, blockedLayer: 'PRODUCT', hierarchyTrace: [],
        summary: '品种分项层（流动资金贷款）：当前客户与币种下没有匹配的产品额度。',
        layerResults: [{ layerCode: 'PRODUCT', layerName: '品种分项', status: 'BLOCK', note: '没有匹配的产品额度' }] }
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

const checkTheme = async (dark, selectors) => {
  await page.locator('.theme-switch__btn:visible').nth(dark ? 1 : 0).click()
  await page.mouse.move(0, 0)
  const metrics = await page.evaluate(async names => {
    await new Promise(resolve => requestAnimationFrame(resolve))
    await Promise.allSettled(document.getAnimations()
      .filter(animation => animation instanceof CSSTransition).map(animation => animation.finished))
    const luminance = color => {
      const channels = color.match(/[0-9.]+/g).slice(0, 3).map(n => Number(n) / 255)
        .map(c => c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4)
      return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2]
    }
    const ratios = names.map(selector => {
      const el = document.querySelector(selector)
      const fg = luminance(getComputedStyle(el).color)
      let parent = el
      while (parent && getComputedStyle(parent).backgroundColor === 'rgba(0, 0, 0, 0)') parent = parent.parentElement
      const bg = luminance(getComputedStyle(parent).backgroundColor)
      return [selector, (Math.max(fg, bg) + 0.05) / (Math.min(fg, bg) + 0.05)]
    })
    return { colors: ['.content', '.kpi, .table-area'].map(name => getComputedStyle(document.querySelector(name)).backgroundColor), ratios }
  }, selectors)
  assert.deepEqual(metrics.colors, dark ? ['rgb(13, 17, 23)', 'rgb(22, 27, 34)'] : ['rgb(246, 248, 250)', 'rgb(255, 255, 255)'])
  for (const [selector, ratio] of metrics.ratios) assert.ok(ratio >= 4.5, selector + ' contrast ' + ratio)
  console.log('PASS', dark ? 'dark' : 'light', 'minimum contrast', Math.min(...metrics.ratios.map(([, value]) => value)).toFixed(2))
}

const visit = async path => page.goto('http://127.0.0.1:9901/#/' + path)
try {
  await visit('login')
  await page.locator('input').first().fill('local')
  await page.locator('input[type=password]').fill('fixture')
  await page.locator('.login-button').click()
  await page.waitForURL('**/#/dashboard')
  const note = page.locator('.dashboard-filter-basis')
  await note.getByText(/共 2 行，纳入 1，排除 1/).waitFor()
  const basisText = await note.locator('.fbn-text').innerText()
  for (const part of ['停用 1', '冻结 0', '过期 0', '子项去重 0']) assert.ok(basisText.includes(part))
  // UQMS-14 客户数移至概览行，四个金额均须与汇总接口一致。
  assert.deepEqual(await page.locator('.kpi__value').allTextContents(),
    ['¥30,000,000.00', '¥8,000,000.00', '¥1,000,000.00', '¥21,000,000.00'])
  const kpiSelectors = ['.kpi__value', '.kpi__label', '.dashboard-filter-basis .fbn-text', '.theme-switch__btn.is-active']
  await checkTheme(true, kpiSelectors)
  await checkTheme(false, kpiSelectors)
  await page.setViewportSize({ width: 390, height: 844 })
  // matchMedia 通知后 Vue 才卸载桌面侧栏，等布局生效再测量。
  await page.locator('.sidebar').waitFor({ state: 'detached' })
  assert.ok(await page.locator('.kpi__value').evaluateAll(nodes =>
    nodes.length === 4 && nodes.every(el => el.clientWidth > 0 && el.scrollWidth <= el.clientWidth)))
  await page.setViewportSize({ width: 1440, height: 950 })
  await page.locator('.sidebar').waitFor()
  console.log('PASS 工作台精确金额及过滤原因')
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
  await page.locator('.table-area .qcb-missing').filter({ hasText: '数据缺失' }).first().waitFor()
  console.log('PASS 额度台账明细、脚注、页小计、写入口标识')

  assert.equal(await page.locator('.table-caliber-bar .fbn-text').first().innerText(), basisText)
  const tableSelectors = ['.quota-subtotals td', '.quota-subtotals thead th', '.search-area .el-button--primary', '.table-area .status-tag', '.table-area .qcb-badge']
  await checkTheme(true, tableSelectors)
  await checkTheme(false, tableSelectors)
  assert.equal(await page.locator('.table-caliber-bar .fbn-text').first().innerText(), basisText)
  await page.locator('.search-area input').first().fill('CUT22')
  await page.locator('.search-area input').first().press('Enter')
  await page.getByText(/客户 CUT22 · 类型 全部 · 状态 全部/).waitFor()
  const subtotal = page.getByRole('table', { name: '账本对账' })
  assert.equal(await subtotal.getByRole('row').filter({ hasText: '本页合计' }).getByText('¥0.00').count(), 4)
  assert.match(await subtotal.getByRole('row').filter({ hasText: '筛选外' }).innerText(), /21,000,000.00/)
  assert.doesNotMatch(await footer.innerText(), /550,000,000|21,000,000/)
  console.log('PASS CUT22 筛选状态、零贡献、筛选外对账桶')
  await visit('query')
  await page.getByText('三层全景视图').click()
  await page.getByRole('table', { name: '分项贡献' }).getByText('¥21,000,000.00').waitFor()
  const layer = page.locator('#pane-layers')
  await layer.locator('.el-table__footer').getByText('明细合计').waitFor()
  assert.match(await layer.locator('.el-table__footer').innerText(), /8,000,000.00/)
  await layer.getByText('客户层贡献').click()
  await layer.locator('.el-table__footer').getByText('客户合计').waitFor()
  await layer.getByRole('button', { name: '下钻' }).first().click()
  await page.getByRole('table', { name: '客户对账' }).getByText('¥21,000,000.00').waitFor()
  await page.setViewportSize({ width: 390, height: 844 })
  const drawer = page.locator('.el-drawer').filter({ has: page.getByRole('table', { name: '客户对账' }) })
  await page.locator('.sidebar').waitFor({ state: 'detached' })
  await drawer.evaluate(async el => {
    await new Promise(resolve => requestAnimationFrame(resolve))
    await Promise.allSettled(el.getAnimations().map(animation => animation.finished))
  })
  const bounds = await drawer.boundingBox()
  assert.ok(bounds && bounds.width > 0 && bounds.width <= 390)
  await page.setViewportSize({ width: 1800, height: 1100 })
  await page.locator('.sidebar').waitFor()
  console.log('PASS 限额层、客户层、客户下钻小计')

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
  const ghost = page.locator('.ghost-bar-card .qcb-seg--ghost')
  await ghost.waitFor()
  assert.ok(Math.abs(parseFloat(await ghost.evaluate(el => el.style.width)) - 700000 / 30000000 * 100) < 0.001)
  await page.locator('.ghost-bar-card .qcb-seg--mitigant').waitFor()
  missingProduct = true
  await page.getByText('立即执行预检试算').first().click()
  await page.locator('.verdict-headline').filter({ hasText: '品种分项层' }).waitFor()
  await page.locator('.recon-table--layers').getByText('阻断', { exact: true }).waitFor()
  assert.doesNotMatch(await page.locator('.recon-table--layers').innerText(), /¥0|无挂接/)
  console.log('PASS 预检结论及批复层缺口、无金额的品种层阻断')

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
