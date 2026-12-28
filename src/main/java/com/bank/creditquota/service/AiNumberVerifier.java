package com.bank.creditquota.service;

import com.bank.creditquota.dto.AiFactDTO;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 输出数字一致性核验器（严格只读、防误伤白名单）。
 */
@Component
public class AiNumberVerifier {

    private static final Pattern FACT_REF_PATTERN = Pattern.compile("\\{\\{fact:([a-zA-Z0-9_]+)}}");
    private static final Pattern LIST_PREFIX_PATTERN = Pattern.compile("(?m)^\\s*\\d+(?:[.)、](?!\\d))\\s*");
    private static final Pattern ORDINAL_PATTERN = Pattern.compile("第\\s*\\d+\\s*[条项个步笔户页层类]");
    private static final Pattern ISO_TIMESTAMP_PATTERN = Pattern.compile("\\b\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}(?::\\d{2}(?:\\.\\d+)?)?(?:Z|[+-]\\d{2}:\\d{2})?\\b");
    private static final Pattern DATE_PATTERN = Pattern.compile("\\b\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}\\b|\\d{4}年\\d{1,2}月\\d{1,2}日");
    private static final Pattern TIME_PATTERN = Pattern.compile("\\b\\d{1,2}:\\d{2}(?::\\d{2})?\\b");
    private static final Pattern DURATION_PATTERN = Pattern.compile("\\d+(?:\\.\\d+)?\\s*(?:个月|天|日|小时|分钟|秒|年)");
    private static final Pattern VERSION_OR_CODE_PATTERN = Pattern.compile("\\bv\\d+(?:\\.\\d+)+\\b|HTTP\\s+\\d{3}|\\b\\d{3}错误", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER_TOKEN_PATTERN = Pattern.compile("(?<![a-zA-Z0-9_])([+-]?[¥￥]?\\s*\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?|[+-]?[¥￥]?\\s*\\d+(?:\\.\\d+)?)\\s*(亿元?|万元?|%|％|元|户|条|笔|项|家|人|个)?");

    /** 独立报表校验兼容有字段依据的万元、亿元及百分比舍入。模型输出一律走严格模式。 */
    public VerificationResult verify(String text, List<AiFactDTO> facts) {
        return verify(text, facts, AiFactVerifier.extractAlertTypeDistribution(facts), true);
    }

    VerificationResult verifyBound(String text, List<AiFactDTO> facts, Map<String, Long> distribution) {
        return verify(text, facts, distribution, false);
    }

    private VerificationResult verify(String text, List<AiFactDTO> facts, Map<String, Long> distribution,
                                      boolean allowRoundedDisplay) {
        if (text == null || text.isBlank()) {
            return new VerificationResult(0, List.of(), List.of());
        }
        AiFactBindings bindings = new AiFactBindings(facts != null ? facts : List.of(), distribution);
        int verifiedRefs = 0;
        Set<String> invalidRefs = new LinkedHashSet<>();

        // 1) {{fact:id}} 占位符绑定核验
        Matcher refMatcher = FACT_REF_PATTERN.matcher(text);
        while (refMatcher.find()) {
            String factId = refMatcher.group(1);
            if (bindings.matchesRef(text, refMatcher.start(), refMatcher.end(), factId)) {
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
        scrubbed = AiFactVerifier.ENTITY_ID_PATTERN.matcher(scrubbed).replaceAll(" ");
        scrubbed = VERSION_OR_CODE_PATTERN.matcher(scrubbed).replaceAll(" ");

        Set<String> unverified = new LinkedHashSet<>();
        Matcher numMatcher = NUMBER_TOKEN_PATTERN.matcher(scrubbed);
        while (numMatcher.find()) {
            String rawNumPart = numMatcher.group(1);
            String unit = numMatcher.group(2);
            String token = numMatcher.group(0).trim();

            BigDecimal parsed = parseNumeric(rawNumPart);
            if (parsed != null && bindings.isRuleThreshold(scrubbed, numMatcher.start(), numMatcher.end(), parsed, unit)) {
                continue;
            }
            if (parsed != null && bindings.matchesNumber(scrubbed, numMatcher.start(), parsed, rawNumPart, unit,
                    allowRoundedDisplay)) {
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
                .replace("¥", "").replace("￥", "")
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

    public record VerificationResult(
            int verifiedRefs,
            List<String> invalidRefs,
            List<String> unverifiedNumbers
    ) {
    }
}
