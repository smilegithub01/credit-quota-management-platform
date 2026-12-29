/**
 * 业务前试算与规则预检：纯函数格式化、标签映射与核对单导出工具
 */

export const preflightAmountError = value => {
  const raw = String(value ?? '').trim()
  if (!raw) return '请输入拟申请金额'
  const amount = Number(raw)
  if (!Number.isFinite(amount) || amount <= 0) return '请输入大于 0 的试算金额'
  if (!/^\d*(?:\.\d{0,2})?$/.test(raw)) return '请输入有效金额，最多两位小数'
  return ''
}

export const preflightDisabledReason = (form, loading) => {
  if (loading) return '正在执行预检试算，请稍候'
  const amountError = preflightAmountError(form.amount)
  if (amountError) return amountError
  return form.customerId || form.quotaId ? '' : '请选择客户或输入指定额度ID'
}

export const toRatioPct = (val) => {
  if (val === null || val === undefined || val === '') return null
  const num = Number(val)
  if (!Number.isFinite(num)) return null
  return num <= 1 && num > 0 ? num * 100 : num
}

export const formatMoney = (val) => {
  const num = Number(val || 0)
  return num.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
}

export const formatCompactRmb = (val) => {
  const num = Number(val || 0)
  if (Math.abs(num) >= 100000000) return `¥${(num / 100000000).toFixed(2)}亿`
  if (Math.abs(num) >= 10000) return `¥${(num / 10000).toFixed(2)}万`
  return `¥${formatMoney(num)}`
}

export const statusLabel = (s) => ({ PASS: '通过', CONDITIONAL_PASS: '有条件通过', WARN: '需关注', BLOCK: '阻断' }[s] || s)

export const levelLabel = (l) => (
  { GROUP: '集团总额度', CUSTOMER: '客户授信', PRODUCT: '子额度' }[l] || l || '额度'
)

export const exposureBasisLabel = (b) => (
  { CONFIRMED_ONLY: '仅实缴', WITH_EXPECTED: '含预计缓释' }[b] || b
)

export const revolvingTypeLabel = (val) => {
  if (val === null || val === undefined || val === '') return '—'
  const norm = String(val).trim().toUpperCase()
  if (norm === 'REVOLVING' || norm === 'TRUE' || norm === '1' || norm === 'Y') return '循环'
  if (norm === 'NON_REVOLVING' || norm === 'FALSE' || norm === '0' || norm === 'N') return '非循环'
  return '—'
}

export const quotaStatusLabel = (s) => (
  { ACTIVE: '正常', FROZEN: '冻结', INACTIVE: '停用', EXPIRED: '已过期' }[String(s || '').toUpperCase()] || (s || '—')
)

export const suggestionTypeLabel = (t) => ({
  FILL_AMOUNT: '调减金额',
  GROUP_TRANSFER: '额度调剂',
  CONFIG: '规则配置',
  STATUS: '状态恢复',
  SUPPLEMENT_MARGIN: '补充保证金',
  GUARANTEE: '补充担保',
  TERM: '期限调整'
}[t] || '调整建议')

