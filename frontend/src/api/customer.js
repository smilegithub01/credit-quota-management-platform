import request from '@/utils/request'

// 客户管理相关API

// 后端列表接口返回数组，前端页面按 { data: { list, total } } 消费
const toPageResult = (response) => {
  const list = Array.isArray(response.data) ? response.data : []
  return { code: 200, message: 'success', data: { list, total: list.length } }
}

// 获取客户列表
export async function getCustomerList(params) {
  const response = await request({
    url: '/customers',
    method: 'get',
    params
  })
  return toPageResult(response)
}

// 获取单个客户信息
export function getCustomerById(customerId) {
  return request({
    url: `/customers/${customerId}`,
    method: 'get'
  })
}

// 创建客户
export function createCustomer(data) {
  return request({
    url: '/customers',
    method: 'post',
    data
  })
}

// 更新客户信息
export function updateCustomer(data) {
  return request({
    url: `/customers/${data.customerId}`,
    method: 'put',
    data
  })
}

// 获取集团下级客户
export function getGroupRelationshipList(parentCustomerId) {
  return request({
    url: `/customers/${parentCustomerId}/children`,
    method: 'get'
  })
}

// 获取客户关联方列表
export function getCustomerAffiliateList(customerId) {
  return request({
    url: `/customers/${customerId}/affiliates`,
    method: 'get'
  })
}

// 创建集团关系
export function createGroupRelationship(data) {
  return request({
    url: `/customers/${data.parentCustomerId}/groups`,
    method: 'post',
    data
  })
}

// 创建客户关联方
export function createCustomerAffiliate(data) {
  return request({
    url: `/customers/${data.customerId}/affiliates`,
    method: 'post',
    data
  })
}
