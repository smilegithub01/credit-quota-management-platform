/**
 * AI 协驾页面上下文与业务规则速问配置。
 * 仅提供前端路由语义映射与预设问题，不调用写接口，不影响后端状态。
 */

export const COPILOT_PAGE_LABELS = {
  '/dashboard': '全行工作台',
  '/quota': '额度台账',
  '/quota/product-config': '产品配置',
  '/query': '多维查询',
  '/preflight': '预检试算',
  '/lifecycle': '生命周期',
  '/recon': '对账差错中心',
  '/alerts': '预警中心',
  '/rules': '规则管理',
  '/approval': '审批中心',
  '/customer': '客户管理',
  '/risk': '风险监控',
  '/risk/monitor': '风险监控',
  '/risk/warning': '风险预警',
  '/demo': '演练台'
}

export const RULE_QUICK_PROMPTS = [
  {
    id: 'exposure',
    label: '敞口怎么算？一般押品能抵扣吗？',
    shortTag: '敞口',
    routes: ['/preflight', '/quota', '/query', '/dashboard']
  },
  {
    id: 'non_revolving',
    label: '非循环额度还款能恢复吗？',
    shortTag: '循环口径',
    routes: ['/lifecycle', '/quota', '/preflight', '/approval']
  },
  {
    id: 'group_limit',
    label: '集团限额与超限硬拦截规则是什么？',
    shortTag: '集团硬拦截',
    routes: ['/query', '/rules', '/preflight', '/alerts', '/quota']
  },
  {
    id: 'cp_lock',
    label: 'CP 硬拦截和锁桶触发条件有哪些？',
    shortTag: 'CP / 锁桶',
    routes: ['/rules', '/alerts', '/recon', '/lifecycle', '/preflight']
  },
  {
    id: 'caliber_story_sim',
    label: '主账本 STORY 和演练 SIM 口径怎么区分？',
    shortTag: '账本口径',
    routes: ['/demo', '/dashboard', '/recon', '/query', '/quota']
  },
  {
    id: 'maker_checker',
    label: '运维复核（Maker-Checker）覆盖哪些动作？',
    shortTag: '复核机制',
    routes: ['/approval', '/rules', '/recon', '/lifecycle']
  }
]

export const RULE_KEYWORDS = [
  '规则',
  '口径',
  '锁桶',
  '锁',
  '敞口',
  '押品',
  '缓释',
  '抵扣',
  '非循环',
  '循环',
  '还款',
  '恢复',
  '集团',
  '限额',
  '超限',
  '硬拦截',
  'CP',
  'STORY',
  'SIM',
  '主账本',
  '演练',
  'Maker-Checker',
  '运维复核',
  '复核',
  'UQMS-'
]

export function getPageLabel(path) {
  const clean = String(path || '').trim()
  if (COPILOT_PAGE_LABELS[clean]) return COPILOT_PAGE_LABELS[clean]
  if (clean.startsWith('/demo/')) return '演练台'
  if (clean.startsWith('/risk/')) return '风险监控'
  if (clean.startsWith('/quota/')) return '额度台账'
  return clean || '全行工作台'
}

export function detectCaliber(route) {
  const path = String((route && route.path) || '')
  const query = (route && route.query) || {}
  const qScope = String(query.caliber || query.scope || query.dataSource || '').toLowerCase()
  if (
    path === '/demo' ||
    path.startsWith('/demo/') ||
    qScope === 'sim' ||
    qScope === 'demo' ||
    qScope === '演练'
  ) {
    return '演练'
  }
  return '主账本'
}

export function getQuickRulePrompts(path) {
  const current = String(path || '').trim()
  const matched = []
  const others = []
  RULE_QUICK_PROMPTS.forEach((item) => {
    const idx = item.routes.findIndex((r) => current === r || (r !== '/' && current.startsWith(`${r}/`)))
    if (idx >= 0) {
      matched.push({ item, idx })
    } else {
      others.push(item)
    }
  })
  matched.sort((a, b) => a.idx - b.idx)
  return [...matched.map((m) => m.item), ...others]
}

export function isRuleQuestion(text) {
  const source = String(text || '')
  const upper = source.toUpperCase()
  return RULE_KEYWORDS.some((kw) => {
    if (/^[A-Za-z0-9-]+$/.test(kw)) {
      return upper.includes(kw.toUpperCase())
    }
    return source.includes(kw)
  })
}

export function buildCopilotContextPayload({ route, roleView, customerId }) {
  const pagePath = String((route && route.path) || '/dashboard')
  const pageName = getPageLabel(pagePath)
  const caliber = detectCaliber(route)
  return {
    pagePath,
    pageName,
    caliber,
    roleView: roleView || 'handler',
    customerId: customerId || undefined
  }
}
