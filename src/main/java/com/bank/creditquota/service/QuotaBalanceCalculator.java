package com.bank.creditquota.service;

import com.bank.creditquota.entity.CreditQuota;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * UQMS 额度五词公式与恒等式后端单源计算器（纯函数、零 DB 副作用）。
 * <p>
 * 唯一公式定版：
 * <ul>
 *   <li>名义金额 nominalOccupied：优先取四元账本 nominal_occupied，为空回退 used_quota</li>
 *   <li>低风险缓释 mitigantDeducted：取 mitigant_deducted，为空取 0</li>
 *   <li>占用（敞口占用）exposureOccupied = nominalOccupied - mitigantDeducted</li>
 *   <li>冻结占用 frozenOccupied = frozen_quota</li>
 *   <li>可用 available：冻结/到期/停用/作废额度强制为 0（理论剩余额归入 frozenOrExpiredUnavailable），
 *       正常有效额度为 max(0, limit - exposureOccupied - frozenOccupied)</li>
 *   <li>占用率 utilizationRate = exposureOccupied / limit × 100%</li>
 * </ul>
 */
public final class QuotaBalanceCalculator {

    public static final String FORMULA_VERSION = "v1-five-word-2026-12-22";

    private static final BigDecimal ZERO_2 = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final Set<String> UNAVAILABLE_STATUSES = Set.of(
            "FROZEN", "EXPIRED", "INACTIVE", "DISABLED", "CANCELLED", "CLOSED", "STOPPED"
    );

    private QuotaBalanceCalculator() {
    }

    /** 独立的查询投影，避免修改 MyBatis 会话缓存中的原始行。 */
    public static CreditQuota forDisplay(CreditQuota quota, LocalDate date) {
        if (quota == null) return null;
        CreditQuota row = new CreditQuota();
        org.springframework.beans.BeanUtils.copyProperties(quota, row);
        QuotaBalance b = calculate(quota, date);
        row.setNominalOccupied(b.nominalOccupied());
        row.setMitigantDeducted(b.mitigantDeducted());
        row.setExposureOccupied(b.exposureOccupied());
        row.setUsedQuota(b.exposureOccupied());
        row.setFrozenQuota(b.frozenOccupied());
        row.setAvailableQuota(b.available());
        row.setAvailableExposure(b.available());
        return row;
    }

    public static QuotaBalance calculate(CreditQuota quota) {
        return calculate(quota, LocalDate.now());
    }

    public static QuotaBalance calculate(CreditQuota quota, LocalDate asOfDate) {
        if (quota == null) {
            return QuotaBalance.empty();
        }
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        BigDecimal limit = safe(quota.getTotalQuota());
        BigDecimal nominal = resolveNominalOccupied(quota);
        BigDecimal mitigant = safe(quota.getMitigantDeducted());
        BigDecimal exposure = resolveExposureOccupied(quota, nominal, mitigant);
        BigDecimal frozen = safe(quota.getFrozenQuota());
        BigDecimal rawRemaining = limit.subtract(exposure).subtract(frozen);
        BigDecimal nonNegativeRemaining = rawRemaining.signum() > 0 ? rawRemaining : ZERO_2;

        boolean frozenOrExpired = isFrozenOrExpired(quota, effectiveDate);
        BigDecimal available = frozenOrExpired ? ZERO_2 : nonNegativeRemaining;
        BigDecimal unavailable = frozenOrExpired ? nonNegativeRemaining : ZERO_2;
        BigDecimal rate = utilizationRate(exposure, limit);

        return new QuotaBalance(
                scale(limit),
                scale(nominal),
                scale(mitigant),
                scale(exposure),
                scale(frozen),
                scale(available),
                scale(unavailable),
                rate,
                frozenOrExpired,
                exposure.compareTo(limit) > 0 && limit.signum() > 0
        );
    }

