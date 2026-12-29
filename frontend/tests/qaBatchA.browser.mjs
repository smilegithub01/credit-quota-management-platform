// 使用本地构建和接口夹具。所有请求均由 Playwright 拦截，不访问部署环境。
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { createRequire } from 'node:module'
import { extname, join } from 'node:path'

const { chromium } = createRequire(import.meta.url)('playwright')
const root = process.argv[2] || 'dist'
const browser = await chromium.launch()
const user = { userId: 1, id: 1, username: 'admin', realName: '本地管理员', roles: ['ADMIN'] }
const product = { productCode: 'QA_PRODUCT', productName: '本地产品', status: 'ACTIVE', maxSingleRatio: 0.5 }
const processes = ['P202611002', 'P202611001', 'P202611003'].map((processId, i) => ({
  processId, processStatus: 'COMPLETED', processName: '产品额度调整申请', businessType: 'QUOTA_ADJUST',
  businessId: 'Q' + i, currentAssignee: '本地用户', currentNode: i === 2 ? '部门负责人审批' : '风控复核',
  startTime: '2026-11-18T09:00', endTime: i ? '2026-11-19T09:30' : null
}))
const running = { ...processes[0], processId: 'RUN1', processStatus: 'RUNNING' }
const warnings = Array.from({ length: 7 }, (_, i) => ({ warningId: i + 1, customerName: '客户' + i, warningMessage: '本地预警' }))
const items = [
  { id: 1, title: '请关注该集团成员授信额度剩余可用余量', summary: '请核对当前预警关联的授信用户' },
  { id: 2, title: '请关注该客户近期可用余量', summary: '请复核并通知相关用户', impact: '未返回量化值' },
  { id: 3, title: '本地监测', summary: '本地归因', impact: 0 }
]
const types = { '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html; charset=utf-8', '.svg': 'image/svg+xml' }

