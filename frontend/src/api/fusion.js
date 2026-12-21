import request from '@/utils/request'

/**
 * 额度管理中心融合 API（映射后端 FusionCreditCenterController，baseURL 已含 /api/v1）
 */
export function getFusionRules(params) {
  return request({ url: '/fusion/rules', method: 'get', params })
}
