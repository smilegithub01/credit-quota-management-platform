package com.bank.creditquota.spi;

import com.bank.creditquota.common.UqmsErrorCode;

import java.util.Objects;

/**
 * 管控规则评估结果。
 */
public final class ControlRuleResult {

    public enum Decision {
        PASS,
        CONDITIONAL_PASS,
        BLOCK,
        WARN
    }

    private final Decision decision;
    private final UqmsErrorCode errorCode;
    private final String message;

    private ControlRuleResult(Decision decision, UqmsErrorCode errorCode, String message) {
        this.decision = Objects.requireNonNull(decision, "decision must not be null");
        this.errorCode = errorCode;
        this.message = message;
    }

    public static ControlRuleResult pass() {
        return new ControlRuleResult(Decision.PASS, null, "通过");
    }

    public static ControlRuleResult pass(String message) {
        return new ControlRuleResult(Decision.PASS, null, message);
    }

    public static ControlRuleResult conditionalPass(String message) {
        return new ControlRuleResult(Decision.CONDITIONAL_PASS, null, message);
    }

    public static ControlRuleResult warn(String message) {
        return new ControlRuleResult(Decision.WARN, null, message);
    }

    public static ControlRuleResult warn(UqmsErrorCode errorCode, String message) {
        return new ControlRuleResult(Decision.WARN, errorCode,
                message != null ? message : (errorCode != null ? errorCode.getMessage() : null));
    }

    public static ControlRuleResult block(UqmsErrorCode errorCode) {
        return new ControlRuleResult(Decision.BLOCK, errorCode,
                errorCode != null ? errorCode.getMessage() : "规则拦截");
    }

    public static ControlRuleResult block(UqmsErrorCode errorCode, String message) {
        return new ControlRuleResult(Decision.BLOCK, errorCode,
                message != null ? message : (errorCode != null ? errorCode.getMessage() : "规则拦截"));
    }

    public Decision getDecision() {
        return decision;
    }

    public UqmsErrorCode getErrorCode() {
        return errorCode;
    }

    public String getMessage() {
        return message;
    }

    public boolean isBlocked() {
        return decision == Decision.BLOCK;
    }

    public boolean isAllowed() {
        return decision != Decision.BLOCK;
    }
}
