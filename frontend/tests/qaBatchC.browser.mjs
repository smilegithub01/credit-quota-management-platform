// 本地构建，所有请求在浏览器内拦截。客户、预警均为测试夹具。
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { createRequire } from 'node:module'
import { extname, join } from 'node:path'

const { chromium } = createRequire(import.meta.url)('playwright')
const root = process.argv[2] || 'dist'
const browser = await chromium.launch()
const user = { userId: 1, username: 'admin', realName: '本地管理员', roles: ['ADMIN'] }
const customer = {
  customerId: 'QA_CUSTOMER_01', customerName: '本地测试客户股份有限公司', customerType: 'ENTERPRISE',
  customerLevel: 'AAA', phone: '00000000000', status: 'ACTIVE', registeredCapital: 0,
  legalRepresentative: '', createdTime: '2026-12-28T19:12'
}
const quota = {
  customerId: customer.customerId, quotaId: 99, quotaType: 'WORKING_CAPITAL', quotaStatus: 'ACTIVE',
  includedInTotal: true, totalQuota: 1000000, usedQuota: 100000, frozenQuota: 0,
  availableQuota: 900000, mitigantDeducted: 0, revolving: true, expireDate: '2027-12-28'
}
const types = { '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html; charset=utf-8', '.svg': 'image/svg+xml' }

async function exercise(width, theme) {
  const page = await browser.newPage({ viewport: { width, height: 937 } })
  const errors = []
  const writes = []
  let warningStatus = 'UNHANDLED'
  page.setDefaultTimeout(8000)
  page.on('pageerror', e => errors.push(e.message))
  await page.addInitScript(({ user, theme }) => {
    localStorage.setItem('token', 'local-fixture')
    localStorage.setItem('vuex', JSON.stringify({ user }))
    localStorage.setItem('uqms-theme', theme)
    localStorage.setItem('uqms_active_role_view', 'admin')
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
    if (pathname.endsWith('/risk-warnings/summary')) {
      data = {
        activeCount: 1, total: 1, holdTimeoutCount: 0, holdTimeoutAlerts: [],
        statusCounts: { UNHANDLED: warningStatus === 'UNHANDLED' ? 1 : 0, HANDLING: warningStatus === 'HANDLING' ? 1 : 0, HANDLED: 0, IGNORED: 0 },
        activeWarnings: [{
          warningId: 7, warningType: 'FINANCIAL', riskLevel: 'HIGH', customerId: customer.customerId,
          customerName: customer.customerName, quotaId: null, warningStatus,
          warningTitle: '本地预警夹具', handler: warningStatus === 'HANDLING' ? 'admin' : ''
        }]
      }
    } else if (/\/risk-warnings\/7\/handle$/.test(pathname)) {
      const body = request.postDataJSON()
      writes.push({ expectedStatus: searchParams.get('expectedStatus'), body })
      warningStatus = body.warningStatus
      data = { warningId: 7, warningStatus, handler: 'admin' }
    } else if (request.method() !== 'GET') {
      errors.push(request.method() + ' ' + pathname)
    }
    if (pathname.endsWith('/auth/me')) data = user
    if (pathname.endsWith('/customers')) data = { list: [customer], total: 1 }
    if (pathname.endsWith('/quotas')) data = { list: [quota], total: 1, summary: quota, pageSummary: quota }
    if (pathname.endsWith('/views/groups')) {
      await new Promise(resolve => setTimeout(resolve, 700))
      data = { groups: [] }
    }
    return route.fulfill({ json: { code: 200, message: 'ok', data } })
  })
  const visit = path => page.goto('http://127.0.0.1/#/' + path)
  try {
    // UQMS-08/16：预警认领走真实接口（夹具拦截），建议列完整、客户编号无 #—。
    await visit('alerts')
    await page.getByText('本地预警夹具').waitFor()
    assert.equal(await page.getByText('#—').count(), 0, '不应出现 #—')
    await page.getByRole('button', { name: '认领', exact: true }).click()
    await page.locator('.el-message-box').getByRole('button', { name: '确定' }).click()
    await page.getByRole('button', { name: '处理', exact: true }).waitFor()
    assert.deepEqual(writes[0], { expectedStatus: 'UNHANDLED', body: { warningStatus: 'HANDLING' } })
    await page.getByRole('button', { name: '处理', exact: true }).click()
    const submit = page.getByRole('button', { name: '提交处理' })
    assert.equal(await submit.isDisabled(), true, '处理结果为空时提交应禁用')
    await page.getByPlaceholder('填写核查结论与处置结果').fill('本地核查完成')
    await submit.click()
    for (let i = 0; i < 50 && writes.length < 2; i++) await page.waitForTimeout(100)
    assert.equal(writes.length, 2, '处理请求应发出')
    assert.equal(writes[1].expectedStatus, 'HANDLING')
    assert.equal(writes[1].body.handleResult, '本地核查完成')

    // UQMS-07：新建额度客户远程搜索 + 总额度校验。
    await visit('quota')
    await page.getByRole('button', { name: /新建额度/ }).click()
    const dialog = page.locator('.el-dialog:visible')
    await dialog.locator('.el-form-item').filter({ hasText: '输入客户编号或名称' }).locator('.el-select').click()
    await page.locator('.el-select-dropdown:visible').getByText(/本地测试客户/).click()
    const total = dialog.getByPlaceholder('请输入大于 0 的金额')
    await total.fill('0')
    await total.blur()
    await dialog.getByText(/总额度必须大于 0|请输入总额度/).waitFor()
    await total.fill('-500')
    await total.blur()
    await dialog.getByText(/总额度必须大于 0/).waitFor()
    await total.fill('1000')
    await page.waitForFunction(() => !document.querySelector('.el-dialog .el-form-item__error'))
    await dialog.getByRole('button', { name: '取消' }).click()

    // UQMS-13：客户空值统一 —，不再出现「数据缺失」。
    await visit('customer')
    await page.getByText(customer.customerName).first().waitFor()
    assert.equal(await page.getByText('数据缺失').count(), 0)

    // UQMS-16/17：多维查询加载期不闪空文案，placeholder 完整，Spinner 不压空文案。
    await visit('query')
    const placeholder = await page.getByPlaceholder('客户编号（如 CUST0001）').getAttribute('placeholder')
    assert.equal(placeholder, '客户编号（如 CUST0001）')
    await page.waitForTimeout(150)
    const during = await page.evaluate(() => {
      const empty = [...document.querySelectorAll('.el-table__empty-text')]
        .map(el => ({ text: el.innerText, visible: getComputedStyle(el).visibility !== 'hidden' && el.offsetParent !== null }))
      return { empty, mask: !!document.querySelector('.el-loading-mask') }
    })
    assert.ok(!during.empty.some(e => e.visible && e.text.includes('暂无集团')), '加载期不应闪现空状态 ' + JSON.stringify(during))
    await page.getByText('暂无集团或客户额度数据').waitFor()

    assert.deepEqual(errors, [], errors.join('; '))
    console.log(`PASS qaBatchC ${width} ${theme}`)
  } finally {
    await page.close()
  }
}

for (const width of [1280, 1920]) {
  for (const theme of ['light', 'dark']) await exercise(width, theme)
}
await browser.close()
console.log('PASS qaBatchC browser all')
