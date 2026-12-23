package com.bank.creditquota.service;

import com.bank.creditquota.entity.*;
import com.bank.creditquota.mapper.*;
import com.bank.creditquota.service.QuotaBalanceCalculator.QuotaBalance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 仪表盘统计服务：实时聚合业务数据。
 * <p>
 * 汇总口径（Batch 1 轨道 A 定版）：
 * <ul>
 *   <li>仅汇总顶层额度节点（L1 集团总 + L3 独立客户总），避免父子层级重复计入</li>
 *   <li>统一复用 {@link QuotaBalanceCalculator} 五词公式与恒等式</li>
 *   <li>冻结或到期额度可用额计为 0，理论剩余单独列示于 {@code frozenOrExpiredUnavailable}</li>
 * </ul>
 */
@Service
public class DashboardService {

    private final CustomerInfoMapper customerInfoMapper;
    private final CreditQuotaMapper creditQuotaMapper;
    private final ApprovalProcessMapper approvalProcessMapper;
    private final RiskWarningMapper riskWarningMapper;
    private final RiskMonitoringIndexMapper riskMonitoringIndexMapper;
    private final QuotaUsageDetailMapper quotaUsageDetailMapper;
    private final DataVersionService dataVersionService;
    private WarningCountService warningCountService;

    public DashboardService(CustomerInfoMapper customerInfoMapper,
                            CreditQuotaMapper creditQuotaMapper,
                            ApprovalProcessMapper approvalProcessMapper,
                            RiskWarningMapper riskWarningMapper,
                            RiskMonitoringIndexMapper riskMonitoringIndexMapper,
                            QuotaUsageDetailMapper quotaUsageDetailMapper) {
        this(customerInfoMapper, creditQuotaMapper, approvalProcessMapper,
                riskWarningMapper, riskMonitoringIndexMapper, quotaUsageDetailMapper, null);
    }

    @Autowired
    public DashboardService(CustomerInfoMapper customerInfoMapper,
                            CreditQuotaMapper creditQuotaMapper,
                            ApprovalProcessMapper approvalProcessMapper,
                            RiskWarningMapper riskWarningMapper,
                            RiskMonitoringIndexMapper riskMonitoringIndexMapper,
                            QuotaUsageDetailMapper quotaUsageDetailMapper,
                            @Autowired(required = false) DataVersionService dataVersionService) {
        this.customerInfoMapper = customerInfoMapper;
        this.creditQuotaMapper = creditQuotaMapper;
        this.approvalProcessMapper = approvalProcessMapper;
        this.riskWarningMapper = riskWarningMapper;
        this.riskMonitoringIndexMapper = riskMonitoringIndexMapper;
        this.quotaUsageDetailMapper = quotaUsageDetailMapper;
        this.dataVersionService = dataVersionService;
    }

    @Autowired(required = false)
    public void setWarningCountService(WarningCountService warningCountService) {
        this.warningCountService = warningCountService;
    }

    public Map<String, Object> summary() {
        List<CreditQuota> allQuotas = creditQuotaMapper.selectAll();
        CanonicalTotalService.CanonicalTotalResult canonical =
            CanonicalTotalService.compute(allQuotas, LocalDate.now());
        QuotaBalance balance = canonical.balance();

        long pendingApprovals = approvalProcessMapper.selectAll().stream()
            .filter(p -> "RUNNING".equals(p.getProcessStatus())).count();
        WarningCountService wcs = warningCountService != null
            ? warningCountService : new WarningCountService(riskWarningMapper);
        Map<String, Object> warningSummary = wcs.summary(null);
        long unhandledWarnings = ((Number) warningSummary.get("activeCount")).longValue();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("customerCount", customerInfoMapper.selectAll().size());
        result.put("quotaRowCount", canonical.totalRowCount());
        result.put("topLevelQuotaCount", canonical.includedRowCount());
        result.put("totalQuota", balance.limit());
        result.put("nominalOccupied", balance.nominalOccupied());
        result.put("mitigantDeducted", balance.mitigantDeducted());
        result.put("usedQuota", balance.exposureOccupied());
        result.put("exposureOccupied", balance.exposureOccupied());
        result.put("frozenQuota", balance.frozenOccupied());
        result.put("availableQuota", balance.available());
        result.put("frozenOrExpiredUnavailable", balance.frozenOrExpiredUnavailable());
        result.put("excludedInactiveLimit", canonical.excludedInactiveLimit());
        result.put("usageRate", balance.utilizationRate());
        result.put("formulaVersion", QuotaBalanceCalculator.FORMULA_VERSION);
        result.put("filterBasis", canonical.filterBasis());
        result.put("pendingApprovals", pendingApprovals);
        result.put("unhandledWarnings", unhandledWarnings);
        result.put("warningCaliber", WarningCountService.ACTIVE_CALIBER_NOTE);
        result.put("holdTimeoutCount", warningSummary.get("holdTimeoutCount"));
        if (dataVersionService != null) {
            result.putAll(dataVersionService.getMetadata());
        }
        return result;
    }

    public Map<String, Object> metadata() {
        if (dataVersionService != null) {
            return dataVersionService.getMetadata();
        }
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("dataVersion", null);
        fallback.put("generatedAt", null);
        fallback.put("formulaVersion", QuotaBalanceCalculator.FORMULA_VERSION);
        fallback.put("demoWriteEnabled", false);
        fallback.put("lastWriteAuditTime", null);
        fallback.put("lastWriteAuditSource", null);
        fallback.put("lastWriteAuditOperator", null);
        fallback.put("lastWriteAuditMethod", null);
        return fallback;
    }

    /** 近 7 天额度占用趋势（按日聚合 OCCUPY 明细） */
    public List<Map<String, Object>> quotaTrend() {
        LocalDate today = LocalDate.now();
        Map<LocalDate, BigDecimal> byDay = new LinkedHashMap<>();
        for (int i = 6; i >= 0; i--) {
            byDay.put(today.minusDays(i), BigDecimal.ZERO);
        }
        for (QuotaUsageDetail detail : quotaUsageDetailMapper.selectByTransactionType("OCCUPY")) {
            LocalDateTime time = detail.getTransactionTime() != null ? detail.getTransactionTime() : detail.getCreatedTime();
            if (time == null) {
                continue;
            }
            LocalDate day = time.toLocalDate();
            if (byDay.containsKey(day) && detail.getTransactionAmount() != null) {
                byDay.put(day, byDay.get(day).add(detail.getTransactionAmount()));
            }
        }
        List<Map<String, Object>> result = new ArrayList<>();
        byDay.forEach((day, amount) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", day.toString());
            item.put("amount", amount);
            result.add(item);
        });
        return result;
    }

    /** 风险等级分布（按监控指标） */
    public Map<String, Long> riskDistribution() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (String level : List.of("LOW", "MEDIUM", "HIGH", "CRITICAL")) {
            result.put(level, 0L);
        }
        for (RiskMonitoringIndex index : riskMonitoringIndexMapper.selectAll()) {
            String level = index.getRiskLevel() != null ? index.getRiskLevel() : "LOW";
            result.merge(level, 1L, Long::sum);
        }
        return result;
    }

    /** 客户类型分布 */
    public Map<String, Long> customerTypes() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (CustomerInfo customer : customerInfoMapper.selectAll()) {
            String type = customer.getCustomerType() != null ? customer.getCustomerType() : "UNKNOWN";
            result.merge(type, 1L, Long::sum);
        }
        return result;
    }
}
