import request from '@/utils/request'

// 风险管理相关API

const toPageResult = (response) => {
  const list = Array.isArray(response.data) ? response.data : []
  return { code: 200, message: 'success', data: { list, total: list.length } }
}

// 获取风险监控指标（支持传 customerId 字符串或查询参数对象）
export async function getRiskMonitoringIndex(params) {
  const customerId = typeof params === 'string' ? params : params && params.customerId
  const url = customerId ? `/customers/${customerId}/risk-indexes` : '/risk-indexes'
  const response = await request({ url, method: 'get', params })
  return toPageResult(response)
}

// 检查客户风险指标
export function checkRiskIndex(customerId) {
  return request({
    url: `/customers/${customerId}/risk-check`,
    method: 'get'
  })
}

// 创建风险监控指标
export function createRiskMonitoringIndex(data) {
  return request({
    url: `/customers/${data.customerId}/risk-indexes`,
    method: 'post',
    data
  })
}

// 更新风险监控指标
export function updateRiskMonitoringIndex(data) {
  return request({
    url: `/risk-indexes/${data.indexId}`,
    method: 'put',
    data
  })
}

// 获取风险预警列表
export async function getRiskWarningList(params) {
  const customerId = params && params.customerId
  const url = customerId ? `/customers/${customerId}/risk-warnings` : '/risk-warnings'
  const response = await request({ url, method: 'get', params })
  return toPageResult(response)
}

// 获取客户风险预警
export function getRiskWarningByCustomer(customerId) {
  return request({
    url: `/customers/${customerId}/risk-warnings`,
    method: 'get'
  })
}

// 创建风险预警
export function createRiskWarning(data) {
  return request({
    url: `/customers/${data.customerId}/risk-warnings`,
    method: 'post',
    data
  })
}

// 更新风险预警
export function updateRiskWarning(data) {
  return request({
    url: `/risk-warnings/${data.warningId}`,
    method: 'put',
    data
  })
}

// 处理风险预警
export function handleRiskWarning(warningId, data) {
  return request({
    url: `/risk-warnings/${warningId}/handle`,
    method: 'put',
    data
  })
}
