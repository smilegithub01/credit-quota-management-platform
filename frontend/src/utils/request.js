import axios from 'axios'
import { ElMessage } from 'element-plus'
import store from '../store'

// 创建axios实例
const service = axios.create({
  baseURL: process.env.VUE_APP_API_URL || '/api/v1', // API的base_url，生产环境通过 VUE_APP_API_URL 覆盖
  timeout: 15000 // 请求超时时间
})

let lastAuthToastAt = 0
const AUTH_TOAST_COOLDOWN_MS = 3000

function isOnLoginPage() {
  return window.location.hash.startsWith('#/login')
}

function showAuthExpiredToast(message) {
  if (isOnLoginPage()) return
  const now = Date.now()
  if (now - lastAuthToastAt < AUTH_TOAST_COOLDOWN_MS) return
  lastAuthToastAt = now
  ElMessage({
    message: message || '登录已过期，请重新登录',
    type: 'error',
    duration: 5 * 1000
  })
}

// 跳转登录页（hash 路由，避免依赖 router 造成循环引用）
function redirectToLogin() {
  localStorage.removeItem('token')
  store.commit('CLEAR_USER_INFO')
  if (!isOnLoginPage()) {
    window.location.hash = '#/login'
  }
}

// 请求拦截器
service.interceptors.request.use(
  config => {
    const token = localStorage.getItem('token')
    if (token) {
      config.headers['Authorization'] = `Bearer ${token}`
    }
    config.headers['Content-Type'] = 'application/json;charset=UTF-8'
    return config
  },
  error => {
    console.error(error)
    return Promise.reject(error)
  }
)

// 响应拦截器
service.interceptors.response.use(
  response => {
    const res = response.data

    // 后端统一响应结构 { code, message, data }
    if (res && typeof res === 'object' && !Array.isArray(res) && 'code' in res) {
      if (res.code !== 200 && res.code !== 0) {
        // 50008: 非法的token; 50012: 其他客户端登录了; 50014: Token 过期了;
        if ([401, 50008, 50012, 50014].includes(res.code)) {
          showAuthExpiredToast(res.message || '登录已过期，请重新登录')
          redirectToLogin()
        } else {
          ElMessage({
            message: res.message || '请求失败',
            type: 'error',
            duration: 5 * 1000
          })
        }
        return Promise.reject(new Error(res.message || '请求失败'))
      }
      return res
    }

    // 后端直接返回实体或数组时，包装为统一结构
    return { code: 200, message: 'success', data: res }
  },
  error => {
    console.error(error)
    const response = error.response
    const backendMessage = response && response.data && response.data.message
    let msg = backendMessage || '请求失败'

    let isUnauthorized = false
    if (response) {
      const status = response.status
      if (status === 401) {
        isUnauthorized = true
        msg = backendMessage || '登录已过期，请重新登录'
        showAuthExpiredToast(msg)
        redirectToLogin()
      } else if (status === 403) {
        msg = backendMessage || '拒绝访问'
      } else if (!backendMessage) {
        switch (status) {
          case 400: msg = '请求参数错误'; break
          case 404: msg = '请求资源不存在'; break
          case 408: msg = '请求超时'; break
          case 500: msg = '服务器内部错误'; break
          case 502: msg = '网关错误'; break
          case 503: msg = '服务不可用'; break
          case 504: msg = '网关超时'; break
          default: msg = `请求失败(${status})`
        }
      }
    } else if (error.request) {
      msg = '网络异常，请检查网络连接'
    } else if (error.message) {
      msg = error.message
    }

    if (!isUnauthorized) {
      ElMessage({
        message: msg,
        type: 'error',
        duration: 5 * 1000
      })
    }

    return Promise.reject(new Error(msg))
  }
)

export default service
