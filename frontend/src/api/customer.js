import request from '@/utils/request'

// 客户管理相关API
// 列表接口使用后端服务端分页：page（从 1 开始）/ size / keyword / customerType / status
// 返回 PageResult：{ list, total, pageNum, pageSize }

// 获取客户列表（分页）
export function getCustomerList(params) {
  return request({
    url: '/customers',
    method: 'get',
    params
  })
}

// 获取客户全部数据（用于下拉选择、名称映射等场景，最多 200 条）
export async function getAllCustomers() {
  const response = await getCustomerList({ page: 1, size: 200 })
  return (response && response.data && response.data.list) || []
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
export function updateCustomer(customerId, data) {
  return request({
    url: `/customers/${customerId}`,
    method: 'put',
    data
  })
}

// 删除客户（存在额度/申请时后端返回 400）
export function deleteCustomer(customerId) {
  return request({
    url: `/customers/${customerId}`,
    method: 'delete'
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

// 获取可选集团母体列表（含演练集团开关）
export function getGroupOptions(params = {}) {
  return request({
    url: '/groups/options',
    method: 'get',
    params
  })
}

// 获取客户集团角色映射（GROUP / MEMBER / SINGLE）
export function getCustomerGroupRoles(params = {}) {
  return request({
    url: '/groups/customer-roles',
    method: 'get',
    params
  })
}

// 绑定/变更/解除企业客户所属集团（parentCustomerId 为空表示独立客户）
export function bindCustomerParentGroup(childCustomerId, data) {
  return request({
    url: `/groups/members/${encodeURIComponent(childCustomerId)}`,
    method: 'put',
    data
  })
}

// 新建/挂接集团额度前置校验（超限硬拦截）
export function validateGroupQuota(data) {
  return request({
    url: '/groups/quotas/validate',
    method: 'post',
    data
  })
}