    public static QuotaBalance summarize(Collection<CreditQuota> quotas, LocalDate asOfDate) {
        if (quotas == null || quotas.isEmpty()) {
            return QuotaBalance.empty();
        }
        BigDecimal limit = BigDecimal.ZERO;
        BigDecimal nominal = BigDecimal.ZERO;
        BigDecimal mitigant = BigDecimal.ZERO;
        BigDecimal exposure = BigDecimal.ZERO;
        BigDecimal frozen = BigDecimal.ZERO;
        BigDecimal available = BigDecimal.ZERO;
        BigDecimal unavailable = BigDecimal.ZERO;
        boolean anyFrozenOrExpired = false;

        for (CreditQuota q : quotas) {
            QuotaBalance b = calculate(q, asOfDate);
            limit = limit.add(b.limit());
            nominal = nominal.add(b.nominalOccupied());
            mitigant = mitigant.add(b.mitigantDeducted());
            exposure = exposure.add(b.exposureOccupied());
            frozen = frozen.add(b.frozenOccupied());
            available = available.add(b.available());
            unavailable = unavailable.add(b.frozenOrExpiredUnavailable());
            if (b.frozenOrExpired()) {
                anyFrozenOrExpired = true;
            }
        }

        return new QuotaBalance(
                scale(limit),
                scale(nominal),
                scale(mitigant),
                scale(exposure),
                scale(frozen),
                scale(available),
                scale(unavailable),
                utilizationRate(exposure, limit),
                anyFrozenOrExpired,
                limit.signum() > 0 && exposure.compareTo(limit) > 0
        );
    }

    /**
     * 过滤顶层额度节点（L1 集团总 + L3 独立客户总），避免父子层级在工作台汇总中重复计入。
     * 判定规则：parentQuotaId 为空，或其父节点不在当前集合中。
     */
    public static List<CreditQuota> filterTopLevel(Collection<CreditQuota> quotas) {
        if (quotas == null || quotas.isEmpty()) {
            return List.of();
        }
        Set<Long> ids = new HashSet<>();
        for (CreditQuota q : quotas) {
            if (q != null && q.getQuotaId() != null) {
                ids.add(q.getQuotaId());
            }
        }
        List<CreditQuota> topLevel = new ArrayList<>();
        for (CreditQuota q : quotas) {
            if (q == null) {
                continue;
            }
            Long parentId = q.getParentQuotaId();
            if (parentId == null || !ids.contains(parentId)) {
                topLevel.add(q);
            }
        }
        return topLevel;
    }

    public static boolean isFrozenOrExpired(CreditQuota quota, LocalDate asOfDate) {
        if (quota == null) {
            return false;
        }
        String status = quota.getQuotaStatus() == null
                ? ""
                : quota.getQuotaStatus().trim().toUpperCase(Locale.ROOT);
        if (UNAVAILABLE_STATUSES.contains(status)) {
            return true;
        }
        if (quota.getExpireDate() != null && asOfDate != null) {
            return quota.getExpireDate().toLocalDate().isBefore(asOfDate);
        }
        return false;
    }

    public static BigDecimal utilizationRate(BigDecimal exposureOccupied, BigDecimal limit) {
        if (exposureOccupied == null || limit == null || limit.signum() <= 0) {
            return ZERO_2;
        }
        return exposureOccupied.multiply(HUNDRED).divide(limit, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal resolveNominalOccupied(CreditQuota quota) {
        if (quota.getNominalOccupied() != null) {
            return quota.getNominalOccupied();
        }
        return safe(quota.getUsedQuota());
    }

    private static BigDecimal resolveExposureOccupied(CreditQuota quota,
                                                      BigDecimal nominal,
                                                      BigDecimal mitigant) {
        if (quota.getNominalOccupied() != null || quota.getMitigantDeducted() != null) {
            BigDecimal computed = nominal.subtract(mitigant);
            return computed.signum() >= 0 ? computed : ZERO_2;
        }
        if (quota.getExposureOccupied() != null) {
            return quota.getExposureOccupied();
        }
        return safe(quota.getUsedQuota());
    }

    private static BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal scale(BigDecimal value) {
        return safe(value).setScale(2, RoundingMode.HALF_UP);
    }

    public record QuotaBalance(
            BigDecimal limit,
            BigDecimal nominalOccupied,
            BigDecimal mitigantDeducted,
            BigDecimal exposureOccupied,
            BigDecimal frozenOccupied,
            BigDecimal available,
            BigDecimal frozenOrExpiredUnavailable,
            BigDecimal utilizationRate,
            boolean frozenOrExpired,
            boolean overLimit
    ) {
        public static QuotaBalance empty() {
            return new QuotaBalance(ZERO_2, ZERO_2, ZERO_2, ZERO_2, ZERO_2, ZERO_2, ZERO_2, ZERO_2, false, false);
        }
    }
}
