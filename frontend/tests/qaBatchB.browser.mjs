// 本地构建，所有请求在浏览器内拦截。金额、名称、电话均为测试夹具。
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
  customerLevel: 'AAA', phone: '00000000000', status: 'ACTIVE', registeredCapital: 1200000000,
  legalRepresentative: '测试甲', createdTime: '2026-12-28T19:12'
}
const quota = {
  customerId: customer.customerId, quotaId: 99, quotaType: 'WORKING_CAPITAL', quotaStatus: 'ACTIVE',
  includedInTotal: true, totalQuota: 1448600001, usedQuota: 48463000, frozenQuota: 4000000,
  availableQuota: 1396137001, mitigantDeducted: 0, revolving: true, expireDate: '2027-12-28'
}
const product = {
  productName: '本地流动资金循环贷款', productCode: 'QA_WORKING_CAPITAL', status: 'ACTIVE',
  revolving: true, maxSingleRatio: 0.5, applicableLevels: ['CUSTOMER', 'PRODUCT'], defaultTermMonths: 12
}
const rule = {
  ruleCode: 'WHITELIST_TEMP_BYPASS', ruleName: '临时豁免额度白名单复核规则', category: 'LIMIT_CHECK',
  shareMode: 'SHARED', requiresReview: true, enabled: true, controlLevel: 'WHITELIST',
  thresholdValue: 100000, thresholdUnit: '元', description: '需复核审批记录与额度生效范围'
}
const approval = {
  processId: 'P202611002', processStatus: 'RUNNING', processName: '集团客户流动资金贷款产品额度调整申请',
  businessId: 'Q202610001', businessType: 'QUOTA_ADJUST', currentNode: '风控复核',
  currentAssignee: '本地复核员', startTime: '2026-12-28T19:12'
}
const types = { '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html; charset=utf-8', '.svg': 'image/svg+xml' }

