import request from '@/utils/request'

/**
 * 额度生命周期接口（映射后端 QuotaLifecycleController / CoreIntegrationController）
 */
export function getExpiringQuotas(params) {
  return request({ url: '/v1/quotas/expiring', method: 'get', params })
}

export function getTempLimitInfo(quotaId) {
  return request({ url: `/v1/quotas/temp-limits/${quotaId}`, method: 'get' })
}

export function submitTempLimit(data) {
  return request({ url: '/v1/quotas/temp-limits/submit', method: 'post', data })
}

export function activateTempLimit(actionId, data) {
  return request({ url: `/v1/quotas/temp-limits/activate/${actionId}`, method: 'post', data })
}

export function scanExpiredTempLimits() {
  return request({ url: '/v1/quotas/temp-limits/expire-scan', method: 'post' })
}

export function cutoverApproval(data) {
  return request({ url: '/v1/quotas/approvals/cutover', method: 'post', data })
}

export function getReservation(reservationNo) {
  return request({ url: `/v1/quotas/reservations/${encodeURIComponent(reservationNo)}`, method: 'get' })
}

export function scanExpiredReservations() {
  return request({ url: '/v1/quotas/reservations/expire-scan', method: 'post' })
}
