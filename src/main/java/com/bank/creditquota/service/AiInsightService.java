package com.bank.creditquota.service;

import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.dto.AiInsightItemDTO;
import com.bank.creditquota.dto.AiInsightItemDTO.ActionDTO;
import com.bank.creditquota.dto.AiInsightsResponseDTO;
import com.bank.creditquota.dto.SourceMetaDTO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 确定性规则洞察服务（规则引擎 v1.0，不调用 LLM，纯只读计算，附 60s 内存缓存）。
 */
@Service
public class AiInsightService {

    public static final String RULE_VERSION = "v1.0";
    public static final String PROVIDER = "uqms-rule-engine";
    public static final long CACHE_TTL_MS = 60_000L;

    private static final String SEVERITY_CRITICAL = "CRITICAL";
    private static final String SEVERITY_WARN = "WARN";
    private static final String SEVERITY_INFO = "INFO";

    private final AiFactsBuilder factsBuilder;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public AiInsightService(AiFactsBuilder factsBuilder) {
        this.factsBuilder = factsBuilder;
    }

    public AiInsightsResponseDTO getInsights(String page, String customerId, String filterHash, boolean refresh) {
        long startMs = System.currentTimeMillis();
        String cacheKey = buildCacheKey(page, customerId, filterHash);
        long now = System.currentTimeMillis();

        if (!refresh) {
            CacheEntry cached = cache.get(cacheKey);
            if (cached != null && now < cached.expiresAtMs) {
                SourceMetaDTO cachedMeta = SourceMetaDTO.builder()
                        .mode("cache")
                        .provider(PROVIDER)
                        .model(null)
                        .ruleVersion(RULE_VERSION)
                        .snapshotAt(cached.snapshotAt)
                        .latencyMs(System.currentTimeMillis() - startMs)
                        .degradeReason(null)
                        .build();
                return AiInsightsResponseDTO.builder()
                        .items(cached.items)
                        .facts(cached.facts)
                        .sourceMeta(cachedMeta)
                        .sideEffect(false)
                        .build();
            }
        }

        List<AiFactDTO> facts = factsBuilder.build(page, customerId, filterHash);
        List<AiInsightItemDTO> items = buildRuleItems(facts, customerId);
        String snapshotAt = Instant.now().toString();

        cache.put(cacheKey, new CacheEntry(items, facts, snapshotAt, now + CACHE_TTL_MS));

        SourceMetaDTO meta = SourceMetaDTO.builder()
                .mode("rule")
                .provider(PROVIDER)
                .model(null)
                .ruleVersion(RULE_VERSION)
                .snapshotAt(snapshotAt)
                .latencyMs(System.currentTimeMillis() - startMs)
                .degradeReason(null)
                .build();

        return AiInsightsResponseDTO.builder()
                .items(items)
                .facts(facts)
                .sourceMeta(meta)
                .sideEffect(false)
                .build();
    }

