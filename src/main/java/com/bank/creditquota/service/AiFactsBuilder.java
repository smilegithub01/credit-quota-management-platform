package com.bank.creditquota.service;

import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.util.List;
import java.util.Map;

/**
 * 只读事实包构建器：复用现有汇总与只读查询服务/Mapper，零写副作用。
 */
@Component
public class AiFactsBuilder {

    /** 默认关注水位线（60%） */
    public static final BigDecimal DEFAULT_WATCH_THRESHOLD = new BigDecimal("0.60");
    /** 默认预警水位线（80%） */
    public static final BigDecimal DEFAULT_WARNING_THRESHOLD = new BigDecimal("0.80");

    private final DashboardService dashboardService;
    private final CreditQuotaMapper creditQuotaMapper;
    private final RiskWarningMapper riskWarningMapper;
    private final CustomerInfoMapper customerInfoMapper;
    private final BigDecimal watchThreshold;
    private final BigDecimal warningThreshold;

    @Autowired
    public AiFactsBuilder(
            DashboardService dashboardService,
            CreditQuotaMapper creditQuotaMapper,
            RiskWarningMapper riskWarningMapper,
            CustomerInfoMapper customerInfoMapper,
            @Value("${ai.insights.watch-threshold:0.60}") BigDecimal watchThreshold,
            @Value("${ai.insights.warning-threshold:0.80}") BigDecimal warningThreshold) {
        this.dashboardService = dashboardService;
        this.creditQuotaMapper = creditQuotaMapper;
        this.riskWarningMapper = riskWarningMapper;
        this.customerInfoMapper = customerInfoMapper;
        this.watchThreshold = watchThreshold != null ? watchThreshold : DEFAULT_WATCH_THRESHOLD;
        this.warningThreshold = warningThreshold != null ? warningThreshold : DEFAULT_WARNING_THRESHOLD;
    }

    public AiFactsBuilder(
            DashboardService dashboardService,
            CreditQuotaMapper creditQuotaMapper,
            RiskWarningMapper riskWarningMapper,
            CustomerInfoMapper customerInfoMapper) {
        this(dashboardService, creditQuotaMapper, riskWarningMapper, customerInfoMapper,
                DEFAULT_WATCH_THRESHOLD, DEFAULT_WARNING_THRESHOLD);
    }

    public BigDecimal getWatchThreshold() {
        return watchThreshold;
    }

    public BigDecimal getWarningThreshold() {
        return warningThreshold;
    }

