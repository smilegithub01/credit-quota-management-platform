/**
 * 安全 Markdown 与事实占位符解析工具（纯 JS，先完整 HTML 转义防 XSS）。
 * 支持：# 标题、加粗、行内代码（保护代码段内 **）、无序/有序列表、引用、表格横向滚动、
 * {{fact:id}} 事实胶囊占位符解析、规则码高亮、以及 unverifiedNumbers 未核验裸数字标注。
 */

const RULE_CODE_REGEX = /\b(UQMS-[A-Z0-9]+|CP_HARD_BLOCK|HARD_BLOCK|SOFT_WARN|WHITELIST|FX_REVAL_BREACH|TEMP_EXPIRED_LOCK|EXPIRY_STOP_NEW|RECON_BREAK_LOCK|SHARE_MODE_ADJUST|USAGE_RATE_(?:WARN|CRITICAL)|CUSTOMER_LIMIT_CAP|GROUP_SHARED_LIMIT_CAP|EXPOSURE_OVER_LIMIT|PRE_ALLOCATED|SHARED)\b/g

export function escapeHtml(str) {
  return String(str || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

function escapeRegExp(str) {
  return String(str || '').replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

export function isTableSeparator(line) {
  return /^\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)+\|?\s*$/.test(line)
}

export function splitTableRow(line) {
  let trimmed = String(line || '').trim()
  if (trimmed.startsWith('|')) trimmed = trimmed.slice(1)
  if (trimmed.endsWith('|')) trimmed = trimmed.slice(0, -1)
  return trimmed.split('|').map((cell) => cell.trim())
}

/**
 * 渲染行内 Markdown（输入必须是已经 escapeHtml 的安全文本）。
 */
export function formatInlineMarkdown(escapedText) {
  const codeTokens = []
  let out = String(escapedText || '').replace(/`([^`]+)`/g, (_, code) => {
    const idx = codeTokens.length
    codeTokens.push(`<code>${code}</code>`)
    return `\u0000CODE${idx}\u0000`
  })
  out = out.replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
  out = out.replace(/\u0000CODE(\d+)\u0000/g, (_, idx) => codeTokens[Number(idx)] || '')
  return out
}

/**
 * 高亮常见业务规则码/控制级别（跳过 HTML 标签与 <code> 内部内容，防止破坏标记）。
 */
export function highlightRuleCodes(safeHtml) {
  if (!safeHtml) return safeHtml
  const segments = safeHtml.split(/(<code>[\s\S]*?<\/code>|<[^>]+>)/g)
  return segments
    .map((seg, idx) => {
      if (idx % 2 === 1) return seg
      return seg.replace(RULE_CODE_REGEX, '<span class="ai-rule-code">$1</span>')
    })
    .join('')
}

/**
 * 在已转义且处理完行内代码的 HTML 文本中，将 unverifiedNumbers 标注为可悬停提示片段。
 * 跳过 HTML 标签属性与 <code>...</code> 内部内容，防止破坏标记或误伤代码。
 */
export function annotateUnverifiedNumbers(safeHtml, unverifiedNumbers = []) {
  if (!safeHtml || !Array.isArray(unverifiedNumbers) || unverifiedNumbers.length === 0) {
    return safeHtml
  }
  const uniqueTokens = Array.from(
    new Set(
      unverifiedNumbers
        .map((t) => escapeHtml(String(t || '').trim()))
        .filter(Boolean)
    )
  ).sort((a, b) => b.length - a.length)

  if (!uniqueTokens.length) return safeHtml

  const tokenRegex = new RegExp(`(${uniqueTokens.map(escapeRegExp).join('|')})`, 'g')
  const tip = escapeHtml('该数值未匹配本轮库表事实，请以原台账为准')

  // 按标签 / <code> 块切分，只在普通文本节点中标注
  const segments = safeHtml.split(/(<code>[\s\S]*?<\/code>|<[^>]+>)/g)
  return segments
    .map((seg, idx) => {
      if (idx % 2 === 1) return seg
      return seg.replace(
        tokenRegex,
        (match) => `<span class="ai-unverified-num" title="${tip}">${match}</span>`
      )
    })
    .join('')
}

/**
 * 将文本中的 {{fact:id}} 拆分为结构化片段数组，供 RichAiText.vue 交错渲染
 * 安全 HTML 块与 FactCapsule Vue 组件。
 */
export function splitFactSegments(rawText) {
  const source = String(rawText || '')
  const regex = /\{\{fact:([a-zA-Z0-9_]+)\}\}/g
  const segments = []
  let lastIndex = 0
  let match

  while ((match = regex.exec(source)) !== null) {
    if (match.index > lastIndex) {
      segments.push({ type: 'text', value: source.slice(lastIndex, match.index) })
    }
    segments.push({ type: 'fact', factId: match[1], raw: match[0] })
    lastIndex = regex.lastIndex
  }

  if (lastIndex < source.length) {
    segments.push({ type: 'text', value: source.slice(lastIndex) })
  }

  return segments.length ? segments : [{ type: 'text', value: '' }]
}

/**
 * 渲染安全 Markdown HTML。
 * 若传入 unverifiedNumbers，则在安全转义与行内格式化后标注未核验裸数字。
 */
export function renderSafeMarkdown(raw, options = {}) {
  const { unverifiedNumbers = [] } = options
  const normalized = String(raw || '').replace(/\r\n/g, '\n').replace(/\r/g, '\n')
  const lines = escapeHtml(normalized).split('\n')
  const blocks = []
  let i = 0

  const renderInline = (line) =>
    highlightRuleCodes(annotateUnverifiedNumbers(formatInlineMarkdown(line), unverifiedNumbers))

  while (i < lines.length) {
    const trimmed = lines[i].trim()
    if (!trimmed) {
      i += 1
      continue
    }

    // 表格：| 表头 | 表头 | + 分隔行
    if (trimmed.includes('|') && i + 1 < lines.length && isTableSeparator(lines[i + 1].trim())) {
      const headers = splitTableRow(trimmed)
      i += 2
      const rows = []
      while (i < lines.length && lines[i].trim() && lines[i].trim().includes('|')) {
        rows.push(splitTableRow(lines[i]))
        i += 1
      }
      const thead = `<thead><tr>${headers.map((h) => `<th>${renderInline(h)}</th>`).join('')}</tr></thead>`
      const tbody = rows.length
        ? `<tbody>${rows.map((r) => `<tr>${headers.map((_, ci) => `<td>${renderInline(r[ci] || '')}</td>`).join('')}</tr>`).join('')}</tbody>`
        : ''
      blocks.push(`<div class="cp-md-table-wrap"><table class="cp-md-table">${thead}${tbody}</table></div>`)
      continue
    }

    // 标题：# / ## / ### / ####
    const headingMatch = trimmed.match(/^(#{1,4})\s+(.*)$/)
    if (headingMatch) {
      const level = headingMatch[1].length
      blocks.push(`<h4 class="cp-md-h cp-md-h${level}">${renderInline(headingMatch[2])}</h4>`)
      i += 1
      continue
    }

    // 分隔线
    if (/^(-{3,}|\*{3,})\s*$/.test(trimmed)) {
      blocks.push('<hr class="cp-md-hr"/>')
      i += 1
      continue
    }

    // 引用块
    if (trimmed.startsWith('&gt;')) {
      const quoteLines = []
      while (i < lines.length && lines[i].trim().startsWith('&gt;')) {
        quoteLines.push(renderInline(lines[i].trim().replace(/^&gt;\s?/, '')))
        i += 1
      }
      blocks.push(`<blockquote>${quoteLines.join('<br/>')}</blockquote>`)
      continue
    }

    // 无序列表
    if (/^[-*]\s+/.test(trimmed)) {
      const items = []
      while (i < lines.length && /^[-*]\s+/.test(lines[i].trim())) {
        items.push(`<li>${renderInline(lines[i].trim().replace(/^[-*]\s+/, ''))}</li>`)
        i += 1
      }
      blocks.push(`<ul>${items.join('')}</ul>`)
      continue
    }

    // 有序列表（保留起始编号，避免因空行、段落或 {{fact:id}} 分段导致编号重置为 1）
    if (/^\d+[.)]\s+/.test(trimmed)) {
      const startMatch = trimmed.match(/^(\d+)[.)]\s+/)
      const startNum = startMatch ? Number.parseInt(startMatch[1], 10) : 1
      const items = []
      while (i < lines.length && /^\d+[.)]\s+/.test(lines[i].trim())) {
        items.push(`<li>${renderInline(lines[i].trim().replace(/^\d+[.)]\s+/, ''))}</li>`)
        i += 1
      }
      const startAttr = Number.isInteger(startNum) && startNum !== 1 ? ` start="${startNum}"` : ''
      blocks.push(`<ol${startAttr}>${items.join('')}</ol>`)
      continue
    }

    // 普通段落
    const paraLines = []
    while (i < lines.length) {
      const cur = lines[i].trim()
      if (
        !cur ||
        /^(#{1,4})\s+/.test(cur) ||
        /^(-{3,}|\*{3,})\s*$/.test(cur) ||
        cur.startsWith('&gt;') ||
        /^[-*]\s+/.test(cur) ||
        /^\d+[.)]\s+/.test(cur) ||
        (cur.includes('|') && i + 1 < lines.length && isTableSeparator(lines[i + 1].trim()))
      ) {
        break
      }
      paraLines.push(renderInline(cur))
      i += 1
    }
    if (paraLines.length) {
      blocks.push(`<p>${paraLines.join('<br/>')}</p>`)
    }
  }

  return blocks.join('')
}
