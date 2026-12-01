import request from '@/utils/request'

// 演示数据（业务系统模拟器）相关接口
// 造数走真实占额/释放接口，耗时与笔数正相关，故单独放大超时

export function getDemoStatus() {
  return request({
    url: '/demo/status',
    method: 'get'
  })
}

export function generateDemoData(data) {
  return request({
    url: '/demo/generate',
    method: 'post',
    data,
    timeout: 180000
  })
}

export function resetDemoData() {
  return request({
    url: '/demo/reset',
    method: 'post',
    timeout: 60000
  })
}
