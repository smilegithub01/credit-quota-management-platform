package com.bank.creditquota.enums;

/**
 * 双人复核（Maker-Checker）动作状态机枚举。
 * 状态流转：PENDING -> APPROVED / REJECTED / CANCELLED / EXPIRED。
 */
public enum ApprovalActionStatus {
    PENDING("待复核"),
    APPROVED("已通过"),
    REJECTED("已驳回"),
    CANCELLED("已撤销"),
    EXPIRED("已过期");

    private final String label;

    ApprovalActionStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public boolean isTerminal() {
        return this != PENDING;
    }

    public boolean canTransitionTo(ApprovalActionStatus target) {
        if (target == null) {
            return false;
        }
        return this == PENDING && target.isTerminal();
    }
}
