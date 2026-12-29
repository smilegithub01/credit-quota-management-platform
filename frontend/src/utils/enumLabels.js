// UQMS-09 业务主视图统一中文枚举映射。未知值回退为「—」，原始代码仅保留在接口与诊断信息中。
const maps = {
  warningType: {
    FINANCIAL: '财务预警',
    CONCENTRATION: '集中度预警',
    PLEDGE: '质押预警',
    OVERDUE: '逾期预警',
    EXPIRY: '到期预警',
    LIMIT: '额度预警'
  },
  quotaStatus: {
    ACTIVE: '生效中',
    FROZEN: '已冻结',
    INACTIVE: '已停用',
    EXPIRED: '已到期',
    RUNOFF: '只许还款'
  },
  customerType: {
    ENTERPRISE: '企业',
    INDIVIDUAL: '个人',
    FINANCIAL: '金融机构',
    GOVERNMENT: '政府机构',
    GROUP: '集团',
    UNKNOWN: '其他'
  },
  quotaType: {
    COMPREHENSIVE: '综合授信',
    CREDIT_LINE: '综合授信额度',
    GROUP_TOTAL: '集团总额度',
    WORKING_CAPITAL: '流动资金贷款',
    FIXED_ASSET: '固定资产贷款',
    TRADE_FINANCE: '贸易融资',
    GUARANTEE: '担保额度'
  },
  businessType: {
    QUOTA_CREATE: '额度申请',
    QUOTA_ADJUST: '额度调整',
    QUOTA_OCCUPY: '额度占用',
    QUOTA_FREEZE: '额度冻结',
    QUOTA_UNFREEZE: '额度解冻',
    RISK_HANDLE: '风险处理'
  },
  exposureBasis: {
    CONFIRMED_ONLY: '仅实缴',
    WITH_EXPECTED: '含预计缓释'
  }
}

export const enumLabel = (kind, value) => {
  if (value === null || value === undefined || value === '') return '—'
  return maps[kind]?.[value] || '—'
}

export const operatorLabel = value => {
  if (!value) return '—'
  return value === 'admin' ? '系统管理员（admin）' : value
}
