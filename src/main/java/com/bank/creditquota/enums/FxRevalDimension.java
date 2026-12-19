package com.bank.creditquota.enums;

/**
 * 外币汇率重估管控维度枚举。
 */
public enum FxRevalDimension {
    APPROVAL("批复维度"),
    CUSTOMER("客户维度"),
    GROUP("集团维度");

    private final String label;

    FxRevalDimension(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