export const escapeHtml = (val) => String(val ?? '')
  .replace(/&/g, '&amp;')
  .replace(/</g, '&lt;')
  .replace(/>/g, '&gt;')
  .replace(/"/g, '&quot;')
  .replace(/'/g, '&#39;')

export const triggerDownload = (content, mimeType, filename) => {
  const blob = new Blob([content], { type: mimeType })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  a.click()
  URL.revokeObjectURL(url)
}

const buildExportRefTag = (snapshotNo, todayStr) => (
  snapshotNo || `${todayStr}-${Date.now().toString(36).slice(-4).toUpperCase()}`
)

export const exportPreflightCsv = ({ result, form, snapshotNo, activeExposureBasis, todayStr }) => {
  if (!result) return
  const rows = [
    ['快照号', snapshotNo || '未返回（待 PR-4 接入）', '敞口口径', activeExposureBasis, '结论', result.verdict],
    ['结论说明', result.summary || '—'],
    ['客户', result.customerName || result.customerId, '产品', result.productName || result.productType, '金额', result.requestAmount || form.amount],
    [],
    ['规则项', '当前真实数据', '规则阈值/来源', '试算后结果', '结论', '说明'],
    ...(result.rules || []).map(r => [
      r.ruleName,
      r.currentValue,
      r.thresholdAndSource,
      r.projectedValue,
      statusLabel(r.status),
      r.message
    ])
  ]
  const csv = '\uFEFF' + rows
    .map(row => row.map(cell => `"${String(cell ?? '').replace(/"/g, '""')}"`).join(','))
    .join('\n')
  triggerDownload(csv, 'text/csv;charset=utf-8;', `preflight-check-${buildExportRefTag(snapshotNo, todayStr)}.csv`)
}

export const exportPreflightJson = ({ result, form, snapshotNo, activeExposureBasis, marginMetrics, todayStr }) => {
  if (!result) return
  const payload = {
    exportedAt: new Date().toISOString(),
    snapshotNo: snapshotNo || null,
    snapshotNotice: snapshotNo ? null : '后端尚未返回 snapshotNo（待 PR-4 接入）',
    exposureBasis: activeExposureBasis,
    request: {
      customerId: form.customerId || null,
      quotaId: form.quotaId || null,
      productType: form.productType || null,
      actionType: form.actionType,
      amount: form.amount,
      marginAmount: form.marginAmount ?? null,
      minMarginRatio: form.minMarginRatioPct !== undefined && form.minMarginRatioPct !== null
        ? Number((form.minMarginRatioPct / 100).toFixed(4))
        : null
    },
    marginComparison: marginMetrics && marginMetrics.visible ? marginMetrics : null,
    result
  }
  triggerDownload(
    JSON.stringify(payload, null, 2),
    'application/json;charset=utf-8;',
    `preflight-check-${buildExportRefTag(snapshotNo, todayStr)}.json`
  )
}

export const exportPreflightPrintableHtml = ({ result, form, snapshotNo, activeExposureBasis, marginMetrics, todayStr }) => {
  if (!result) return
  const refId = snapshotNo || `LOCAL-${todayStr}`
  const rulesHtml = (result.rules || []).map(item => `
        <tr>
          <td><strong>${escapeHtml(item.ruleName)}</strong><div style="font-size:11px;color:#64748b;margin-top:2px;">${escapeHtml(item.message)}</div></td>
          <td>${escapeHtml(item.currentValue)}</td>
          <td>${escapeHtml(item.thresholdAndSource)}</td>
          <td>${escapeHtml(item.projectedValue)}</td>
          <td>${escapeHtml(statusLabel(item.status))}</td>
        </tr>`).join('')
  const marginHtml = marginMetrics && marginMetrics.visible
    ? `<div style="margin:14px 0;padding:12px 14px;border:1px solid ${marginMetrics.isBelow ? '#fecaca' : '#a7f3d0'};background:${marginMetrics.isBelow ? '#fef2f2' : '#ecfdf5'};border-radius:8px;">
            <strong>最低保证金比例对比：</strong>
            实际 ${marginMetrics.actualPct.toFixed(2)}% / 最低要求 ${marginMetrics.requiredPct.toFixed(2)}%
            ${marginMetrics.isBelow ? `（缺口 ¥${formatMoney(marginMetrics.shortfallAmount)}）` : '（达标）'}
          </div>`
    : ''
  const html = `<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<title>UQMS 预检核对单 - ${escapeHtml(refId)}</title>
<style>
  body { font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Microsoft YaHei', sans-serif; color: #0f172a; margin: 28px; line-height: 1.5; }
  h1 { font-size: 20px; margin: 0 0 6px; }
  .meta { font-size: 12px; color: #475569; margin-bottom: 16px; }
  .verdict { padding: 12px 16px; border-radius: 8px; border: 1px solid #cbd5e1; background: #f8fafc; margin-bottom: 14px; }
  table { width: 100%; border-collapse: collapse; font-size: 12px; margin-top: 10px; }
  th, td { border: 1px solid #e2e8f0; padding: 8px 10px; text-align: left; vertical-align: top; }
  th { background: #f8fafc; color: #334155; }
  .print-btn { margin-bottom: 14px; padding: 6px 14px; border: 1px solid #2563eb; background: #2563eb; color: #fff; border-radius: 6px; cursor: pointer; }
  @media print { .print-btn { display: none; } }
</style>
</head>
<body>
  <button class="print-btn" onclick="window.print()">打印 / 另存为 PDF</button>
  <h1>UQMS 业务前试算与规则预检核对单</h1>
  <div class="meta">
    快照号：${escapeHtml(snapshotNo || '后端暂未返回（使用本地时间戳留痕）')} ｜ 导出时间：${escapeHtml(new Date().toLocaleString('zh-CN'))} ｜ 敞口口径：${escapeHtml(exposureBasisLabel(activeExposureBasis))}
  </div>
  <div class="verdict">
    <div><strong>预检结论：</strong>${escapeHtml(statusLabel(result.verdict) || result.verdict)} — ${escapeHtml(result.summary)}</div>
    <div style="font-size:12px;color:#475569;margin-top:4px;">
      客户：${escapeHtml(result.customerName || result.customerId)} ｜ 产品：${escapeHtml(result.productName || result.productType)} ｜ 拟申请金额：¥${formatMoney(result.requestAmount || form.amount)}
    </div>
  </div>
  ${marginHtml}
  <table>
    <thead><tr><th>规则项</th><th>当前真实数据</th><th>规则阈值 / 来源</th><th>试算后结果</th><th>结论</th></tr></thead>
    <tbody>${rulesHtml}</tbody>
  </table>
</body>
</html>`
  triggerDownload(html, 'text/html;charset=utf-8;', `preflight-checklist-${buildExportRefTag(snapshotNo, todayStr)}.html`)
}
