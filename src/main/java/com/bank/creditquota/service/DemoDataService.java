package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.JwtUtil;
import com.bank.creditquota.dto.DemoGenerateRequestDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.QuotaUsageDetail;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import com.bank.creditquota.report.ReportMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

/**
 * 演示数据服务（业务系统模拟器）。
 *
 * <p>设计要点：**不直接写库造流水**，而是像真实业务系统那样调用本系统的
 * {@code /api/v1/quotas/{id}/occupy} 与 {@code /release} 接口，因此造出来的
 * 数据与真实链路完全一致（占用校验、幂等、额度扣减都真实发生过）。
 *
 * <p>唯一例外是「交易时间回填」：为了让趋势类报表有历史曲线，造数成功后把
 * DEMO 标记的流水 transaction_time 按时间线打散。该操作只影响演示数据。
 *
 * <p>重置按 {@code created_by = DEMO} 精确识别，先回滚 used_quota 再删流水。
 */
@Service
public class DemoDataService {

    private static final Logger log = LoggerFactory.getLogger(DemoDataService.class);

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final BigDecimal MIN_EVENT_AMOUNT = new BigDecimal("50000");
    private static final BigDecimal TEN_THOUSAND = new BigDecimal("10000");

    /** 业务系统 → 业务单号前缀 */
    private static final Map<String, String> REF_PREFIX = Map.of(
            "LOAN_SYS", "LOAN",
            "CARD_SYS", "ACPT",
            "TRADE_SYS", "TRAD",
            "GUARANTEE_SYS", "GUAR",
            "CORE_SYS", "CORE"
    );

    @Value("${server.port:8080}")
    private int serverPort;

    /** 需要跨容器/反向代理调用时显式指定，缺省走本机回环 */
    @Value("${app.demo.self-base-url:}")
    private String selfBaseUrl;

    @Autowired
    private CreditQuotaMapper creditQuotaMapper;

    @Autowired
    private CustomerInfoMapper customerInfoMapper;

    @Autowired
    private QuotaUsageDetailMapper quotaUsageDetailMapper;

    @Autowired
    private AuthService authService;

    private final RestTemplate restTemplate = createRestTemplate();

    // ==================== 对外能力 ====================

    /** 演示数据现状 + 额度占用概览，供演示页展示 */
    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("demoEvents", quotaUsageDetailMapper.countByCreatedBy(ReportMetrics.DEMO_CREATED_BY));

        List<Map<String, Object>> bySystem = new ArrayList<>();
        for (Map<String, Object> row : quotaUsageDetailMapper.selectSummaryByBusinessSystem()) {
            String code = row.get("businessSystem") == null ? null : String.valueOf(row.get("businessSystem"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", code);
            item.put("label", ReportMetrics.labelOfBusinessSystem(code));
            item.put("eventCount", toNumber(row.get("eventCount")));
            item.put("occupyAmount", toDecimal(row.get("occupyAmount")));
            bySystem.add(item);
        }
        result.put("bySystem", bySystem);

        Map<String, String> customerNames = customerNameMap();
        List<Map<String, Object>> quotas = new ArrayList<>();
        for (CreditQuota quota : creditQuotaMapper.selectAll()) {
            Map<String, Object> item = new LinkedHashMap<>();
            BigDecimal total = quota.getTotalQuota() == null ? BigDecimal.ZERO : quota.getTotalQuota();
            BigDecimal used = quota.getUsedQuota() == null ? BigDecimal.ZERO : quota.getUsedQuota();
            item.put("quotaId", quota.getQuotaId());
            item.put("customerId", quota.getCustomerId());
            item.put("customerName", customerNames.getOrDefault(quota.getCustomerId(), quota.getCustomerId()));
            item.put("quotaType", quota.getQuotaType());
            item.put("quotaSubtype", quota.getQuotaSubtype());
            item.put("quotaLevel", quota.getQuotaLevel());
            item.put("quotaStatus", quota.getQuotaStatus());
            item.put("totalQuota", total);
            item.put("usedQuota", used);
            item.put("availableQuota", quota.getAvailableQuota());
            item.put("usageRate", ReportMetrics.usageRate(used, total));
            item.put("overLimit", ReportMetrics.isOverLimit(used, total));
            quotas.add(item);
        }
        result.put("quotas", quotas);

        List<Map<String, Object>> systems = new ArrayList<>();
        ReportMetrics.BUSINESS_SYSTEM_LABELS.forEach((code, label) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", code);
            item.put("label", label);
            systems.add(item);
        });
        result.put("businessSystems", systems);
        return result;
    }

