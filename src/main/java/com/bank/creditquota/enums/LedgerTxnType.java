package com.bank.creditquota.enums;

/**
 * 授信额度台账交易类型枚举。
 */
public enum LedgerTxnType {
    PRE_OCCUPY("预占"),
    CONFIRM("预占转实占"),
    DIRECT_CONFIRM("直接实占"),
    RELEASE("释放"),
    EXPIRE_RELEASE("到期自动释放"),
    REPAY("还款"),
    MARGIN_SETTLE("保证金结清"),
    PAD_CONVERSION("垫款转表内"),
    INTEREST_CAPITALIZATION("利息资本化"),
    JUDICIAL_DEDUCTION("司法扣划"),
    LOCK("冻结/锁定"),
    UNLOCK("解冻/解锁"),
    LIMIT_REDUCE("额度调减"),
    RENEWAL_MIGRATE("续作迁移"),
    FX_REVAL("汇率重估");

    private final String label;

    LedgerTxnType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