async function exercise(width, theme) {
  const page = await browser.newPage({ viewport: { width, height: 937 } })
  const errors = []
  const checks = []
  page.setDefaultTimeout(6000)
  page.on('pageerror', e => errors.push(e.message))
  await page.addInitScript(({ user, theme }) => {
    localStorage.setItem('token', 'local-fixture')
    localStorage.setItem('vuex', JSON.stringify({ user }))
    localStorage.setItem('uqms-theme', theme)
    localStorage.setItem('uqms_active_role_view', 'admin')
  }, { user, theme })
  await page.route('**/*', async route => {
    const request = route.request()
    const { hostname, pathname } = new URL(request.url())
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
    let data = []
    if (pathname.endsWith('/quotas/preflight-check')) {
      checks.push(request.postDataJSON())
      data = {
        customerId: customer.customerId, productType: product.productCode, requestAmount: checks.at(-1).amount,
        decision: 'PASS', verdict: 'PASS', summary: '本地试算通过', passCount: 0,
        layerResults: [], rules: [], candidates: [], hierarchyTrace: []
      }
    } else if (request.method() !== 'GET') errors.push(request.method() + ' ' + pathname)
    if (pathname.endsWith('/auth/me')) data = user
    if (pathname.endsWith('/customers')) data = { list: [customer], total: 1 }
    if (pathname.endsWith('/quotas')) data = { list: [quota], total: 1, summary: quota, pageSummary: quota }
    if (pathname.endsWith('/fusion/rules')) data = [rule]
    if (/\/product-quotas(\/active)?$/.test(pathname)) data = [product, { ...product, productCode: 'QA2' }]
    if (pathname.endsWith('/approval-processes')) data = {
      list: [approval, { ...approval, processId: 'P202611003', processStatus: 'COMPLETED' }], total: 2
    }
    return route.fulfill({ json: { code: 200, message: 'ok', data } })
  })
  const visit = path => page.goto('http://127.0.0.1/#/' + path)
  const button = name => page.getByRole('button', { name, exact: true })
  const settle = () => page.evaluate(async () => {
    await document.fonts.ready
    await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)))
  })
  const waitTransitions = async () => {
    await settle()
    await page.evaluate(() => Promise.allSettled(document.getAnimations()
      .filter(a => a instanceof CSSTransition).map(a => a.finished)))
  }
  const layout = async name => {
    await settle()
    const issues = await page.evaluate(() => {
      const problems = []
      const elements = document.querySelectorAll(
        'html, .content, .table-area, .table-wrap, .el-table__body-wrapper .el-scrollbar__wrap, ' +
        '.el-table .cell, .el-table .el-tag, .content button.el-button, .pane-form, .pf-form, .workbench-grid, ' +
        '.pane-form .el-select__placeholder'
      )
      for (const el of elements) {
        if (!el.clientWidth) continue
        const rect = el.getBoundingClientRect()
        if (rect.left < -1 || rect.right > innerWidth + 1 || el.scrollWidth > el.clientWidth + 1) {
          problems.push([el.className, el.innerText.slice(0, 20), el.clientWidth, el.scrollWidth])
        }
        if (el.matches('th .cell') && el.clientHeight > parseFloat(getComputedStyle(el).lineHeight) + 1) {
          problems.push('表头换行 ' + el.innerText)
        }
      }
      for (const cell of document.querySelectorAll('.el-table__row > td')) {
        if (getComputedStyle(cell).position === 'sticky') problems.push('固定列 ' + cell.innerText)
      }
      return problems
    })
    assert.deepEqual(issues, [], name + ' ' + JSON.stringify(issues))
  }
  const contrast = async locator => {
    await waitTransitions()
    const ratio = await locator.evaluate(el => {
      const luminance = css => {
        const [r, g, b] = css.match(/[\d.]+/g).slice(0, 3).map(Number).map(n => n / 255)
          .map(c => c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4)
        return r * 0.2126 + g * 0.7152 + b * 0.0722
      }
      let parent = el
      while (getComputedStyle(parent).backgroundColor === 'rgba(0, 0, 0, 0)') parent = parent.parentElement
      const bg = luminance(getComputedStyle(parent).backgroundColor)
      const fg = luminance(getComputedStyle(el).color)
      return (Math.max(bg, fg) + 0.05) / (Math.min(bg, fg) + 0.05)
    })
    assert.ok(ratio >= 4.5, locator + ' contrast ' + ratio)
    return +ratio.toFixed(2)
  }
  const table = page.locator('.el-table:visible').first()
  const first = table.locator('.el-table__row').first()
  const openTable = async (path, text) => {
    await visit(path)
    await first.getByText(text).first().waitFor()
    await layout(path)
  }
  const tip = text => page.locator('.el-popper').filter({ hasText: text })
  const toggle = page.locator('.copilot-toggle')
  const drawer = page.locator('.copilot-panel')
  const contentWidth = () => page.locator('.content').evaluate(el => el.clientWidth)
  const results = {}
  try {
    // UQMS-05 逐列检查，不允许靠页面 overflow:hidden 掩盖遮挡。
    await openTable('quota', quota.customerId)
    await first.getByText('¥48,463,000.00').waitFor()
    await table.locator('.el-table__footer').getByText('¥48,463,000.00').waitFor()
    await first.locator('summary').click()
    await first.getByText(/结 2027-12-28/).waitFor()
    await layout('quota-expanded')
    await openTable('customer', customer.phone)
    await first.getByText('查看').waitFor()
    await first.locator('.el-table__expand-icon').click()
    await table.getByText(customer.legalRepresentative).waitFor()
    await layout('customer-expanded')
    await openTable('rules', rule.ruleName)
    await first.getByText('需运维复核').waitFor()
    await first.getByText('共享', { exact: true }).waitFor()
    await first.locator('.el-table__expand-icon').click()
    await table.getByText(rule.description).waitFor()
    await layout('rules-expanded')

    // UQMS-19 长名称换行，操作可用性仍由流程状态决定。
    await openTable('approval', approval.processName)
    const name = first.getByText(approval.processName, { exact: true })
    results.nameWidth = await name.evaluate(el => el.clientWidth)
    const reject = button('驳回').first()
    assert.equal(await reject.isEnabled(), true)
    assert.equal(await button('驳回').last().isDisabled(), true)
    results.reject = await contrast(reject)
    await reject.hover()
    results.rejectHover = await contrast(reject)
    await reject.click()
    await page.getByPlaceholder('请输入审批意见（可选）').waitFor()
    await button('取消').click()
    await button('详情').first().click()
    await page.locator('.process-detail-content').getByText(approval.businessId).waitFor()
    await button('关闭').click()
    await page.locator('.process-detail-content').waitFor({ state: 'hidden' })

    // UQMS-05/12 双主题下测实际文字、菜单图标、主按钮和奇偶行操作格。
    await openTable('quota/product-config', product.productCode)
    await first.getByText('50%').waitFor()
    await page.mouse.move(0, 0)
    results.menu = await contrast(page.locator('.sidebar .el-menu-item.is-active'))
    results.icon = await contrast(page.locator('.sidebar .el-menu-item.is-active .el-icon').first())
    results.add = await contrast(button('新增产品配置'))
    results.search = await contrast(button('查询'))
    await button('查询').hover()
    results.searchHover = await contrast(button('查询'))
    assert.ok(await table.locator('.el-table__row').evaluateAll(rows => rows.length === 2 && rows.every(row =>
      getComputedStyle(row.cells[0]).backgroundColor === getComputedStyle(row.cells[row.cells.length - 1]).backgroundColor)))
    const switchMode = async dark => {
      await page.locator('.theme-switch__btn').nth(dark ? 1 : 0).click()
      assert.deepEqual(await page.evaluate(() => document.getAnimations()
        .filter(a => a instanceof CSSTransition && /color|shadow/.test(a.transitionProperty))
        .map(a => a.transitionProperty)), [])
      await settle()
      assert.equal(await page.locator('html').getAttribute('data-theme'), dark ? 'dark' : 'light')
    }
    await switchMode(theme === 'light')
    await switchMode(theme === 'dark')
    await page.evaluate(() => {
      const buttons = document.querySelectorAll('.theme-switch__btn')
      const i = document.documentElement.dataset.theme === 'dark' ? 1 : 0
      buttons[1 - i].click()
      buttons[i].click()
    })
    await settle()
    assert.equal(await page.locator('html.switching-theme').count(), 0)

    // UQMS-20 首次宽屏自动停靠，窄屏手动打开也不能改变内容宽度。
    if (width === 1920) {
      await page.locator('.copilot-panel.is-docked').waitFor()
      await button('加宽显示').click()
      await waitTransitions()
      await layout('product-docked-wide')
      await button('还原宽度').click()
      await waitTransitions()
      await button('收起协驾').click()
      await drawer.waitFor({ state: 'detached' })
      await layout('product-closed')
      await toggle.click()
      await page.locator('.copilot-panel.is-docked').waitFor()
      await page.setViewportSize({ width: 1280, height: 937 })
      await page.locator('.copilot-backdrop').waitFor()
      await button('收起协驾').click()
    }
    const before = await contentWidth()
    await toggle.hover()
    await tip('UQMS 智能协驾').waitFor()
    await toggle.click()
    await drawer.waitFor()
    await tip('UQMS 智能协驾').waitFor({ state: 'detached' })
    assert.equal(await contentWidth(), before)
    assert.equal(await drawer.evaluate(el => getComputedStyle(el).position), 'fixed')
    assert.equal(await button('停靠为常驻栏').count(), 0)
    await button('加宽显示').hover()
    await tip('加宽显示').waitFor()
    await button('加宽显示').click()
    await tip(/加宽显示|还原宽度/).waitFor({ state: 'detached' })
    await waitTransitions()
    assert.equal(await contentWidth(), before)
    await button('收起协驾').click()
    await drawer.waitFor({ state: 'detached' })
    await toggle.click()
    await page.locator('.copilot-backdrop').click({ position: { x: 10, y: 20 } })
    await drawer.waitFor({ state: 'detached' })
    results.overlayWidth = await contentWidth()
    assert.equal(results.overlayWidth, before)
    await toggle.hover()
    await tip('UQMS 智能协驾').waitFor()
    await visit('preflight')
    await tip('UQMS 智能协驾').waitFor({ state: 'detached' })
    if (width === 1920) await page.setViewportSize({ width, height: 937 })

    // UQMS-06 保留失焦后的负数，补正后再发送一次本地只读预检。
    await page.locator('.pane-form').getByText(customer.customerId, { exact: false }).first().waitFor()
    const run = page.locator('.btn-run')
    const input = page.getByPlaceholder('输入试算金额')
    await layout('preflight')
    await page.locator('.pane-form .el-select').nth(1).click()
    await page.getByRole('option').first().click()
    await page.locator('.field-caption').filter({ hasText: product.productCode }).waitFor()
    await layout('preflight-with-product')
    results.buttonBottom = await run.evaluate(el => {
      const box = el.getBoundingClientRect()
      const text = el.querySelector('span').getBoundingClientRect()
      const panel = el.closest('.pane-form').getBoundingClientRect()
      return text.left >= box.left && text.right <= box.right && box.right <= panel.right &&
        box.top > 0 && box.bottom <= innerHeight && document.querySelector('.content').scrollTop === 0
        ? Math.round(box.bottom) : null
    })
    assert.ok(results.buttonBottom)
    assert.equal(await run.isEnabled(), true)
    await page.locator('.pane-form .el-select').first().hover()
    await page.locator('.pane-form .el-select').first().locator('.el-select__clear').click()
    assert.equal(await run.isDisabled(), true)
    await page.locator('.run-trigger').hover()
    await tip('请选择客户或输入指定额度ID').waitFor()
    await page.getByPlaceholder('留空自动匹配').fill('99')
    await input.focus()
    assert.equal(await run.isEnabled(), true)
    await input.fill('-500')
    await input.blur()
    assert.equal(await input.inputValue(), '-500')
    await page.getByRole('alert').filter({ hasText: '大于 0' }).waitFor()
    assert.equal(await run.isDisabled(), true)
    await page.locator('.run-trigger').hover()
    await tip('大于 0').waitFor()
    assert.equal(checks.length, 0)
    await input.fill('0.01')
    await tip('大于 0').waitFor({ state: 'detached' })
    assert.equal(await page.locator('.amount-error').count(), 0)
    assert.equal(await run.isEnabled(), true)
    await run.click()
    await page.locator('.verdict-headline').waitFor()
    assert.deepEqual(checks.map(c => [c.amount, c.quotaId]), [[0.01, 99]])
    await layout('preflight-checked')
    assert.deepEqual(errors, [])
    console.log('PASS', width, theme, JSON.stringify(results))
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
