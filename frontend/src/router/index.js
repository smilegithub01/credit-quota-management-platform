import { createRouter, createWebHashHistory } from 'vue-router'
import HomeView from '../views/HomeView.vue'

const routes = [
  {
    path: '/',
    name: 'home',
    component: HomeView
  },
  {
    path: '/dashboard',
    name: 'dashboard',
    component: () => import('../views/dashboard/Dashboard.vue')
  },
  {
    path: '/login',
    name: 'login',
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
  }
]

const router = createRouter({
  // 使用 hash 模式，保证静态托管（如 GitHub Pages）刷新任意页面都不会 404
  history: createWebHashHistory(),
  routes
})

export default router
