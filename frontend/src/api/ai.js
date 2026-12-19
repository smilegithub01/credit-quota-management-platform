import request from '@/utils/request'

const API_BASE = process.env.VUE_APP_API_URL || '/api/v1'

// 只读 AI 解读接口（后端代理，前端不持有任何 API Key，不直连第三方 LLM）
export function explainWithAi(data) {
  return request({
    url: '/ai/explain',
    method: 'post',
    data,
    timeout: 20000
  })
}

// P1-1 确定性规则洞察接口（只读，不锁库、不写库）
export function getAiInsights({ page, customerId, filterHash, refresh = false } = {}) {
  const params = {}
  if (page) params.page = page
  if (customerId) params.customerId = customerId
  if (filterHash) params.filterHash = filterHash
  if (refresh) params.refresh = true
  return request({
    url: '/ai/insights',
    method: 'get',
    params,
    timeout: 3000
  })
}

/**
 * 解析单条 SSE 事件块（支持多行 data: 拼接及 \r\n 换行）。
 */
function dispatchSseBlock(rawBlock, onEvent) {
  const lines = rawBlock.split(/\r?\n/)
  let eventName = 'message'
  const dataLines = []

  for (const line of lines) {
    if (!line || line.startsWith(':')) continue
    if (line.startsWith('event:')) {
      eventName = line.slice(6).trim() || 'message'
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice(5).trimStart())
    }
  }

  if (!dataLines.length) return
  const rawData = dataLines.join('\n')
  let payload = rawData
  try {
    payload = JSON.parse(rawData)
  } catch (_) {
    // 非 JSON data 保持原字符串
  }
  if (typeof onEvent === 'function') {
    onEvent(eventName, payload)
  }
}

/**
 * P1-2 SSE 流式只读对话（fetch + ReadableStream + AbortController + Bearer Token）。
 * 正确处理跨 chunk 分包，分发 step / facts / delta / verify / done / error 事件。
 */
export async function streamAiChat({
  question,
  message,
  intent,
  roleView,
  contextData,
  context,
  sessionId,
  signal,
  onEvent,
  timeoutMs = 30000
} = {}) {
  const token = localStorage.getItem('token')
  const headers = {
    'Content-Type': 'application/json; charset=UTF-8',
    Accept: 'text/event-stream'
  }
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }
  if (sessionId) {
    headers['X-AI-Session-Id'] = String(sessionId)
  }

  const body = {
    question: question || message || '',
    intent: intent || undefined,
    roleView: roleView || undefined,
    contextData: contextData || context || {}
  }

  const base = API_BASE.replace(/\/+$/, '')
  const url = `${base}/ai/chat/stream`

  const controller = new AbortController()
  let timedOut = false
  const abortFromCaller = () => controller.abort()
  if (signal) {
    if (signal.aborted) {
      controller.abort()
    } else {
      signal.addEventListener('abort', abortFromCaller, { once: true })
    }
  }
  const timer = setTimeout(() => {
    timedOut = true
    controller.abort()
  }, timeoutMs)

  try {
    const response = await fetch(url, {
      method: 'POST',
      headers,
      body: JSON.stringify(body),
      signal: controller.signal
    })

    if (!response.ok || !response.body) {
      const reason = response.status === 429 ? 'RATE_LIMITED' : `HTTP_${response.status}`
      if (typeof onEvent === 'function') {
        onEvent('error', { code: reason, reason, fallback: true })
      }
      return { ok: false, reason }
    }

    const reader = response.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''

    while (true) {
      const { value, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })

      // SSE 以空行（\n\n 或 \r\n\r\n）分隔事件块
      let sepMatch
      const sepRegex = /\r?\n\r?\n/
      while ((sepMatch = sepRegex.exec(buffer)) !== null) {
        const block = buffer.slice(0, sepMatch.index)
        buffer = buffer.slice(sepMatch.index + sepMatch[0].length)
        if (block.trim()) {
          dispatchSseBlock(block, onEvent)
        }
      }
    }

    buffer += decoder.decode()
    if (buffer.trim()) {
      dispatchSseBlock(buffer, onEvent)
    }

    return { ok: true }
  } catch (err) {
    if (err && err.name === 'AbortError' && !timedOut) {
      return { ok: false, aborted: true, reason: 'ABORTED' }
    }
    const reason = timedOut ? 'TIMEOUT' : 'NETWORK_ERROR'
    if (typeof onEvent === 'function') {
      onEvent('error', { code: reason, reason, fallback: true })
    }
    return { ok: false, reason }
  } finally {
    clearTimeout(timer)
    if (signal) {
      signal.removeEventListener('abort', abortFromCaller)
    }
  }
}

// P2-2 只读审查意见草稿生成接口（严格 sideEffect=false，不写入审批表）
export function generateDraftReview(data = {}) {
  return request({
    url: '/ai/draft-review',
    method: 'post',
    data,
    timeout: 25000
  })
}