async function exercise(width, theme) {
  const page = await browser.newPage({ viewport: { width, height: 937 } })
  page.setDefaultTimeout(6000)
  const errors = []
  const queries = []
  const calls = []
  let rows = processes
  let frozenQuota = 4000000
  page.on('pageerror', e => errors.push(e.message))
  await page.addInitScript(({ user, theme }) => {
    localStorage.setItem('token', 'local-fixture')
    localStorage.setItem('vuex', JSON.stringify({ user }))
    localStorage.setItem('uqms-theme', theme)
    if (!localStorage.getItem('uqms_active_role_view')) localStorage.setItem('uqms_active_role_view', 'handler')
  }, { user, theme })
  await page.route('**/*', async route => {
    const request = route.request()
    const { hostname, pathname, searchParams } = new URL(request.url())
    if (hostname !== '127.0.0.1') return route.abort()
    if (!pathname.startsWith('/api/')) {
      const file = pathname === '/' ? 'index.html' : pathname
      try {
        return await route.fulfill({
          body: await readFile(join(root, file)),
          contentType: types[extname(file)] || 'application/octet-stream'
        })
      } catch {
        return route.abort()
      }
    }
    calls.push(pathname)
    if (request.method() !== 'GET') errors.push(request.method() + ' ' + pathname)
    const count = rows.filter(row => row.processStatus === 'RUNNING').length
    let data = []
    if (pathname.endsWith('/auth/me')) data = user
    if (pathname.endsWith('/fusion/rules')) data = [{ ruleCode: 'TEST', ruleName: '本地策略', enabled: true }]
    if (/\/product-quotas(\/active)?$/.test(pathname)) data = [product]
    if (pathname.endsWith('/dashboard/summary')) data = {
      totalQuota: 1448600001, usedQuota: 272053247, frozenQuota, availableQuota: 1172546754,
      customerCount: 15000, pendingApprovals: count, unhandledWarnings: warnings.length, holdTimeoutCount: 0
    }
    if (pathname.endsWith('/dashboard/quota-trend')) {
      data = Array.from({ length: 7 }, (_, i) => ({ date: '2026-12-' + (23 + i), amount: 0 }))
    }
    if (pathname.endsWith('/dashboard/risk-distribution')) data = { LOW: 6, MEDIUM: 2, HIGH: 1, CRITICAL: 1 }
    if (pathname.endsWith('/dashboard/customer-types')) data = { ENTERPRISE: 12000, INDIVIDUAL: 3000 }
    if (pathname.endsWith('/ai/insights')) data = { items }
    if (pathname.endsWith('/risk-warnings/summary')) data = { activeCount: warnings.length, activeWarnings: warnings }
    if (pathname.endsWith('/approval-processes')) {
      const status = searchParams.get('status')
      if (searchParams.has('page')) queries.push(status)
      const list = rows.filter(row => !status || row.processStatus === status)
      data = { list, total: list.length }
    }
    if (pathname.endsWith('/nodes')) {
      data = [{ nodeId: 1, nodeName: '初审', nodeStatus: 'COMPLETED', endTime: '2026-11-18T10:10' }]
    }
    return route.fulfill({ json: { code: 200, message: 'ok', data } })
  })
  const visit = path => page.goto('http://127.0.0.1/#/' + path)
  const button = name => page.getByRole('button', { name, exact: true })
  const inspect = async name => {
    await page.evaluate(async () => {
      await document.fonts.ready
      await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)))
    })
    const layout = await page.evaluate(() => {
      const overflows = el => el.scrollWidth > el.clientWidth + 1
      const clipped = el => {
        const rect = el.getBoundingClientRect()
        return rect.left < 0 || rect.right > innerWidth + 1 || overflows(el)
      }
      const tables = Array.from(document.querySelectorAll('.el-table__body-wrapper .el-scrollbar__wrap'))
        .filter(el => el.clientWidth && overflows(el))
        .map(el => {
          const cells = Array.from(el.querySelectorAll('tr:first-child > td'))
          const fixed = cells.find(cell => getComputedStyle(cell).position === 'sticky')
          const edge = fixed?.getBoundingClientRect().left
          const covered = cells.find(cell => {
            const box = cell.getBoundingClientRect()
            return box.left < edge && box.right > edge + 1
          })
          return { visible: el.clientWidth, scroll: el.scrollWidth, covered: covered?.innerText }
        })
      return {
        theme: document.documentElement.dataset.theme,
        overflow: [document.documentElement, document.querySelector('.content')].some(overflows),
        clipped: Array.from(document.querySelectorAll('.content button.el-button--primary, .kpi__value, .risk-legend li, .customer-types'))
          .filter(el => el.clientWidth && clipped(el)).map(el => el.innerText),
        tables
      }
    })
    assert.equal(layout.theme, theme)
    assert.equal(layout.overflow, false, name)
    assert.deepEqual(layout.clipped, [], name)
    if (layout.tables.length) console.log('表格内部滚动', width, theme, name, JSON.stringify(layout.tables))
  }

  try {
    await visit('dashboard')
    await page.locator('.risk-ring').waitFor()
    await page.locator('.ib-card').first().waitFor()
    await page.getByText('¥4,000,000.00', { exact: true }).waitFor()
    await inspect('dashboard')
    // UQMS-04 交易发生额不能补成日终余额，客户计数独立于条形槽。
    assert.equal(calls.some(path => path.endsWith('/quota-trend')), false)
    assert.equal(await page.locator('#quota-trend-chart').count(), 0)
    assert.match(await page.locator('.trend-empty').innerText(), /暂无历史快照/)
    assert.deepEqual(await page.locator('.customer-types strong').allTextContents(), ['12000', '3000'])
    assert.ok(await page.locator('.customer-types').evaluate(el =>
      el.querySelector('.customer-track').getBoundingClientRect().right < el.querySelector('strong').getBoundingClientRect().left))

    // UQMS-14
    assert.match(await page.locator('.dashboard .page-head__desc').innerText(), /日 星期/)
    assert.deepEqual(await page.locator('.kpi__value').allTextContents(),
      ['¥1,448,600,001.00', '¥272,053,247.00', '¥4,000,000.00', '¥1,172,546,754.00'])
    const tops = await page.locator('.kpi-row .kpi__delta').evaluateAll(nodes => nodes.map(el => el.getBoundingClientRect().top))
    assert.equal(new Set(tops).size, 1)
    assert.equal(await page.locator('.risk-ring strong').innerText(), '10')
    assert.match(await page.locator('.risk-ring').evaluate(el => getComputedStyle(el).backgroundImage), /conic-gradient/)
    assert.deepEqual(await page.locator('.risk-legend li').allTextContents(),
      ['低风险660.0%', '中风险220.0%', '高风险110.0%', '危急风险110.0%'])
    assert.doesNotMatch(await page.locator('.ib-grid').innerText(), /未返回量化值/)
    assert.deepEqual(await page.locator('.ib-stage dd.tabular').allTextContents(), ['0'])
    assert.ok(await page.locator('.ib-stage dd').evaluateAll(fields => fields.every(field => {
      const lines = new Map()
      const walker = document.createTreeWalker(field, NodeFilter.SHOW_TEXT)
      const range = document.createRange()
      while (walker.nextNode()) {
        const node = walker.currentNode
        for (let i = 0; i < node.length; i++) {
          range.setStart(node, i)
          range.setEnd(node, i + 1)
          const y = range.getBoundingClientRect().y
          lines.set(y, (lines.get(y) || 0) + 1)
        }
      }
      return lines.size <= 1 || Math.min(...lines.values()) > 1
    })), '洞察单字成行')
    const activeTab = page.locator('.todo-tabs .el-tabs__item.is-active')
    assert.equal(await activeTab.innerText(), '风险预警 (7)')

    // UQMS-03 两个入口均以 RUNNING 查询，全量列表仍可从重置进入。
    await page.getByRole('tab', { name: '运维复核 (0)' }).click()
    await page.getByText('暂无进行中流程').waitFor()
    await Promise.all([
      page.waitForResponse(response => response.url().includes('/approval-processes?')),
      page.locator('.fusion-row').getByText('查看全部').click()
    ])
    await page.locator('.approval-list-container .el-table__empty-text').waitFor()
    assert.equal(queries.at(-1), 'RUNNING')
    await button('重置').click()
    const approvals = button('批准')
    await approvals.first().waitFor()
    assert.equal(queries.at(-1), null)
    assert.equal(await approvals.count(), 3)
    await inspect('approval')
    // UQMS-02
    for (const node of await approvals.all()) {
      assert.equal(await node.isDisabled(), true)
      await node.hover()
      await page.waitForTimeout(180)
      const disabled = await node.evaluate(el => {
        const css = getComputedStyle(el)
        const sample = document.createElement('span')
        el.appendChild(sample)
        sample.style.backgroundColor = 'var(--track)'
        const neutral = getComputedStyle(sample).backgroundColor
        sample.remove()
        return css.backgroundColor === neutral && css.cursor === 'not-allowed'
      })
      assert.equal(disabled, true)
    }
    assert.equal(await page.locator('.approval-list-container .el-table__row').filter({ hasText: '流程已结束' }).count(), 3)
    for (const [index, end] of ['—', '2026-11-19 09:30'].entries()) {
      await button('详情').nth(index).click()
      const detail = page.locator('.process-detail-content')
      await detail.getByText('初审', { exact: true }).waitFor()
      assert.equal(await detail.locator('.el-descriptions__label').filter({ hasText: '结束时间' })
        .locator('xpath=following-sibling::td[1]').innerText(), end)
      assert.match(await detail.innerText(), /流程已结束/)
      await button('关闭').click()
      await detail.waitFor({ state: 'hidden' })
    }
    rows = [...processes, running]
    frozenQuota = null
    await visit('dashboard')
    await page.getByRole('tab', { name: '运维复核 (1)' }).waitFor()
    assert.equal(await activeTab.innerText(), '运维复核 (1)')
    assert.equal(await page.locator('.kpi__value').nth(2).innerText(), '—')
    await page.locator('.action-card').filter({ hasText: '进行中流程' }).click()
    await approvals.first().waitFor()
    assert.equal(queries.at(-1), 'RUNNING')
    assert.equal(await approvals.count(), 1)
    assert.equal(await approvals.first().isEnabled(), true)
    assert.match(await page.locator('.el-table__row').first().innerText(), /风控复核/)

    // UQMS-01 管理员账号在经办视角只能看快照，切换管理员视角才可进入实际配置。
    await visit('rules')
    const config = button('配置产品规则')
    await button('查看产品规则（只读）').click()
    await page.getByText('QA_PRODUCT').waitFor()
    assert.match(page.url(), /#\/rules$/)
    assert.equal(await config.count(), 0)
    await inspect('rules-readonly')
    await page.evaluate(() => localStorage.setItem('uqms_active_role_view', 'admin'))
    await page.reload()
    await config.waitFor()
    await inspect('rules-admin')
    await config.click()
    await page.getByText('QA_PRODUCT').waitFor()
    await button('新增产品配置').waitFor()
    assert.match(page.url(), /#\/quota\/product-config$/)
    await inspect('product-config')
    assert.deepEqual(errors, [])
    console.log('PASS UQMS-01/02/03/04/14', width, theme)
  } finally {
    await page.close()
  }
}

try {
  for (const width of [1280, 1920]) {
    for (const theme of ['light', 'dark']) await exercise(width, theme)
  }
} finally {
  await browser.close()
}
