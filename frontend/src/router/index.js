import { createRouter, createWebHashHistory } from 'vue-router'
import store from '../store'
import { isRouteAllowed } from '../utils/navScope'
import { isMenuAllowedForRole, currentRoleConfig } from '../utils/roleView'

const ADMIN = 'ADMIN'

const routes = [
  {
    path: '/',
    redirect: '/dashboard'
  },
  {
    path: '/dashboard',
    name: 'dashboard',
    component: () => import('../views/dashboard/Dashboard.vue')
  },
  {
    path: '/login',
    name: 'login',
    meta: { public: true },
    component: () => import('../views/Login.vue')
  },
  {
    path: '/customer',
    meta: { demoWrite: true },
    name: 'customer',
    component: () => import('../views/customer/CustomerList.vue')
  },
  {
    path: '/quota',
    meta: { demoWrite: true },
    name: 'quota',
    component: () => import('../views/quota/QuotaList.vue')
  },
  {
    path: '/quota/product-config',
    meta: { demoWrite: true },
    name: 'productQuotaConfig',
    component: () => import('../views/quota/ProductQuotaConfig.vue')
  },
  {
    path: '/query',
    name: 'quotaQueryView',
    component: () => import('../views/query/QuotaQueryView.vue')
  },
  {
    path: '/preflight',
    name: 'preflightCheck',
    component: () => import('../views/preflight/PreflightCheck.vue')
  },
  {
    path: '/risk',
    name: 'risk',
    component: () => import('../views/risk/RiskList.vue')
  },
  {
    path: '/risk/monitor',
    meta: { demoWrite: true },
    name: 'riskMonitor',
    component: () => import('../views/risk/RiskMonitor.vue')
  },
  {
    path: '/risk/warning',
    meta: { demoWrite: true },
    name: 'riskWarning',
    component: () => import('../views/risk/RiskWarning.vue')
  },
  {
    path: '/approval',
    name: 'approval',
    component: () => import('../views/approval/ApprovalList.vue')
  },
  {
    path: '/postloan/collateral',
    meta: { demoWrite: true },
    name: 'postloanCollateral',
    component: () => import('../views/postloan/CollateralList.vue')
  },
  {
    path: '/postloan/inspection',
    meta: { demoWrite: true },
    name: 'postloanInspection',
    component: () => import('../views/postloan/PostLoanInspection.vue')
  },
  {
    path: '/postloan/classification',
    meta: { demoWrite: true },
    name: 'postloanClassification',
    component: () => import('../views/postloan/LoanClassification.vue')
  },
  {
    path: '/postloan/overdue',
    meta: { demoWrite: true },
    name: 'postloanOverdue',
    component: () => import('../views/postloan/OverdueCollection.vue')
  },
  {
    path: '/postloan/review',
    meta: { demoWrite: true },
    name: 'postloanReview',
    component: () => import('../views/postloan/QuotaAnnualReview.vue')
  },
  {
    path: '/system/user',
    name: 'systemUser',
    meta: { roles: [ADMIN], demoWrite: true },
    component: () => import('../views/system/UserManagement.vue')
  },
  {
    path: '/system/role',
    name: 'systemRole',
    meta: { roles: [ADMIN], demoWrite: true },
    component: () => import('../views/system/RoleManagement.vue')
  },
  {
    path: '/system/config',
    name: 'systemConfig',
    meta: { roles: [ADMIN], demoWrite: true },
    component: () => import('../views/system/SystemConfig.vue')
  },
  {
    path: '/system/logs',
    name: 'systemLogs',
    meta: { roles: [ADMIN], demoWrite: true },
    component: () => import('../views/system/OperationLogs.vue')
  },
  {
    path: '/lifecycle',
    name: 'lifecycleCenter',
    component: () => import('../views/lifecycle/LifecycleCenter.vue')
  },
  {
    path: '/recon',
    meta: { demoWrite: true },
    name: 'reconCenter',
    component: () => import('../views/recon/ReconCenter.vue')
  },
  {
    path: '/alerts',
    name: 'alertCenter',
    component: () => import('../views/alerts/AlertCenter.vue')
  },
  {
    path: '/rules',
    name: 'ruleCenter',
    component: () => import('../views/rules/RuleCenter.vue')
  },
  {
    path: '/demo',
    name: 'demo',
    component: () => import('../views/demo/DemoCenter.vue')
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/dashboard'
  }
]

const router = createRouter({
  // 使用 hash 模式，保证静态托管（如 GitHub Pages）刷新任意页面都不会 404
  history: createWebHashHistory(),
  routes
})

router.beforeEach(async (to) => {
  const token = localStorage.getItem('token')

  if (to.meta.public) {
    // 已登录用户访问登录页时直接进入仪表盘
    return token && to.path === '/login' ? '/dashboard' : true
  }

  if (!token) {
    return { path: '/login', query: to.fullPath !== '/' ? { redirect: to.fullPath } : undefined }
  }

  if (!isRouteAllowed(to.path)) {
    return '/dashboard'
  }

  const isAdminUser = Boolean(store.getters.isAdmin)
  if (to.path !== '/dashboard' && !isMenuAllowedForRole(to.path, isAdminUser)) {
    const fallback = (currentRoleConfig.value && currentRoleConfig.value.defaultRoute) || '/dashboard'
    return fallback !== to.path ? fallback : '/dashboard'
  }

  const requiredRoles = to.meta.roles
  const hasRoleGate = Array.isArray(requiredRoles) && requiredRoles.length > 0
  const hasRoles = Array.isArray(store.state.user.roles) && store.state.user.roles.length > 0

  // 仅在目标路由有角色鉴权时同步等待 fetchCurrentUser；普通页面后台静默刷新，避免阻塞登录后跳转
  if (!hasRoles) {
    if (hasRoleGate) {
      await store.dispatch('fetchCurrentUser')
    } else if (!store.state.user.id) {
      store.dispatch('fetchCurrentUser')
    }
  }

  if (hasRoleGate) {
    const roles = store.state.user.roles || []
    if (!requiredRoles.some(role => roles.includes(role))) {
      return '/dashboard'
    }
  }

  return true
})

// 发版后若浏览器仍停留在旧版 index.html，点击懒加载路由会触发 ChunkLoadError；自动强刷一次拉取新分包
const CHUNK_RELOAD_KEY = 'uqms_chunk_reload_at'
router.onError((err, to) => {
  const msg = String((err && (err.message || err.name)) || '')
  const isChunkErr =
    /ChunkLoadError|Loading chunk \d+ failed|Failed to fetch dynamically imported module|Importing a module script failed/i.test(msg)
  if (!isChunkErr) return
  try {
    const last = Number(sessionStorage.getItem(CHUNK_RELOAD_KEY) || 0)
    const now = Date.now()
    if (now - last < 15000) return
    sessionStorage.setItem(CHUNK_RELOAD_KEY, String(now))
  } catch (e) {
    // 忽略 sessionStorage 异常
  }
  const targetHash = to && to.fullPath ? `#${to.fullPath}` : window.location.hash
  window.location.href = `${window.location.pathname}${window.location.search}${targetHash}`
  window.location.reload()
})

export default router
