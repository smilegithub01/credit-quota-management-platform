/**
 * 前端导航范围与演示入口开关（vue-cli-service 编译期环境变量）。
 *
 * VUE_APP_NAV_SCOPE (production=ledger, rebuild trigger 2026-12-20):
 *   - 'ledger': 收敛导航，隐去押品/贷后、五级分类、逾期催收、年审、财务/风险监控红标及 AI 协驾聊天入口
 *   - 'all' 或未设置: 保留现有完整菜单兼容
 *
 * VUE_APP_SIM_ENABLED:
 *   - 'false': 隐藏并拦截演示演练台 (/demo)
 *   - 其他或未设置: 保留演练台入口
 */

export const NAV_SCOPE = (process.env.VUE_APP_NAV_SCOPE || 'ledger').trim().toLowerCase()

export const isLedgerScope = NAV_SCOPE === 'ledger'

export const isSimEnabled = String(process.env.VUE_APP_SIM_ENABLED || 'true').trim().toLowerCase() !== 'false'

const LEDGER_HIDDEN_PREFIXES = ['/postloan', '/risk']

export function isRouteAllowed(path) {
  if (!path) return true
  if (isLedgerScope && LEDGER_HIDDEN_PREFIXES.some(prefix => path === prefix || path.startsWith(prefix + '/'))) {
    return false
  }
  if (!isSimEnabled && (path === '/demo' || path.startsWith('/demo/'))) {
    return false
  }
  return true
}
