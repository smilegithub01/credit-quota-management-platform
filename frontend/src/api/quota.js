import request from '@/utils/request'

// 额度管理相关API

const toPageResult = (response) => {
  const list = Array.isArray(response.data) ? response.data : []
  return { code: 200, message: 'success', data: { list, total: list.length } }
}

// 获取额度列表
export async function getQuotaList(params) {
  const customerId = params && params.customerId
  const url = customerId ? `/customers/${customerId}/quotas` : '/quotas'
  const response = await request({ url, method: 'get', params })
  return toPageResult(response)
}

// 根据客户ID获取额度
export function getQuotaByCustomer(customerId) {
  return request({
    url: `/customers/${customerId}/quotas`,
    method: 'get'
  })
}

// 获取单个额度信息
export function getQuotaById(quotaId) {
  return request({
    url: `/quotas/${quotaId}`,
    method: 'get'
  })
}

// 创建额度
export function createQuota(data) {
  return request({
    url: `/customers/${data.customerId}/quotas`,
    method: 'post',
    data
  })
}

// 更新额度
export function updateQuota(data) {
  return request({
    url: `/quotas/${data.quotaId}`,
    method: 'put',
    data
  })
}

// 检查额度是否充足
export function checkQuota(data) {
  return request({
    url: '/quotas/check',
    method: 'post',
    data
  })
}

// 占用额度
export function occupyQuota(data) {
  return request({
    url: `/quotas/${data.quotaId}/occupy`,
    method: 'post',
    data
  })
}

// 释放额度
export function releaseQuota(data) {
  return request({
    url: `/quotas/${data.quotaId}/release`,
    method: 'post',
    data
  })
}

// 冻结额度
export function freezeQuota(data) {
  return request({
    url: `/quotas/${data.quotaId}/freeze`,
    method: 'post',
    data
  })
}

// 解冻额度
export function unfreezeQuota(data) {
  return request({
    url: `/quotas/${data.quotaId}/unfreeze`,
    method: 'post',
    data
  })
}

// 启用额度
export function enableQuota(data) {
  return request({
    url: `/quotas/${data.quotaId}/enable`,
    method: 'post',
    data
  })
}

// 停用额度
export function disableQuota(data) {
  return request({
    url: `/quotas/${data.quotaId}/disable`,
    method: 'post',
    data
  })
}

// 额度调整
export function adjustQuota(data) {
  return request({
    url: `/quotas/${data.quotaId}/adjust`,
    method: 'post',
    data
  })
}

// 集团额度分配
export function distributeGroupQuota(data) {
  return request({
    url: `/quotas/${data.quotaId}/distribute`,
    method: 'post',
    data
  })
}

// 额度预占
export function preOccupyQuota(data) {
  return request({
    url: `/quotas/${data.quotaId}/pre-occupy`,
    method: 'post',
    data
  })
}

// 取消预占
export function cancelPreOccupyQuota(data) {
  return request({
    url: `/quotas/${data.quotaId}/cancel-pre-occupy`,
    method: 'post',
    data
  })
}
