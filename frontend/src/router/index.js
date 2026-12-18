import { createRouter, createWebHashHistory } from 'vue-router'
import store from '../store'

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
    name: 'customer',
    component: () => import('../views/customer/CustomerList.vue')
  },
  {
    path: '/quota',
    name: 'quota',
    component: () => import('../views/quota/QuotaList.vue')
  },
  {
    path: '/quota/product-config',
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
    name: 'riskMonitor',
    component: () => import('../views/risk/RiskMonitor.vue')
  },
  {
    path: '/risk/warning',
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
    name: 'postloanCollateral',
    component: () => import('../views/postloan/CollateralList.vue')
  },
  {
    path: '/postloan/inspection',
    name: 'postloanInspection',
    component: () => import('../views/postloan/PostLoanInspection.vue')
  },
  {
    path: '/postloan/classification',
    name: 'postloanClassification',
    component: () => import('../views/postloan/LoanClassification.vue')
  },
  {
    path: '/postloan/overdue',
    name: 'postloanOverdue',
    component: () => import('../views/postloan/OverdueCollection.vue')
  },
  {
    path: '/postloan/review',
    name: 'postloanReview',
    component: () => import('../views/postloan/QuotaAnnualReview.vue')
  },
  {
    path: '/system/user',
    name: 'systemUser',
    meta: { roles: [ADMIN] },
    component: () => import('../views/system/UserManagement.vue')
  },
  {
    path: '/system/role',
    name: 'systemRole',
    meta: { roles: [ADMIN] },
    component: () => import('../views/system/RoleManagement.vue')
  },
  {
    path: '/system/config',
    name: 'systemConfig',
    meta: { roles: [ADMIN] },
    component: () => import('../views/system/SystemConfig.vue')
  },
  {
    path: '/system/logs',
    name: 'systemLogs',
    meta: { roles: [ADMIN] },
    component: () => import('../views/system/OperationLogs.vue')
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

  // 刷新页面后 vuex 中的角色可能为空，按需拉取一次当前用户
  if (!store.state.user.roles || store.state.user.roles.length === 0) {
    await store.dispatch('fetchCurrentUser')
  }

  const requiredRoles = to.meta.roles
  if (Array.isArray(requiredRoles) && requiredRoles.length > 0) {
    const roles = store.state.user.roles || []
    if (!requiredRoles.some(role => roles.includes(role))) {
      return '/dashboard'
    }
  }

  return true
})

export default router
