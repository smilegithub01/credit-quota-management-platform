import { ref } from 'vue'

export const THEME_KEY = 'uqms-theme'
export const DEFAULT_THEME = 'light'

function normalizeTheme(value) {
  return value === 'dark' ? 'dark' : 'light'
}

export function getStoredTheme() {
  try {
    const saved = window.localStorage.getItem(THEME_KEY)
    return normalizeTheme(saved || DEFAULT_THEME)
  } catch (e) {
    return DEFAULT_THEME
  }
}

export const currentTheme = ref(DEFAULT_THEME)

let restoreFrame

export function applyTheme(theme) {
  const next = normalizeTheme(theme)
  currentTheme.value = next
  if (typeof document !== 'undefined' && document.documentElement) {
    const root = document.documentElement
    if (root.dataset.theme !== next) {
      // 覆盖本次 Vue 更新及首次绘制。连续切换时只在最后一帧恢复过渡。
      root.classList.add('switching-theme')
      root.setAttribute('data-theme', next)
      cancelAnimationFrame(restoreFrame)
      restoreFrame = requestAnimationFrame(() => {
        restoreFrame = requestAnimationFrame(() => root.classList.remove('switching-theme'))
      })
    }
  }
  try {
    window.localStorage.setItem(THEME_KEY, next)
  } catch (e) {
    // 隐私模式或存储受限时忽略持久化错误，仍保持当前会话切换生效
  }
  return next
}

export function initTheme() {
  const initial = typeof window !== 'undefined' ? getStoredTheme() : DEFAULT_THEME
  currentTheme.value = initial
  if (typeof document !== 'undefined' && document.documentElement) {
    document.documentElement.setAttribute('data-theme', initial)
  }
  return initial
}

export function toggleTheme() {
  return applyTheme(currentTheme.value === 'dark' ? 'light' : 'dark')
}
