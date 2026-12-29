export const requiredText = message => ({
  required: true,
  whitespace: true,
  message,
  trigger: ['blur', 'change']
})

export const totalQuotaError = value => {
  const raw = String(value ?? '').trim()
  if (!raw) return '请输入总额度'
  const amount = Number(raw)
  if (amount <= 0) return '总额度必须大于 0'
  if (!Number.isFinite(amount) || !/^\d*(?:\.\d{0,2})?$/.test(raw)) return '请输入有效金额，最多两位小数'
  return ''
}
