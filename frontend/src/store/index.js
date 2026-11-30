import { createStore } from 'vuex'
import createPersistedState from 'vuex-persistedstate'
import { login as loginApi, logout as logoutApi, getCurrentUserInfo } from '../api/system'

const emptyUser = () => ({
  id: null,
  userId: null,
  username: '',
  realName: '',
  roles: [],
  permissions: [],
  token: null
})

// 将后端 user 信息转换为前端统一结构
function normalizeUser(user) {
  if (!user) return emptyUser()
  return {
    id: user.userId != null ? user.userId : null,
    userId: user.userId != null ? user.userId : null,
    username: user.username || '',
    realName: user.realName || '',
    roles: Array.isArray(user.roles) ? user.roles : [],
    permissions: Array.isArray(user.permissions) ? user.permissions : []
  }
}

// 创建Store实例
const store = createStore({
  state: {
    user: emptyUser(),
    // 系统配置
    systemConfig: {
      apiUrl: process.env.VUE_APP_API_URL || '/api/v1',
      theme: 'default',
      language: 'zh-CN'
    },
    // 当前登录状态
    isLoggedIn: false,
    // 全局加载状态
    loading: false,
    // 通知消息
    notifications: []
  },

  mutations: {
    // 设置用户信息
    SET_USER_INFO(state, userInfo) {
      state.user = { ...state.user, ...userInfo }
      state.isLoggedIn = !!state.user.token
    },

    // 清除用户信息
    CLEAR_USER_INFO(state) {
      state.user = emptyUser()
      state.isLoggedIn = false
      localStorage.removeItem('token')
    },

    // 设置登录状态
    SET_LOGIN_STATUS(state, status) {
      state.isLoggedIn = status
    },

    // 设置加载状态
    SET_LOADING(state, status) {
      state.loading = status
    },

    // 添加通知
    ADD_NOTIFICATION(state, notification) {
      const id = Date.now()
      state.notifications.push({
        id,
        ...notification,
        timestamp: new Date()
      })

      // 自动移除通知（5秒后）
      setTimeout(() => {
        const index = state.notifications.findIndex(n => n.id === id)
        if (index !== -1) {
          state.notifications.splice(index, 1)
        }
      }, 5000)
    },

    // 移除通知
    REMOVE_NOTIFICATION(state, id) {
      const index = state.notifications.findIndex(n => n.id === id)
      if (index !== -1) {
        state.notifications.splice(index, 1)
      }
    },

    // 设置系统配置
    SET_SYSTEM_CONFIG(state, config) {
      state.systemConfig = { ...state.systemConfig, ...config }
    }
  },

  actions: {
    // 用户登录（调用后端 /auth/login）
    async login({ commit }, credentials) {
      commit('SET_LOADING', true)
      try {
        const response = await loginApi({
          username: credentials.username,
          password: credentials.password
        })
        const data = response.data || {}
        if (!data.token) {
          throw new Error('登录响应缺少令牌')
        }
        const user = { ...normalizeUser(data.user), token: data.token }
        commit('SET_USER_INFO', user)
        localStorage.setItem('token', data.token)
        return { success: true, user }
      } catch (error) {
        commit('ADD_NOTIFICATION', {
          type: 'error',
          message: error.message || '登录失败'
        })
        return { success: false, error: error.message || '登录失败' }
      } finally {
        commit('SET_LOADING', false)
      }
    },

    // 获取当前登录用户（刷新页面后同步最新角色）
    async fetchCurrentUser({ commit, state }) {
      const token = state.user.token || localStorage.getItem('token')
      if (!token) return null
      try {
        const response = await getCurrentUserInfo()
        const user = { ...normalizeUser(response.data), token }
        commit('SET_USER_INFO', user)
        return user
      } catch (error) {
        commit('CLEAR_USER_INFO')
        return null
      }
    },

    // 用户登出
    async logout({ commit }) {
      try {
        if (localStorage.getItem('token')) {
          await logoutApi()
        }
      } catch (error) {
        // 无状态 JWT，登出接口失败不影响本地清理
      } finally {
        commit('CLEAR_USER_INFO')
      }
    },

    // 添加通知
    addNotification({ commit }, notification) {
      commit('ADD_NOTIFICATION', notification)
    },

    // 更新系统配置
    updateSystemConfig({ commit }, config) {
      commit('SET_SYSTEM_CONFIG', config)
    }
  },

  getters: {
    // 获取当前用户
    currentUser: state => state.user,

    // 检查用户是否已登录
    isLoggedIn: state => state.isLoggedIn,

    // 是否为管理员
    isAdmin: state => Array.isArray(state.user.roles) && state.user.roles.includes('ADMIN'),

    // 检查用户权限
    hasPermission: (state) => (permission) => {
      return Array.isArray(state.user.permissions) && state.user.permissions.includes(permission)
    },

    // 获取系统配置
    systemConfig: state => state.systemConfig,

    // 获取加载状态
    isLoading: state => state.loading,

    // 获取通知列表
    notifications: state => state.notifications
  },

  // 使用持久化插件保存状态
  plugins: [
    createPersistedState({
      paths: ['user', 'systemConfig']
    })
  ]
})

export default store
