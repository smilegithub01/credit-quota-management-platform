package com.bank.creditquota.enums;

/**
 * 额度循环属性枚举。
 */
public enum RevolvingType {
    REVOLVING("循环额度"),
    NON_REVOLVING("非循环额度");

    private final String label;

    RevolvingType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
