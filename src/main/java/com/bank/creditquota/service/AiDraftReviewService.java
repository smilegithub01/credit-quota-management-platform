package com.bank.creditquota.service;

import com.bank.creditquota.config.LlmProperties;
import com.bank.creditquota.dto.AiDraftReviewRequestDTO;
import com.bank.creditquota.dto.AiDraftReviewResponseDTO;
import com.bank.creditquota.dto.AiDraftReviewResponseDTO.DraftSectionDTO;
import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.dto.SourceMetaDTO;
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
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 审查意见草稿生成服务（严格 sideEffect=false，不写库、不自动提交审批）。
 * LLM 可用时基于 facts 包起草 5 段草稿（mode="llm"）；
 * 任何异常（未配 Key、超限额、超时、429、非 2xx、空响应）透明退回 AiDraftTemplates（mode="fallback"）。
 */
@Service
public class AiDraftReviewService {

    private static final Logger log = LoggerFactory.getLogger(AiDraftReviewService.class);

    public static final String RULE_VERSION = "v1.0";
    public static final String PROVIDER_RULE = "uqms-rule-engine";
    public static final String PROVIDER_LLM = "openai-compatible";
    public static final String MANUAL_PLACEHOLDER = "[待人工补充]";
    public static final String DEGRADE_INCOMPLETE_OUTPUT = "模型输出截断或不完整，已切换完整五段确定性模板";

    private static final String SYSTEM_PROMPT =
            "你是银行信贷额度管控平台（UQMS）的只读审查意见起草助手。"
                    + "请精炼紧凑输出，每段不超过 2-3 句，严禁冗余展开或输出思维过程。"
                    + "必须完整包含以下 5 个标题：\n"
                    + "一、结论建议\n二、核心指标核对\n三、主要风险与预警点\n四、缓释及后续动作\n五、数据依据与时点\n"
                    + "只能引用给定的真实 facts 与 scenarioSnapshot 中的数值，严禁编造或改写数字；"
                    + "在「四、缓释及后续动作」中必须包含 [待人工补充] 占位供经办/审查人完善。";

    private final LlmProperties properties;
    private final AiDailyQuotaLimiter quotaLimiter;
    private final AiFactsBuilder factsBuilder;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Autowired
    public AiDraftReviewService(LlmProperties properties,
                                AiDailyQuotaLimiter quotaLimiter,
                                AiFactsBuilder factsBuilder,
                                ObjectMapper objectMapper) {
        this(properties, quotaLimiter, factsBuilder, objectMapper, buildDefaultHttpClient(properties));
    }

    AiDraftReviewService(LlmProperties properties,
                         AiDailyQuotaLimiter quotaLimiter,
                         AiFactsBuilder factsBuilder,
                         ObjectMapper objectMapper,
                         HttpClient httpClient) {
        this.properties = properties;
        this.quotaLimiter = quotaLimiter;
        this.factsBuilder = factsBuilder;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    private static HttpClient buildDefaultHttpClient(LlmProperties properties) {
        int connectTimeout = Math.max(1, Math.min(properties.getTimeoutSeconds(), 15));
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(connectTimeout))
                .build();
    }

    public AiDraftReviewResponseDTO generateDraft(String userId, AiDraftReviewRequestDTO request) {
        long startMs = System.currentTimeMillis();
        String snapshotAt = OffsetDateTime.now(ZoneOffset.UTC).toString();
        AiDraftReviewRequestDTO req = request != null ? request : new AiDraftReviewRequestDTO();
        String templateType = AiDraftTemplates.normalizeTemplateType(req.getTemplateType());
        List<AiFactDTO> facts = factsBuilder.build("draft-review", req.getCustomerId(), null);

        String apiKey = properties.getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            return fallback(templateType, req, facts, "API_KEY_NOT_CONFIGURED", snapshotAt, startMs);
        }
        if (properties.getBaseUrl() == null || properties.getBaseUrl().isBlank()) {
            return fallback(templateType, req, facts, "BASE_URL_NOT_CONFIGURED", snapshotAt, startMs);
        }

        if (!quotaLimiter.tryConsume(userId, properties.getDailyLimitPerUser())) {
            return fallback(templateType, req, facts, "DAILY_LIMIT_EXCEEDED", snapshotAt, startMs);
        }

