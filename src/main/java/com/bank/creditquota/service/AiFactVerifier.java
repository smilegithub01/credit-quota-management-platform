package com.bank.creditquota.service;

import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.service.AiNumberVerifier.VerificationResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 统一 AI 事实硬闸门（严格只读，零自由改写）：
 * 1) 客户/集团/演练编号白名单校验（UNKNOWN_ENTITY）
 * 2) 预警类型分布与计数校验（ALERT_TYPE_MISMATCH）
 * 3) 数字/金额/百分比/fact 占位符行级校验（NUMBER_MISMATCH，委托 AiNumberVerifier）
 */
@Component
public class AiFactVerifier {

    public static final String REASON_UNKNOWN_ENTITY = "UNKNOWN_ENTITY";
    public static final String REASON_ALERT_TYPE_MISMATCH = "ALERT_TYPE_MISMATCH";
    public static final String REASON_NUMBER_MISMATCH = "NUMBER_MISMATCH";
    public static final String BADGE_FACT_DEGRADED = "事实校验降级";
    public static final int MAX_BLOCKED_TOKENS = 10;

    /**
     * 抽取客户编号 / 集团编号 / 演练编号（如 CUST9999 / GRP001 / DEMO_GRP_HDCG）。
     */
    static final Pattern ENTITY_ID_PATTERN = Pattern.compile(
            "(?<![A-Za-z0-9_])(DEMO_GRP_[A-Z0-9]+|" + AiFactsBuilder.CUSTOMER_ID_REGEX + "|GRP\\d+)(?![A-Za-z0-9_])",
            Pattern.CASE_INSENSITIVE
    );

    /**
     * 事实包中按预警分类拆分的结构化 fact id 前缀。
     */
    public static final String WARNING_TYPE_FACT_PREFIX = "warning_type_";
    public static final String WARNING_TYPE_DIST_FACT_ID = "warning_type_dist";

    /**
     * 标准预警分类及其常见中文/英文别名（单一权威映射）。
     */
    static final Map<String, List<String>> CANONICAL_ALERT_ALIASES;
    private static final Map<String, String> CANONICAL_ALERT_LABELS;

    static {
        Map<String, List<String>> aliases = new LinkedHashMap<>();
        aliases.put("FINANCIAL", List.of("财务", "财务风险", "财务类", "FINANCIAL"));
        aliases.put("CONCENTRATION", List.of("集中度", "集中", "集中类", "CONCENTRATION"));
        aliases.put("PLEDGE", List.of("抵质押", "质押", "押品", "质押类", "PLEDGE"));
        aliases.put("OVERDUE", List.of("逾期", "逾期风险", "逾期类", "OVERDUE"));
        aliases.put("CREDIT", List.of("信用风险", "信用类", "信用预警", "CREDIT"));
        aliases.put("COMPLIANCE", List.of("合规风险", "合规类", "合规", "COMPLIANCE"));
        aliases.put("OPERATION", List.of("操作风险", "操作类", "操作预警", "OPERATION"));
        aliases.put("LOCK_CURE_EXPIRED", List.of("锁固化超时", "锁到期", "LOCK_CURE_EXPIRED"));
        CANONICAL_ALERT_ALIASES = Collections.unmodifiableMap(aliases);

        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("FINANCIAL", "财务");
        labels.put("CONCENTRATION", "集中");
        labels.put("PLEDGE", "质押");
        labels.put("OVERDUE", "逾期");
        labels.put("CREDIT", "信用");
        labels.put("COMPLIANCE", "合规");
        labels.put("OPERATION", "操作");
        labels.put("LOCK_CURE_EXPIRED", "锁到期");
        CANONICAL_ALERT_LABELS = Collections.unmodifiableMap(labels);
    }

    private static final Pattern TYPED_WARNING_COUNT = Pattern.compile(
            "([\\p{IsHan}a-zA-Z_]{1,24})(?:预警|告警)(?:数|数量)?\\s*(?:为|共|[:：])?\\s*(?=\\d|\\{\\{fact:)");
    private static final List<String> TOTAL_WARNING_PREFIXES = List.of(
            "存量", "当前", "现有", "未处理", "处理中", "未处置", "累计", "总计", "共有", "风险", "有效", "全部", "客户", "全行");

