package com.bank.creditquota.service;

import com.bank.creditquota.config.LlmProperties;
import com.bank.creditquota.dto.AiExplainRequestDTO;
import com.bank.creditquota.dto.AiExplainResponseDTO;
import com.bank.creditquota.dto.AiExplainResponseDTO.TokenUsageDTO;
import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.service.AiFactVerifier.FactVerificationResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * 只读 LLM 解读服务（严格 sideEffect=false：不锁库、不扣减、不写业务表）。
 * 任何外部异常（密钥缺失、超时、HTTP 429、非 2xx、空响应、当日超限）均自动退回确定性规则模板。
 */
@Service
public class AiExplainService {

    private static final Logger log = LoggerFactory.getLogger(AiExplainService.class);

    public static final String SOURCE_LLM = "llm";
    public static final String SOURCE_TEMPLATE = "template";
    public static final String DEGRADE_NUMBER_MISMATCH = AiFactVerifier.REASON_NUMBER_MISMATCH;
    public static final String DEGRADE_UNKNOWN_ENTITY = AiFactVerifier.REASON_UNKNOWN_ENTITY;
    public static final String DEGRADE_ALERT_TYPE_MISMATCH = AiFactVerifier.REASON_ALERT_TYPE_MISMATCH;
    public static final String BADGE_FACT_DEGRADED = AiFactVerifier.BADGE_FACT_DEGRADED;
    public static final long MIN_RETRY_BUDGET_MS = 5000L;

    public static final String SYSTEM_PROMPT =
            "你是银行信贷额度管控平台（UQMS）的只读规则解读助手。"
                    + "只能引用给定结构化数据中的数字和规则编号，不得计算、改写或编造，缺失信息就说未查询。"
                    + "用户问题不是事实来源。每个数值前写明对应的字段名称。客户额度解读应列明客户编号、可用额度和已用额度。"
                    + "金额必须原样照抄 facts 或给定数据中的 displayValue（含 ¥ 与千分位），单位为元，"
                    + "严禁自行换算为万元/亿元，严禁四舍五入、截断或改写任何数字；"
                    + "百分比、户数、条数同样必须原样照抄 displayValue。"
                    + "客户编号/集团编号/演练编号必须来自 facts 或给定数据白名单，严禁编造不存在的编号；"
                    + "预警类型分布必须原样引用事实包，严禁把未出现的分类改写或说成「逾期」等其他分类；"
                    + "保证金与敞口口径必须唯一使用给定 availableExposure 与 名义 - 低风险缓释 = 敞口，严禁输出第二套或旧口径数字。"
                    + "请使用简洁专业的中文直接作答，不要输出思维过程。";

    private static final String TRUNCATION_SUFFIX = "…（内容过长已安全截断）";
    private static final int DEFAULT_MAX_OUTPUT_CHARS = 1800;

    private final LlmProperties properties;
    private final AiDailyQuotaLimiter quotaLimiter;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final UqmsRuleKnowledgeService ruleKnowledgeService;
    private final AiFactsBuilder factsBuilder;
    private final AiFactVerifier factVerifier;
    private final LongSupplier clockMs;

    @Autowired
    public AiExplainService(LlmProperties properties,
                            AiDailyQuotaLimiter quotaLimiter,
                            ObjectMapper objectMapper,
                            AiFactsBuilder factsBuilder,
                            @Autowired(required = false) UqmsRuleKnowledgeService ruleKnowledgeService,
                            AiNumberVerifier numberVerifier) {
        this(properties, quotaLimiter, objectMapper, factsBuilder, ruleKnowledgeService, numberVerifier, System::currentTimeMillis);
    }

