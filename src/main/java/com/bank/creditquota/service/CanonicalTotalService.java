package com.bank.creditquota.service;

import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.service.QuotaBalanceCalculator.QuotaBalance;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A. 总额单源权威计算组件（纯函数、零 DB 副作用）。
 * <p>
 * 统一工作台（{@code /dashboard/summary}）、台账汇总（{@code /quotas/summary}）、
 * 多维视图（{@code /views/layers} / {@code /views/groups}）及生命周期到期清单的过滤与去重规则：
 * <ol>
 *   <li><b>仅计 ACTIVE</b>：停用/关闭/作废/未知状态记入 {@code INACTIVE}；冻结记入 {@code FROZEN}；
 *       已过期记入 {@code EXPIRED}；以上行对总额与可用额贡献严格为 0，停用金额单独列示于 {@code excludedInactiveLimit}。</li>
 *   <li><b>顶层去重</b>：在有效 ACTIVE 集合内按 {@code parentQuotaId} 去重，父子层级绝不双计；
 *       子行记入 {@code CHILD_DUPLICATE}。若某活跃子行的父节点缺失或已停用，保留该子行避免活跃额度被隐性吞没。</li>
 *   <li><b>可复算元数据</b>：返回 {@code filterBasis}，满足
 *       {@code includedRowCount + excludedRowCount == totalRowCount}。</li>
 * </ol>
 */
@Service
public class CanonicalTotalService {

    public static final String REASON_INACTIVE = "INACTIVE";
    public static final String REASON_FROZEN = "FROZEN";
    public static final String REASON_EXPIRED = "EXPIRED";
    public static final String REASON_CHILD_DUPLICATE = "CHILD_DUPLICATE";
    public static final String REASON_OTHER = "OTHER";

    public static final String CANONICAL_NOTE =
            "单源口径：仅计 ACTIVE 且未到期顶层额度（父子不双计），冻结/到期/停用行贡献为 0；停用金额单独列示";

    private static final BigDecimal ZERO_2 = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final Set<String> INACTIVE_STATUSES = Set.of(
            "INACTIVE", "DISABLED", "CANCELLED", "CLOSED", "STOPPED"
    );

    /**
     * 判断单行额度是否满足台账/生命周期统一活跃口径（ACTIVE 且未过期）。
     */
    public static boolean isCountableActive(CreditQuota quota, LocalDate asOfDate) {
        if (quota == null) {
            return false;
        }
        String status = normalizeStatus(quota.getQuotaStatus());
        if (!"ACTIVE".equals(status)) {
            return false;
        }
        return !isExpiredByDate(quota, asOfDate);
    }

    /**
     * 使用默认当前日期计算权威总额与可复算 filterBasis。
     */
    public CanonicalTotalResult compute(Collection<CreditQuota> allQuotas) {
        return compute(allQuotas, LocalDate.now());
    }

    /**
     * 权威总额计算入口（纯静态方法便于单测与服务间零耦合复用）。
     */
    public static CanonicalTotalResult compute(Collection<CreditQuota> allQuotas, LocalDate asOfDate) {
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        Map<String, Integer> excludedByReason = new LinkedHashMap<>();
        excludedByReason.put(REASON_INACTIVE, 0);
        excludedByReason.put(REASON_FROZEN, 0);
        excludedByReason.put(REASON_EXPIRED, 0);
        excludedByReason.put(REASON_CHILD_DUPLICATE, 0);
        excludedByReason.put(REASON_OTHER, 0);

        if (allQuotas == null || allQuotas.isEmpty()) {
            return buildResult(QuotaBalance.empty(), List.of(), 0, 0, excludedByReason, ZERO_2);
        }

        int totalRows = allQuotas.size();
        List<CreditQuota> activePool = new ArrayList<>();
        Set<Long> activeIds = new HashSet<>();
        BigDecimal excludedInactiveLimit = BigDecimal.ZERO;

        for (CreditQuota q : allQuotas) {
            if (q == null) {
                increment(excludedByReason, REASON_OTHER);
                continue;
            }
            String status = normalizeStatus(q.getQuotaStatus());
            if ("FROZEN".equals(status)) {
                increment(excludedByReason, REASON_FROZEN);
                excludedInactiveLimit = excludedInactiveLimit.add(safe(q.getTotalQuota()));
                continue;
            }
            if (INACTIVE_STATUSES.contains(status)) {
                increment(excludedByReason, REASON_INACTIVE);
                excludedInactiveLimit = excludedInactiveLimit.add(safe(q.getTotalQuota()));
                continue;
            }
            if ("EXPIRED".equals(status) || isExpiredByDate(q, effectiveDate)) {
                increment(excludedByReason, REASON_EXPIRED);
                excludedInactiveLimit = excludedInactiveLimit.add(safe(q.getTotalQuota()));
                continue;
            }
            if (!"ACTIVE".equals(status)) {
                increment(excludedByReason, REASON_INACTIVE);
                excludedInactiveLimit = excludedInactiveLimit.add(safe(q.getTotalQuota()));
                continue;
            }
            activePool.add(q);
            if (q.getQuotaId() != null) {
                activeIds.add(q.getQuotaId());
            }
        }

        // 在 ACTIVE 未过期集合内按 parentQuotaId 去重（父子绝不双计）
        List<CreditQuota> included = new ArrayList<>();
        for (CreditQuota q : activePool) {
            Long parentId = q.getParentQuotaId();
            if (parentId != null && activeIds.contains(parentId)
                    && (q.getQuotaId() == null || !parentId.equals(q.getQuotaId()))) {
                increment(excludedByReason, REASON_CHILD_DUPLICATE);
                continue;
            }
            included.add(q);
        }

        QuotaBalance balance = QuotaBalanceCalculator.summarize(included, effectiveDate);
        int excludedCount = totalRows - included.size();
        return buildResult(balance, included, totalRows, excludedCount, excludedByReason, scale(excludedInactiveLimit));
    }

