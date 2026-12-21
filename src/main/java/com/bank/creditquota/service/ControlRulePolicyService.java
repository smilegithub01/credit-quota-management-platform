package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.ApprovalActionRequest;
import com.bank.creditquota.entity.ApprovalAction;
import com.bank.creditquota.entity.ControlRulePolicy;
import com.bank.creditquota.mapper.ControlRulePolicyMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 强弱控规则分级与共享/独享调剂策略服务。
 * 支持 HARD_BLOCK（刚性拦截）/ SOFT_WARN（柔性提示）/ WHITELIST（白名单）；
 * 其中 WHITELIST 及 requiresReview=true 的规则变更必须走 Maker-Checker 复核。
 */
@Service
public class ControlRulePolicyService {

    public static final String LEVEL_HARD_BLOCK = "HARD_BLOCK";
    public static final String LEVEL_SOFT_WARN = "SOFT_WARN";
    public static final String LEVEL_WHITELIST = "WHITELIST";

    public static final String SHARE_SHARED = "SHARED";
    public static final String SHARE_EXCLUSIVE = "EXCLUSIVE";

    public static final String TARGET_TYPE_RULE = "RULE";
    public static final String ACTION_POLICY_UPDATE = "POLICY_UPDATE";

    private static final Set<String> VALID_LEVELS = new HashSet<>(Arrays.asList(
            LEVEL_HARD_BLOCK, LEVEL_SOFT_WARN, LEVEL_WHITELIST));
    private static final Set<String> VALID_SHARE_MODES = new HashSet<>(Arrays.asList(
            SHARE_SHARED, SHARE_EXCLUSIVE));

    private final ControlRulePolicyMapper policyMapper;
    private final ApprovalActionService approvalActionService;

    public ControlRulePolicyService(ControlRulePolicyMapper policyMapper,
                                    ApprovalActionService approvalActionService) {
        this.policyMapper = policyMapper;
        this.approvalActionService = approvalActionService;
    }

    public List<ControlRulePolicy> listPolicies(String category, String controlLevel) {
        if (controlLevel != null && !controlLevel.isBlank()
                && !VALID_LEVELS.contains(controlLevel.trim().toUpperCase())) {
            throw new BusinessException(400, UqmsErrorCode.B001.getCode() + ": 非法 controlLevel=" + controlLevel);
        }
        String normCat = (category != null && !category.isBlank()) ? category.trim().toUpperCase() : null;
        String normLv = (controlLevel != null && !controlLevel.isBlank()) ? controlLevel.trim().toUpperCase() : null;
        List<ControlRulePolicy> rows = policyMapper.selectAll(normCat, normLv);
        return rows != null ? rows : Collections.emptyList();
    }

    public BigDecimal resolveThreshold(String ruleCode, BigDecimal defaultValue) {
        if (policyMapper == null || ruleCode == null) {
            return defaultValue;
        }
        try {
            ControlRulePolicy p = policyMapper.selectByCode(ruleCode);
            if (p != null && Boolean.TRUE.equals(p.getEnabled()) && p.getThresholdValue() != null) {
                return p.getThresholdValue();
            }
        } catch (Exception ignored) {
            // 若目标库尚未执行 V011，回退默认阈值确保主链路可用
        }
        return defaultValue;
    }

    public Map<String, Object> updateOrSubmitPolicy(String ruleCode,
                                                    String controlLevel,
                                                    BigDecimal thresholdValue,
                                                    String shareMode,
                                                    Boolean enabled,
                                                    String description,
                                                    String reason,
                                                    String operator) {
        if (ruleCode == null || ruleCode.isBlank()) {
            throw new BusinessException(400, UqmsErrorCode.B001.getCode() + ": ruleCode 不能为空");
        }
        ControlRulePolicy existing = policyMapper.selectByCode(ruleCode.trim());
        if (existing == null) {
            throw new BusinessException(404, UqmsErrorCode.B002.getCode() + ": 规则策略不存在 ruleCode=" + ruleCode);
        }

        String nextLevel = (controlLevel != null && !controlLevel.isBlank())
                ? controlLevel.trim().toUpperCase() : existing.getControlLevel();
        if (!VALID_LEVELS.contains(nextLevel)) {
            throw new BusinessException(400, UqmsErrorCode.B001.getCode() + ": 非法 controlLevel=" + nextLevel);
        }

        String nextShareMode = (shareMode != null && !shareMode.isBlank())
                ? shareMode.trim().toUpperCase() : existing.getShareMode();
        if (nextShareMode != null && !nextShareMode.isBlank() && !VALID_SHARE_MODES.contains(nextShareMode)) {
            throw new BusinessException(400, UqmsErrorCode.B001.getCode() + ": 非法 shareMode=" + nextShareMode);
        }

        boolean needsReview = Boolean.TRUE.equals(existing.getRequiresReview())
                || LEVEL_WHITELIST.equals(nextLevel)
                || LEVEL_WHITELIST.equals(existing.getControlLevel())
                || !nextLevel.equals(existing.getControlLevel());

        Map<String, Object> res = new HashMap<>();
        if (needsReview) {
            ApprovalActionRequest req = new ApprovalActionRequest();
            req.setTargetType(TARGET_TYPE_RULE);
            req.setTargetId(0L);
            req.setAction(ACTION_POLICY_UPDATE);
            req.setReason(reason != null && !reason.isBlank()
                    ? reason
                    : "规则变更申请 " + existing.getRuleCode() + ": " + existing.getControlLevel() + " -> " + nextLevel);
            req.setEvidenceRef("RULE:" + existing.getRuleCode());
            ApprovalAction action = approvalActionService.submit(req, operator);
            res.put("appliedDirectly", false);
            res.put("requiresReview", true);
            res.put("approvalActionId", action.getActionId());
            res.put("status", action.getStatus());
            res.put("ruleCode", existing.getRuleCode());
            res.put("targetControlLevel", nextLevel);
            res.put("message", "该规则分级变更须走 Maker-Checker 双人复核，已提交复核单 #" + action.getActionId());
            return res;
        }

        existing.setControlLevel(nextLevel);
        if (thresholdValue != null) {
            if (thresholdValue.compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException(400, UqmsErrorCode.B001.getCode() + ": thresholdValue 不能为负数");
            }
            existing.setThresholdValue(thresholdValue);
        }
        existing.setShareMode(nextShareMode);
        if (enabled != null) {
            existing.setEnabled(enabled);
        }
        if (description != null) {
            existing.setDescription(description);
        }
        existing.setUpdatedBy(operator != null ? operator : "SYSTEM");
        policyMapper.updatePolicy(existing);

        res.put("appliedDirectly", true);
        res.put("requiresReview", false);
        res.put("rule", existing);
        res.put("message", "柔性提示规则阈值已更新");
        return res;
    }
}
