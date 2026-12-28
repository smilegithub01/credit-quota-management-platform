package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.dto.AiExplainRequestDTO;
import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.entity.PrecheckSnapshot;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.PrecheckSnapshotMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 只读事实包构建器：复用现有汇总与只读查询服务/Mapper，零写副作用、零 LLM 算账。
 * Batch 1 · PR-5 扩展：在客户视角下只读消费四元账本与最新预检快照字段。
 */
@Component
public class AiFactsBuilder {

    static final String CUSTOMER_ID_REGEX = "(?:CUST(?:[0-9]+|[-_][A-Z0-9_-]+)|CUT[0-9]+)";
    private static final Pattern QUESTION_CUSTOMER = Pattern.compile(
            "(?<![A-Z0-9_])" + CUSTOMER_ID_REGEX + "(?![A-Z0-9_])", Pattern.CASE_INSENSITIVE);
    static final String CUSTOMER_REFUSAL = "未找到唯一匹配的客户，无法解读。请核对客户编号后重试。";

    static class UnknownCustomerException extends BusinessException {
        UnknownCustomerException() {
            super(404, CUSTOMER_REFUSAL);
        }
    }

    /** 不允许问题、页面和显式选择指向不同客户，也不允许回退到全行口径。 */
    static String resolveCustomerId(AiExplainRequestDTO request) {
        String id = mergeCustomerId(null, request.getCustomerId());
        if (request.getContextData() != null) {
            id = mergeCustomerId(id, request.getContextData().get("customerId"));
        }
        Matcher matcher = QUESTION_CUSTOMER.matcher(request.getQuestion());
        while (matcher.find()) {
            id = mergeCustomerId(id, matcher.group());
        }
        return id;
    }

    private static String mergeCustomerId(String id, Object candidate) {
        if (candidate == null || (candidate instanceof String s && s.isBlank())) {
            return id;
        }
        if (!(candidate instanceof String s) || s.length() > 64
                || (id != null && !id.equalsIgnoreCase(s.trim()))) {
            throw new UnknownCustomerException();
        }
        return s.trim();
    }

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

    @Autowired(required = false)
    private PrecheckSnapshotMapper precheckSnapshotMapper;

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

