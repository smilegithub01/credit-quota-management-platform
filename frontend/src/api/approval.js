import request from '@/utils/request'

// 审批流程相关API
// 列表接口使用服务端分页：page / size / status / businessType

// 获取审批流程列表（分页）
export function getApprovalProcessList(params) {
  return request({
    url: '/approval-processes',
    method: 'get',
    params
  })
}

// 启动审批流程（后端自动生成三级审批节点）
export function startApprovalProcess(data) {
  return request({
    url: '/approval-processes',
    method: 'post',
    data
  })
}

// 获取审批流程详情
export function getApprovalProcessById(processId) {
  return request({
    url: `/approval-processes/${processId}`,
    method: 'get'
  })
}

// 更新审批流程
export function updateApprovalProcess(processId, data) {
  return request({
    url: `/approval-processes/${processId}`,
    method: 'put',
    data
  })
}

// 获取审批节点列表
export function getApprovalNodeList(processId) {
  return request({
    url: `/approval-processes/${processId}/nodes`,
    method: 'get'
  })
}

// 完成审批节点：{ approveResult: 'APPROVED' | 'REJECTED', approveOpinion }
export function completeApprovalNode(nodeId, data) {
  return request({
    url: `/approval-nodes/${nodeId}/complete`,
    method: 'put',
    data
  })
}
