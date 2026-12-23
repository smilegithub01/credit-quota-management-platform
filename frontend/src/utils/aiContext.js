import { reactive } from 'vue'

/**
 * 轻量级跨页面 AI 协驾上下文状态。
 * 严格遵循无副作用原则：只存放最近一次只读预检结果与抽屉开关状态，
 * 绝不缓存或伪造真实额度扣减结果。
 */
export const aiContext = reactive({
  copilotOpen: false,
  copilotDocked: false,
  pendingPrompt: '',
  lastPreflightResult: null,
  lastPreflightRequest: null,
  pendingFillAmount: null
})

export function openCopilotWithPrompt(prompt) {
  aiContext.copilotOpen = true
  if (prompt) {
    aiContext.pendingPrompt = String(prompt)
  }
}

export function setLastPreflightSnapshot(request, result) {
  aiContext.lastPreflightRequest = request ? { ...request } : null
  aiContext.lastPreflightResult = result || null
}

export function requestFillAmount(amount) {
  if (amount !== null && amount !== undefined && Number(amount) > 0) {
    aiContext.pendingFillAmount = Number(amount)
  }
}
