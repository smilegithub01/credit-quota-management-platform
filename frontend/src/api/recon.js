import request from '@/utils/request'

/**
 * 日终对账与差错池接口（映射后端 ReconBreakController）
 */
export function getReconBreaks(params) {
  return request({ url: '/recon/breaks', method: 'get', params })
}

export function submitReconBatch(data) {
  return request({ url: '/recon/batches', method: 'post', data })
}

export function submitBreakReconcile(breakId, data) {
  return request({ url: `/recon/breaks/${breakId}/submit-reconcile`, method: 'post', data })
}

export function completeBreakReconcile(actionId, data) {
  return request({ url: `/recon/breaks/complete/${actionId}`, method: 'post', data })
}
