import request from '@/utils/request'

// 系统管理相关API（/system/** 仅 ADMIN 可访问）

// ---------- 用户管理 ----------

// 获取用户列表（后端返回全量数组，页面内做筛选与分页）
export function getUserList() {
  return request({
    url: '/system/users',
    method: 'get'
  })
}

// 获取单个用户信息
export function getUserById(userId) {
  return request({
    url: `/system/users/${userId}`,
    method: 'get'
  })
}

// 创建用户：{ username, password, realName, email, phone, status, roles: [roleCode] }
export function createUser(data) {
  return request({
    url: '/system/users',
    method: 'post',
    data
  })
}

// 更新用户：{ realName, email, phone, status, roles: [roleCode] }
export function updateUser(userId, data) {
  return request({
    url: `/system/users/${userId}`,
    method: 'put',
    data
  })
}

// 删除用户
export function deleteUser(userId) {
  return request({
    url: `/system/users/${userId}`,
    method: 'delete'
  })
}

// 重置密码：{ newPassword }
export function resetUserPassword(userId, data) {
  return request({
    url: `/system/users/${userId}/password`,
    method: 'put',
    data
  })
}

// 兼容旧命名
export const resetPassword = resetUserPassword

// ---------- 角色管理 ----------

// 获取角色列表（后端返回全量数组）
export function getRoleList() {
  return request({
    url: '/system/roles',
    method: 'get'
  })
}

// 创建角色：{ roleCode, roleName, description, permissions, status }
export function createRole(data) {
  return request({
    url: '/system/roles',
    method: 'post',
    data
  })
}

// 更新角色信息
export function updateRole(roleId, data) {
  return request({
    url: `/system/roles/${roleId}`,
    method: 'put',
    data
  })
}

// 删除角色
export function deleteRole(roleId) {
  return request({
    url: `/system/roles/${roleId}`,
    method: 'delete'
  })
}

// ---------- 参数配置 ----------

// 获取系统参数配置（后端返回全量数组）
export function getSystemConfig() {
  return request({
    url: '/system/config',
    method: 'get'
  })
}

// 兼容旧命名
export const getSysConfigList = getSystemConfig

// 创建系统参数配置
export function createSystemConfig(data) {
  return request({
    url: '/system/config',
    method: 'post',
    data
  })
}

export const createSysConfig = createSystemConfig

// 更新系统参数配置
export function updateSystemConfig(paramId, data) {
  return request({
    url: `/system/config/${paramId}`,
    method: 'put',
    data
  })
}

export const updateSysConfig = updateSystemConfig

// 删除系统参数配置
export function deleteSystemConfig(paramId) {
  return request({
    url: `/system/config/${paramId}`,
    method: 'delete'
  })
}

export const deleteSysConfig = deleteSystemConfig

// ---------- 操作日志 ----------

// 获取操作日志列表（服务端分页：page / size）
export function getOperationLogList(params) {
  return request({
    url: '/system/logs',
    method: 'get',
    params
  })
}

// 清空操作日志
export function clearOperationLogs() {
  return request({
    url: '/system/logs/clear',
    method: 'delete'
  })
}

// ---------- 认证 ----------

// 用户登录
export function login(credentials) {
  return request({
    url: '/auth/login',
    method: 'post',
    data: credentials
  })
}

// 用户登出
export function logout() {
  return request({
    url: '/auth/logout',
    method: 'post'
  })
}

// 获取当前用户信息
export function getCurrentUserInfo() {
  return request({
    url: '/auth/me',
    method: 'get'
  })
}

// 修改密码
export function changePassword(data) {
  return request({
    url: '/auth/password',
    method: 'put',
    data
  })
}
