// 本地构建，所有请求在浏览器内拦截。客户、额度、预警均为测试夹具。
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { createRequire } from 'node:module'
import { extname, join } from 'node:path'

const { chromium } = createRequire(import.meta.url)('playwright')
const root = process.argv[2] || 'dist'
const browser = await chromium.launch()
const user = { userId: 1, username: 'admin', realName: '系统管理员', roles: ['ADMIN'] }
const quota = {
  customerId: 'QA_CUSTOMER_01', customerName: '本地测试客户', quotaId: 99, quotaType: 'COMPREHENSIVE',
  quotaLevel: 'CUSTOMER', quotaStatus: 'ACTIVE', allocationMode: null, includedInTotal: true,
  totalQuota: 50000000, usedQuota: 21000000, frozenQuota: 0, availableQuota: 29000000,
  availableExposure: 29000000, mitigantDeducted: 0, revolving: true, expireDate: '2027-12-28'
}
const types = { '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html; charset=utf-8', '.svg': 'image/svg+xml' }

async function exercise(width, theme) {
  const page = await browser.newPage({ viewport: { width, height: 937 } })
  const errors = []
  page.setDefaultTimeout(8000)
  page.on('pageerror', e => errors.push(e.message))
  await page.addInitScript(({ user, theme }) => {
    localStorage.setItem('token', 'local-fixture')
    localStorage.setItem('vuex', JSON.stringify({ user }))
    localStorage.setItem('uqms-theme', theme)
    localStorage.removeItem('uqms_active_role_view')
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
      } catch { return route.abort() }
    }
    let data = []
    if (request.method() !== 'GET') errors.push(request.method() + ' ' + pathname)
    if (pathname.endsWith('/auth/me')) data = user
    if (pathname.endsWith('/customers')) data = { list: [], total: 0 }
    if (pathname.endsWith('/quotas')) data = searchParams.has('page') ? { list: [quota], total: 1, summary: quota, pageSummary: quota } : [quota]
    if (pathname.endsWith('/dashboard/summary')) data = {
      totalQuota: 50000000, usedQuota: 21000000, frozenQuota: 0, availableQuota: 29000000,
      customerCount: 1, pendingApprovals: 0,
      filterBasis: {
        asOfDate: '2026-12-29', canonicalNote: '仅计有效顶层额度', formulaVersion: 'v1-five-word-2026-12-22',
        totalRowCount: 1, includedRowCount: 1, excludedRowCount: 0, excludedByReason: {}
      }
    }
    if (pathname.includes('/dashboard/customer-types') || pathname.endsWith('/customers/type-stats')) {
      data = { GROUP: 4, ENTERPRISE: 11 }
    }
    if (pathname.endsWith('/risk-warnings/summary')) data = {
      activeCount: 1, total: 1, holdTimeoutCount: 0, holdTimeoutAlerts: [],
      statusCounts: { UNHANDLED: 1, HANDLING: 0, HANDLED: 0, IGNORED: 0 },
      activeWarnings: [{
        warningId: 7, warningType: 'FINANCIAL', riskLevel: 'HIGH', customerId: quota.customerId,
        customerName: quota.customerName, quotaId: 99, warningStatus: 'UNHANDLED', warningTitle: '本地预警夹具'
      }]
    }
    if (pathname.endsWith('/quotas/expiring') || pathname.includes('expiring')) data = []
    return route.fulfill({ json: { code: 200, message: 'ok', data } })
  })
  const visit = path => page.goto('http://127.0.0.1/#/' + path)
  const bodyText = () => page.evaluate(() => document.body.innerText)
  try {
    // UQMS-09/10：工作台无版本串/SQL，集团汉化，管理员默认视角。
    await visit('dashboard')
    await page.waitForTimeout(800)
    let text = await bodyText()
    assert.ok(!text.includes('v1-five-word'), '脚注不应透出版本串')
    assert.ok(!text.includes('warning_status IN'), '不应透出 SQL 口径')
    assert.ok(text.includes('额度生命周期'), '导航应统一为额度生命周期')

    // UQMS-09：预警类型汉化。
    await visit('alerts')
    await page.getByText('财务预警').waitFor()
    text = await bodyText()
    assert.ok(!text.includes('FINANCIAL') && !text.includes('PRE_OCCUPY'), '预警页不应透出枚举')

    // UQMS-10/11：台账标题统一，演示徽章只剩一处。
    await visit('quota')
    await page.getByRole('heading', { name: '额度台账' }).waitFor()
    assert.equal(await page.locator('.demo-only-badge:visible').count(), 1, '台账演示徽章应去重为一处')

    // UQMS-10/11/18：预检标题统一、徽章一处、期限带单位。
    await visit('preflight')
    await page.getByRole('heading', { name: '业务前预检试算', exact: true }).waitFor()
    assert.equal(await page.locator('.demo-only-badge:visible').count(), 1, '预检演示徽章应去重为一处')
    await page.getByText('授信期限（月）').waitFor()
    text = await bodyText()
    assert.ok(!text.includes('CONFIRMED_ONLY'), '敞口口径不应透出枚举')

    // UQMS-15：生命周期分配模式空值无绿色胶囊，可用金额紧凑格式与复合条一致。
    await visit('lifecycle')
    await page.getByText('本地测试客户').first().waitFor()
    const allocCell = page.locator('.el-table__row').first().locator('td').nth(2)
    assert.equal((await allocCell.innerText()).trim(), '—')
    assert.equal(await allocCell.locator('.el-tag').count(), 0, '空值不应有语义色胶囊')
    text = await bodyText()
    assert.ok(text.includes('¥2900.00万'), '可用敞口应与复合条同为紧凑格式')
    assert.ok(!text.includes('COMPREHENSIVE'), '额度类型应汉化')

    assert.deepEqual(errors, [], errors.join('; '))
    console.log(`PASS qaBatchD ${width} ${theme}`)
  } finally {
    await page.close()
  }
}

for (const width of [1280, 1920]) {
  for (const theme of ['light', 'dark']) await exercise(width, theme)
}
await browser.close()
console.log('PASS qaBatchD browser all')