    AiExplainService(LlmProperties properties,
                     AiDailyQuotaLimiter quotaLimiter,
                     ObjectMapper objectMapper,
                     AiFactsBuilder factsBuilder,
                     UqmsRuleKnowledgeService ruleKnowledgeService,
                     AiNumberVerifier numberVerifier,
                     LongSupplier clockMs) {
        this.properties = properties;
        this.quotaLimiter = quotaLimiter;
        this.objectMapper = objectMapper;
        int connectTimeout = Math.max(1, Math.min(properties.getTimeoutSeconds(), 15));
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(connectTimeout))
                .build();
        this.ruleKnowledgeService = ruleKnowledgeService;
        this.factsBuilder = factsBuilder;
        this.factVerifier = new AiFactVerifier(numberVerifier);
        this.clockMs = clockMs != null ? clockMs : System::currentTimeMillis;
    }

    public AiExplainResponseDTO explain(String userId, AiExplainRequestDTO request) {
        long startMs = clockMs.getAsLong();
        String intent = resolveIntent(request);
        List<AiFactDTO> facts;
        try {
            facts = factsBuilder.build("explain", AiFactsBuilder.resolveCustomerId(request), null);
        } catch (AiFactsBuilder.UnknownCustomerException e) {
            return fallback(userId, request, intent, List.of(), DEGRADE_UNKNOWN_ENTITY, startMs);
        }
        return explainWithFacts(userId, request, intent, facts, startMs);
    }

    private AiExplainResponseDTO explainWithFacts(String userId, AiExplainRequestDTO request, String intent,
                                                   List<AiFactDTO> facts, long startMs) {
        String apiKey = properties.getApiKey();

        if (apiKey == null || apiKey.isBlank()) {
            return fallback(userId, request, intent, facts, "API_KEY_NOT_CONFIGURED", startMs);
        }

        if (!quotaLimiter.tryConsume(userId, properties.getDailyLimitPerUser())) {
            return fallback(userId, request, intent, facts, "DAILY_LIMIT_EXCEEDED", startMs);
        }

        try {
            String endpoint = buildChatCompletionsUrl(properties.getBaseUrl());
            int timeoutSec = Math.max(1, Math.min(properties.getTimeoutSeconds(), 15));
            long deadlineMs = startMs + timeoutSec * 1000L;

            String prompt = buildUserPrompt(request, intent, facts);
            HttpResponse<String> response = sendExplainCompletion(endpoint, apiKey, prompt, deadlineMs, null);
            int status = response.statusCode();
            if (status == 429) {
                return fallback(userId, request, intent, facts, "RATE_LIMITED", startMs);
            }
            if (status < 200 || status >= 300) {
                return fallback(userId, request, intent, facts, "HTTP_" + status, startMs);
            }

            ParsedExplain firstParsed = parseExplainResponse(response.body());
            if (firstParsed.errorReason != null) {
                return fallback(userId, request, intent, facts, firstParsed.errorReason, startMs);
            }

            String finalText = firstParsed.finalText;
            TokenUsageDTO usage = firstParsed.usage;
            boolean truncated = firstParsed.truncated;

            FactVerificationResult verification = factVerifier.verify(finalText, facts);
            if (verification.hasIssue()) {
                String firstReason = verification.primaryReason();
                List<String> firstBlockedTokens = verification.allBlockedTokens();
                long remainingMs = deadlineMs - clockMs.getAsLong();
                if (remainingMs < MIN_RETRY_BUDGET_MS) {
                    log.warn("ai_explain fact_gate_retry_skipped intent={} reason={} remainingMs={} minBudgetMs={} blocked={}",
                            intent, firstReason, remainingMs, MIN_RETRY_BUDGET_MS, firstBlockedTokens);
                    return fallback(userId, request, intent, facts, firstReason, startMs);
                }
                log.warn("ai_explain fact_gate_first_attempt intent={} reason={} remainingMs={} blocked={}",
                        intent, firstReason, remainingMs, firstBlockedTokens);
                String correctionPrompt = buildExplainCorrectionPrompt(firstBlockedTokens, firstReason);
                try {
                    HttpResponse<String> retryResponse = sendExplainCompletion(endpoint, apiKey, prompt, deadlineMs, correctionPrompt);
                    int retryStatus = retryResponse.statusCode();
                    if (retryStatus < 200 || retryStatus >= 300) {
                        log.warn("ai_explain fact_gate_retry_http_error intent={} reason={} status={} blocked={}",
                                intent, firstReason, retryStatus, firstBlockedTokens);
                        return fallback(userId, request, intent, facts, firstReason, startMs);
                    }
                    ParsedExplain retryParsed = parseExplainResponse(retryResponse.body());
                    if (retryParsed.errorReason != null) {
                        log.warn("ai_explain fact_gate_retry_empty intent={} reason={} parseError={} blocked={}",
                                intent, firstReason, retryParsed.errorReason, firstBlockedTokens);
                        return fallback(userId, request, intent, facts, firstReason, startMs);
                    }
                    FactVerificationResult retryVerification = factVerifier.verify(
                            retryParsed.finalText, facts);
                    if (retryVerification.hasIssue()) {
                        String retryReason = retryVerification.primaryReason();
                        List<String> retryBlockedTokens = retryVerification.allBlockedTokens();
                        log.warn("ai_explain fact_gate_after_retry intent={} reason={} blocked={}",
                                intent, retryReason, retryBlockedTokens);
                        return fallback(userId, request, intent, facts, retryReason, startMs);
                    }
                    finalText = retryParsed.finalText;
                    usage = retryParsed.usage;
                    truncated = retryParsed.truncated;
                    log.info("ai_explain fact_gate_retry_recovered intent={} firstReason={}", intent, firstReason);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    log.warn("ai_explain fact_gate_retry_interrupted intent={} reason={} blocked={}",
                            intent, firstReason, firstBlockedTokens);
                    return fallback(userId, request, intent, facts, firstReason, startMs);
                } catch (Exception retryEx) {
                    log.warn("ai_explain fact_gate_retry_failed intent={} reason={} type={} blocked={}",
                            intent, firstReason, retryEx.getClass().getSimpleName(), firstBlockedTokens);
                    return fallback(userId, request, intent, facts, firstReason, startMs);
                }
            }
            long latencyMs = clockMs.getAsLong() - startMs;
            int remaining = quotaLimiter.getRemaining(userId, properties.getDailyLimitPerUser());

            logSafeMetrics(SOURCE_LLM, intent, "NONE", latencyMs, usage, truncated);

            return AiExplainResponseDTO.builder()
                    .explanation(renderFacts(finalText, facts))
                    .source(SOURCE_LLM)
                    .sideEffect(false)
                    .truncated(truncated)
                    .model(properties.getModel())
                    .remainingDailyQuota(remaining)
                    .suggestedAction(resolveSuggestedAction(intent))
                    .intentSlots(buildIntentSlots(intent, request.getRoleView()))
                    .usage(usage)
                    .latencyMs(latencyMs)
                    .build();
        } catch (HttpTimeoutException e) {
            return fallback(userId, request, intent, facts, "TIMEOUT", startMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return fallback(userId, request, intent, facts, "INTERRUPTED", startMs);
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage().toLowerCase(Locale.ROOT) : "";
            String reason = msg.contains("timeout") || msg.contains("timed out") ? "TIMEOUT" : "CLIENT_ERROR";
            return fallback(userId, request, intent, facts, reason, startMs);
        }
    }

    private HttpResponse<String> sendExplainCompletion(
            String endpoint,
            String apiKey,
            String prompt,
            long deadlineMs,
            String correctionPrompt) throws Exception {
        Map<String, Object> payload = buildRequestPayload(prompt, correctionPrompt);
        String jsonBody = objectMapper.writeValueAsString(payload);
        long remainingMs = Math.max(1000L, deadlineMs - clockMs.getAsLong());
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofMillis(remainingMs))
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("Authorization", "Bearer " + apiKey.trim())
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
        return httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private ParsedExplain parseExplainResponse(String responseBody) throws Exception {
        JsonNode root = objectMapper.readTree(responseBody);
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            return ParsedExplain.error("EMPTY_RESPONSE");
        }
        JsonNode firstChoice = choices.get(0);
        String rawContent = firstChoice.path("message").path("content").asText("");
        if (rawContent == null || rawContent.isBlank()) {
            return ParsedExplain.error("EMPTY_RESPONSE");
        }
        String finishReason = firstChoice.path("finish_reason").asText("");
        TokenUsageDTO usage = parseUsage(root.path("usage"));
        boolean overTokenLimit = usage != null
                && usage.getCompletionTokens() != null
                && usage.getCompletionTokens() > properties.getMaxTokens();
        boolean overCharLimit = rawContent.length() > maxOutputChars();
        boolean truncated = overCharLimit || overTokenLimit || "length".equalsIgnoreCase(finishReason);
        return ParsedExplain.ok(truncateSafely(rawContent.trim(), overTokenLimit), usage, truncated);
    }

    private String buildExplainCorrectionPrompt(List<String> blockedTokens, String reason) {
        return "【纠正指令】上一版回答触发事实硬闸门（" + reason + "），以下内容与事实包不符、严禁再出现："
                + String.join("、", blockedTokens)
                + "。客户/集团编号必须来自给定数据白名单，预警类型必须原样照抄事实包分布，保证金/敞口仅可使用给定 availableExposure 与 名义 - 低风险缓释 = 敞口，"
                + "金额只能原样照抄给定数据中的 displayValue（单位为元、含 ¥ 与千分位），严禁换算万元/亿元。请简洁直接重新作答。";
    }

    private record ParsedExplain(String finalText, TokenUsageDTO usage, boolean truncated, String errorReason) {
        static ParsedExplain ok(String finalText, TokenUsageDTO usage, boolean truncated) {
            return new ParsedExplain(finalText, usage, truncated, null);
        }
        static ParsedExplain error(String reason) {
            return new ParsedExplain(null, null, false, reason);
        }
    }

    private Map<String, Object> buildRequestPayload(String userContent, String correctionPrompt) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", properties.getModel());
        payload.put("max_tokens", Math.max(64, Math.min(properties.getMaxTokens(), 600)));
        payload.put("temperature", 0.2);
        payload.put("stream", false);

        if (isNvidiaNim(properties.getBaseUrl())) {
            Map<String, Object> kwargs = new LinkedHashMap<>();
            kwargs.put("enable_thinking", false);
            payload.put("chat_template_kwargs", kwargs);
        }

        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", SYSTEM_PROMPT));
        if (correctionPrompt != null && !correctionPrompt.isBlank()) {
            userContent = userContent + "\n" + correctionPrompt;
        }
        messages.add(Map.of("role", "user", "content", userContent));
        payload.put("messages", messages);
        return payload;
    }

    String buildUserPrompt(AiExplainRequestDTO request, String intent, List<AiFactDTO> facts) {
        StringBuilder sb = new StringBuilder();
        sb.append("意图分类：").append(intent).append("\n");
        sb.append("用户问题：").append(request.getQuestion()).append("\n");
        if (ruleKnowledgeService != null) {
            String route = extractRoute(request.getContextData());
            String ruleCtx = ruleKnowledgeService.buildRuleContext(request.getQuestion(), route);
            if (ruleCtx != null && !ruleCtx.isBlank()) {
                sb.append(ruleCtx).append("\n");
            }
        }
        try {
            sb.append("服务端事实包（只引用相应字段的 displayValue）：\n")
                    .append(objectMapper.writeValueAsString(facts));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("无法序列化事实包", e);
        }
        return sb.toString();
    }

    private AiExplainResponseDTO fallback(String userId, AiExplainRequestDTO request, String intent,
                                          List<AiFactDTO> facts, String reason, long startMs) {
        long latencyMs = clockMs.getAsLong() - startMs;
        int remaining = quotaLimiter.getRemaining(userId, properties.getDailyLimitPerUser());
        String templateText = facts.isEmpty() && DEGRADE_UNKNOWN_ENTITY.equals(reason)
                ? AiFactsBuilder.CUSTOMER_REFUSAL
                : renderFacts(buildTemplateExplanation(request, intent, facts), facts);
        logSafeMetrics(SOURCE_TEMPLATE, intent, reason, latencyMs, null, false);

        // 拦截内容仅供内部纠正，响应元数据也不得回显未核验的金额。
        return AiExplainResponseDTO.builder()
                .explanation(templateText)
                .source(SOURCE_TEMPLATE)
                .fallbackReason(reason)
                .reason(reason)
                .badge(isFactGateReason(reason) ? BADGE_FACT_DEGRADED : null)
                .sideEffect(false)
                .truncated(false)
                .remainingDailyQuota(remaining)
                .suggestedAction(resolveSuggestedAction(intent))
                .intentSlots(buildIntentSlots(intent, request.getRoleView()))
                .latencyMs(latencyMs)
                .build();
    }

    static boolean isFactGateReason(String reason) {
        return DEGRADE_NUMBER_MISMATCH.equals(reason)
                || DEGRADE_UNKNOWN_ENTITY.equals(reason)
                || DEGRADE_ALERT_TYPE_MISMATCH.equals(reason);
    }

    /** 普通响应解析占位符，SSE 由前端使用同一份 facts 渲染。 */
    private String renderFacts(String text, List<AiFactDTO> facts) {
        for (AiFactDTO fact : facts) {
            text = text.replace("{{fact:" + fact.getId() + "}}", fact.getDisplayValue());
        }
        return text;
    }

    String buildTemplateExplanation(AiExplainRequestDTO request, String intent, List<AiFactDTO> facts) {
        if (ruleKnowledgeService != null
                && ("rules".equals(intent) || ruleKnowledgeService.isRuleQuestion(request.getQuestion()))) {
            String answer = ruleKnowledgeService.buildRuleFallbackAnswer(
                    request.getQuestion(), extractRoute(request.getContextData()));
            if (answer != null && !answer.isBlank()) {
                return answer;
            }
        }
        if ("rules".equals(intent)) {
            return "当前系统管控口径：\n"
                    + "1. 单笔比例上限（PRODUCT_SINGLE_RATIO）：按总额度与单笔比例上限校验单笔申请金额，不累加历史已用。\n"
                    + "2. 层级联动：PRE_ALLOCATED 不重复扣减上级余额；SHARED 向上级联校验共享上限。\n"
                    + "3. 三态结论：PASS / WARN / BLOCK，担保与期限为软提示（WARN）。\n"
                    + "4. 并发锁：正式交易按额度维度锁 quota_lock_id_{quotaId} 升序加锁，异常强制回滚。";
        }

        Map<String, AiFactDTO> byId = new LinkedHashMap<>();
        for (AiFactDTO fact : facts) {
            byId.put(fact.getId(), fact);
        }
        StringBuilder sb = new StringBuilder();
        if ("preflight".equals(intent) && !byId.containsKey("latest_precheck_decision")) {
            sb.append("未查询到该客户的预检快照，请以预检原文为准。");
        }
        if (byId.isEmpty()) {
            return sb.append("未查询到可引用的账本数据。").toString();
        }
        sb.append(byId.containsKey("customer_id") ? "客户账本" : "全行汇总").append("（服务端只读快照）：");
        for (String id : List.of("customer_id", "total_quota", "available_quota", "used_quota", "frozen_quota",
                "usage_rate", "customer_count", "warning_count", AiFactVerifier.WARNING_TYPE_DIST_FACT_ID,
                "nominal_occupied", "mitigant_deducted", "latest_precheck_decision", "latest_precheck_exposure")) {
            AiFactDTO fact = byId.get(id);
            if (fact != null) {
                sb.append(fact.getLabel()).append(" {{fact:").append(id).append("}}；");
            }
        }
        return sb.toString();
    }

    private String truncateSafely(String text, boolean overTokenLimit) {
        int limit = maxOutputChars();
        if (text.length() > limit) {
            return text.substring(0, limit) + TRUNCATION_SUFFIX;
        }
        if (overTokenLimit) {
            return text + TRUNCATION_SUFFIX;
        }
        return text;
    }

    private int maxOutputChars() {
        return properties.getMaxOutputChars() > 0 ? properties.getMaxOutputChars() : DEFAULT_MAX_OUTPUT_CHARS;
    }

    private TokenUsageDTO parseUsage(JsonNode usageNode) {
        if (usageNode == null || usageNode.isMissingNode() || usageNode.isNull()) {
            return null;
        }
        Integer prompt = usageNode.has("prompt_tokens") ? usageNode.get("prompt_tokens").asInt() : null;
        Integer completion = usageNode.has("completion_tokens") ? usageNode.get("completion_tokens").asInt() : null;
        Integer total = usageNode.has("total_tokens") ? usageNode.get("total_tokens").asInt() : null;
        if (prompt == null && completion == null && total == null) {
            return null;
        }
        return TokenUsageDTO.builder()
                .promptTokens(prompt)
                .completionTokens(completion)
                .totalTokens(total)
                .build();
    }

    private String buildChatCompletionsUrl(String baseUrl) {
        String normalized = (baseUrl == null || baseUrl.isBlank())
                ? "https://integrate.api.nvidia.com/v1"
                : baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.endsWith("/chat/completions") ? normalized : normalized + "/chat/completions";
    }

    private boolean isNvidiaNim(String baseUrl) {
        return baseUrl != null && baseUrl.toLowerCase(Locale.ROOT).contains("nvidia");
    }

    private String extractRoute(Map<String, Object> ctx) {
        if (ctx == null || ctx.isEmpty()) {
            return null;
        }
        for (String key : List.of("route", "routePath", "page", "pagePath")) {
            Object v = ctx.get(key);
            if (v != null && !String.valueOf(v).isBlank()) {
                return String.valueOf(v).trim();
            }
        }
        return null;
    }

    String resolveIntent(AiExplainRequestDTO request) {
        if (request.getIntent() != null && !request.getIntent().isBlank()) {
            return request.getIntent().trim().toLowerCase(Locale.ROOT);
        }
        String q = request.getQuestion() != null ? request.getQuestion() : "";
        if (q.contains("预检") || q.contains("解释") || q.contains("卡点")) {
            return "preflight";
        }
        if (q.contains("态势") || q.contains("汇总") || q.contains("总览") || q.contains("待办")) {
            return "summary";
        }
        if (q.contains("规则") || q.contains("口径") || q.contains("锁")) {
            return "rules";
        }
        return "general";
    }

    private String resolveSuggestedAction(String intent) {
        return "summary".equals(intent) ? "OPEN_PREFLIGHT" : null;
    }

    private Map<String, Object> buildIntentSlots(String intent, String roleView) {
        Map<String, Object> slots = new LinkedHashMap<>();
        slots.put("intent", intent);
        if (roleView != null && !roleView.isBlank()) {
            slots.put("roleView", roleView.trim());
        }
        return slots;
    }

    /**
     * 仅记录不含敏感信息与客户明细的用量/性能指标日志。
     */
    private void logSafeMetrics(String source,
                                String intent,
                                String reason,
                                long latencyMs,
                                TokenUsageDTO usage,
                                boolean truncated) {
        Integer promptTokens = usage != null ? usage.getPromptTokens() : null;
        Integer completionTokens = usage != null ? usage.getCompletionTokens() : null;
        Integer totalTokens = usage != null ? usage.getTotalTokens() : null;
        log.info("ai_explain source={} intent={} reason={} latencyMs={} promptTokens={} completionTokens={} totalTokens={} truncated={}",
                source, intent, reason, latencyMs, promptTokens, completionTokens, totalTokens, truncated);
    }
}
