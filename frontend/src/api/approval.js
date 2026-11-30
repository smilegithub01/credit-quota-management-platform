import request from '@/utils/request'

// 审批流程相关API

const toPageResult = (response) => {
  const list = Array.isArray(response.data) ? response.data : []
  return { code: 200, message: 'success', data: { list, total: list.length } }
}

// 获取审批流程列表
export async function getApprovalProcessList(params) {
  const response = await request({
    url: '/approval-processes',
    method: 'get',
    params
  })
  return toPageResult(response)
}

// 启动审批流程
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
export function updateApprovalProcess(data) {
  return request({
    url: `/approval-processes/${data.processId}`,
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

// 完成审批节点
export function completeApprovalNode(nodeId, data) {
  return request({
    url: `/approval-nodes/${nodeId}/complete`,
    method: 'put',
    data
  })
}
