package com.bank.creditquota.service;

import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.QuotaUsageDetail;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 系统维护服务：额度过期失效、超时预占释放、使用率巡检。
 * 由 ScheduledTasks 定时触发，也可手工调用。
 */
@Service
public class MaintenanceService {

    private static final Logger log = LoggerFactory.getLogger(MaintenanceService.class);

    private final CreditQuotaMapper creditQuotaMapper;
    private final QuotaUsageDetailMapper quotaUsageDetailMapper;
    private final RiskWarningMapper riskWarningMapper;
    private final UnifiedCreditService unifiedCreditService;

    public MaintenanceService(CreditQuotaMapper creditQuotaMapper,
                              QuotaUsageDetailMapper quotaUsageDetailMapper,
                              RiskWarningMapper riskWarningMapper,
                              UnifiedCreditService unifiedCreditService) {
        this.creditQuotaMapper = creditQuotaMapper;
        this.quotaUsageDetailMapper = quotaUsageDetailMapper;
        this.riskWarningMapper = riskWarningMapper;
        this.unifiedCreditService = unifiedCreditService;
    }

    /** 将已过期的 ACTIVE 额度置为 EXPIRED，返回处理条数 */
    @Transactional
    public int expireOverdueQuotas() {
        LocalDateTime now = LocalDateTime.now();
        int count = 0;
        for (CreditQuota quota : creditQuotaMapper.selectByStatus("ACTIVE")) {
            if (quota.getExpireDate() != null && quota.getExpireDate().isBefore(now)) {
                creditQuotaMapper.updateQuotaStatus(quota.getQuotaId(), "EXPIRED");
                count++;
                log.info("额度已过期自动失效: quotaId={}", quota.getQuotaId());
            }
        }
        return count;
    }

    /**
     * 释放超时预占：超过 ttlHours 小时仍未转占用/取消的预占，自动回退冻结额度。
     * 依赖 businessRefNo 做幂等判断，无参考号的历史预占不自动处理。
     */
    @Transactional
    public int releaseExpiredPreOccupies(int ttlHours) {
        LocalDateTime deadline = LocalDateTime.now().minusHours(ttlHours);
        int count = 0;
        for (QuotaUsageDetail pre : quotaUsageDetailMapper.selectByTransactionType("PRE_OCCUPY")) {
            LocalDateTime time = pre.getTransactionTime() != null ? pre.getTransactionTime() : pre.getCreatedTime();
            if (time == null || time.isAfter(deadline)) {
                continue;
            }
            String ref = pre.getBusinessRefNo();
            if (ref == null || ref.isBlank()) {
                continue;
            }
            boolean settled =
                quotaUsageDetailMapper.selectByBusinessRefNoAndType(ref, "CANCEL_PRE_OCCUPY") != null
                    || quotaUsageDetailMapper.selectByBusinessRefNoAndType(ref, "OCCUPY") != null
                    || quotaUsageDetailMapper.selectByBusinessRefNoAndType(ref, "PRE_OCCUPY_EXPIRE") != null;
            if (settled) {
                continue;
            }
            CreditQuota quota = creditQuotaMapper.selectById(pre.getQuotaId());
            if (quota == null) {
                continue;
            }
            BigDecimal amount = pre.getTransactionAmount();
            BigDecimal frozen = quota.getFrozenQuota() != null ? quota.getFrozenQuota() : BigDecimal.ZERO;
            BigDecimal released = amount.min(frozen);
            quota.setFrozenQuota(frozen.subtract(released));
            quota.setAvailableQuota(quota.getAvailableQuota().add(released));
            quota.setUpdatedTime(LocalDateTime.now());
            creditQuotaMapper.updateById(quota);

            QuotaUsageDetail detail = new QuotaUsageDetail();
            detail.setQuotaId(quota.getQuotaId());
            detail.setCustomerId(quota.getCustomerId());
            detail.setTransactionType("PRE_OCCUPY_EXPIRE");
            detail.setTransactionAmount(released);
            detail.setBeforeBalance(quota.getAvailableQuota().subtract(released));
            detail.setAfterBalance(quota.getAvailableQuota());
            detail.setBusinessType("CREDIT");
            detail.setBusinessRefNo(ref);
            detail.setOperator("SYSTEM");
            detail.setTransactionTime(LocalDateTime.now());
            detail.setRemark("预占超时自动释放");
            detail.setCreatedBy("SYSTEM");
            detail.setCreatedTime(LocalDateTime.now());
            quotaUsageDetailMapper.insert(detail);
            count++;
            log.info("预占超时自动释放: ref={}, amount={}", ref, released);
        }
        return count;
    }

    /** 使用率巡检：已用/总额超过阈值生成预警（同额度未处理预警不重复） */
    @Transactional
    public int patrolUsageRate(double threshold) {
        int count = 0;
        for (CreditQuota quota : creditQuotaMapper.selectByStatus("ACTIVE")) {
            if (quota.getTotalQuota() == null || quota.getTotalQuota().compareTo(BigDecimal.ZERO) <= 0
                || quota.getUsedQuota() == null) {
                continue;
            }
            BigDecimal rate = quota.getUsedQuota().divide(quota.getTotalQuota(), 4, RoundingMode.HALF_UP);
            if (rate.doubleValue() <= threshold) {
                continue;
            }
            String warningCode = "AUTO_USAGE_" + quota.getQuotaId();
            List<RiskWarning> existing = riskWarningMapper.selectByCustomerId(quota.getCustomerId());
            boolean duplicate = existing.stream().anyMatch(w -> warningCode.equals(w.getWarningCode())
                && ("UNHANDLED".equals(w.getWarningStatus()) || "HANDLING".equals(w.getWarningStatus())));
            if (duplicate) {
                continue;
            }
            RiskWarning warning = new RiskWarning();
            warning.setCustomerId(quota.getCustomerId());
            warning.setWarningType("CONCENTRATION");
            warning.setWarningCode(warningCode);
            warning.setWarningTitle("额度使用率超限");
            warning.setWarningContent("额度[" + quota.getQuotaId() + "]使用率 "
                + rate.multiply(new BigDecimal("100")).setScale(2, RoundingMode.HALF_UP) + "% 超过阈值 "
                + (threshold * 100) + "%");
            warning.setRiskLevel("MEDIUM");
            warning.setWarningStatus("UNHANDLED");
            warning.setWarningDate(LocalDateTime.now());
            warning.setCreatedBy("SYSTEM");
            warning.setCreatedTime(LocalDateTime.now());
            riskWarningMapper.insert(warning);
            count++;
        }
        return count;
    }

    /** 风险指标全量巡检（委托统一授信服务） */
    public int patrolRiskIndexes() {
        return unifiedCreditService.checkAllRiskIndexes().size();
    }
}