    private final AiNumberVerifier numberVerifier;

    public AiFactVerifier() {
        this(new AiNumberVerifier());
    }

    @Autowired
    public AiFactVerifier(AiNumberVerifier numberVerifier) {
        this.numberVerifier = numberVerifier != null ? numberVerifier : new AiNumberVerifier();
    }

    public FactVerificationResult verify(String text, List<AiFactDTO> facts) {
        if (text == null || text.isBlank()) {
            return new FactVerificationResult(0, null, List.of(), List.of(), List.of(), List.of());
        }

        List<AiFactDTO> safeFacts = facts != null ? facts : List.of();

        // 1) 实体编号白名单闸门
        Set<String> allowedEntities = extractEntityWhitelist(safeFacts);
        List<String> unknownEntities = verifyEntities(text, allowedEntities);

        // 2) 预警类型分布与计数闸门
        Map<String, Long> alertDist = extractAlertTypeDistribution(safeFacts);
        List<String> alertTypeMismatches = verifyAlertTypes(text, alertDist, safeFacts);

        // 3) 数字/金额/百分比/fact 引用行级闸门
        VerificationResult numResult = numberVerifier.verifyBound(text, safeFacts, alertDist);

        String primaryReason = null;
        if (!unknownEntities.isEmpty()) {
            primaryReason = REASON_UNKNOWN_ENTITY;
        } else if (!alertTypeMismatches.isEmpty()) {
            primaryReason = REASON_ALERT_TYPE_MISMATCH;
        } else if (!numResult.invalidRefs().isEmpty() || !numResult.unverifiedNumbers().isEmpty()) {
            primaryReason = REASON_NUMBER_MISMATCH;
        }

        return new FactVerificationResult(
                numResult.verifiedRefs(),
                primaryReason,
                unknownEntities,
                alertTypeMismatches,
                numResult.invalidRefs(),
                numResult.unverifiedNumbers()
        );
    }

    /** 兼容旧调用。客户端上下文不能扩充实体白名单或预警分类。 */
    public FactVerificationResult verify(String text, List<AiFactDTO> facts, Map<String, Object> ignoredContext) {
        return verify(text, facts);
    }

    /**
     * 将原始 warning_type（中/英文）归一化为标准分类码。
     */
    public static String normalizeAlertCategory(String rawType) {
        if (rawType == null || rawType.isBlank()) {
            return "OTHER";
        }
        String trimmed = rawType.trim();
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if (CANONICAL_ALERT_ALIASES.containsKey(upper)) {
            return upper;
        }
        for (Map.Entry<String, List<String>> entry : CANONICAL_ALERT_ALIASES.entrySet()) {
            for (String alias : entry.getValue()) {
                if (trimmed.equalsIgnoreCase(alias) || trimmed.contains(alias)) {
                    return entry.getKey();
                }
            }
        }
        return upper;
    }

    public static String alertCategoryLabel(String categoryCode) {
        if (categoryCode == null || categoryCode.isBlank()) {
            return "其他";
        }
        return CANONICAL_ALERT_LABELS.getOrDefault(categoryCode.trim().toUpperCase(Locale.ROOT), categoryCode.trim());
    }

    /**
     * 格式化权威预警类型分布串（如 "财务 5 / 集中 1 / 质押 1"）。
     */
    public static String formatAlertDistribution(Map<String, Long> dist) {
        if (dist == null || dist.isEmpty()) {
            return "暂无存量预警";
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Long> entry : dist.entrySet()) {
            long count = entry.getValue() != null ? entry.getValue() : 0L;
            if (count > 0) {
                parts.add(alertCategoryLabel(entry.getKey()) + " " + count);
            }
        }
        return parts.isEmpty() ? "暂无存量预警" : String.join(" / ", parts);
    }

