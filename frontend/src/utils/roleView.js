import { ref, computed } from 'vue'
import { isLedgerScope, isRouteAllowed, isSimEnabled } from './navScope'

const STORAGE_KEY = 'uqms_active_role_view'

export const ROLE_VIEW_CONFIG = {
  handler: {
    key: 'handler',
    label: '经办岗',
    modeTag: '发起与试算',
    capabilityLabel: '可发起 / 试算',
    badgeText: '常用',
    accent: 'blue',
    canMutateQuota: true,
    description: '聚焦授信额度查询、业务前预检试算与客户档案维护，放款前完成无副作用规则校验。',
    defaultRoute: '/preflight',
    // 严格菜单子集：不含产品额度配置、演练台、系统管理、风险/贷后
    allowedRoutes: [
      '/dashboard',
      '/preflight',
      '/quota',
      '/lifecycle',
      '/query',
      '/customer',
      '/alerts',
      '/rules',
      '/approval'
    ],
    recommendedRoutes: ['/preflight', '/quota', '/customer'],
    quickActions: [
      { label: '业务前预检试算', path: '/preflight', primary: true },
      { label: '额度台账', path: '/quota' },
      { label: '客户管理', path: '/customer' }
    ],
    focusMetrics: ['可用敞口余额', '低风险缓释抵扣', '预检通过 / 阻断项']
  },
  approver: {
    key: 'approver',
    label: '审批岗',
    modeTag: '复核与审批',
    capabilityLabel: '可复核 / 额度只读',
    badgeText: '待审',
    accent: 'amber',
    canMutateQuota: false,
    description: '聚焦待审流程复核、额度层级核验与三时间轴期限合规检查，重点关注超限与锁定状态。',
    defaultRoute: '/approval',
    // 严格菜单子集：仅保留工作台、审批流程、多维查询视图、额度管理（只读核验）
    allowedRoutes: [
      '/dashboard',
      '/approval',
      '/recon',
      '/alerts',
      '/lifecycle',
      '/query',
      '/quota'
    ],
    recommendedRoutes: ['/approval', '/recon', '/query', '/quota'],
    quickActions: [
      { label: '运维复核', path: '/approval', primary: true },
      { label: '对账差错中心', path: '/recon' },
      { label: '多维查询视图', path: '/query' }
    ],
    focusMetrics: ['待我审批件数', '超限 / 冻结状态', '三时间轴期限']
  },
  risk: {
    key: 'risk',
    label: '风控岗',
    modeTag: '监控与预警',
    capabilityLabel: '可监控 / 额度只读',
    badgeText: '关注',
    accent: 'red',
    canMutateQuota: false,
    description: '聚焦风险监控指标、分级预警处置与贷后检查/逾期跟踪，守住敞口风险底线。',
    defaultRoute: '/risk/monitor',
    // 严格菜单子集（仅非 ledger 模式可见）：工作台、风险监控/预警/总览、贷后检查/五级/逾期/年审、多维查询、额度台账（只读）
    allowedRoutes: [
      '/dashboard',
      '/risk',
      '/risk/monitor',
      '/risk/warning',
      '/alerts',
      '/rules',
      '/recon',
      '/lifecycle',
      '/postloan/collateral',
      '/postloan/inspection',
      '/postloan/classification',
      '/postloan/overdue',
      '/postloan/review',
      '/query',
      '/quota'
    ],
    recommendedRoutes: ['/risk/monitor', '/risk/warning', '/postloan/inspection', '/postloan/overdue'],
    quickActions: [
      { label: '风险监控', path: '/risk/monitor', primary: true },
      { label: '风险预警', path: '/risk/warning' },
      { label: '贷后检查', path: '/postloan/inspection' }
    ],
    focusMetrics: ['未处理预警数', '风险等级分布', '逾期与年审状态']
  },
  admin: {
    key: 'admin',
    label: '管理员',
    modeTag: '配置与治理',
    capabilityLabel: '全量权限 / 配置',
    badgeText: '治理',
    accent: 'slate',
    canMutateQuota: true,
    description: '拥有当前导航范围下的全部菜单，聚焦产品额度规则配置、用户角色权限与系统操作审计日志。',
    defaultRoute: '/quota/product-config',
    // '*' 表示拥有当前 VUE_APP_NAV_SCOPE 范围下的全部菜单（最全）
    allowedRoutes: '*',
    recommendedRoutes: ['/quota/product-config', '/system/user', '/system/role', '/system/config', '/system/logs'],
    quickActions: [
      { label: '产品额度配置', path: '/quota/product-config', primary: true },
      { label: '用户管理', path: '/system/user' },
      { label: '操作日志', path: '/system/logs' }
    ],
    focusMetrics: ['产品规则配置', '角色权限边界', '近期操作审计']
  }
}

