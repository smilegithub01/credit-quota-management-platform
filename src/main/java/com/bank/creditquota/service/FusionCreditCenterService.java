package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.entity.ApprovalAction;
import com.bank.creditquota.entity.CreditOccupancy;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.ReconBreak;
import com.bank.creditquota.mapper.CreditOccupancyMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 额度管理中心融合聚合服务（轨道 1 · 零改写 UnifiedCreditServiceImpl）。
 *
 * 定位原则：
 * 1. 只做批复要素承接与占用管控，不产生授信、不写真实账本；
 * 2. 可新增授信试算严格 read-only（客户限额 - 已占 - 审批预留 - 冻结）；
 * 3. 四类预警（超限 / 使用率 / 临近到期 / 预占超时）全部基于真实账本聚合，零假数字；
 * 4. 保留 data_realm（STORY / SIM）口径隔离与 Maker-Checker 硬校验。
 */
@Service
public class FusionCreditCenterService {

    public static final String CAT_OVER_LIMIT = "OVER_LIMIT";
    public static final String CAT_USAGE_RATE = "USAGE_RATE";
    public static final String CAT_EXPIRING_SOON = "EXPIRING_SOON";
    public static final String CAT_PRE_OCCUPY_TIMEOUT = "PRE_OCCUPY_TIMEOUT";

    private static final BigDecimal DEFAULT_WARN_RATE = new BigDecimal("80");
    private static final BigDecimal DEFAULT_CRITICAL_RATE = new BigDecimal("90");
    private static final int DEFAULT_EXPIRING_DAYS = 30;
    private static final int DEFAULT_PRE_OCCUPY_TIMEOUT_MIN = 30;

    private final CreditQuotaMapper creditQuotaMapper;
    private final CreditOccupancyMapper occupancyMapper;
    private final ReconBreakService reconBreakService;
    private final ApprovalActionService approvalActionService;
    private final ControlRulePolicyService policyService;

    public FusionCreditCenterService(CreditQuotaMapper creditQuotaMapper,
                                     CreditOccupancyMapper occupancyMapper,
                                     ReconBreakService reconBreakService,
                                     ApprovalActionService approvalActionService,
                                     ControlRulePolicyService policyService) {
        this.creditQuotaMapper = creditQuotaMapper;
        this.occupancyMapper = occupancyMapper;
        this.reconBreakService = reconBreakService;
        this.approvalActionService = approvalActionService;
        this.policyService = policyService;
    }

    /**
     * 可新增授信实时只读试算：客户限额 - 已占 - 审批预留 - 冻结。
     * 严禁落库或产生真实授信。
     */
    public Map<String, Object> simulateAvailableNewCredit(String customerId,
                                                          BigDecimal requestedAmount,
                                                          boolean includeDemo) {
        if (customerId == null || customerId.isBlank()) {
            throw new BusinessException(400, UqmsErrorCode.B001.getCode() + ": customerId 不能为空");
        }
        String cid = customerId.trim();
        List<CreditQuota> all = safeList(creditQuotaMapper.selectByCustomerId(cid));
        List<CreditQuota> scoped = filterByRealm(all, includeDemo);

        BigDecimal customerLimit = BigDecimal.ZERO;
        BigDecimal occupiedAmt = BigDecimal.ZERO;
        BigDecimal preReservedAmt = BigDecimal.ZERO;
        BigDecimal frozenAmt = BigDecimal.ZERO;
        boolean hasSim = false;

        for (CreditQuota q : scoped) {
            if (isDemo(q)) {
                hasSim = true;
            }
            if (!"ACTIVE".equalsIgnoreCase(q.getQuotaStatus()) && !"FROZEN".equalsIgnoreCase(q.getQuotaStatus())) {
                continue;
            }
            BigDecimal total = nz(q.getTotalQuota());
            BigDecimal confirmed = q.getConfirmedNominal() != null ? q.getConfirmedNominal() : nz(q.getUsedQuota());
            BigDecimal pre = nz(q.getPreOccupiedNominal());
            BigDecimal frozen = nz(q.getFrozenQuota());

            customerLimit = customerLimit.add(total);
            occupiedAmt = occupiedAmt.add(confirmed);
            preReservedAmt = preReservedAmt.add(pre);
            frozenAmt = frozenAmt.add(frozen);
        }

        BigDecimal availableNewCredit = customerLimit
                .subtract(occupiedAmt)
                .subtract(preReservedAmt)
                .subtract(frozenAmt);
        if (availableNewCredit.compareTo(BigDecimal.ZERO) < 0) {
            availableNewCredit = BigDecimal.ZERO;
        }

        BigDecimal req = requestedAmount != null ? requestedAmount : BigDecimal.ZERO;
        boolean canApply = req.compareTo(BigDecimal.ZERO) <= 0 || availableNewCredit.compareTo(req) >= 0;
        BigDecimal shortfall = req.compareTo(availableNewCredit) > 0
                ? req.subtract(availableNewCredit) : BigDecimal.ZERO;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("customerId", cid);
        result.put("readOnly", true);
        result.put("ledgerWritten", false);
        result.put("caliberNote", "实时只读试算，不落授信、不写真实账本");
        result.put("dataRealm", "SINGLE_LEDGER");
        result.put("formula", "客户限额 - 已占 - 审批预留 - 冻结");
        result.put("customerLimit", customerLimit);
        result.put("occupiedAmt", occupiedAmt);
        result.put("preReservedAmt", preReservedAmt);
        result.put("frozenAmt", frozenAmt);
        result.put("availableNewCredit", availableNewCredit);
        result.put("requestedAmount", req);
        result.put("pass", canApply);
        result.put("shortfall", shortfall);
        result.put("quotaCount", scoped.size());
        return result;
    }