    /**
     * 过滤出仅满足 ACTIVE 且未过期的行（供多维/集团汇总与生命周期清单同口径复用）。
     */
    public static List<CreditQuota> filterActive(Collection<CreditQuota> quotas, LocalDate asOfDate) {
        if (quotas == null || quotas.isEmpty()) {
            return List.of();
        }
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        List<CreditQuota> out = new ArrayList<>();
        for (CreditQuota q : quotas) {
            if (isCountableActive(q, effectiveDate)) {
                out.add(q);
            }
        }
        return out;
    }

    private static CanonicalTotalResult buildResult(QuotaBalance balance,
                                                    List<CreditQuota> included,
                                                    int totalRowCount,
                                                    int excludedRowCount,
                                                    Map<String, Integer> excludedByReason,
                                                    BigDecimal excludedInactiveLimit) {
        Map<String, Object> filterBasis = new LinkedHashMap<>();
        filterBasis.put("totalRowCount", totalRowCount);
        filterBasis.put("includedRowCount", included.size());
        filterBasis.put("excludedRowCount", excludedRowCount);
        filterBasis.put("excludedByReason", excludedByReason);
        filterBasis.put("excludedInactiveLimit", excludedInactiveLimit);
        filterBasis.put("formulaVersion", QuotaBalanceCalculator.FORMULA_VERSION);
        filterBasis.put("canonicalNote", CANONICAL_NOTE);

        return new CanonicalTotalResult(
                balance,
                included,
                totalRowCount,
                included.size(),
                excludedRowCount,
                excludedByReason,
                excludedInactiveLimit,
                filterBasis
        );
    }

    private static boolean isExpiredByDate(CreditQuota quota, LocalDate asOfDate) {
        return quota.getExpireDate() != null
                && asOfDate != null
                && quota.getExpireDate().toLocalDate().isBefore(asOfDate);
    }

    private static String normalizeStatus(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }

    private static void increment(Map<String, Integer> map, String key) {
        map.put(key, map.getOrDefault(key, 0) + 1);
    }

    private static BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal scale(BigDecimal value) {
        return safe(value).setScale(2, RoundingMode.HALF_UP);
    }

    public record CanonicalTotalResult(
            QuotaBalance balance,
            List<CreditQuota> includedQuotas,
            int totalRowCount,
            int includedRowCount,
            int excludedRowCount,
            Map<String, Integer> excludedByReason,
            BigDecimal excludedInactiveLimit,
            Map<String, Object> filterBasis
    ) {
        public Map<String, Object> toSummaryMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("totalQuota", balance.limit());
            map.put("nominalOccupied", balance.nominalOccupied());
            map.put("mitigantDeducted", balance.mitigantDeducted());
            map.put("usedQuota", balance.exposureOccupied());
            map.put("exposureOccupied", balance.exposureOccupied());
            map.put("frozenQuota", balance.frozenOccupied());
            map.put("availableQuota", balance.available());
            map.put("frozenOrExpiredUnavailable", balance.frozenOrExpiredUnavailable());
            map.put("usageRate", balance.utilizationRate());
            map.put("quotaRowCount", totalRowCount);
            map.put("topLevelQuotaCount", includedRowCount);
            map.put("excludedInactiveLimit", excludedInactiveLimit);
            map.put("formulaVersion", QuotaBalanceCalculator.FORMULA_VERSION);
            map.put("filterBasis", filterBasis);
            return map;
        }
    }
}
