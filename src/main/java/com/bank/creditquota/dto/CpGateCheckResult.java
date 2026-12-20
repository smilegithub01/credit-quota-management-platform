package com.bank.creditquota.dto;

import com.bank.creditquota.entity.CreditApprovalCp;

import java.util.Collections;
import java.util.List;

/**
 * 授信批复 CP 闸门校验结果 DTO。
 */
public class CpGateCheckResult {

    private boolean allowed;
    private String decision;
    private String ruleId;
    private String errorCode;
    private String message;
    private List<CreditApprovalCp> blockedCps = Collections.emptyList();
    private List<CreditApprovalCp> warningCps = Collections.emptyList();

    public static CpGateCheckResult pass(String message) {
        CpGateCheckResult result = new CpGateCheckResult();
        result.setAllowed(true);
        result.setDecision("PASS");
        result.setRuleId("CP_HARD_BLOCK");
        result.setMessage(message != null ? message : "前置条件校验通过");
        return result;
    }

    public static CpGateCheckResult warn(String message, List<CreditApprovalCp> warningCps) {
        CpGateCheckResult result = new CpGateCheckResult();
        result.setAllowed(true);
        result.setDecision("WARN");
        result.setRuleId("CP_HARD_BLOCK");
        result.setErrorCode("UQMS-B023");
        result.setMessage(message);
        result.setWarningCps(warningCps != null ? warningCps : Collections.emptyList());
        return result;
    }

    public static CpGateCheckResult block(String message,
                                          List<CreditApprovalCp> blockedCps,
                                          List<CreditApprovalCp> warningCps) {
        CpGateCheckResult result = new CpGateCheckResult();
        result.setAllowed(false);
        result.setDecision("BLOCK");
        result.setRuleId("CP_HARD_BLOCK");
        result.setErrorCode("UQMS-B023");
        result.setMessage(message);
        result.setBlockedCps(blockedCps != null ? blockedCps : Collections.emptyList());
        result.setWarningCps(warningCps != null ? warningCps : Collections.emptyList());
        return result;
    }

    public boolean isAllowed() {
        return allowed;
    }

    public void setAllowed(boolean allowed) {
        this.allowed = allowed;
    }

    public String getDecision() {
        return decision;
    }

    public void setDecision(String decision) {
        this.decision = decision;
    }

    public String getRuleId() {
        return ruleId;
    }

    public void setRuleId(String ruleId) {
        this.ruleId = ruleId;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public List<CreditApprovalCp> getBlockedCps() {
        return blockedCps;
    }

    public void setBlockedCps(List<CreditApprovalCp> blockedCps) {
        this.blockedCps = blockedCps;
    }

    public List<CreditApprovalCp> getWarningCps() {
        return warningCps;
    }

    public void setWarningCps(List<CreditApprovalCp> warningCps) {
        this.warningCps = warningCps;
    }
}