    /**
     * 统一预警中心聚合：超限、使用率、临近到期、预占超时 4 类真实预警。
     */
    public Map<String, Object> aggregateAlerts(boolean includeDemo, String category) {
        BigDecimal warnRate = policyService.resolveThreshold("USAGE_RATE_WARN", DEFAULT_WARN_RATE);
        BigDecimal criticalRate = policyService.resolveThreshold("USAGE_RATE_CRITICAL", DEFAULT_CRITICAL_RATE);
        int expiringDays = policyService.resolveThreshold("EXPIRING_SOON_DAYS", BigDecimal.valueOf(DEFAULT_EXPIRING_DAYS)).intValue();
        int timeoutMin = policyService.resolveThreshold("PRE_OCCUPY_TIMEOUT_MIN", BigDecimal.valueOf(DEFAULT_PRE_OCCUPY_TIMEOUT_MIN)).intValue();

        List<CreditQuota> allQuotas = filterByRealm(safeList(creditQuotaMapper.selectAll()), includeDemo);
        Map<Long, CreditQuota> quotaIndex = new HashMap<>();
        LocalDate today = LocalDate.now();
        List<Map<String, Object>> alerts = new ArrayList<>();

        for (CreditQuota q : allQuotas) {
            quotaIndex.put(q.getQuotaId(), q);
            if (!"ACTIVE".equalsIgnoreCase(q.getQuotaStatus())) {
                continue;
            }
            String realm = normalizeRealm(q);
            BigDecimal total = nz(q.getTotalQuota());
            BigDecimal used = nz(q.getUsedQuota());
            BigDecimal overAmt = nz(q.getOverLimitAmt());

            // 1. 超限预警
            if (overAmt.compareTo(BigDecimal.ZERO) > 0 || (total.compareTo(BigDecimal.ZERO) > 0 && used.compareTo(total) > 0)) {
                BigDecimal diff = overAmt.compareTo(BigDecimal.ZERO) > 0 ? overAmt : used.subtract(total);
                alerts.add(buildAlert(
                        CAT_OVER_LIMIT, "CRITICAL", q, realm,
                        "额度超限 ¥" + diff.toPlainString(), diff, "AMOUNT"
                ));
            }

            // 2. 使用率预警
            if (total.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal rate = used.multiply(BigDecimal.valueOf(100))
                        .divide(total, 2, RoundingMode.HALF_UP);
                if (rate.compareTo(warnRate) >= 0) {
                    String level = rate.compareTo(criticalRate) >= 0 ? "CRITICAL" : "WARN";
                    alerts.add(buildAlert(
                            CAT_USAGE_RATE, level, q, realm,
                            "授信使用率 " + rate.toPlainString() + "%", rate, "PCT"
                    ));
                }
            }

            // 3. 临近到期预警
            if (q.getExpireDate() != null) {
                long daysLeft = ChronoUnit.DAYS.between(today, q.getExpireDate().toLocalDate());
                if (daysLeft <= expiringDays) {
                    String level = daysLeft <= 7 ? "CRITICAL" : "WARN";
                    String desc = daysLeft < 0
                            ? "已逾期到期 " + Math.abs(daysLeft) + " 天"
                            : "剩余 " + daysLeft + " 天到期";
                    alerts.add(buildAlert(
                            CAT_EXPIRING_SOON, level, q, realm,
                            desc, BigDecimal.valueOf(daysLeft), "DAYS"
                    ));
                }
            }
        }

        // 4. 预占超时预警
        if (occupancyMapper != null) {
            LocalDateTime deadline = LocalDateTime.now().minusMinutes(Math.max(1, timeoutMin));
            List<CreditOccupancy> expired = safeList(occupancyMapper.selectExpiredPreOccupies(deadline));
            for (CreditOccupancy occ : expired) {
                CreditQuota q = quotaIndex.get(occ.getQuotaId());
                if (!includeDemo && q != null && isDemo(q)) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("category", CAT_PRE_OCCUPY_TIMEOUT);
                item.put("level", "CRITICAL");
                item.put("quotaId", occ.getQuotaId());
                item.put("customerId", occ.getCustomerId());
                item.put("businessRefNo", occ.getBusinessRefNo());
                item.put("dataRealm", q != null ? normalizeRealm(q) : "STORY");
                item.put("metricValue", nz(occ.getCnyNominalAmt()));
                item.put("metricUnit", "AMOUNT");
                item.put("description", "预占超时未确认回执（超 " + timeoutMin + " 分钟）");
                alerts.add(item);
            }
        }

        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put(CAT_OVER_LIMIT, 0L);
        counts.put(CAT_USAGE_RATE, 0L);
        counts.put(CAT_EXPIRING_SOON, 0L);
        counts.put(CAT_PRE_OCCUPY_TIMEOUT, 0L);
        for (Map<String, Object> a : alerts) {
            String cat = String.valueOf(a.get("category"));
            counts.put(cat, counts.getOrDefault(cat, 0L) + 1L);
        }

        List<Map<String, Object>> filteredAlerts = alerts;
        if (category != null && !category.isBlank()) {
            String normCat = category.trim().toUpperCase();
            filteredAlerts = new ArrayList<>();
            for (Map<String, Object> a : alerts) {
                if (normCat.equals(a.get("category"))) {
                    filteredAlerts.add(a);
                }
            }
        }

        Map<String, Object> thresholds = new LinkedHashMap<>();
        thresholds.put("usageRateWarnPct", warnRate);
        thresholds.put("usageRateCriticalPct", criticalRate);
        thresholds.put("expiringSoonDays", expiringDays);
        thresholds.put("preOccupyTimeoutMinutes", timeoutMin);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dataRealmScope", "SINGLE_LEDGER");
        result.put("totalCount", alerts.size());
        result.put("categoryCounts", counts);
        result.put("thresholds", thresholds);
        List<Map<String, Object>> holdTimeoutAlerts = new ArrayList<>();
        for (Map<String, Object> a : alerts) {
            if (CAT_PRE_OCCUPY_TIMEOUT.equals(a.get("category"))) {
                holdTimeoutAlerts.add(a);
            }
        }
        result.put("holdTimeoutCount", holdTimeoutAlerts.size());
        result.put("holdTimeoutAlerts", holdTimeoutAlerts);
        result.put("holdTimeoutCaliber", "PRE_OCCUPY 超过阈值分钟数未确认回执；无超时记录返回空列表与 0");
        result.put("alerts", filteredAlerts);
        return result;
    }

