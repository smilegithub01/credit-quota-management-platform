import axios from 'axios'
import request from '@/utils/request'

// 演示数据（业务系统模拟器）相关接口
// 造数走真实占额/释放接口，耗时与笔数正相关，故单独放大超时

export function getDemoStatus() {
  return request({
    url: '/demo/status',
    method: 'get'
  })
}

export function generateDemoData(data, confirm = false) {
  return request({
    url: '/demo/generate',
    params: { confirm: confirm === true },
    method: 'post',
    data,
    timeout: 180000
  })
}

export function resetDemoData(confirm = false) {
  return request({
    url: '/demo/reset',
    params: { confirm: confirm === true },
    method: 'post',
    timeout: 60000
  })
}

// 外部系统演练台专用客户端：
// 1. 不修改全局 request.js，避免并行 PR 冲突
// 2. 不弹出全局红色错误 Toast，确保 app.simulator.enabled=false 或后端未就绪时前端优雅提示
// 3. 前端不内置任何 HMAC 密钥，签名与转发全部由后端完成
const simulatorClient = axios.create({
  baseURL: process.env.VUE_APP_API_URL || '/api/v1',
  timeout: 30000
})

simulatorClient.interceptors.request.use(config => {
  const token = localStorage.getItem('token')
  if (token) {
    config.headers['Authorization'] = `Bearer ${token}`
  }
  config.headers['Content-Type'] = 'application/json;charset=UTF-8'
  return config
})

function normalizeSimulatorResponse(res) {
  const body = res?.data
  if (body && typeof body === 'object' && !Array.isArray(body) && 'code' in body) {
    const ok = body.code === 200 || body.code === 0
    const data = body.data
    const disabled = Boolean(data && typeof data === 'object' && data.enabled === false)
    return {
      ok,
      status: res.status,
      code: body.code,
      data,
      message: body.message || (ok ? '操作成功' : '演练接口返回业务异常'),
      disabled,
      unavailable: false
    }
  }
  const disabled = Boolean(body && typeof body === 'object' && body.enabled === false)
  return {
    ok: true,
    status: res.status,
    code: 200,
    data: body,
    message: '操作成功',
    disabled,
    unavailable: false
  }
}

function normalizeSimulatorError(error) {
  const response = error?.response
  const status = response?.status || 0
  const body = response?.data
  const backendMsg = (body && typeof body === 'object' && body.message) || ''
  const lowerMsg = String(backendMsg).toLowerCase()

  const disabled =
    status === 403 ||
    lowerMsg.includes('simulator.enabled') ||
    lowerMsg.includes('disabled') ||
    lowerMsg.includes('未启用') ||
    lowerMsg.includes('已关闭')

  const unavailable = status === 0 || status === 404 || status === 405 || status === 501 || status === 503

  let message = backendMsg
  if (!message) {
    if (status === 403) {
      message = '后端演练开关未开启（app.simulator.enabled=false），请联系管理员在受控环境启用。'
    } else if (status === 404 || status === 405 || status === 501) {
      message = '后端演练接口尚未部署就绪（待 PR-5 合并后自动联通）。'
    } else if (status === 503) {
      message = '后端演练服务暂不可用，请稍后重试。'
    } else if (status === 0) {
      message = '无法连接演练接口，请检查网络或后端服务状态。'
    } else {
      message = `演练请求未完成（HTTP ${status}）`
    }
  }

  return {
    ok: false,
    status,
    code: (body && body.code) || status || -1,
    data: body && typeof body === 'object' && 'data' in body ? body.data : null,
    message,
    disabled,
    unavailable
  }
}

// 查询演练台开关与后端状态
export async function getSimulatorStatus() {
  try {
    const res = await simulatorClient.get('/demo/simulator/status')
    return normalizeSimulatorResponse(res)
  } catch (error) {
    return normalizeSimulatorError(error)
  }
}

// 发送外部系统入站演练报文（服务端代理签名转发，前端零密钥）
export async function dispatchSimulatorEvent(payload) {
  try {
    const res = await simulatorClient.post('/demo/simulator/dispatch', payload)
    return normalizeSimulatorResponse(res)
  } catch (error) {
    return normalizeSimulatorError(error)
  }
}

// 一键清理/重置 SIM_ 前缀隔离演练数据
export async function resetSimulatorData() {
  try {
    const res = await simulatorClient.post('/demo/simulator/reset')
    return normalizeSimulatorResponse(res)
  } catch (error) {
    return normalizeSimulatorError(error)
  }
}
