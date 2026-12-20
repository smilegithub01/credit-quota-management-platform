package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.CpGateCheckResult;
import com.bank.creditquota.entity.CreditApprovalCp;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.mapper.CreditApprovalCpMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.spi.ControlRule;
import com.bank.creditquota.spi.ControlRuleResult;
import com.bank.creditquota.spi.ExposureContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 授信批复前置条件（CP）硬闸门服务。
 * 实现 {@link ControlRule} SPI，order() = 10 置于余额校验之前：
 * - 区分 quota_id IS NULL（批复级：拦其下全部额度）与 quota_id = ?（单笔级：只拦自身）。
 * - 硬阻断未满足且未豁免的 PRE_DISBURSEMENT 条件，返回 CP_HARD_BLOCK。
 * - POST_DISBURSEMENT 逾期策略受 uqms.cp.post-disbursement-policy 控制（默认 WARN，可切 BLOCK）。
 */
@Service
public class CpGateService implements ControlRule {

    private static final Logger log = LoggerFactory.getLogger(CpGateService.class);

    public static final String RULE_ID = "CP_HARD_BLOCK";
    public static final int RULE_ORDER = 10;
    public static final String CATEGORY_PRE = "PRE_DISBURSEMENT";
    public static final String CATEGORY_POST = "POST_DISBURSEMENT";
    public static final String POLICY_WARN = "WARN";
    public static final String POLICY_BLOCK = "BLOCK";

    private final CreditApprovalCpMapper cpMapper;
    private final CreditQuotaMapper creditQuotaMapper;
    private final String postDisbursementPolicy;

    @Autowired
    public CpGateService(CreditApprovalCpMapper cpMapper,
                         @Autowired(required = false) CreditQuotaMapper creditQuotaMapper,
                         @Value("${uqms.cp.post-disbursement-policy:WARN}") String postDisbursementPolicy) {
        this.cpMapper = cpMapper;
        this.creditQuotaMapper = creditQuotaMapper;
        this.postDisbursementPolicy = normalizePolicy(postDisbursementPolicy);
    }

    @Override
    public String ruleId() {
        return RULE_ID;
    }

    @Override
    public int order() {
        return RULE_ORDER;
    }

    @Override
    public ControlRuleResult evaluate(ExposureContext context) {
        if (context == null) {
            return ControlRuleResult.pass("无敞口上下文，跳过CP校验");
        }
        Long quotaId = context.getQuotaId();
        Long approvalId = parseApprovalId(context.getApprovalId());
        if (approvalId == null && quotaId != null && creditQuotaMapper != null) {
            CreditQuota quota = creditQuotaMapper.selectById(quotaId);
            if (quota != null) {
                approvalId = quota.getApprovalId();
            }
        }
        CpGateCheckResult result = checkGate(approvalId, quotaId, LocalDate.now());
        if (!result.isAllowed()) {
            return ControlRuleResult.block(UqmsErrorCode.B023, result.getMessage());
        }
        if ("WARN".equals(result.getDecision())) {
            return ControlRuleResult.warn(UqmsErrorCode.B023, result.getMessage());
        }
        return ControlRuleResult.pass(result.getMessage());
    }

    /**
     * 只读校验指定批复与额度节点的 CP 闸门状态。
     */
    public CpGateCheckResult checkGate(Long approvalId, Long quotaId) {
        return checkGate(approvalId, quotaId, LocalDate.now());
    }

    public CpGateCheckResult checkGate(Long approvalId, Long quotaId, LocalDate asOfDate) {
        if (approvalId == null && quotaId == null) {
            return CpGateCheckResult.pass("未关联批复或额度节点，跳过CP校验");
        }
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        List<CreditApprovalCp> candidates;
        if (approvalId != null) {
            candidates = cpMapper.selectApplicableCps(approvalId, quotaId);
        } else {
            candidates = cpMapper.selectByQuotaId(quotaId);
        }
        if (candidates == null || candidates.isEmpty()) {
            return CpGateCheckResult.pass("无待核验前置条件");
        }

        List<CreditApprovalCp> blocked = new ArrayList<>();
        List<CreditApprovalCp> warnings = new ArrayList<>();

        for (CreditApprovalCp cp : candidates) {
            if (cp == null || cp.isSatisfiedOrWaived()) {
                continue;
            }
            if (!isApplicableToQuota(cp, quotaId)) {
                continue;
            }
            String category = cp.getCpCategory() != null ? cp.getCpCategory().trim().toUpperCase() : CATEGORY_PRE;
            if (CATEGORY_PRE.equals(category)) {
                if (cp.isHardBlockEnabled()) {
                    blocked.add(cp);
                } else {
                    warnings.add(cp);
                }
            } else if (CATEGORY_POST.equals(category)) {
                boolean overdue = cp.getDueDate() != null && cp.getDueDate().isBefore(effectiveDate);
                if (overdue) {
                    if (POLICY_BLOCK.equals(postDisbursementPolicy)) {
                        blocked.add(cp);
                    } else {
                        warnings.add(cp);
                    }
                }
            }
        }

        if (!blocked.isEmpty()) {
            String codes = formatCpSummary(blocked);
            String msg = RULE_ID + ": 存在未满足且未豁免的前置条件 [" + codes + "]";
            log.info("CP硬拦截命中: approvalId={}, quotaId={}, count={}", approvalId, quotaId, blocked.size());
            return CpGateCheckResult.block(msg, blocked, warnings);
        }
        if (!warnings.isEmpty()) {
            String codes = formatCpSummary(warnings);
            String msg = RULE_ID + " WARN: 存在逾期贷后条件或软提醒条件 [" + codes + "]";
            return CpGateCheckResult.warn(msg, warnings);
        }
        return CpGateCheckResult.pass("全部适用前置条件已满足或已豁免");
    }

    public String getPostDisbursementPolicy() {
        return postDisbursementPolicy;
    }

    private boolean isApplicableToQuota(CreditApprovalCp cp, Long quotaId) {
        if (cp.isApprovalLevel()) {
            return true;
        }
        return quotaId != null && quotaId.equals(cp.getQuotaId());
    }

    private String formatCpSummary(List<CreditApprovalCp> cps) {
        if (cps == null || cps.isEmpty()) {
            return "";
        }
        return cps.stream()
                .map(cp -> {
                    String scope = cp.isApprovalLevel() ? "批复级" : "单笔级";
                    String code = cp.getCpCode() != null ? cp.getCpCode() : ("CP#" + cp.getCpId());
                    return code + "(" + scope + ")";
                })
                .collect(Collectors.joining(", "));
    }

    private Long parseApprovalId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String normalizePolicy(String policy) {
        if (policy != null && POLICY_BLOCK.equalsIgnoreCase(policy.trim())) {
            return POLICY_BLOCK;
        }
        return POLICY_WARN;
    }

    /**
     * 辅助方法：用于测试或调用方获取不可变空列表语义一致的策略常量。
     */
    public static List<CreditApprovalCp> emptyCps() {
        return Collections.emptyList();
    }
}
