package com.bank.creditquota.service;

import com.bank.creditquota.config.LlmProperties;
import com.bank.creditquota.dto.AiExplainRequestDTO;
import com.bank.creditquota.dto.AiExplainResponseDTO;
import com.bank.creditquota.dto.AiExplainResponseDTO.TokenUsageDTO;
import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.service.AiNumberVerifier.VerificationResult;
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

/**
 * 只读 LLM 解读服务（严格 sideEffect=false：不锁库、不扣减、不写业务表）。
 * 任何外部异常（密钥缺失、超时、HTTP 429、非 2xx、空响应、当日超限）均自动退回确定性规则模板。
 */
@Service
public class AiExplainService {

    private static final Logger log = LoggerFactory.getLogger(AiExplainService.class);

    public static final String SOURCE_LLM = "llm";
    public static final String SOURCE_TEMPLATE = "template";
    public static final String DEGRADE_NUMBER_MISMATCH = "NUMBER_MISMATCH";

    public static final String SYSTEM_PROMPT =
            "你是银行信贷额度管控平台（UQMS）的只读规则解读助手。"
                    + "只能引用给定结构化数据中的数字和规则编号，不得计算、改写或编造，缺失信息就说未查询。"
                    + "金额必须原样照抄 facts 或给定数据中的 displayValue（含 ¥ 与千分位），单位为元，"
                    + "严禁自行换算为万元/亿元，严禁四舍五入、截断或改写任何数字；"
                    + "百分比、户数、条数同样必须原样照抄 displayValue。"
                    + "请使用简洁专业的中文直接作答，不要输出思维过程。";

    private static final String TRUNCATION_SUFFIX = "…（内容过长已安全截断）";
    private static final int DEFAULT_MAX_OUTPUT_CHARS = 1800;

    private final LlmProperties properties;
    private final AiDailyQuotaLimiter quotaLimiter;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final UqmsRuleKnowledgeService ruleKnowledgeService;
    private final AiNumberVerifier numberVerifier;

    public AiExplainService(LlmProperties properties,
                            AiDailyQuotaLimiter quotaLimiter,
                            ObjectMapper objectMapper) {
        this(properties, quotaLimiter, objectMapper, null, new AiNumberVerifier());
    }

    public AiExplainService(LlmProperties properties,
                            AiDailyQuotaLimiter quotaLimiter,
                            ObjectMapper objectMapper,
                            AiNumberVerifier numberVerifier) {
        this(properties, quotaLimiter, objectMapper, null, numberVerifier);
    }

