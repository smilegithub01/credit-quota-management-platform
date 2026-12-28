package com.bank.creditquota.service;

import com.bank.creditquota.dto.AiFactDTO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** 将数字或占位符绑定到紧邻的指标，不能靠在其他字段中命中同一个值过关。 */
final class AiFactBindings {
    private static final Pattern LINK = Pattern.compile("(?:人民币|目前|当前|为|是|共计|合计|共|约|有|达到|等于|[:：=])+$");
    private static final Pattern EQUIVALENT = Pattern.compile("[¥￥]?[0-9,.]+元?[（(]即$");
    private static final Pattern UNIT = Pattern.compile("^\\s*(万元?|亿元?|[%％元户条笔项家人个])");
    private static final Map<String, String> LABELS = new HashMap<>();

    static {
        aliases("total_quota", "授信总额", "额度总额", "授信额度", "总额度", "总额", "限额", "totalQuota");
        aliases("used_quota", "已用", "已用额度", "已用总额", "已用金额", "已使用额度", "已占用额度", "usedQuota");
        aliases("available_quota", "可用", "可用额度", "可用总额", "可用金额", "可用余额", "剩余额度", "余额", "availableQuota");
        aliases("exposure_occupied", "占用", "敞口", "敞口占用", "占用金额", "占用额度", "exposureOccupied");
        aliases("available_exposure", "可用敞口", "availableExposure");
        aliases("frozen_quota", "冻结", "冻结占用", "冻结额度", "冻结总额", "冻结金额", "frozenQuota");
        aliases("nominal_occupied", "名义", "名义金额", "名义占用", "nominalOccupied");
        aliases("mitigant_deducted", "低风险缓释", "缓释", "缓释金额", "mitigantDeducted");
        aliases("usage_rate", "使用率", "占用率", "利用率", "usageRate");
        aliases("customer_count", "客户", "客户数", "客户总数", "客户户数", "customerCount");
        aliases("warning_count", "预警", "预警数", "预警总数", "预警数量", "告警", "warningCount", "unhandledWarnings");
        aliases("headroom_60", "关注线余量");
        aliases("headroom_80", "预警线余量");
        aliases("latest_precheck_exposure", "预检敞口金额", "预检敞口");
        aliases("max_passing_amount", "最大可通过金额", "maxPassingAmount");
        AiFactVerifier.CANONICAL_ALERT_ALIASES.forEach((category, names) -> {
            String id = AiFactVerifier.WARNING_TYPE_FACT_PREFIX + category;
            for (String name : names) {
                aliases(id, name, name + "预警", name + "告警");
            }
            aliases(id, AiFactVerifier.alertCategoryLabel(category));
        });
    }

    private final Map<String, String> labels = new HashMap<>(LABELS);
    private final Map<String, AiFactDTO> byId = new HashMap<>();
    private final Map<String, Long> distribution;

    AiFactBindings(List<AiFactDTO> facts, Map<String, Long> distribution) {
        for (AiFactDTO fact : facts) {
            if (fact.getId() == null) continue;
            byId.put(fact.getId(), fact);
            labels.put(normalize(fact.getId()), fact.getId());
            if (fact.getLabel() != null && !fact.getLabel().isBlank()) {
                labels.putIfAbsent(normalize(fact.getLabel()), fact.getId());
            }
        }
        this.distribution = distribution;
    }

    private static void aliases(String id, String... names) {
        for (String name : names) LABELS.put(normalize(name), id);
    }

    private static String normalize(String value) {
        return value.replaceAll("[\\s*‘’“”]", "").toLowerCase(Locale.ROOT);
    }

    private String fieldBefore(String text, int offset) {
        String prefix = normalize(text.substring(Math.max(0, offset - 48), offset));
        prefix = EQUIVALENT.matcher(prefix).replaceFirst("");
        prefix = LINK.matcher(prefix).replaceFirst("");
        // 最长后缀优先，例如“冻结占用”不能匹配到“占用”。
        for (int i = 0; i < prefix.length(); i++) {
            String id = labels.get(prefix.substring(i));
            if (id != null) return id;
        }
        return null;
    }

    boolean matchesRef(String text, int start, int end, String id) {
        AiFactDTO fact = byId.get(id);
        if (fact == null) return false;
        String field = fieldBefore(text, start);
        if (field != null && !field.equals(id)) return false;
        if (field == null) {
            String prefix = text.substring(0, start).stripTrailing();
            if (!prefix.isEmpty() && "，。；、/：:,;".indexOf(prefix.charAt(prefix.length() - 1)) < 0) return false;
        }
        var unit = UNIT.matcher(text.substring(end));
        return !unit.find() || unit.group(1).equals(fact.getUnit());
    }

    boolean isRuleThreshold(String text, int start, int end, BigDecimal value, String unit) {
        return "%".equals(unit) && List.of("30", "60", "80").contains(value.stripTrailingZeros().toPlainString())
                && fieldBefore(text, start) == null
                && text.substring(end).stripLeading().matches("(?s)^(关注线|预警线|单笔上限|阈值).*");
    }

    boolean matchesNumber(String text, int start, BigDecimal value, String raw, String unit,
                          boolean allowRoundedDisplay) {
        String id = fieldBefore(text, start);
        if (id == null) return false;
        if (raw.contains("¥") || raw.contains("￥")) {
            if (unit != null && !"元".equals(unit)) return false;
            unit = "元";
        }
        // 分类原文使用“财务 5 / 集中 1”的省略格式。旧快照可能只有分布串。
        if (id.startsWith(AiFactVerifier.WARNING_TYPE_FACT_PREFIX)) {
            Long count = distribution.get(id.substring(AiFactVerifier.WARNING_TYPE_FACT_PREFIX.length()));
            return count != null && (unit == null || "条".equals(unit))
                    && value.compareTo(BigDecimal.valueOf(count)) == 0;
        }
        AiFactDTO fact = byId.get(id);
        if (fact == null || fact.getRawValue() == null || unit == null) return false;
        BigDecimal expected = fact.getRawValue();
        if (allowRoundedDisplay && "元".equals(fact.getUnit()) && unit.matches("[万亿]元?")) {
            int places = unit.startsWith("万") ? 4 : 8;
            return value.compareTo(expected.movePointLeft(places).setScale(2, RoundingMode.HALF_UP)) == 0;
        }
        if (!unit.equals(fact.getUnit())) return false;
        if (allowRoundedDisplay && "%".equals(unit) && value.scale() < expected.scale()) {
            expected = expected.setScale(value.scale(), RoundingMode.HALF_UP);
        }
        return value.compareTo(expected) == 0;
    }
}
