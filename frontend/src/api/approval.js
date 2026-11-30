import request from '@/utils/request'

// 审批流程相关API

// 文件内共用时间格式化函数
const formatDateTime = (timeStr) => {
  if (!timeStr) return ''
  if (timeStr.includes('T')) {
    return timeStr.substring(0, 16).replace('T', ' ')
  }
  return timeStr.substring(0, 10)
}

const toPageResult = (response) => {
  const rawList = Array.isArray(response.data) ? response.data : []
  const list = rawList.map(item => {
    // 业务类型中文映射：QUOTA_ADJUST→额度调整，QUOTA_CREATE→新增授信，QUOTA_FREEZE→额度冻结
    let processType = item.businessType || ''
    if (processType === 'QUOTA_ADJUST') processType = '额度调整'
    else if (processType === 'QUOTA_CREATE') processType = '新增授信'
    else if (processType === 'QUOTA_FREEZE') processType = '额度冻结'

    // 流程状态码映射：RUNNING→IN_PROGRESS，COMPLETED→COMPLETED
    let status = item.processStatus || ''
    if (status === 'RUNNING') status = 'IN_PROGRESS'
    else if (status === 'COMPLETED') status = 'COMPLETED'

    // 进度派生：COMPLETED 时 100，否则 0
    const progress = item.processStatus === 'COMPLETED' ? 100 : 0

    return {
      ...item,
      processId: item.processId ?? '',
      processType: processType,
      applicant: item.createdBy ?? '',
      applyTime: formatDateTime(item.startTime),
      currentNode: item.currentNode ?? '',
      status: status,
      progress: progress
    }
  })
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
