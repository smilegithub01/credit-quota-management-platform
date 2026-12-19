package com.bank.creditquota.enums;

/**
 * 敞口统计口径模式枚举。
 */
public enum ExposureBasisMode {
    CONFIRMED_ONLY("仅实占敞口"),
    WITH_EXPECTED("含预占/预计敞口");

    private final String label;

    ExposureBasisMode(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