    @Autowired
    public AiExplainService(LlmProperties properties,
                            AiDailyQuotaLimiter quotaLimiter,
                            ObjectMapper objectMapper,
                            @Autowired(required = false) UqmsRuleKnowledgeService ruleKnowledgeService,
                            AiNumberVerifier numberVerifier) {
        this.properties = properties;
        this.quotaLimiter = quotaLimiter;
        this.objectMapper = objectMapper;
        int connectTimeout = Math.max(1, Math.min(properties.getTimeoutSeconds(), 15));
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(connectTimeout))
                .build();
        this.ruleKnowledgeService = ruleKnowledgeService;
        this.numberVerifier = numberVerifier != null ? numberVerifier : new AiNumberVerifier();
    }

    public AiExplainResponseDTO explain(String userId, AiExplainRequestDTO request) {
        long startMs = System.currentTimeMillis();
        String intent = resolveIntent(request);
        String apiKey = properties.getApiKey();

        if (apiKey == null || apiKey.isBlank()) {
            return fallback(userId, request, intent, "API_KEY_NOT_CONFIGURED", startMs);
        }

        if (!quotaLimiter.tryConsume(userId, properties.getDailyLimitPerUser())) {
            return fallback(userId, request, intent, "DAILY_LIMIT_EXCEEDED", startMs);
        }

        try {
            String endpoint = buildChatCompletionsUrl(properties.getBaseUrl());
            Map<String, Object> payload = buildRequestPayload(request, intent);
            String jsonBody = objectMapper.writeValueAsString(payload);

            int timeoutSec = Math.max(1, properties.getTimeoutSeconds());
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(timeoutSec))
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            if (status == 429) {
                return fallback(userId, request, intent, "RATE_LIMITED", startMs);
            }
            if (status < 200 || status >= 300) {
                return fallback(userId, request, intent, "HTTP_" + status, startMs);
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                return fallback(userId, request, intent, "EMPTY_RESPONSE", startMs);
            }

            JsonNode firstChoice = choices.get(0);
            String rawContent = firstChoice.path("message").path("content").asText("");
            if (rawContent == null || rawContent.isBlank()) {
                return fallback(userId, request, intent, "EMPTY_RESPONSE", startMs);
            }

            String finishReason = firstChoice.path("finish_reason").asText("");
            TokenUsageDTO usage = parseUsage(root.path("usage"));
            boolean overTokenLimit = usage != null
                    && usage.getCompletionTokens() != null
                    && usage.getCompletionTokens() > properties.getMaxTokens();
            boolean overCharLimit = rawContent.length() > maxOutputChars();
            boolean truncated = overCharLimit || overTokenLimit || "length".equalsIgnoreCase(finishReason);

            String finalText = truncateSafely(rawContent.trim(), overTokenLimit);
            List<AiFactDTO> verificationFacts = AiDraftReviewService.extractNumericFacts(request.getContextData(), "ctx");
            VerificationResult verification = numberVerifier.verify(finalText, verificationFacts);
            if (!verification.unverifiedNumbers().isEmpty() || !verification.invalidRefs().isEmpty()) {
                log.warn("ai_explain number_mismatch intent={} unverifiedTokens={} invalidRefs={}",
                        intent, verification.unverifiedNumbers(), verification.invalidRefs());
                return fallback(userId, request, intent, DEGRADE_NUMBER_MISMATCH, startMs);
            }
            long latencyMs = System.currentTimeMillis() - startMs;
            int remaining = quotaLimiter.getRemaining(userId, properties.getDailyLimitPerUser());

            logSafeMetrics(SOURCE_LLM, intent, "NONE", latencyMs, usage, truncated);

            return AiExplainResponseDTO.builder()
                    .explanation(finalText)
                    .source(SOURCE_LLM)
                    .sideEffect(false)
                    .truncated(truncated)
                    .model(properties.getModel())
                    .remainingDailyQuota(remaining)
                    .suggestedAction(resolveSuggestedAction(intent, request.getContextData()))
                    .intentSlots(buildIntentSlots(intent, request.getRoleView()))
                    .usage(usage)
                    .latencyMs(latencyMs)
                    .build();
        } catch (HttpTimeoutException e) {
            return fallback(userId, request, intent, "TIMEOUT", startMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return fallback(userId, request, intent, "INTERRUPTED", startMs);
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage().toLowerCase(Locale.ROOT) : "";
            String reason = msg.contains("timeout") || msg.contains("timed out") ? "TIMEOUT" : "CLIENT_ERROR";
            return fallback(userId, request, intent, reason, startMs);
        }
    }

    private Map<String, Object> buildRequestPayload(AiExplainRequestDTO request, String intent) {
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
        messages.add(Map.of("role", "user", "content", buildUserPrompt(request, intent)));
        payload.put("messages", messages);
        return payload;
    }

    private String buildUserPrompt(AiExplainRequestDTO request, String intent) {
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
        if (request.getContextData() != null && !request.getContextData().isEmpty()) {
            try {
                String contextJson = objectMapper.writeValueAsString(request.getContextData());
                if (contextJson.length() > 4000) {
                    contextJson = contextJson.substring(0, 4000);
                }
                sb.append("给定结构化数据（仅可引用其中字段与数值；金额原样照抄 displayValue，单位为元，严禁换算万元/亿元）：\n").append(contextJson);
            } catch (Exception e) {
                sb.append("给定结构化数据：未查询");
            }
        } else {
            sb.append("给定结构化数据：未查询");
        }
        return sb.toString();
    }

    private AiExplainResponseDTO fallback(String userId,
                                          AiExplainRequestDTO request,
                                          String intent,
                                          String reason,
                                          long startMs) {
        long latencyMs = System.currentTimeMillis() - startMs;
        int remaining = quotaLimiter.getRemaining(userId, properties.getDailyLimitPerUser());
        String templateText = buildTemplateExplanation(request, intent);

        logSafeMetrics(SOURCE_TEMPLATE, intent, reason, latencyMs, null, false);

        return AiExplainResponseDTO.builder()
                .explanation(templateText)
                .source(SOURCE_TEMPLATE)
                .fallbackReason(reason)
                .sideEffect(false)
                .truncated(false)
                .remainingDailyQuota(remaining)
                .suggestedAction(resolveSuggestedAction(intent, request.getContextData()))
                .intentSlots(buildIntentSlots(intent, request.getRoleView()))
                .latencyMs(latencyMs)
                .build();
    }

    String buildTemplateExplanation(AiExplainRequestDTO request, String intent) {
        Map<String, Object> ctx = request.getContextData();
        if ((ctx == null || ctx.isEmpty()) && ruleKnowledgeService != null
                && ("rules".equals(intent) || ruleKnowledgeService.isRuleQuestion(request.getQuestion()))) {
            String ruleAnswer = ruleKnowledgeService.buildRuleFallbackAnswer(request.getQuestion(), extractRoute(ctx));
            if (ruleAnswer != null && !ruleAnswer.isBlank()) {
                return ruleAnswer;
            }
        }
        if ("preflight".equals(intent)) {
            if (ctx == null || ctx.isEmpty()) {
                return "未查询到最近一次预检结果。请先前往「业务前预检试算」执行一次只读试算（sideEffect=false），再基于返回的规则编号和金额进行解读。";
            }
            String verdict = String.valueOf(ctx.getOrDefault("verdict", "未查询"));
            Object passCount = ctx.getOrDefault("passCount", "未查询");
            Object warnCount = ctx.getOrDefault("warnCount", "未查询");
            Object blockCount = ctx.getOrDefault("blockCount", "未查询");
            Object maxPassing = ctx.getOrDefault("maxPassingAmount", "未查询");
            Object allocationMode = ctx.getOrDefault("allocationMode", "未查询");

            StringBuilder sb = new StringBuilder();
            sb.append("基于给定预检数据（sideEffect=false），结论为 ").append(verdict)
                    .append("：通过 ").append(passCount)
                    .append(" 项、提示 ").append(warnCount)
                    .append(" 项、阻断 ").append(blockCount)
                    .append(" 项，管控模式为 ").append(allocationMode)
                    .append("，最大可通过金额为 ").append(maxPassing).append("。");

            Object rulesObj = ctx.get("rules");
            if (rulesObj instanceof List<?> rules && !rules.isEmpty()) {
                List<String> blockCodes = new ArrayList<>();
                List<String> warnCodes = new ArrayList<>();
                for (Object item : rules) {
                    if (item instanceof Map<?, ?> rule) {
                        String status = String.valueOf(rule.get("status"));
                        String code = rule.get("ruleCode") != null
                                ? String.valueOf(rule.get("ruleCode"))
                                : String.valueOf(rule.get("ruleName"));
                        if ("BLOCK".equalsIgnoreCase(status)) {
                            blockCodes.add(code);
                        } else if ("WARN".equalsIgnoreCase(status)) {
                            warnCodes.add(code);
                        }
                    }
                }
                if (!blockCodes.isEmpty()) {
                    sb.append("阻断规则：").append(String.join("、", blockCodes)).append("。");
                }
                if (!warnCodes.isEmpty()) {
                    sb.append("提示规则：").append(String.join("、", warnCodes)).append("。");
                }
            }
            return sb.toString();
        }

        if ("summary".equals(intent)) {
            if (ctx == null || ctx.isEmpty()) {
                return "未查询到工作台汇总数据，请刷新工作台或确认后端服务可用。";
            }
            Object totalQuota = ctx.getOrDefault("totalQuota", "未查询");
            Object usedQuota = ctx.getOrDefault("usedQuota", "未查询");
            Object usageRate = ctx.getOrDefault("usageRate", "未查询");
            Object customerCount = ctx.getOrDefault("customerCount", "未查询");
            Object pendingApprovals = ctx.getOrDefault("pendingApprovals", "未查询");
            Object unhandledWarnings = ctx.getOrDefault("unhandledWarnings", "未查询");
            return "基于给定工作台汇总数据：授信总额 " + totalQuota
                    + "，已用 " + usedQuota
                    + "，整体使用率 " + usageRate
                    + "，客户总数 " + customerCount
                    + "，待审批 " + pendingApprovals
                    + " 笔，未处理预警 " + unhandledWarnings + " 条。";
        }

        if ("rules".equals(intent)) {
            return "当前系统管控口径：\n"
                    + "1. 单笔比例上限（PRODUCT_SINGLE_RATIO）：按总额度与单笔比例上限校验单笔申请金额，不累加历史已用。\n"
                    + "2. 层级联动：PRE_ALLOCATED 不重复扣减上级余额；SHARED 向上级联校验共享上限。\n"
                    + "3. 三态结论：PASS / WARN / BLOCK，担保与期限为软提示（WARN）。\n"
                    + "4. 并发锁：正式交易按额度维度锁 quota_lock_id_{quotaId} 升序加锁，异常强制回滚。";
        }

        return "已按只读规则模板响应：当前未查询到可直接引用的业务明细数据，请先选择预检结果或全行态势汇总后再发起解读。";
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

    String extractRoute(Map<String, Object> ctx) {
        if (ctx == null || ctx.isEmpty()) {
            return null;
        }
        for (String key : List.of("route", "routePath", "page")) {
            Object v = ctx.get(key);
            if (v != null && !String.valueOf(v).isBlank()) {
                return String.valueOf(v).trim();
            }
        }
        return null;
    }

    private String resolveIntent(AiExplainRequestDTO request) {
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

    private String resolveSuggestedAction(String intent, Map<String, Object> ctx) {
        if ("preflight".equals(intent) && ctx != null && ctx.get("maxPassingAmount") != null) {
            return "FILL_AMOUNT";
        }
        if ("summary".equals(intent)) {
            return "OPEN_PREFLIGHT";
        }
        return null;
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
