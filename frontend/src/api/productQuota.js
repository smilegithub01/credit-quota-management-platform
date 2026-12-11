import request from '@/utils/request'

// 产品额度配置化 API

export function getProductQuotas(params) {
  return request({
    url: '/product-quotas',
    method: 'get',
    params
  })
}

export function getActiveProductQuotas() {
  return request({
    url: '/product-quotas/active',
    method: 'get'
  })
}

export function createProductQuota(data) {
  return request({
    url: '/product-quotas',
    method: 'post',
    data
  })
}

export function updateProductQuota(productCode, data) {
  return request({
    url: `/product-quotas/${encodeURIComponent(productCode)}`,
    method: 'put',
    data
  })
}

export function updateProductQuotaStatus(productCode, status) {
  return request({
    url: `/product-quotas/${encodeURIComponent(productCode)}/status`,
    method: 'patch',
    data: { status }
  })
}

export function deleteProductQuota(productCode) {
  return request({
    url: `/product-quotas/${encodeURIComponent(productCode)}`,
    method: 'delete'
  })
}
