import request from '@/utils/request'

/**
 * Maker-Checker 运维复核接口（映射后端 ApprovalActionController）
 */
export function getApprovalActions(params) {
  return request({ url: '/approval-actions', method: 'get', params })
}

export function getApprovalActionDetail(actionId) {
  return request({ url: `/approval-actions/${actionId}`, method: 'get' })
}

export function approveAction(actionId, data) {
  return request({ url: `/approval-actions/${actionId}/approve`, method: 'post', data })
}

export function rejectAction(actionId, data) {
  return request({ url: `/approval-actions/${actionId}/reject`, method: 'post', data })
}
