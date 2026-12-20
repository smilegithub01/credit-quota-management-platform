package com.bank.creditquota.enums;

/**
 * 临时额度生命周期状态枚举。
 */
public enum TempLimitStatus {
    PENDING("待复核"),
    ACTIVE("生效中"),
    EXPIRED("已到期"),
    CANCELLED("已撤销");

    private final String label;

    TempLimitStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
