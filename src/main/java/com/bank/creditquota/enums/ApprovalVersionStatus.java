package com.bank.creditquota.enums;

/**
 * 授信批复版本状态枚举（用于批复版本切换与存量 RUNOFF 管理）。
 */
public enum ApprovalVersionStatus {
    ACTIVE("生效中"),
    SUPERSEDED("已替代"),
    RUNOFF("存量清收");

    private final String label;

    ApprovalVersionStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