    private List<AiInsightItemDTO> buildRuleItems(List<AiFactDTO> facts, String customerId) {
        Map<String, AiFactDTO> byId = facts.stream()
                .collect(Collectors.toMap(AiFactDTO::getId, Function.identity()));

        BigDecimal totalQuota = rawOf(byId, "total_quota");
        BigDecimal usageRate = rawOf(byId, "usage_rate");
        BigDecimal warningCount = rawOf(byId, "warning_count");
        BigDecimal watchThresholdPct = factsBuilder.getWatchThreshold().multiply(new BigDecimal("100"));
        BigDecimal warningThresholdPct = factsBuilder.getWarningThreshold().multiply(new BigDecimal("100"));

        String quotaDrill = (customerId != null && !customerId.isBlank())
                ? "/quota?customerId=" + customerId.trim()
                : "/quota";
        String warningDrill = (customerId != null && !customerId.isBlank())
                ? "/risk/warning?customerId=" + customerId.trim()
                : "/risk/warning";

        List<AiInsightItemDTO> items = new ArrayList<>();

        // 洞察 1：额度水位线风险评估
        if (totalQuota.compareTo(BigDecimal.ZERO) <= 0) {
            items.add(AiInsightItemDTO.builder()
                    .id("quota_watermark_status")
                    .severity(SEVERITY_INFO)
                    .title("当前暂无有效授信总额")
                    .summary("授信总额为 {{fact:total_quota}}，已用额度 {{fact:used_quota}}，使用率按除零保护计为 {{fact:usage_rate}}。")
                    .suggestedPrompt("说明预检规则口径")
                    .actions(List.of(ActionDTO.builder().label("查看额度台账").type("NAVIGATE").target(quotaDrill).build()))
                    .build());
        } else if (usageRate.compareTo(warningThresholdPct) >= 0) {
            items.add(AiInsightItemDTO.builder()
                    .id("quota_watermark_status")
                    .severity(SEVERITY_CRITICAL)
                    .title("额度使用率已触及预警水位线")
                    .summary("当前使用率 {{fact:usage_rate}}（授信总额 {{fact:total_quota}}，已用 {{fact:used_quota}}），距 80% 预警线余量 {{fact:headroom_80}}，请优先关注新增用信压降与预检拦截。")
                    .suggestedPrompt("总结当前全行额度态势")
                    .actions(List.of(
                            ActionDTO.builder().label("去预检试算").type("NAVIGATE").target("/preflight").build(),
                            ActionDTO.builder().label("查看额度台账").type("NAVIGATE").target(quotaDrill).build()
                    ))
                    .build());
        } else if (usageRate.compareTo(watchThresholdPct) >= 0) {
            items.add(AiInsightItemDTO.builder()
                    .id("quota_watermark_status")
                    .severity(SEVERITY_WARN)
                    .title("额度使用率进入关注区间")
                    .summary("当前使用率 {{fact:usage_rate}}，距 60% 关注线余量 {{fact:headroom_60}}，距 80% 预警线余量 {{fact:headroom_80}}，建议持续跟踪大额支用节奏。")
                    .suggestedPrompt("总结当前全行额度态势")
                    .actions(List.of(
                            ActionDTO.builder().label("查看额度台账").type("NAVIGATE").target(quotaDrill).build(),
                            ActionDTO.builder().label("去预检试算").type("NAVIGATE").target("/preflight").build()
                    ))
                    .build());
        } else {
            items.add(AiInsightItemDTO.builder()
                    .id("quota_watermark_status")
                    .severity(SEVERITY_INFO)
                    .title("额度使用率处于安全区间")
                    .summary("当前使用率 {{fact:usage_rate}}，距 60% 关注线尚有余量 {{fact:headroom_60}}，距 80% 预警线余量 {{fact:headroom_80}}。")
                    .suggestedPrompt("总结当前全行额度态势")
                    .actions(List.of(ActionDTO.builder().label("去预检试算").type("NAVIGATE").target("/preflight").build()))
                    .build());
        }

        // 洞察 2：存量预警态势
        if (warningCount.compareTo(BigDecimal.valueOf(5)) >= 0) {
            items.add(AiInsightItemDTO.builder()
                    .id("active_warning_status")
                    .severity(SEVERITY_CRITICAL)
                    .title("存量风险预警数量较高")
                    .summary("在管客户 {{fact:customer_count}} 中存在 {{fact:warning_count}} 条未处置/处理中预警，建议优先排查高等级预警客户。")
                    .suggestedPrompt("当前存量风险预警情况如何")
                    .actions(List.of(ActionDTO.builder().label("处置风险预警").type("NAVIGATE").target(warningDrill).build()))
                    .build());
        } else if (warningCount.compareTo(BigDecimal.ZERO) > 0) {
            items.add(AiInsightItemDTO.builder()
                    .id("active_warning_status")
                    .severity(SEVERITY_WARN)
                    .title("存在待处置风险预警")
                    .summary("在管客户 {{fact:customer_count}} 中当前有 {{fact:warning_count}} 条未处置/处理中预警，请及时跟进核查。")
                    .suggestedPrompt("当前存量风险预警情况如何")
                    .actions(List.of(ActionDTO.builder().label("查看风险预警").type("NAVIGATE").target(warningDrill).build()))
                    .build());
        } else {
            items.add(AiInsightItemDTO.builder()
                    .id("active_warning_status")
                    .severity(SEVERITY_INFO)
                    .title("暂无存量未处置预警")
                    .summary("在管客户 {{fact:customer_count}} 当前存量预警为 {{fact:warning_count}}，风险监测保持平稳。")
                    .suggestedPrompt("说明预检规则口径")
                    .actions(List.of(ActionDTO.builder().label("查看风险监控").type("NAVIGATE").target("/risk/monitor").build()))
                    .build());
        }

        // 洞察 3：总量与可用额度摘要
        items.add(AiInsightItemDTO.builder()
                .id("quota_headroom_overview")
                .severity(SEVERITY_INFO)
                .title("授信规模与可用余量概览")
                .summary("授信总额 {{fact:total_quota}}，已用额度 {{fact:used_quota}}，可用额度 {{fact:available_quota}}；距 60% 关注线余量 {{fact:headroom_60}}，距 80% 预警线余量 {{fact:headroom_80}}。")
                .suggestedPrompt("总结当前全行额度态势")
                .actions(List.of(ActionDTO.builder().label("查看客户列表").type("NAVIGATE").target("/customer").build()))
                .build());

        items.sort(Comparator.comparingInt(item -> severityRank(item.getSeverity())));
        return items;
    }

    private int severityRank(String severity) {
        if (SEVERITY_CRITICAL.equals(severity)) {
            return 0;
        }
        if (SEVERITY_WARN.equals(severity)) {
            return 1;
        }
        return 2;
    }

    private BigDecimal rawOf(Map<String, AiFactDTO> byId, String key) {
        AiFactDTO fact = byId.get(key);
        return (fact != null && fact.getRawValue() != null) ? fact.getRawValue() : BigDecimal.ZERO;
    }

    private String buildCacheKey(String page, String customerId, String filterHash) {
        return (page == null ? "" : page.trim())
                + "|" + (customerId == null ? "" : customerId.trim())
                + "|" + (filterHash == null ? "" : filterHash.trim());
    }

    private record CacheEntry(
            List<AiInsightItemDTO> items,
            List<AiFactDTO> facts,
            String snapshotAt,
            long expiresAtMs
    ) {
    }
}
