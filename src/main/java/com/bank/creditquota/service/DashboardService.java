package com.bank.creditquota.service;

import com.bank.creditquota.entity.*;
import com.bank.creditquota.mapper.*;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 仪表盘统计服务：实时聚合业务数据。
 * 当前数据量较小，采用内存聚合；数据量增长后可下沉为 SQL 聚合。
 */
@Service
public class DashboardService {

    private final CustomerInfoMapper customerInfoMapper;
    private final CreditQuotaMapper creditQuotaMapper;
    private final ApprovalProcessMapper approvalProcessMapper;
    private final RiskWarningMapper riskWarningMapper;
    private final RiskMonitoringIndexMapper riskMonitoringIndexMapper;
    private final QuotaUsageDetailMapper quotaUsageDetailMapper;

    public DashboardService(CustomerInfoMapper customerInfoMapper,
                            CreditQuotaMapper creditQuotaMapper,
                            ApprovalProcessMapper approvalProcessMapper,
                            RiskWarningMapper riskWarningMapper,
                            RiskMonitoringIndexMapper riskMonitoringIndexMapper,
                            QuotaUsageDetailMapper quotaUsageDetailMapper) {
        this.customerInfoMapper = customerInfoMapper;
        this.creditQuotaMapper = creditQuotaMapper;
        this.approvalProcessMapper = approvalProcessMapper;
        this.riskWarningMapper = riskWarningMapper;
        this.riskMonitoringIndexMapper = riskMonitoringIndexMapper;
        this.quotaUsageDetailMapper = quotaUsageDetailMapper;
    }

    public Map<String, Object> summary() {
        List<CreditQuota> quotas = creditQuotaMapper.selectAll();
        BigDecimal totalQuota = quotas.stream()
            .map(q -> q.getTotalQuota() != null ? q.getTotalQuota() : BigDecimal.ZERO)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal usedQuota = quotas.stream()
            .map(q -> q.getUsedQuota() != null ? q.getUsedQuota() : BigDecimal.ZERO)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        long pendingApprovals = approvalProcessMapper.selectAll().stream()
            .filter(p -> "RUNNING".equals(p.getProcessStatus())).count();
        long unhandledWarnings = riskWarningMapper.selectAll().stream()
            .filter(w -> "UNHANDLED".equals(w.getWarningStatus()) || "HANDLING".equals(w.getWarningStatus())).count();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("customerCount", customerInfoMapper.selectAll().size());
        result.put("totalQuota", totalQuota);
        result.put("usedQuota", usedQuota);
        result.put("pendingApprovals", pendingApprovals);
        result.put("unhandledWarnings", unhandledWarnings);
        return result;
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
