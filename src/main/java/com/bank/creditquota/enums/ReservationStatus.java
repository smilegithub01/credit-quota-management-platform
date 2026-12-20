package com.bank.creditquota.enums;

/**
 * 预占完整状态机枚举（阶段 B2-2）。
 * 状态流转：RESERVED -> CONFIRMED / PARTIAL_CONFIRMED / CANCELLED / EXPIRED / LATE_CONFIRMED
 */
public enum ReservationStatus {
    RESERVED("已预占"),
    CONFIRMED("已确认"),
    PARTIAL_CONFIRMED("部分确认"),
    CANCELLED("已取消"),
    EXPIRED("已超时"),
    LATE_CONFIRMED("超时强入账");

    private final String label;

    ReservationStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public boolean isTerminal() {
        return this == CONFIRMED || this == PARTIAL_CONFIRMED || this == CANCELLED || this == LATE_CONFIRMED;
    }
}