export function getAvailableRoleViews(isAdmin = false) {
  const list = [ROLE_VIEW_CONFIG.handler, ROLE_VIEW_CONFIG.approver]
  if (!isLedgerScope) {
    list.push(ROLE_VIEW_CONFIG.risk)
  }
  if (isAdmin) {
    list.push(ROLE_VIEW_CONFIG.admin)
  }
  return list
}

let hasSavedRoleView = false
function readInitialRoleView() {
  try {
    const saved = String(localStorage.getItem(STORAGE_KEY) || '').trim()
    if (saved && ROLE_VIEW_CONFIG[saved]) {
      hasSavedRoleView = true
      if (saved === 'risk' && isLedgerScope) return 'handler'
      return saved
    }
  } catch (e) {
    // 忽略存储异常
  }
  return 'handler'
}

export const activeRoleView = ref(readInitialRoleView())

export function setRoleView(key) {
  hasSavedRoleView = true
  const next = ROLE_VIEW_CONFIG[key] ? key : 'handler'
  const resolved = next === 'risk' && isLedgerScope ? 'handler' : next
  activeRoleView.value = resolved
  try {
    localStorage.setItem(STORAGE_KEY, resolved)
  } catch (e) {
    // 忽略存储异常
  }
  return ROLE_VIEW_CONFIG[resolved]
}

export function ensureValidRoleView(isAdmin = false) {
  const allowed = getAvailableRoleViews(isAdmin).map((item) => item.key)
  if (!allowed.includes(activeRoleView.value)) {
    setRoleView('handler')
  } else if (isAdmin && !hasSavedRoleView && activeRoleView.value !== 'admin') {
    // UQMS-10：管理员账号无历史偏好时默认管理员视角，不停留在经办岗。
    setRoleView('admin')
  }
}

export const currentRoleConfig = computed(() => {
  return ROLE_VIEW_CONFIG[activeRoleView.value] || ROLE_VIEW_CONFIG.handler
})

export const canMutateQuota = computed(() => {
  return Boolean(currentRoleConfig.value.canMutateQuota)
})

export function isMenuAllowedForRole(path, isAdmin = false) {
  if (!path) return true
  if (!isRouteAllowed(path)) return false
  if (path === '/demo' && !isSimEnabled) return false
  if (path.startsWith('/system') && !isAdmin) return false

  const cfg = ROLE_VIEW_CONFIG[activeRoleView.value] || ROLE_VIEW_CONFIG.handler
  if (cfg.key === 'admin' && isAdmin) return true
  if (cfg.allowedRoutes === '*') return true
  return Array.isArray(cfg.allowedRoutes) && cfg.allowedRoutes.includes(path)
}

export const currentQuickActions = computed(() => {
  return currentRoleConfig.value.quickActions.filter((action) => isMenuAllowedForRole(action.path, activeRoleView.value === 'admin'))
})

export function isRouteRecommended(path) {
  if (!path) return false
  return currentRoleConfig.value.recommendedRoutes.includes(path)
}