        try {
            String endpoint = buildChatCompletionsUrl(properties.getBaseUrl());
            Map<String, Object> payload = buildPayload(templateType, req, facts, snapshotAt);
            String jsonBody = objectMapper.writeValueAsString(payload);

            int timeoutSec = Math.max(1, properties.getTimeoutSeconds());
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(timeoutSec))
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(
                    httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            if (status == 429) {
                return fallback(templateType, req, facts, "RATE_LIMITED", snapshotAt, startMs);
            }
            if (status < 200 || status >= 300) {
                return fallback(templateType, req, facts, "HTTP_" + status, snapshotAt, startMs);
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                return fallback(templateType, req, facts, "EMPTY_RESPONSE", snapshotAt, startMs);
            }

            JsonNode firstChoice = choices.get(0);
            String finishReason = firstChoice.path("finish_reason").asText("");
            String content = firstChoice.path("message").path("content").asText("");
            if (content == null || content.isBlank()) {
                return fallback(templateType, req, facts, "EMPTY_RESPONSE", snapshotAt, startMs);
            }

            String draftText = content.trim();
            int maxChars = properties.getDraftMaxOutputChars() > 0 ? properties.getDraftMaxOutputChars() : 3200;
            if (!isDraftComplete(draftText, finishReason) || draftText.length() > maxChars) {
                return fallback(templateType, req, facts, DEGRADE_INCOMPLETE_OUTPUT, snapshotAt, startMs);
            }
            List<DraftSectionDTO> sections = parseSectionsOrWrap(draftText, templateType, req, facts, snapshotAt);
            long latencyMs = System.currentTimeMillis() - startMs;

            log.info("ai_draft_review mode=llm template={} latencyMs={}", templateType, latencyMs);

            return AiDraftReviewResponseDTO.builder()
                    .templateType(templateType)
                    .draftText(draftText)
                    .sections(sections)
                    .facts(facts)
                    .sourceMeta(SourceMetaDTO.builder()
                            .mode("llm")
                            .provider(PROVIDER_LLM)
                            .model(properties.getModel())
                            .ruleVersion(RULE_VERSION)
                            .snapshotAt(snapshotAt)
                            .latencyMs(latencyMs)
                            .build())
                    .watermark(AiDraftTemplates.WATERMARK)
                    .sideEffect(false)
                    .build();
        } catch (HttpTimeoutException e) {
            return fallback(templateType, req, facts, "TIMEOUT", snapshotAt, startMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return fallback(templateType, req, facts, "INTERRUPTED", snapshotAt, startMs);
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage().toLowerCase(Locale.ROOT) : "";
            String reason = msg.contains("timeout") || msg.contains("timed out") ? "TIMEOUT" : "CLIENT_ERROR";
            return fallback(templateType, req, facts, reason, snapshotAt, startMs);
        }
    }

    private AiDraftReviewResponseDTO fallback(
            String templateType,
            AiDraftReviewRequestDTO req,
            List<AiFactDTO> facts,
            String reason,
            String snapshotAt,
            long startMs) {
        List<DraftSectionDTO> sections = AiDraftTemplates.buildFallbackSections(
                templateType,
                req.getCustomerId(),
                facts,
                req.getScenarioSnapshot(),
                req.getAnalysisContext(),
                snapshotAt);
        String draftText = AiDraftTemplates.joinSections(sections);
        long latencyMs = System.currentTimeMillis() - startMs;

        log.info("ai_draft_review mode=fallback template={} reason={} latencyMs={}", templateType, reason, latencyMs);

        return AiDraftReviewResponseDTO.builder()
                .templateType(templateType)
                .draftText(draftText)
                .sections(sections)
                .facts(facts)
                .sourceMeta(SourceMetaDTO.builder()
                        .mode("fallback")
                        .provider(PROVIDER_RULE)
                        .ruleVersion(RULE_VERSION)
                        .snapshotAt(snapshotAt)
                        .latencyMs(latencyMs)
                        .degradeReason(reason)
                        .build())
                .watermark(AiDraftTemplates.WATERMARK)
                .sideEffect(false)
                .build();
    }

    private Map<String, Object> buildPayload(
            String templateType,
            AiDraftReviewRequestDTO req,
            List<AiFactDTO> facts,
            String snapshotAt) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", properties.getModel());
        int draftMaxTokens = properties.getDraftMaxTokens() > 0 ? properties.getDraftMaxTokens() : 1200;
        payload.put("max_tokens", Math.max(512, Math.min(draftMaxTokens, 4096)));
        payload.put("temperature", 0.2);
        payload.put("stream", false);

