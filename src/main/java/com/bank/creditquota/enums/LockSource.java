package com.bank.creditquota.enums;

/**
 * 额度冻结/锁定来源枚举。
 */
public enum LockSource {
    EWS_HARD("预警硬拦截冻结"),
    MANUAL_RISK("人工风控冻结"),
    COLLATERAL_BREACH("押品/缓释违约冻结"),
    FX_REVAL_BREACH("汇率重估超限冻结"),
    JUDICIAL("司法冻结"),
    APPROVAL_CANCEL("批复取消冻结"),
    LIMIT_REDUCTION_LOCK("额度调减锁额");

    private final String label;

    LockSource(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