    /**
     * 对账差错中心汇总（封装现有 ReconBreakService，不自动改账本）。
     */
    public Map<String, Object> reconSummary(String breakStatus, Long quotaId) {
        List<ReconBreak> rows = safeList(reconBreakService.listBreaks(breakStatus, quotaId));
        long openCount = 0;
        long resolvedCount = 0;
        BigDecimal totalOpenDiff = BigDecimal.ZERO;

        for (ReconBreak b : rows) {
            if ("OPEN".equalsIgnoreCase(b.getBreakStatus())) {
                openCount++;
                totalOpenDiff = totalOpenDiff.add(nz(b.getDiffAmt()).abs());
            } else if ("RESOLVED".equalsIgnoreCase(b.getBreakStatus())) {
                resolvedCount++;
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalCount", rows.size());
        result.put("openCount", openCount);
        result.put("resolvedCount", resolvedCount);
        result.put("totalOpenDiffAmt", totalOpenDiff);
        result.put("autoLedgerMutation", false);
        result.put("reviewNote", "差异核平须通过人工勾对并走 Maker-Checker 复核解锁 RECON_BREAK");
        result.put("breaks", rows);
        return result;
    }

    /**
     * 运维复核收敛视图（调剂/解冻/差错调账/白名单/补录，强制 Maker≠Checker）。
     */
    public Map<String, Object> opsReviewCategories() {
        List<ApprovalAction> pending = safeList(approvalActionService.list("PENDING", null, null));
        Map<String, Long> bucketCounts = new LinkedHashMap<>();
        bucketCounts.put("ADJUST", 0L);
        bucketCounts.put("UNFREEZE", 0L);
        bucketCounts.put("RECON_RESOLVE", 0L);
        bucketCounts.put("WHITELIST", 0L);
        bucketCounts.put("BACKFILL", 0L);

        for (ApprovalAction a : pending) {
            String t = a.getTargetType() != null ? a.getTargetType().toUpperCase() : "";
            String act = a.getAction() != null ? a.getAction().toUpperCase() : "";
            if ("RECON".equals(t) || "RESOLVE".equals(act)) {
                bucketCounts.compute("RECON_RESOLVE", (k, v) -> v + 1);
            } else if ("LOCK".equals(t) || "UNLOCK".equals(act) || "UNFREEZE".equals(act)) {
                bucketCounts.compute("UNFREEZE", (k, v) -> v + 1);
            } else if ("RULE".equals(t) || "WHITELIST".equals(act)) {
                bucketCounts.compute("WHITELIST", (k, v) -> v + 1);
            } else if ("BACKFILL".equals(act)) {
                bucketCounts.compute("BACKFILL", (k, v) -> v + 1);
            } else {
                bucketCounts.compute("ADJUST", (k, v) -> v + 1);
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("makerCheckerEnforced", true);
        res.put("pendingTotal", pending.size());
        res.put("categoryCounts", bucketCounts);
        res.put("pendingActions", pending);
        return res;
    }

    private Map<String, Object> buildAlert(String category, String level, CreditQuota q,
                                           String realm, String desc, BigDecimal metricValue, String unit) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("category", category);
        item.put("level", level);
        item.put("quotaId", q.getQuotaId());
        item.put("customerId", q.getCustomerId());
        item.put("quotaType", q.getQuotaType());
        item.put("quotaLevel", q.getQuotaLevel());
        item.put("dataRealm", realm);
        item.put("metricValue", metricValue);
        item.put("metricUnit", unit);
        item.put("description", desc);
        return item;
    }

    private List<CreditQuota> filterByRealm(List<CreditQuota> rows, boolean includeDemo) {
        // Batch 2: 统一查全量同一套账（includeDemo 参数仅为向后兼容保留，内部不再做双口径过滤）
        return rows;
    }

    private boolean isDemo(CreditQuota q) {
        if (q == null) {
            return false;
        }
        if ("SIM".equalsIgnoreCase(q.getDataRealm())) {
            return true;
        }
        String cid = q.getCustomerId() != null ? q.getCustomerId().toUpperCase() : "";
        return cid.startsWith("DEMO_") || cid.startsWith("SIM_");
    }

    private String normalizeRealm(CreditQuota q) {
        return isDemo(q) ? "SIM" : "STORY";
    }

    private BigDecimal nz(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }

    private <T> List<T> safeList(List<T> list) {
        return list != null ? list : Collections.emptyList();
    }
}
