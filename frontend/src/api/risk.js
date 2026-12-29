import request from '@/utils/request'
import { getAllCustomers } from './customer'

// 风险管理相关API

// 客户名称缓存：customerId -> customerName
let customerNameMap = null

export async function getCustomerNameMap() {
  if (customerNameMap) return customerNameMap
  customerNameMap = new Map()
  try {
    const list = await getAllCustomers()
    list.forEach(cust => {
      if (cust.customerId && cust.customerName) {
        customerNameMap.set(cust.customerId, cust.customerName)
      }
    })
  } catch (e) {
    // 客户接口失败时保持空 Map，后续回退为 customerId
  }
  return customerNameMap
}

// 客户信息变更后清空名称缓存
export function clearCustomerNameCache() {
  customerNameMap = null
}

// 获取风险监控指标（后端返回全量数组，这里补充客户名称）
export async function getRiskMonitoringIndex(params) {
  const customerId = typeof params === 'string' ? params : params && params.customerId
  const url = customerId ? `/customers/${customerId}/risk-indexes` : '/risk-indexes'
  const response = await request({ url, method: 'get' })
  const list = Array.isArray(response.data) ? response.data : []
  const nameMap = await getCustomerNameMap()
  const mapped = list.map(item => ({
    ...item,
    customerName: nameMap.get(item.customerId) || item.customerId || ''
  }))
  return { code: 200, message: 'success', data: { list: mapped, total: mapped.length } }
}

// 检查客户风险指标（返回超阈值指标列表）
export function checkRiskIndex(customerId) {
  return request({
    url: `/customers/${customerId}/risk-check`,
    method: 'get'
  })
}

// 批量风险检查：全部客户指标超阈值自动生成预警
export function checkAllRiskIndexes() {
  return request({
    url: '/risk-check/batch',
    method: 'post'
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

// 获取风险预警列表（服务端分页：page / size / status / riskLevel / customerId）
export async function getRiskWarningList(params) {
  const query = { ...params }
  const response = await request({ url: '/risk-warnings', method: 'get', params: query })
  let result
  if (Array.isArray(response.data)) {
    result = { list: response.data, total: response.data.length }
  } else {
    result = response.data || { list: [], total: 0 }
  }

  const list = result.list || []
  const nameMap = await getCustomerNameMap()
  result.list = list.map(item => ({
    ...item,
    customerName: nameMap.get(item.customerId) || item.customerId || ''
  }))
  return { code: 200, message: 'success', data: result }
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
export function updateRiskWarning(warningId, data) {
  return request({
    url: `/risk-warnings/${warningId}`,
    method: 'put',
    data
  })
}

// 存量预警与预占超时单一真源汇总（GET /api/v1/risk-warnings/summary）
export function getRiskWarningSummary(params) {
  return request({
    url: '/risk-warnings/summary',
    method: 'get',
    params
  })
}

// 处理风险预警：{ handler, handleResult, warningStatus }
export function handleRiskWarning(warningId, data, expectedStatus) {
  return request({
    url: `/risk-warnings/${warningId}/handle`,
    method: 'put',
    params: { expectedStatus },
    data
  })
}
