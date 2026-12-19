import request from '@/utils/request'

// 额度管理相关API
// 列表接口使用服务端分页：page / size / customerId / quotaType / quotaStatus

// 获取额度列表（分页）
export function getQuotaList(params) {
  return request({
    url: '/quotas',
    method: 'get',
    params
  })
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
export function updateQuota(quotaId, data) {
  return request({
    url: `/quotas/${quotaId}`,
    method: 'put',
    data
  })
}

// 删除额度
export function deleteQuota(quotaId) {
  return request({
    url: `/quotas/${quotaId}`,
    method: 'delete'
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

// 额度操作统一构造：后端 QuotaRequestDTO 需要 customerId + quotaType
function quotaAction(url, data) {
  return request({
    url,
    method: 'post',
    data: {
      quotaId: data.quotaId,
      customerId: data.customerId,
      quotaType: data.quotaType,
      amount: data.amount,
      referenceId: data.referenceId,
      remarks: data.remarks
    }
  })
}

// 占用额度
export function occupyQuota(data) {
  return quotaAction(`/quotas/${data.quotaId}/occupy`, data)
}

// 释放额度
export function releaseQuota(data) {
  return quotaAction(`/quotas/${data.quotaId}/release`, data)
}

// 冻结额度
export function freezeQuota(data) {
  return quotaAction(`/quotas/${data.quotaId}/freeze`, data)
}

// 解冻额度
export function unfreezeQuota(data) {
  return quotaAction(`/quotas/${data.quotaId}/unfreeze`, data)
}

// 启用额度
export function enableQuota(data) {
  return quotaAction(`/quotas/${data.quotaId}/enable`, data)
}

// 停用额度
export function disableQuota(data) {
  return quotaAction(`/quotas/${data.quotaId}/disable`, data)
}

// 额度调整
export function adjustQuota(data) {
  return quotaAction(`/quotas/${data.quotaId}/adjust`, data)
}

// 集团额度分配
export function distributeGroupQuota(data) {
  return quotaAction(`/quotas/${data.quotaId}/distribute`, data)
}

// 额度预占
export function preOccupyQuota(data) {
  return quotaAction(`/quotas/${data.quotaId}/pre-occupy`, data)
}

// 取消预占
export function cancelPreOccupyQuota(data) {
  return quotaAction(`/quotas/${data.quotaId}/cancel-pre-occupy`, data)
}

// 获取额度多层管控层级树
export function getQuotaHierarchy(quotaId) {
  return request({
    url: `/quotas/${quotaId}/hierarchy`,
    method: 'get'
  })
}

// 获取客户名下全部额度层级树
export function getCustomerQuotaHierarchy(customerId) {
  return request({
    url: `/customers/${encodeURIComponent(customerId)}/quota-hierarchy`,
    method: 'get'
  })
}

// 获取集团成员额度汇总
export function getGroupMemberQuotas(groupId) {
  return request({
    url: `/groups/${encodeURIComponent(groupId)}/member-quotas`,
    method: 'get'
  })
}

// 业务前试算与规则预检（无副作用 Dry-run）
export function preflightCheck(data) {
  return request({
    url: '/quotas/preflight-check',
    method: 'post',
    data
  })
}

// 按最新牌价重算（预留接口：dimension 支持 APPROVAL / CUSTOMER / GROUP）
// 独立调用以避免后端未就绪时触发全局红色错误弹窗
export async function recalculateFxQuotas(dimension = 'APPROVAL', params = {}) {
  const axios = (await import('axios')).default
  const baseURL = process.env.VUE_APP_API_URL || '/api/v1'
  const token = localStorage.getItem('token')
  const headers = { 'Content-Type': 'application/json;charset=UTF-8' }
  if (token) headers.Authorization = `Bearer ${token}`

  try {
    const response = await axios.post(
      `${baseURL}/quotas/fx-recalculate`,
      { dimension, ...params },
      { headers, timeout: 15000 }
    )
    const body = response && response.data
    if (body && typeof body === 'object' && 'code' in body && body.code !== 200 && body.code !== 0) {
      return { ready: true, ok: false, message: body.message || '重算未完成', data: body.data }
    }
    return { ready: true, ok: true, data: body && body.data !== undefined ? body.data : body }
  } catch (error) {
    const status = error && error.response ? error.response.status : 0
    if (!status || status === 404 || status === 405 || status === 501 || status === 502 || status === 503) {
      return {
        ready: false,
        ok: false,
        status,
        message: '后端按最新牌价重算接口尚未就绪，暂未执行重算'
      }
    }
    const backendMessage = error && error.response && error.response.data && error.response.data.message
    return {
      ready: true,
      ok: false,
      status,
      message: backendMessage || '按最新牌价重算暂不可用，请稍后重试'
    }
  }
}