    /**
     * 按可选上下文构建核心事实包（全行汇总或指定客户视角）。
     */
    public List<AiFactDTO> build(String page, String customerId, String filterHash) {
        BigDecimal totalQuota;
        BigDecimal usedQuota;
        long customerCount;
        long warningCount;
        String sourceLabel;

        if (customerId != null && !customerId.isBlank()) {
            String cid = customerId.trim();
            List<CreditQuota> quotas = creditQuotaMapper.selectByCustomerId(cid);
            totalQuota = quotas.stream()
                    .map(q -> q.getTotalQuota() != null ? q.getTotalQuota() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            usedQuota = quotas.stream()
                    .map(q -> q.getUsedQuota() != null ? q.getUsedQuota() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            customerCount = customerInfoMapper.selectById(cid) != null ? 1L : 0L;
            List<RiskWarning> warnings = riskWarningMapper.selectByCustomerId(cid);
            warningCount = warnings.stream()
                    .filter(w -> "UNHANDLED".equals(w.getWarningStatus()) || "HANDLING".equals(w.getWarningStatus()))
                    .count();
            sourceLabel = "credit_quota & risk_warning (customerId=" + cid + ")";
        } else {
            Map<String, Object> summary = dashboardService.summary();
            totalQuota = toBigDecimal(summary.get("totalQuota"));
            usedQuota = toBigDecimal(summary.get("usedQuota"));
            customerCount = toLong(summary.get("customerCount"));
            warningCount = toLong(summary.get("unhandledWarnings"));
            sourceLabel = "/api/v1/dashboard/summary";
        }

        BigDecimal availableQuota = totalQuota.subtract(usedQuota);
        BigDecimal usageRatePct = totalQuota.compareTo(BigDecimal.ZERO) > 0
                ? usedQuota.multiply(new BigDecimal("100")).divide(totalQuota, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        BigDecimal headroom60 = totalQuota.multiply(watchThreshold)
                .subtract(usedQuota)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal headroom80 = totalQuota.multiply(warningThreshold)
                .subtract(usedQuota)
                .setScale(2, RoundingMode.HALF_UP);

        String watchPctLabel = watchThreshold.multiply(new BigDecimal("100")).stripTrailingZeros().toPlainString() + "%";
        String warnPctLabel = warningThreshold.multiply(new BigDecimal("100")).stripTrailingZeros().toPlainString() + "%";

        String quotaDrill = (customerId != null && !customerId.isBlank())
                ? "/quota?customerId=" + customerId.trim()
                : "/quota";
        String warningDrill = (customerId != null && !customerId.isBlank())
                ? "/risk/warning?customerId=" + customerId.trim()
                : "/risk/warning";

        return List.of(
                AiFactDTO.builder()
                        .id("total_quota")
                        .label("授信总额")
                        .displayValue(formatCurrency(totalQuota))
                        .rawValue(totalQuota.setScale(2, RoundingMode.HALF_UP))
                        .unit("元")
                        .formula("SUM(total_quota)")
                        .source(sourceLabel)
                        .drillPath(quotaDrill)
                        .build(),
                AiFactDTO.builder()
                        .id("used_quota")
                        .label("已用额度")
                        .displayValue(formatCurrency(usedQuota))
                        .rawValue(usedQuota.setScale(2, RoundingMode.HALF_UP))
                        .unit("元")
                        .formula("SUM(used_quota)")
                        .source(sourceLabel)
                        .drillPath(quotaDrill)
                        .build(),
                AiFactDTO.builder()
                        .id("available_quota")
                        .label("可用额度")
                        .displayValue(formatCurrency(availableQuota))
                        .rawValue(availableQuota.setScale(2, RoundingMode.HALF_UP))
                        .unit("元")
                        .formula("total_quota - used_quota")
                        .source(sourceLabel)
                        .drillPath(quotaDrill)
                        .build(),
                AiFactDTO.builder()
                        .id("usage_rate")
                        .label("额度使用率")
                        .displayValue(usageRatePct.toPlainString() + "%")
                        .rawValue(usageRatePct)
                        .unit("%")
                        .formula("used_quota / total_quota * 100")
                        .source(sourceLabel)
                        .drillPath(quotaDrill)
                        .build(),
                AiFactDTO.builder()
                        .id("customer_count")
                        .label("在管客户数")
                        .displayValue(customerCount + " 户")
                        .rawValue(BigDecimal.valueOf(customerCount))
                        .unit("户")
                        .formula("COUNT(customer_info)")
                        .source(sourceLabel)
                        .drillPath("/customer")
                        .build(),
                AiFactDTO.builder()
                        .id("warning_count")
                        .label("存量预警数")
                        .displayValue(warningCount + " 条")
                        .rawValue(BigDecimal.valueOf(warningCount))
                        .unit("条")
                        .formula("COUNT(warning_status IN ('UNHANDLED','HANDLING'))")
                        .source(sourceLabel)
                        .drillPath(warningDrill)
                        .build(),
                AiFactDTO.builder()
                        .id("headroom_60")
                        .label("距 " + watchPctLabel + " 关注线余量")
                        .displayValue(formatCurrency(headroom60))
                        .rawValue(headroom60)
                        .unit("元")
                        .formula("total_quota * " + watchThreshold.toPlainString() + " - used_quota")
                        .source(sourceLabel)
                        .drillPath(quotaDrill)
                        .build(),
                AiFactDTO.builder()
                        .id("headroom_80")
                        .label("距 " + warnPctLabel + " 预警线余量")
                        .displayValue(formatCurrency(headroom80))
                        .rawValue(headroom80)
                        .unit("元")
                        .formula("total_quota * " + warningThreshold.toPlainString() + " - used_quota")
                        .source(sourceLabel)
                        .drillPath(quotaDrill)
                        .build()
        );
    }

    private BigDecimal toBigDecimal(Object val) {
        if (val == null) {
            return BigDecimal.ZERO;
        }
        if (val instanceof BigDecimal bd) {
            return bd;
        }
        if (val instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        return new BigDecimal(val.toString().trim());
    }

    private long toLong(Object val) {
        if (val == null) {
            return 0L;
        }
        if (val instanceof Number n) {
            return n.longValue();
        }
        return Long.parseLong(val.toString().trim());
    }

    private String formatCurrency(BigDecimal value) {
        BigDecimal scaled = value.setScale(2, RoundingMode.HALF_UP);
        DecimalFormat df = new DecimalFormat("#,##0.00");
        if (scaled.compareTo(BigDecimal.ZERO) < 0) {
            return "-¥" + df.format(scaled.abs());
        }
        return "¥" + df.format(scaled);
    }
}