    static Set<String> extractEntityWhitelist(List<AiFactDTO> facts) {
        Set<String> whitelist = new LinkedHashSet<>();
        if (facts != null) {
            for (AiFactDTO fact : facts) {
                if (fact == null) {
                    continue;
                }
                collectEntityIds(fact.getId(), whitelist);
                collectEntityIds(fact.getLabel(), whitelist);
                collectEntityIds(fact.getDisplayValue(), whitelist);
                collectEntityIds(fact.getSource(), whitelist);
                collectEntityIds(fact.getDrillPath(), whitelist);
            }
        }
        return whitelist;
    }

    private static void collectEntityIds(String text, Set<String> out) {
        if (text == null || text.isBlank()) {
            return;
        }
        Matcher matcher = ENTITY_ID_PATTERN.matcher(text);
        while (matcher.find()) {
            out.add(matcher.group(1).toUpperCase(Locale.ROOT));
        }
    }

    private List<String> verifyEntities(String text, Set<String> allowedEntities) {
        Set<String> unknown = new LinkedHashSet<>();
        Matcher matcher = ENTITY_ID_PATTERN.matcher(text);
        while (matcher.find()) {
            String entityId = matcher.group(1).toUpperCase(Locale.ROOT);
            if (!allowedEntities.contains(entityId)) {
                unknown.add(entityId);
            }
        }
        return new ArrayList<>(unknown);
    }

    static Map<String, Long> extractAlertTypeDistribution(List<AiFactDTO> facts) {
        Map<String, Long> dist = new LinkedHashMap<>();
        if (facts != null) {
            for (AiFactDTO fact : facts) {
                if (fact == null || fact.getId() == null) {
                    continue;
                }
                String id = fact.getId();
                if (id.startsWith(WARNING_TYPE_FACT_PREFIX) && !WARNING_TYPE_DIST_FACT_ID.equals(id)) {
                    String category = normalizeAlertCategory(id.substring(WARNING_TYPE_FACT_PREFIX.length()));
                    long count = fact.getRawValue() != null ? fact.getRawValue().longValue() : 0L;
                    dist.merge(category, count, Long::sum);
                }
            }
            // 若未拆单条，尝试从 warning_type_dist 的 displayValue 解析（如 "财务 5 / 集中 1 / 质押 1"）
            if (dist.isEmpty()) {
                for (AiFactDTO fact : facts) {
                    if (fact != null && WARNING_TYPE_DIST_FACT_ID.equals(fact.getId()) && fact.getDisplayValue() != null) {
                        parseDistributionString(fact.getDisplayValue(), dist);
                    }
                }
            }
        }
        return dist;
    }

