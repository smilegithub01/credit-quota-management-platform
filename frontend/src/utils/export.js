// 前端导出工具：将数据导出为 CSV（Excel 可直接打开）

function escapeCell(value) {
  if (value === null || value === undefined) return ''
  const text = String(value).replace(/"/g, '""')
  return /[",\n\r]/.test(text) ? `"${text}"` : text
}

/**
 * 导出 CSV 文件
 * @param {string} filename 文件名（不含扩展名）
 * @param {Array<{label: string, prop: string, formatter?: Function}>} columns 列定义
 * @param {Array<Object>} rows 数据
 */
export function exportCsv(filename, columns, rows) {
  if (!rows || rows.length === 0) {
    return false
  }
  const header = columns.map(col => escapeCell(col.label)).join(',')
  const body = rows
    .map(row =>
      columns
        .map(col => {
          const raw = col.formatter ? col.formatter(row) : row[col.prop]
          return escapeCell(raw)
        })
        .join(',')
    )
    .join('\r\n')
  // BOM 保证 Excel 正确识别 UTF-8 中文
  const content = '\uFEFF' + header + '\r\n' + body
  const blob = new Blob([content], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `${filename}.csv`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
  return true
}

// 仅用于展示。不要将占位符写回编辑表单或接口。
export function displayText(value) {
  const text = String(value ?? '').trim()
  return !text || text === '-' ? '—' : text
}

// 格式化金额（千分位，默认两位小数）
export function formatMoney(value, digits = 2) {
  if (displayText(value) === '—') return '—'
  const num = Number(value)
  if (Number.isNaN(num)) return String(value)
  return num.toLocaleString('zh-CN', {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits
  })
}

// 格式化日期（取日期部分）
export function formatDate(value) {
  if (displayText(value) === '—') return '—'
  const text = Array.isArray(value) ? value.slice(0, 3).join('-') : String(value)
  return text.substring(0, 10)
}

// 格式化日期时间，兼容 ISO 字符串与数组
export function formatDateTime(value) {
  if (displayText(value) === '—') return '—'
  if (Array.isArray(value)) {
    const [y, m, d, h = 0, mi = 0] = value
    return `${y}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')} ${String(h).padStart(2, '0')}:${String(mi).padStart(2, '0')}`
  }
  const text = String(value)
  if (text.includes('T')) {
    return text.substring(0, 16).replace('T', ' ')
  }
  return text
}
