import request from '@/utils/request'
import { getCustomerList } from './customer' // 引入同目录的 getCustomerList，用于解析客户名称

// 风险管理相关API

// 文件内共用时间格式化函数
const formatDateTime = (timeStr) => {
  if (!timeStr) return ''
  if (timeStr.includes('T')) {
    return timeStr.substring(0, 16).replace('T', ' ')
  }
  return timeStr.substring(0, 10)
}

// 客户名称缓存 Map
let customerNameMap = null

// 获取并缓存客户名称映射表：customerId -> customerName
async function getCustomerNameMap() {
  if (customerNameMap) return customerNameMap
  customerNameMap = new Map()
  try {
    const res = await getCustomerList()
    const list = res && res.data && Array.isArray(res.data.list) ? res.data.list : []
    list.forEach(cust => {
      if (cust.customerId && cust.customerName) {
        customerNameMap.set(cust.customerId, cust.customerName)
      }
    })
  } catch (e) {
    // 客户接口失败时不抛错，保持空 Map，后续回退为 customerId
  }
  return customerNameMap
}

const toPageResult = (response) => {
  const list = Array.isArray(response.data) ? response.data : []
  return { code: 200, message: 'success', data: { list, total: list.length } }
}

// 获取风险监控指标（支持传 customerId 字符串或查询参数对象）
export async function getRiskMonitoringIndex(params) {
  const customerId = typeof params === 'string' ? params : params && params.customerId
  const url = customerId ? `/customers/${customerId}/risk-indexes` : '/risk-indexes'
  const response = await request({ url, method: 'get', params })
  const rawData = toPageResult(response)

  const nameMap = await getCustomerNameMap()

  rawData.data.list = rawData.data.list.map(item => {
    // 指标类型中文映射：CREDIT→信用类，OPERATION→经营类，CONCENTRATION→集中度类
    let indexType = item.indexType || ''
    if (indexType === 'CREDIT') indexType = '信用类'
    else if (indexType === 'OPERATION') indexType = '经营类'
    else if (indexType === 'CONCENTRATION') indexType = '集中度类'

    // 客户名称映射：优先从缓存取，取不到填 customerId
    const cid = item.customerId || ''
    const customerName = nameMap.get(cid) || cid

    return {
      ...item,
      indexId: item.indexId ?? '',
      customerId: cid,
      indexType: indexType,
      indexName: item.indexName ?? '',
      riskLevel: item.riskLevel ?? '',
      currentValue: item.indexValue ?? '',
      threshold: item.thresholdValue ?? '',
      lastCheckTime: formatDateTime(item.calcDate ?? item.createdTime),
      customerName: customerName
    }
  })

  return rawData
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
  const rawData = toPageResult(response)

  const nameMap = await getCustomerNameMap()

  rawData.data.list = rawData.data.list.map(item => {
    // 预警类型中文映射：FINANCIAL→财务风险，PLEDGE→抵押物风险，OVERDUE→逾期风险，CONCENTRATION→集中度风险
    let riskType = item.warningType || ''
    if (riskType === 'FINANCIAL') riskType = '财务风险'
    else if (riskType === 'PLEDGE') riskType = '抵押物风险'
    else if (riskType === 'OVERDUE') riskType = '逾期风险'
    else if (riskType === 'CONCENTRATION') riskType = '集中度风险'

    // 预警状态码映射：UNHANDLED→PENDING，HANDLING→PROCESSING，HANDLED→HANDLED
    let status = item.warningStatus || ''
    if (status === 'UNHANDLED') status = 'PENDING'
    else if (status === 'HANDLING') status = 'PROCESSING'
    else if (status === 'HANDLED') status = 'HANDLED'

    // 客户名称映射：优先从缓存取，取不到填 customerId
    const cid = item.customerId || ''
    const customerName = nameMap.get(cid) || cid

    return {
      ...item,
      warningId: item.warningId ?? '',
      customerId: cid,
      riskLevel: item.riskLevel ?? '',
      warningContent: item.warningContent ?? '',
      handler: item.handler ?? '',
      handleTime: item.handleTime ?? '',
      handleResult: item.handleResult ?? '',
      riskType: riskType,
      warningTime: formatDateTime(item.warningDate ?? item.createdTime),
      status: status,
      customerName: customerName
    }
  })

  return rawData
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