    /**
     * 仅用于测试或显式装配只读预检快照 Mapper。
     */
    public void setPrecheckSnapshotMapper(PrecheckSnapshotMapper precheckSnapshotMapper) {
        this.precheckSnapshotMapper = precheckSnapshotMapper;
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
        BigDecimal frozenQuota;
        BigDecimal availableQuota;
        BigDecimal frozenOrExpiredUnavailable;
        BigDecimal usageRatePct;
        long customerCount;
        long warningCount;
        String sourceLabel;
        CanonicalTotalService.CanonicalTotalResult customerLedger = null;
        List<RiskWarning> activeWarnings = List.of();

        if (customerId != null && !customerId.isBlank()) {
            String cid = customerId.trim();
            var customer = customerInfoMapper.selectById(cid);
            if (customer == null) {
                throw new UnknownCustomerException();
            }
            if (customer.getCustomerId() != null) {
                cid = customer.getCustomerId();
            }
            customerId = cid;
            customerLedger = CanonicalTotalService.compute(creditQuotaMapper.selectByCustomerId(cid), LocalDate.now());
            QuotaBalanceCalculator.QuotaBalance b = customerLedger.balance();
            totalQuota = b.limit();
            usedQuota = b.exposureOccupied();
            frozenQuota = b.frozenOccupied();
            availableQuota = b.available();
            frozenOrExpiredUnavailable = b.frozenOrExpiredUnavailable();
            usageRatePct = b.utilizationRate();
            customerCount = 1L;
            List<RiskWarning> warnings = riskWarningMapper.selectByCustomerId(cid);
            activeWarnings = (warnings != null ? warnings : List.<RiskWarning>of()).stream()
                    .filter(WarningCountService::isActiveWarning)
                    .toList();
            warningCount = activeWarnings.size();
            sourceLabel = "credit_quota & risk_warning (customerId=" + cid + ")";
        } else {
            Map<String, Object> summary = dashboardService.summary();
            totalQuota = toBigDecimal(summary.get("totalQuota"));
            usedQuota = toBigDecimal(summary.get("exposureOccupied") != null
                    ? summary.get("exposureOccupied") : summary.get("usedQuota"));
            frozenQuota = toBigDecimal(summary.get("frozenQuota"));
            availableQuota = summary.containsKey("availableQuota")
                    ? toBigDecimal(summary.get("availableQuota"))
                    : totalQuota.subtract(usedQuota).subtract(frozenQuota).max(BigDecimal.ZERO);
            frozenOrExpiredUnavailable = toBigDecimal(summary.get("frozenOrExpiredUnavailable"));
            usageRatePct = summary.containsKey("usageRate")
                    ? toBigDecimal(summary.get("usageRate")).setScale(2, RoundingMode.HALF_UP)
                    : QuotaBalanceCalculator.utilizationRate(usedQuota, totalQuota);
            customerCount = toLong(summary.get("customerCount"));
            warningCount = toLong(summary.get("unhandledWarnings"));
            if (riskWarningMapper != null) {
                List<RiskWarning> allWarnings = riskWarningMapper.selectAll();
                if (allWarnings != null) {
                    activeWarnings = allWarnings.stream()
                            .filter(WarningCountService::isActiveWarning)
                            .toList();
                }
            }
            sourceLabel = "/api/v1/dashboard/summary";
        }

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

        List<AiFactDTO> facts = new ArrayList<>(List.of(
                AiFactDTO.builder()
                        .id("total_quota")
                        .label("授信总额")
                        .displayValue(formatCurrency(totalQuota))
                        .rawValue(totalQuota.setScale(2, RoundingMode.HALF_UP))
                        .unit("元")
                        .formula("SUM(total_quota) [ACTIVE 未过期顶层额度]")
                        .source(sourceLabel)
                        .drillPath(quotaDrill)
                        .build(),
                AiFactDTO.builder()
                        .id("used_quota")
                        .label("已用额度")
                        .displayValue(formatCurrency(usedQuota))
                        .rawValue(usedQuota.setScale(2, RoundingMode.HALF_UP))
                        .unit("元")
                        .formula("SUM(占用) [ACTIVE 未过期顶层额度，名义金额 − 低风险缓释]")
                        .source(sourceLabel)
                        .drillPath(quotaDrill)
                        .build(),
                AiFactDTO.builder()
                        .id("available_quota")
                        .label("可用额度")
                        .displayValue(formatCurrency(availableQuota))
                        .rawValue(availableQuota.setScale(2, RoundingMode.HALF_UP))
                        .unit("元")
                        .formula("SUM(max(0, 限额 − 占用 − 冻结占用)) [ACTIVE 未过期顶层额度]")
                        .source(sourceLabel)
                        .drillPath(quotaDrill)
                        .build(),
                AiFactDTO.builder()
                        .id("usage_rate")
                        .label("额度使用率")
                        .displayValue(usageRatePct.toPlainString() + "%")
                        .rawValue(usageRatePct)
                        .unit("%")
                        .formula("exposure_occupied / limit * 100")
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
                        .build(),
                AiFactDTO.builder()
                        .id("frozen_quota")
                        .label("冻结占用")
                        .displayValue(formatCurrency(frozenQuota))
                        .rawValue(frozenQuota.setScale(2, RoundingMode.HALF_UP))
                        .unit("元")
                        .formula("SUM(frozen_quota)")
                        .source(sourceLabel)
                        .drillPath(quotaDrill)
                        .build(),
                AiFactDTO.builder()
                        .id("frozen_or_expired_unavailable")
                        .label("冻结/到期不可用额")
                        .displayValue(formatCurrency(frozenOrExpiredUnavailable))
                        .rawValue(frozenOrExpiredUnavailable.setScale(2, RoundingMode.HALF_UP))
                        .unit("元")
                        .formula("SUM(remaining WHERE status IN (FROZEN,EXPIRED,...) OR expire_date < today)")
                        .source(sourceLabel)
                        .drillPath(quotaDrill)
                        .build()
        ));

        // PR-5：客户视角下只读消费四元账本字段（仅在字段有值时追加，零 LLM 算账）
        if (customerLedger != null) {
            facts.add(AiFactDTO.builder().id("customer_id").label("客户编号")
                    .displayValue(customerId).unit("编号").source("t_customer_info").drillPath(quotaDrill).build());
            boolean hasFourElementLedger = customerLedger.includedQuotas().stream().anyMatch(q ->
                    q.getNominalOccupied() != null
                            || q.getMitigantDeducted() != null
                            || q.getExposureOccupied() != null
                            || q.getAvailableExposure() != null);
            if (hasFourElementLedger) {
                BigDecimal nominalOcc = customerLedger.balance().nominalOccupied();
                BigDecimal mitigantDed = customerLedger.balance().mitigantDeducted();
                BigDecimal exposureOcc = usedQuota;
                BigDecimal availExp = availableQuota;
                String cid = customerId.trim();
                String ledgerSrc = "t_credit_quota ledger (customerId=" + cid + ")";

                facts.add(AiFactDTO.builder()
                        .id("nominal_occupied")
                        .label("名义金额")
                        .displayValue(formatCurrency(nominalOcc))
                        .rawValue(nominalOcc.setScale(2, RoundingMode.HALF_UP))
                        .unit("元")
                        .formula("SUM(nominal_occupied)")
                        .source(ledgerSrc)
                        .drillPath(quotaDrill)
                        .build());
                facts.add(AiFactDTO.builder()
                        .id("mitigant_deducted")
                        .label("低风险缓释")
                        .displayValue(formatCurrency(mitigantDed))
                        .rawValue(mitigantDed.setScale(2, RoundingMode.HALF_UP))
                        .unit("元")
                        .formula("SUM(mitigant_deducted)")
                        .source(ledgerSrc)
                        .drillPath(quotaDrill)
                        .build());
                facts.add(AiFactDTO.builder()
                        .id("exposure_occupied")
                        .label("占用")
                        .displayValue(formatCurrency(exposureOcc))
                        .rawValue(exposureOcc.setScale(2, RoundingMode.HALF_UP))
                        .unit("元")
                        .formula("占用 = 名义 − 低风险缓释（逐笔计算后汇总）")
                        .source(ledgerSrc)
                        .drillPath(quotaDrill)
                        .build());
                facts.add(AiFactDTO.builder()
                        .id("available_exposure")
                        .label("可用敞口")
                        .displayValue(formatCurrency(availExp))
                        .rawValue(availExp.setScale(2, RoundingMode.HALF_UP))
                        .unit("元")
                        .formula("可用 = max(0, 限额 − 占用 − 冻结占用)（逐笔计算后汇总）")
                        .source(ledgerSrc)
                        .drillPath(quotaDrill)
                        .build());
            }

            // PR-5：只读消费最新预检快照
            if (precheckSnapshotMapper != null) {
                PrecheckSnapshot latest = precheckSnapshotMapper.selectLatestByCustomerId(customerId.trim());
                if (latest != null) {
                    String snapSrc = "t_precheck_snapshot (" + latest.getSnapshotNo() + ")";
                    String precheckDrill = "/preflight?snapshotNo=" + latest.getSnapshotNo();
                    BigDecimal snapExp = latest.getCnyExposureAmt();

                    facts.add(AiFactDTO.builder()
                            .id("latest_precheck_decision")
                            .label("最新预检结论")
                            .displayValue(latest.getCheckDecision() != null ? latest.getCheckDecision() : "UNKNOWN")
                            .unit("状态")
                            .formula("t_precheck_snapshot.check_decision")
                            .source(snapSrc)
                            .drillPath(precheckDrill)
                            .build());
                    if (snapExp != null) {
                        facts.add(AiFactDTO.builder()
                                .id("latest_precheck_exposure")
                                .label("最新预检敞口金额")
                                .displayValue(formatCurrency(snapExp))
                                .rawValue(snapExp.setScale(2, RoundingMode.HALF_UP))
                                .unit("元")
                                .formula("t_precheck_snapshot.cny_exposure_amt")
                                .source(snapSrc)
                                .drillPath(precheckDrill)
                                .build());
                    }
                }
            }
        }

        // Batch 5 PR-2：注入真实存量预警类型分布（禁止模型改写或编造未出现的分类）
        appendWarningTypeDistributionFacts(facts, activeWarnings, sourceLabel, warningDrill);

        return facts;
    }