        if (isNvidiaNim(properties.getBaseUrl())) {
            Map<String, Object> kwargs = new LinkedHashMap<>();
            kwargs.put("enable_thinking", false);
            payload.put("chat_template_kwargs", kwargs);
        }

        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", SYSTEM_PROMPT));
        messages.add(Map.of("role", "user", "content", buildUserPrompt(templateType, req, facts, snapshotAt)));
        payload.put("messages", messages);
        return payload;
    }

    private String buildUserPrompt(
            String templateType,
            AiDraftReviewRequestDTO req,
            List<AiFactDTO> facts,
            String snapshotAt) {
        StringBuilder sb = new StringBuilder();
        sb.append("模板类型：").append(AiDraftTemplates.templateLabel(templateType))
                .append("（").append(templateType).append("）\n");
        sb.append("快照时点：").append(snapshotAt).append("\n");
        if (req.getCustomerId() != null && !req.getCustomerId().isBlank()) {
            sb.append("目标客户编号：").append(req.getCustomerId().trim()).append("\n");
        }
        try {
            sb.append("真实 facts 事实包（只可引用其中数字）：\n")
                    .append(objectMapper.writeValueAsString(facts)).append("\n");
            if (req.getScenarioSnapshot() != null && !req.getScenarioSnapshot().isEmpty()) {
                sb.append("沙箱测算快照 scenarioSnapshot（未写入台账）：\n")
                        .append(objectMapper.writeValueAsString(req.getScenarioSnapshot())).append("\n");
            }
        } catch (Exception ignored) {
            sb.append("事实包序列化失败，请仅基于模板提示输出待人工核验说明。\n");
        }
        if (req.getAnalysisContext() != null && !req.getAnalysisContext().isBlank()) {
            sb.append("附加分析上下文：").append(req.getAnalysisContext().trim()).append("\n");
        }
        sb.append("输出要求：精炼紧凑，每段不超过 2-3 句，必须完整包含一至五段标题，且第四段包含 [待人工补充]。\n");
        return sb.toString();
    }

    private List<DraftSectionDTO> parseSectionsOrWrap(
            String text,
            String templateType,
            AiDraftReviewRequestDTO req,
            List<AiFactDTO> facts,
            String snapshotAt) {
        String[] headers = {
                AiDraftTemplates.SEC_1,
                AiDraftTemplates.SEC_2,
                AiDraftTemplates.SEC_3,
                AiDraftTemplates.SEC_4,
                AiDraftTemplates.SEC_5
        };
        List<Integer> positions = new ArrayList<>();
        for (String h : headers) {
            positions.add(text.indexOf(h));
        }
        boolean allFound = positions.stream().allMatch(p -> p >= 0);
        if (!allFound) {
            return AiDraftTemplates.buildFallbackSections(
                    templateType, req.getCustomerId(), facts, req.getScenarioSnapshot(), req.getAnalysisContext(), snapshotAt);
        }
        List<DraftSectionDTO> sections = new ArrayList<>();
        for (int i = 0; i < headers.length; i++) {
            int start = positions.get(i) + headers[i].length();
            int end = (i + 1 < headers.length) ? positions.get(i + 1) : text.length();
            String body = start <= end ? text.substring(start, end).trim() : "";
            sections.add(DraftSectionDTO.builder().title(headers[i]).content(body).build());
        }
        return sections;
    }

    private String buildChatCompletionsUrl(String baseUrl) {
        String normalized = baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.endsWith("/chat/completions") ? normalized : normalized + "/chat/completions";
    }

    boolean isDraftComplete(String text, String finishReason) {
        if ("length".equalsIgnoreCase(finishReason)) {
            return false;
        }
        if (text == null || text.isBlank()) {
            return false;
        }
        String[] requiredPrefixes = {"一、", "二、", "三、", "四、", "五、"};
        for (String prefix : requiredPrefixes) {
            if (!text.contains(prefix)) {
                return false;
            }
        }
        String[] requiredHeaders = {
                AiDraftTemplates.SEC_1,
                AiDraftTemplates.SEC_2,
                AiDraftTemplates.SEC_3,
                AiDraftTemplates.SEC_4,
                AiDraftTemplates.SEC_5
        };
        for (String header : requiredHeaders) {
            if (!text.contains(header)) {
                return false;
            }
        }
        return text.contains(MANUAL_PLACEHOLDER);
    }

    private boolean isNvidiaNim(String baseUrl) {
        return baseUrl != null && baseUrl.toLowerCase(Locale.ROOT).contains("nvidia");
    }
}
