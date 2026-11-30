import request from '@/utils/request'

// 仪表盘统计API

export function getDashboardSummary() {
  return request({ url: '/dashboard/summary', method: 'get' })
}

export function getQuotaTrend() {
  return request({ url: '/dashboard/quota-trend', method: 'get' })
}

export function getRiskDistribution() {
  return request({ url: '/dashboard/risk-distribution', method: 'get' })
}

export function getCustomerTypeDistribution() {
  return request({ url: '/dashboard/customer-types', method: 'get' })
}