    private static void parseDistributionString(String raw, Map<String, Long> out) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        Pattern pairPattern = Pattern.compile("([\\u4e00-\\u9fa5A-Za-z_]+)\\s*[:：]?\\s*(\\d+)");
        Matcher m = pairPattern.matcher(raw);
        while (m.find()) {
            String key = normalizeAlertCategory(m.group(1));
            try {
                long count = Long.parseLong(m.group(2));
                out.merge(key, count, Long::sum);
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private List<String> verifyAlertTypes(String text, Map<String, Long> alertDist, List<AiFactDTO> facts) {
        Set<String> mismatches = new LinkedHashSet<>();
        // 未收录的分类不能退化成泛称“预警”，借用预警总数通过核验。
        Matcher typed = TYPED_WARNING_COUNT.matcher(text);
        while (typed.find()) {
            String prefix = typed.group(1);
            if (TOTAL_WARNING_PREFIXES.stream().noneMatch(prefix::endsWith)
                    && alertDist.keySet().stream().noneMatch(code -> prefix.endsWith(alertCategoryLabel(code)))
                    && !alertDist.containsKey(normalizeAlertCategory(prefix))) {
                mismatches.add("未核实的预警分类");
            }
        }
        boolean distributionClaim = text.matches("(?s).*(?:(?:预警|告警)(?:类型|分类|分布|构成|全是|均为|全部为)|分布为).*");
        if (distributionClaim) {
            long classified = alertDist.values().stream().mapToLong(Long::longValue).sum();
            boolean incomplete = facts.stream().anyMatch(f -> "warning_count".equals(f.getId())
                    && (f.getRawValue() == null || f.getRawValue().longValue() != classified));
            if (alertDist.isEmpty() || incomplete) {
                mismatches.add("预警分类数据缺失");
            } else if (!text.contains("{{fact:" + WARNING_TYPE_DIST_FACT_ID + "}}")) {
                for (String category : alertDist.keySet()) {
                    List<String> aliases = CANONICAL_ALERT_ALIASES.getOrDefault(category, List.of(category));
                    if (!text.contains(alertCategoryLabel(category))
                            && aliases.stream().noneMatch(alias -> containsAlertAlias(text, alias))) {
                        mismatches.add("缺少预警分类 " + category);
                    }
                }
            }
        }

        for (Map.Entry<String, List<String>> entry : CANONICAL_ALERT_ALIASES.entrySet()) {
            String categoryCode = entry.getKey();
            long expectedCount = alertDist.getOrDefault(categoryCode, 0L);

            for (String alias : entry.getValue()) {
                if (!containsAlertAlias(text, alias)) {
                    continue;
                }
                if (alertDist.isEmpty()) {
                    mismatches.add(alias + "(预警分类数据缺失)");
                } else if (expectedCount <= 0) {
                    // 允许明确否定表述（如 "不含逾期" / "无逾期" / "逾期 0"）
                    if (!isExplicitlyZeroOrNegated(text, alias)) {
                        mismatches.add(alias + "(事实包无此分类/计为0)");
                    }
                } else {
                    // 若文内紧跟了明确整数计数，核对是否与事实包一致
                    Matcher counts = Pattern.compile(Pattern.quote(alias)
                            + "(?:类|预警|风险|告警)*\\s*(?:为|共|[:：])?\\s*(\\d+)", Pattern.CASE_INSENSITIVE).matcher(text);
                    while (counts.find()) {
                        if (!counts.group(1).equals(Long.toString(expectedCount))) {
                            mismatches.add(alias + ":" + counts.group(1) + "(实际" + expectedCount + ")");
                        }
                    }
                }
                break;
            }
        }

        return new ArrayList<>(mismatches);
    }

    private boolean containsAlertAlias(String text, String alias) {
        if (alias.matches("[A-Z0-9_]+")) {
            return Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(alias) + "(?![A-Za-z0-9_])",
                    Pattern.CASE_INSENSITIVE).matcher(text).find();
        }
        return text.contains(alias);
    }

    private boolean isExplicitlyZeroOrNegated(String text, String alias) {
        String escaped = Pattern.quote(alias);
        Pattern negated = Pattern.compile("(?:无|不含|未发现|未发生|不存在|没有|非)\\s*" + escaped
                + "|" + escaped + "(?:类|预警|风险)?\\s*[:：]?\\s*0\\s*(?:条|笔|项)?");
        return !containsAlertAlias(negated.matcher(text).replaceAll(""), alias);
    }

    public record FactVerificationResult(
            int verifiedRefs,
            String primaryReason,
            List<String> unknownEntities,
            List<String> alertTypeMismatches,
            List<String> invalidRefs,
            List<String> unverifiedNumbers
    ) {
        public boolean hasIssue() {
            return primaryReason != null;
        }

        public List<String> allBlockedTokens() {
            List<String> tokens = new ArrayList<>();
            for (String e : unknownEntities) {
                if (tokens.size() >= MAX_BLOCKED_TOKENS) break;
                tokens.add("entity:" + e);
            }
            for (String a : alertTypeMismatches) {
                if (tokens.size() >= MAX_BLOCKED_TOKENS) break;
                tokens.add("alertType:" + a);
            }
            for (String n : unverifiedNumbers) {
                if (tokens.size() >= MAX_BLOCKED_TOKENS) break;
                tokens.add(n);
            }
            for (String r : invalidRefs) {
                if (tokens.size() >= MAX_BLOCKED_TOKENS) break;
                tokens.add("invalidRef:" + r);
            }
            return tokens;
        }
    }
}
