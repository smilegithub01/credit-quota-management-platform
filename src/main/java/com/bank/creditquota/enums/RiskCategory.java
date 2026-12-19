package com.bank.creditquota.enums;

/**
 * 授信风险分类枚举。
 */
public enum RiskCategory {
    EXPOSURE("敞口类"),
    LOW_RISK("低风险类"),
    MIXED("混合类");

    private final String label;

    RiskCategory(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
