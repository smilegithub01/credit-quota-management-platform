export const RUNNING = 'RUNNING'
export const pendingApprovalRoute = { path: '/approval', query: { status: RUNNING } }

// 终态流程可能保留最后处理节点。保留原始审批记录，统一列表、详情和导出的展示值。
export const approvalView = process => {
  const terminal = ['COMPLETED', 'TERMINATED', 'REJECTED'].includes(process.processStatus)
  return {
    ...process,
    terminal,
    currentNode: terminal ? '流程已结束' : process.currentNode,
    currentAssignee: terminal ? '—' : process.currentAssignee
  }
}