    /** 造数：按真实接口逐笔调用占额/释放 */
    public Map<String, Object> generate(DemoGenerateRequestDTO req) {
        DemoGenerateRequestDTO param = req == null ? new DemoGenerateRequestDTO() : req;
        int eventCount = clamp(param.getEventCount() == null ? 40 : param.getEventCount(), 1, 300);
        int days = clamp(param.getDays() == null ? 14 : param.getDays(), 1, 180);
        int quotaCount = clamp(param.getQuotaCount() == null ? 4 : param.getQuotaCount(), 1, 20);
        BigDecimal releaseRatio = param.getReleaseRatio() == null ? new BigDecimal("0.35") : param.getReleaseRatio();
        if (releaseRatio.signum() < 0) {
            releaseRatio = BigDecimal.ZERO;
        }
        if (releaseRatio.compareTo(BigDecimal.ONE) > 0) {
            releaseRatio = BigDecimal.ONE;
        }

        List<CreditQuota> quotas = pickQuotas(param.getQuotaIds(), quotaCount);
        if (quotas.isEmpty()) {
            throw new BusinessException("没有可用的额度，请先在额度管理中登记并激活额度");
        }

        List<String> systems = new ArrayList<>();
        if (param.getBusinessSystems() != null && !param.getBusinessSystems().isEmpty()) {
            for (String code : param.getBusinessSystems()) {
                if (ReportMetrics.BUSINESS_SYSTEM_LABELS.containsKey(code)) {
                    systems.add(code);
                }
            }
        }
        if (systems.isEmpty()) {
            systems.addAll(ReportMetrics.demoBusinessSystems());
        }

        Random rnd = param.getSeed() == null ? new Random() : new Random(param.getSeed());
        String token = JwtUtil.generate("demo-bot", List.of("ADMIN"), authService.getSecret(), 600);

        LocalDateTime end = LocalDateTime.now();
        LocalDateTime start = end.minusDays(days);
        long spanSeconds = Math.max(1, Duration.between(start, end).getSeconds());
        String runTag = String.valueOf(System.currentTimeMillis() % 100000);

        int occupied = 0;
        int released = 0;
        int failed = 0;
        BigDecimal occupyAmount = BigDecimal.ZERO;
        BigDecimal releaseAmount = BigDecimal.ZERO;
        Map<String, Integer> systemHits = new LinkedHashMap<>();
        List<String> failureMessages = new ArrayList<>();
        long begunAt = System.currentTimeMillis();

        for (int i = 0; i < eventCount; i++) {
            String system = systems.get(rnd.nextInt(systems.size()));
            String bizType = ReportMetrics.BUSINESS_SYSTEM_DEFAULT_TYPE.getOrDefault(system, "CREDIT");
            CreditQuota quota = quotas.get(rnd.nextInt(quotas.size()));
            BigDecimal amount = randomAmount(quota, rnd);
            LocalDateTime occurredAt = start.plusSeconds((long) (rnd.nextDouble() * spanSeconds));
            String refNo = REF_PREFIX.getOrDefault(system, "BIZ") + "-"
                    + occurredAt.format(DATE_FMT) + "-" + runTag + String.format("%02d", i);

            Map<String, Object> body = new LinkedHashMap<>();
            body.put("customerId", quota.getCustomerId());
            body.put("quotaType", quota.getQuotaType());
            body.put("amount", amount);
            body.put("referenceId", refNo);
            body.put("businessSystem", system);
            body.put("businessType", bizType);
            body.put("createdBy", ReportMetrics.DEMO_CREATED_BY);
            body.put("remarks", "演示数据 · " + ReportMetrics.labelOfBusinessSystem(system));

            QuotaResponseDTO occupyResp = postQuotaAction(quota.getQuotaId(), "occupy", body, token);
            if (occupyResp == null || !occupyResp.isSuccess()) {
                failed++;
                addFailure(failureMessages, "占额失败(" + refNo + ")：" + (occupyResp == null ? "无响应" : occupyResp.getMessage()));
                continue;
            }
            occupied++;
            occupyAmount = occupyAmount.add(amount);
            systemHits.merge(system, 1, Integer::sum);
            backfillTime(refNo, ReportMetrics.TX_OCCUPY, occurredAt);

            // 按比例模拟还款/解约释放
            if (rnd.nextDouble() < releaseRatio.doubleValue()) {
                BigDecimal part = BigDecimal.valueOf(30 + rnd.nextInt(71))
                        .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                BigDecimal releaseAmt = amount.multiply(part)
                        .divide(TEN_THOUSAND, 0, RoundingMode.HALF_UP).multiply(TEN_THOUSAND);
                if (releaseAmt.compareTo(BigDecimal.ZERO) > 0) {
                    LocalDateTime releaseAt = occurredAt.plusHours(1 + rnd.nextInt(72));
                    if (releaseAt.isAfter(end)) {
                        releaseAt = end;
                    }
                    String releaseRef = refNo + "R";
                    Map<String, Object> releaseBody = new LinkedHashMap<>(body);
                    releaseBody.put("amount", releaseAmt);
                    releaseBody.put("referenceId", releaseRef);
                    releaseBody.put("remarks", "演示数据 · 还款释放");
                    QuotaResponseDTO releaseResp = postQuotaAction(quota.getQuotaId(), "release", releaseBody, token);
                    if (releaseResp != null && releaseResp.isSuccess()) {
                        released++;
                        releaseAmount = releaseAmount.add(releaseAmt);
                        backfillTime(releaseRef, ReportMetrics.TX_RELEASE, releaseAt);
                    } else {
                        addFailure(failureMessages, "释放失败(" + releaseRef + ")："
                                + (releaseResp == null ? "无响应" : releaseResp.getMessage()));
                    }
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", occupied > 0);
        result.put("requestedEvents", eventCount);
        result.put("occupiedEvents", occupied);
        result.put("releasedEvents", released);
        result.put("failedEvents", failed);
        result.put("occupyAmount", occupyAmount);
        result.put("releaseAmount", releaseAmount);
        result.put("windowDays", days);
        result.put("quotaCount", quotas.size());
        result.put("systemHits", systemHits);
        result.put("failureMessages", failureMessages);
        result.put("elapsedMs", System.currentTimeMillis() - begunAt);
        result.put("message", occupied > 0
                ? "已通过真实接口生成 " + occupied + " 笔占用流水（其中 " + released + " 笔部分释放）"
                : "本次没有生成任何流水，请检查额度是否激活、可用额度是否充足");
        log.info("演示造数完成：eventCount={}, occupied={}, released={}, failed={}", eventCount, occupied, released, failed);
        return result;
    }

    /** 重置：回滚演示数据对 used_quota 的影响并删除演示流水 */
    public Map<String, Object> reset() {
        long before = quotaUsageDetailMapper.countByCreatedBy(ReportMetrics.DEMO_CREATED_BY);
        List<Map<String, Object>> netRows = quotaUsageDetailMapper.selectNetOccupiedByQuota(ReportMetrics.DEMO_CREATED_BY);

        int rolledBack = 0;
        BigDecimal rolledBackAmount = BigDecimal.ZERO;
        for (Map<String, Object> row : netRows) {
            Long quotaId = row.get("quotaId") == null ? null : ((Number) row.get("quotaId")).longValue();
            BigDecimal net = toDecimal(row.get("netAmount"));
            if (quotaId == null || net.signum() == 0) {
                continue;
            }
            creditQuotaMapper.adjustUsedQuota(quotaId, net.negate());
            rolledBack++;
            rolledBackAmount = rolledBackAmount.add(net);
        }
        int deleted = quotaUsageDetailMapper.deleteByCreatedBy(ReportMetrics.DEMO_CREATED_BY);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("demoEventsBefore", before);
        result.put("deletedEvents", deleted);
        result.put("rolledBackQuotas", rolledBack);
        result.put("rolledBackAmount", rolledBackAmount);
        result.put("message", before == 0
                ? "当前没有演示数据，无需重置"
                : "已删除 " + deleted + " 条演示流水，并回滚 " + rolledBack + " 个额度的已用金额");
        log.info("演示数据重置：before={}, deleted={}, rolledBackQuotas={}", before, deleted, rolledBack);
        return result;
    }

    // ==================== 内部实现 ====================

    private List<CreditQuota> pickQuotas(List<Long> quotaIds, int quotaCount) {
        List<CreditQuota> candidates = creditQuotaMapper.selectAll().stream()
                .filter(q -> "ACTIVE".equals(q.getQuotaStatus()))
                .filter(q -> q.getAvailableQuota() == null || q.getAvailableQuota().signum() > 0)
                .collect(Collectors.toList());

        if (quotaIds != null && !quotaIds.isEmpty()) {
            List<CreditQuota> picked = candidates.stream()
                    .filter(q -> quotaIds.contains(q.getQuotaId()))
                    .collect(Collectors.toList());
            if (!picked.isEmpty()) {
                return picked;
            }
        }
        return candidates.stream().limit(quotaCount).collect(Collectors.toList());
    }

    /** 单笔金额：总额度的 1%~5%，向下取整到万元，最低 5 万元 */
    private BigDecimal randomAmount(CreditQuota quota, Random rnd) {
        BigDecimal total = quota.getTotalQuota() == null ? BigDecimal.ZERO : quota.getTotalQuota();
        int percent = 1 + rnd.nextInt(5);
        BigDecimal raw = total.multiply(BigDecimal.valueOf(percent))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal amount = raw.divide(TEN_THOUSAND, 0, RoundingMode.DOWN).multiply(TEN_THOUSAND);
        return amount.compareTo(MIN_EVENT_AMOUNT) < 0 ? MIN_EVENT_AMOUNT : amount;
    }

    private QuotaResponseDTO postQuotaAction(Long quotaId, String action, Map<String, Object> body, String token) {
        String url = baseUrl() + "/api/v1/quotas/" + quotaId + "/" + action;
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        try {
            return restTemplate.postForObject(url, new HttpEntity<>(body, headers), QuotaResponseDTO.class);
        } catch (Exception e) {
            log.warn("演示造数调用 {} 失败：{}", url, e.getMessage());
            return null;
        }
    }

    /** 把演示流水的交易时间挪到历史时间线，让趋势报表有曲线 */
    private void backfillTime(String refNo, String transactionType, LocalDateTime occurredAt) {
        try {
            QuotaUsageDetail detail = quotaUsageDetailMapper.selectByBusinessRefNoAndType(refNo, transactionType);
            if (detail != null) {
                quotaUsageDetailMapper.updateTransactionTime(detail.getDetailId(), occurredAt);
            }
        } catch (Exception e) {
            log.warn("演示数据时间回填失败 refNo={}：{}", refNo, e.getMessage());
        }
    }

    private Map<String, String> customerNameMap() {
        Map<String, String> names = new LinkedHashMap<>();
        for (CustomerInfo customer : customerInfoMapper.selectAll()) {
            names.put(customer.getCustomerId(), customer.getCustomerName());
        }
        return names;
    }

    private void addFailure(List<String> messages, String message) {
        if (messages.size() < 5) {
            messages.add(message);
        }
    }

    private String baseUrl() {
        if (selfBaseUrl != null && !selfBaseUrl.isBlank()) {
            return selfBaseUrl.endsWith("/") ? selfBaseUrl.substring(0, selfBaseUrl.length() - 1) : selfBaseUrl;
        }
        return "http://127.0.0.1:" + serverPort;
    }

    private static RestTemplate createRestTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(20000);
        return new RestTemplate(factory);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static long toNumber(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    private static BigDecimal toDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number) {
            return BigDecimal.valueOf(((Number) value).doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }
}
