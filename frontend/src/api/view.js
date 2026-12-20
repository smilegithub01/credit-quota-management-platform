import request from '@/utils/request'

// 分层数据视图：客户 / 批复 / 限额三层一次返回
export function getLayers(params) {
  return request({
    url: '/views/layers',
    method: 'get',
    params
  })
}

// 业务明细流水：多维筛选 + 服务端分页
export function getUsageDetails(params) {
  return request({
    url: '/views/usage-details',
    method: 'get',
    params
  })
}

// 集团维度视图：集团汇总 + 成员客户一次返回
export function getGroups(params) {
  return request({
    url: '/views/groups',
    method: 'get',
    params
  })
}

// 客户下钻：基本信息 / 所属集团 / 批复 / 额度树 / 业务流水一次返回
export function getCustomerDrilldown(customerId, params) {
  return request({
    url: `/views/customers/${encodeURIComponent(customerId)}/drilldown`,
    method: 'get',
    params
  })
}