    private void appendWarningTypeDistributionFacts(List<AiFactDTO> facts,
                                                    List<RiskWarning> activeWarnings,
                                                    String sourceLabel,
                                                    String warningDrill) {
        if (activeWarnings == null || activeWarnings.isEmpty()) {
            return;
        }
        Map<String, Long> dist = new LinkedHashMap<>();
        for (RiskWarning w : activeWarnings) {
            if (w == null || w.getWarningType() == null || w.getWarningType().isBlank()) {
                // 分类缺失时只保留总数，不把局部分布展示成完整分布。
                return;
            }
            String category = AiFactVerifier.normalizeAlertCategory(w.getWarningType());
            dist.merge(category, 1L, Long::sum);
        }
        if (dist.isEmpty()) {
            return;
        }
        long totalCategorized = dist.values().stream().mapToLong(Long::longValue).sum();
        String distText = AiFactVerifier.formatAlertDistribution(dist);
        facts.add(AiFactDTO.builder()
                .id(AiFactVerifier.WARNING_TYPE_DIST_FACT_ID)
                .label("存量预警类型分布")
                .displayValue(distText)
                .rawValue(BigDecimal.valueOf(totalCategorized))
                .unit("条")
                .formula("GROUP BY warning_type WHERE warning_status IN ('UNHANDLED','HANDLING')")
                .source(sourceLabel)
                .drillPath(warningDrill)
                .build());
        for (Map.Entry<String, Long> entry : dist.entrySet()) {
            String code = entry.getKey();
            long count = entry.getValue();
            String label = AiFactVerifier.alertCategoryLabel(code);
            facts.add(AiFactDTO.builder()
                    .id(AiFactVerifier.WARNING_TYPE_FACT_PREFIX + code)
                    .label(label + "预警")
                    .displayValue(count + " 条")
                    .rawValue(BigDecimal.valueOf(count))
                    .unit("条")
                    .formula("COUNT(warning_type=" + code + ")")
                    .source(sourceLabel)
                    .drillPath(warningDrill)
                    .build());
        }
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
