export const dashboardDate = date => {
  const day = date.toLocaleDateString('zh-CN', { year: 'numeric', month: 'long', day: 'numeric' })
  return day + ' ' + date.toLocaleDateString('zh-CN', { weekday: 'long' })
}

export const defaultTodoTab = (pending, warnings) => {
  if (pending > 0) return 'review'
  return warnings > 0 ? 'alert' : 'review'
}

const riskLevels = {
  LOW: ['低风险', 'var(--mitigation-solid)'],
  MEDIUM: ['中风险', 'var(--warn)'],
  HIGH: ['高风险', 'var(--danger)'],
  CRITICAL: ['危急风险', 'var(--ai)']
}

const customerLabels = {
  ENTERPRISE: '企业',
  INDIVIDUAL: '个人',
  FINANCIAL: '金融机构',
  GOVERNMENT: '政府机构',
  GROUP: '集团',
  UNKNOWN: '其他'
}

const validCounts = data => {
  return (
    data &&
    !Array.isArray(data) &&
    typeof data === 'object' &&
    Object.values(data).every(value => Number.isSafeInteger(value) && value >= 0)
  )
}

// 接口固定返回四级计数（含 0），缺级时无法确定分母。保留接口额外返回的类别。
export const riskDistribution = data => {
  if (!validCounts(data) || !Object.keys(riskLevels).every(key => key in data)) return null
  const total = Object.values(data).reduce((sum, count) => sum + count, 0)
  const stops = []
  let cumulative = 0
  const items = Object.entries(data).map(([level, count]) => {
    const [name, color] = riskLevels[level] || [level, 'var(--muted)']
    if (count > 0) {
      const start = cumulative
      cumulative += count
      stops.push(color + ' ' + (start / total) * 100 + '% ' + (cumulative / total) * 100 + '%')
    }
    return { name, color, count, percent: total ? ((count / total) * 100).toFixed(1) + '%' : '—' }
  })
  return {
    total,
    items,
    background: total ? 'conic-gradient(' + stops.join(', ') + ')' : 'var(--track)'
  }
}

export const customerTypeBars = data => {
  if (!validCounts(data)) return []
  const max = Math.max(1, ...Object.values(data))
  return Object.entries(data).map(([type, count]) => ({
    name: customerLabels[type] || type,
    count,
    width: (count / max) * 100 + '%'
  }))
}
