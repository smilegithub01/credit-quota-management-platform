const reasons = {
  INACTIVE: '停用',
  FROZEN: '冻结',
  EXPIRED: '过期',
  CHILD_DUPLICATE: '子项去重',
  OTHER: '其他'
}

export const contributionLabel = row => {
  if (row.includedInTotal === true) return '计入'
  if (row.includedInTotal !== false) return '—'
  return (reasons[row.exclusionReason] || '排除') + ' · 贡献 0'
}

export const filterBasisText = basis => {
  if (!basis || !basis.excludedByReason) return null
  const { totalRowCount, includedRowCount, excludedRowCount, excludedByReason } = basis
  const counts = [
    totalRowCount,
    includedRowCount,
    excludedRowCount,
    ...Object.values(excludedByReason)
  ]
  if (!counts.every(v => Number.isInteger(v) && v >= 0)) return null
  if (
    totalRowCount !== includedRowCount + excludedRowCount ||
    Object.values(excludedByReason).reduce((count, n) => count + n, 0) !== excludedRowCount
  )
    return null
  const breakdown = Object.entries(excludedByReason)
    .map(([key, value]) => (reasons[key] || key) + ' ' + value)
    .join(' / ')
  return [
    basis.asOfDate,
    basis.canonicalNote,
    `共 ${totalRowCount} 行，纳入 ${includedRowCount}，排除 ${excludedRowCount}（${breakdown}）`,
    basis.formulaVersion
  ]
    .filter(Boolean)
    .join(' · ')
}

export const amountText = value => {
  if (value == null || value === '' || !Number.isFinite(Number(value))) return '—'
  return Number(value).toLocaleString('zh-CN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2
  })
}

export const pageFooter = (columns, summary) => {
  const amounts = ['totalQuota', 'usedQuota', 'frozenQuota', 'availableQuota']
  return columns.map(({ property }, index) => {
    if (index === 0) return '本页合计'
    if (!amounts.includes(property)) return ''
    const text = amountText(summary?.[property])
    return text === '—' ? text : '¥' + text
  })
}

export const hasCapital = value => {
  return Number.isFinite(Number(value)) && Number(value) > 0
}

export const lifecycleStats = rows => {
  if (!Array.isArray(rows) || rows.some(row => typeof row.includedInTotal !== 'boolean')) {
    return { activeCount: '—', frozenCount: '—', preAllocCount: '—', sharedCount: '—' }
  }
  const included = rows.filter(row => row.includedInTotal)
  const modesKnown = included.every(row =>
    ['PRE_ALLOCATED', 'SHARED', 'SHARED_CEILING'].includes(row.allocationMode)
  )
  return {
    activeCount: included.length,
    frozenCount: rows.filter(row => row.exclusionReason === 'FROZEN').length,
    preAllocCount: modesKnown
      ? included.filter(row => row.allocationMode === 'PRE_ALLOCATED').length
      : '—',
    sharedCount: modesKnown
      ? included.filter(row => row.allocationMode !== 'PRE_ALLOCATED').length
      : '—'
  }
}
