import request from '@/utils/request'

// 只读 AI 解读接口（后端代理，前端不持有任何 API Key，不直连第三方 LLM）
export function explainWithAi(data) {
  return request({
    url: '/ai/explain',
    method: 'post',
    data,
    timeout: 20000
  })
}
