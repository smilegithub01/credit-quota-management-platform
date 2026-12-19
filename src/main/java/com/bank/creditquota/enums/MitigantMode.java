package com.bank.creditquota.enums;

/**
 * 风险缓释/押品抵扣模式枚举。
 */
public enum MitigantMode {
    PER_CONTRACT("逐笔缓释"),
    POOL_NETTING("池化净额缓释");

    private final String label;

    MitigantMode(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
