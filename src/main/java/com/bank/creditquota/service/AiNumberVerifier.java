package com.bank.creditquota.service;

import com.bank.creditquota.dto.AiFactDTO;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * AI 输出数字一致性核验器（严格只读、防误伤白名单）。
 */
@Component
public class AiNumberVerifier {

    private static final Pattern FACT_REF_PATTERN = Pattern.compile("\\{\\{fact:([a-zA-Z0-9_]+)}}");
    private static final Pattern LIST_PREFIX_PATTERN = Pattern.compile("(?m)^\\s*\\d+[.)、]\\s*");
    private static final Pattern ORDINAL_PATTERN = Pattern.compile("第\\s*\\d+\\s*[条项个步笔户页层类]");
    private static final Pattern ISO_TIMESTAMP_PATTERN = Pattern.compile("\\b\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}(?::\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:\\d{2})?\\b");
    private static final Pattern DATE_PATTERN = Pattern.compile("\\b\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}\\b|\\d{4}年\\d{1,2}月\\d{1,2}日");
    private static final Pattern TIME_PATTERN = Pattern.compile("\\b\\d{1,2}:\\d{2}(?::\\d{2})?\\b");
    private static final Pattern YEAR_PATTERN = Pattern.compile("(?<!\\d)(?:19\\d{2}|20\\d{2})(?=年|\\b)");
    private static final Pattern DURATION_PATTERN = Pattern.compile("\\d+(?:\\.\\d+)?\\s*(?:个月|天|日|小时|分钟|秒|年)");
    private static final Pattern VERSION_OR_CODE_PATTERN = Pattern.compile("\\bv\\d+(?:\\.\\d+)+\\b|HTTP\\s+\\d{3}|\\b\\d{3}错误", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER_TOKEN_PATTERN = Pattern.compile("(?<![a-zA-Z0-9_])([+-]?¥?\\s*\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?|[+-]?¥?\\s*\\d+(?:\\.\\d+)?)\\s*(亿|万|%|元|户|条|笔|项)?");

    private static final Set<BigDecimal> WHITELIST_THRESHOLDS = Set.of(
            new BigDecimal("60"),
            new BigDecimal("80"),
            new BigDecimal("30"),
            new BigDecimal("0.6"),
            new BigDecimal("0.8"),
            new BigDecimal("0.3")
    );

    public VerificationResult verify(String text, List<AiFactDTO> facts) {
        if (text == null || text.isBlank()) {
            return new VerificationResult(0, List.of(), List.of());
        }

        List<AiFactDTO> safeFacts = facts != null ? facts : List.of();
        Map<String, AiFactDTO> byId = safeFacts.stream()
                .filter(f -> f.getId() != null)
                .collect(Collectors.toMap(AiFactDTO::getId, Function.identity(), (a, b) -> a));

        int verifiedRefs = 0;
        Set<String> invalidRefs = new LinkedHashSet<>();

        // 1) {{fact:id}} 占位符绑定核验
        Matcher refMatcher = FACT_REF_PATTERN.matcher(text);
        while (refMatcher.find()) {
            String factId = refMatcher.group(1);
            if (byId.containsKey(factId)) {
                verifiedRefs++;
            } else {
                invalidRefs.add(factId);
            }
        }

        // 2) 移除占位符并做白名单掩码，避免序号/阈值/日期/时间/期限误报
        String scrubbed = FACT_REF_PATTERN.matcher(text).replaceAll(" ");
        scrubbed = ISO_TIMESTAMP_PATTERN.matcher(scrubbed).replaceAll(" ");
        scrubbed = DATE_PATTERN.matcher(scrubbed).replaceAll(" ");
        scrubbed = TIME_PATTERN.matcher(scrubbed).replaceAll(" ");
        scrubbed = LIST_PREFIX_PATTERN.matcher(scrubbed).replaceAll(" ");
        scrubbed = ORDINAL_PATTERN.matcher(scrubbed).replaceAll(" ");
        scrubbed = DURATION_PATTERN.matcher(scrubbed).replaceAll(" ");
        scrubbed = YEAR_PATTERN.matcher(scrubbed).replaceAll(" ");
        scrubbed = VERSION_OR_CODE_PATTERN.matcher(scrubbed).replaceAll(" ");

        List<BigDecimal> factValues = safeFacts.stream()
                .map(AiFactDTO::getRawValue)
                .filter(v -> v != null)
                .toList();

        Set<String> unverified = new LinkedHashSet<>();
        Matcher numMatcher = NUMBER_TOKEN_PATTERN.matcher(scrubbed);
        while (numMatcher.find()) {
            String rawNumPart = numMatcher.group(1);
            String unit = numMatcher.group(2);
            String token = numMatcher.group(0).trim();

            BigDecimal parsed = parseNumeric(rawNumPart);
            if (parsed == null) {
                continue;
            }

            // 规则阈值白名单（60% / 80% / 30% 及对应小数）
            if (isWhitelistedThreshold(parsed, unit)) {
                continue;
            }

            if (matchesAnyFact(parsed, unit, factValues)) {
                verifiedRefs++;
            } else {
                unverified.add(token);
            }
        }

        return new VerificationResult(verifiedRefs, new ArrayList<>(invalidRefs), new ArrayList<>(unverified));
    }

    private BigDecimal parseNumeric(String rawNumPart) {
        if (rawNumPart == null) {
            return null;
        }
        String cleaned = rawNumPart
                .replace("¥", "")
                .replace(",", "")
                .replaceAll("\\s+", "");
        if (cleaned.isEmpty() || "+".equals(cleaned) || "-".equals(cleaned)) {
            return null;
        }
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private boolean isWhitelistedThreshold(BigDecimal value, String unit) {
        BigDecimal normalized = value.stripTrailingZeros();
        if ("%".equals(unit)) {
            return containsNumeric(WHITELIST_THRESHOLDS, normalized);
        }
        return containsNumeric(Set.of(new BigDecimal("0.6"), new BigDecimal("0.8"), new BigDecimal("0.3")), normalized);
    }

    private boolean matchesAnyFact(BigDecimal parsed, String unit, List<BigDecimal> factValues) {
        BigDecimal scaled = parsed;
        if ("万".equals(unit)) {
            scaled = parsed.multiply(new BigDecimal("10000"));
        } else if ("亿".equals(unit)) {
            scaled = parsed.multiply(new BigDecimal("100000000"));
        }

        for (BigDecimal fact : factValues) {
            if (isCloseEnough(parsed, fact) || isCloseEnough(scaled, fact)) {
                return true;
            }
            // 允许绝对值匹配（例如文案说"超支 100,000 元"，事实 headroom 为 -100,000）
            if (isCloseEnough(parsed.abs(), fact.abs()) || isCloseEnough(scaled.abs(), fact.abs())) {
                return true;
            }
            // 允许按万/亿四舍五入展示
            if ("万".equals(unit) && isCloseEnough(parsed, fact.divide(new BigDecimal("10000"), 2, RoundingMode.HALF_UP))) {
                return true;
            }
            if ("亿".equals(unit) && isCloseEnough(parsed, fact.divide(new BigDecimal("100000000"), 2, RoundingMode.HALF_UP))) {
                return true;
            }
        }
        return false;
    }

    private boolean isCloseEnough(BigDecimal candidate, BigDecimal target) {
        if (candidate.compareTo(target) == 0) {
            return true;
        }
        BigDecimal diff = candidate.subtract(target).abs();
        if (diff.compareTo(new BigDecimal("0.01")) <= 0) {
            return true;
        }
        // 若 candidate 为整数或 1 位小数，允许与 target 的四舍五入结果匹配
        if (candidate.scale() <= 0 && target.setScale(0, RoundingMode.HALF_UP).compareTo(candidate) == 0) {
            return true;
        }
        if (candidate.scale() == 1 && target.setScale(1, RoundingMode.HALF_UP).compareTo(candidate) == 0) {
            return true;
        }
        return false;
    }

    private boolean containsNumeric(Set<BigDecimal> set, BigDecimal target) {
        for (BigDecimal item : set) {
            if (item.compareTo(target) == 0) {
                return true;
            }
        }
        return false;
    }

    public record VerificationResult(
            int verifiedRefs,
            List<String> invalidRefs,
            List<String> unverifiedNumbers
    ) {
    }
}
