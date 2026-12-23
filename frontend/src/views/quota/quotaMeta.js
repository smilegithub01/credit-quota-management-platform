export const emptyQuotaForm = () => ({
  customerId: '',
  quotaType: 'CREDIT_LINE',
  quotaSubtype: '',
  totalQuota: 0,
  usedQuota: 0,
  frozenQuota: 0,
  availableQuota: 0,
  currency: 'CNY',
  quotaLevel: 'CUSTOMER',
  parentQuotaId: null,
  effectiveDate: '',
  expireDate: '',
  quotaStatus: 'ACTIVE',
  guaranteeInfo: '',
  riskControlMeasures: '',
  quotaManager: ''
})

export const OPERATION_META = {
  adjust: { title: '调整额度', needsAmount: true, tip: '调整金额可正可负，正数增加、负数减少总额度。' },
  occupy: { title: '占用额度', needsAmount: true, tip: '占用额度会增加已用额度并减少可用额度。' },
  release: { title: '释放额度', needsAmount: true, tip: '释放额度会减少已用额度并恢复可用额度。' },
  freeze: { title: '冻结额度', needsAmount: true, tip: '冻结额度会从可用额度中划出，不可继续使用。' },
  unfreeze: { title: '解冻额度', needsAmount: true, tip: '解冻额度会将冻结金额恢复为可用额度。' },
  enable: { title: '启用额度', needsAmount: false, tip: '启用后额度状态变更为 ACTIVE。' },
  disable: { title: '停用额度', needsAmount: false, tip: '停用后该额度不可继续占用，并级联停用下级子额度。' },
  distribute: { title: '集团额度分配', needsAmount: true, tip: '向集团成员子客户分配额度，受单户最高分配比例与成员关系校验管控。' }
}

export const FX_DIMENSION_LABELS = {
  APPROVAL: '按批复',
  CUSTOMER: '按客户',
  GROUP: '按集团'
}

export const LOCK_BUCKET_META = {
  FX_REVAL_BREACH: { label: '汇率重估突破', type: 'danger' },
  COLLATERAL_BREACH: { label: '押品跌破阈值', type: 'warning' },
  EWS_HARD: { label: 'EWS硬预警', type: 'danger' },
  EWS_SOFT: { label: 'EWS软预警', type: 'warning' },
  OVERDUE: { label: '逾期锁定', type: 'danger' },
  MANUAL: { label: '人工锁定', type: 'info' }
}
