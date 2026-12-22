package com.bank.creditquota.service;

import com.bank.creditquota.config.LlmProperties;
import com.bank.creditquota.dto.AiDraftReviewRequestDTO;
import com.bank.creditquota.dto.AiDraftReviewResponseDTO;
import com.bank.creditquota.dto.AiDraftReviewResponseDTO.DraftSectionDTO;
import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.dto.SourceMetaDTO;
import com.bank.creditquota.service.AiNumberVerifier.VerificationResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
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
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 审查意见草稿生成服务（严格 sideEffect=false，不写库、不自动提交审批）。
 * LLM 可用时优先通过 JSON Schema 结构化输出起草 5 段草稿（mode="llm"）；
 * 若端点不支持 response_format（400/415/422）或返回非合法 JSON，安全回退至纯文本解析或 AiDraftTemplates（mode="fallback"）。
 */
@Service
public class AiDraftReviewService {

    private static final Logger log = LoggerFactory.getLogger(AiDraftReviewService.class);

    public static final String RULE_VERSION = "v1.0";
    public static final String PROVIDER_RULE = "uqms-rule-engine";
    public static final String PROVIDER_LLM = "openai-compatible";
    public static final String MANUAL_PLACEHOLDER = "[待人工补充]";
    public static final String DEGRADE_INCOMPLETE_OUTPUT = "模型输出截断或不完整，已切换完整五段确定性模板";
    public static final String DEGRADE_NUMBER_MISMATCH = "NUMBER_MISMATCH";
    public static final long MIN_RETRY_BUDGET_MS = 5000L;
    public static final int MAX_UNVERIFIED_TOKENS = 10;
    private static final Pattern EXTRACT_NUMBER_PATTERN = Pattern.compile("[+-]?¥?\\s*\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?|[+-]?¥?\\s*\\d+(?:\\.\\d+)?");

    public static final String SCHEMA_NAME = "uqms_draft_review_sections";
    public static final String FIELD_CONCLUSION = "conclusion";
    public static final String FIELD_CORE_METRICS = "core_metrics";
    public static final String FIELD_RISKS = "risks_and_warnings";
    public static final String FIELD_MITIGATION = "mitigation_and_actions";
    public static final String FIELD_DATA_BASIS = "data_basis_and_timestamp";

    private static final List<String> REQUIRED_SCHEMA_FIELDS = List.of(
            FIELD_CONCLUSION,
            FIELD_CORE_METRICS,
            FIELD_RISKS,
            FIELD_MITIGATION,
            FIELD_DATA_BASIS
    );

    private static final String SYSTEM_PROMPT =
            "你是银行信贷额度管控平台（UQMS）的只读审查意见起草助手。"
                    + "请精炼紧凑输出，每段不超过 2-3 句，严禁冗余展开或输出思维过程。"
                    + "必须完整包含以下 5 个标题：\n"
                    + "一、结论建议\n二、核心指标核对\n三、主要风险与预警点\n四、缓释及后续动作\n五、数据依据与时点\n"
                    + "只能引用给定的真实 facts 与 scenarioSnapshot 中的数值，严禁编造或改写数字；"
                    + "金额必须原样照抄 facts 的 displayValue（含 ¥ 与千分位），单位为元，"
                    + "严禁自行换算为万元/亿元，严禁四舍五入、截断或改写任何数字；"
                    + "百分比、户数、条数同样必须原样照抄 facts 的 displayValue。"
                    + "在「四、缓释及后续动作」中必须包含 [待人工补充] 占位供经办/审查人完善。";

    private final LlmProperties properties;
    private final AiDailyQuotaLimiter quotaLimiter;
    private final AiFactsBuilder factsBuilder;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final AiNumberVerifier numberVerifier;
    private final LongSupplier clockMs;

    @Autowired
    public AiDraftReviewService(LlmProperties properties,
                                AiDailyQuotaLimiter quotaLimiter,
                                AiFactsBuilder factsBuilder,
                                ObjectMapper objectMapper,
                                AiNumberVerifier numberVerifier) {
        this(properties, quotaLimiter, factsBuilder, objectMapper, buildDefaultHttpClient(properties), numberVerifier, System::currentTimeMillis);
    }

    public AiDraftReviewService(LlmProperties properties,
                                AiDailyQuotaLimiter quotaLimiter,
                                AiFactsBuilder factsBuilder,
                                ObjectMapper objectMapper) {
        this(properties, quotaLimiter, factsBuilder, objectMapper, buildDefaultHttpClient(properties), new AiNumberVerifier(), System::currentTimeMillis);
    }

    AiDraftReviewService(LlmProperties properties,
                         AiDailyQuotaLimiter quotaLimiter,
                         AiFactsBuilder factsBuilder,
                         ObjectMapper objectMapper,
                         HttpClient httpClient) {
        this(properties, quotaLimiter, factsBuilder, objectMapper, httpClient, new AiNumberVerifier(), System::currentTimeMillis);
    }

    AiDraftReviewService(LlmProperties properties,
                         AiDailyQuotaLimiter quotaLimiter,
                         AiFactsBuilder factsBuilder,
                         ObjectMapper objectMapper,
                         HttpClient httpClient,
                         AiNumberVerifier numberVerifier) {
        this(properties, quotaLimiter, factsBuilder, objectMapper, httpClient, numberVerifier, System::currentTimeMillis);
    }

    AiDraftReviewService(LlmProperties properties,
                         AiDailyQuotaLimiter quotaLimiter,
                         AiFactsBuilder factsBuilder,
                         ObjectMapper objectMapper,
                         HttpClient httpClient,
                         AiNumberVerifier numberVerifier,
                         LongSupplier clockMs) {
        this.properties = properties;
        this.quotaLimiter = quotaLimiter;
        this.factsBuilder = factsBuilder;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.numberVerifier = numberVerifier != null ? numberVerifier : new AiNumberVerifier();
        this.clockMs = clockMs != null ? clockMs : System::currentTimeMillis;
    }

    private static HttpClient buildDefaultHttpClient(LlmProperties properties) {
        int connectTimeout = Math.max(1, Math.min(properties.getTimeoutSeconds(), 15));
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(connectTimeout))
                .build();
    }

    public AiDraftReviewResponseDTO generateDraft(String userId, AiDraftReviewRequestDTO request) {
        long startMs = clockMs.getAsLong();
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
            int timeoutSec = Math.max(1, Math.min(properties.getTimeoutSeconds(), 15));
            long deadlineMs = startMs + timeoutSec * 1000L;

            boolean useResponseFormat = true;
            HttpResponse<String> response = sendChatCompletion(
                    endpoint, apiKey, templateType, req, facts, snapshotAt, useResponseFormat, deadlineMs, null);
            int status = response.statusCode();

            if (isResponseFormatRejected(status)) {
                log.info("ai_draft_review retry without response_format template={} status={}", templateType, status);
                long remainingMs = deadlineMs - clockMs.getAsLong();
                if (remainingMs <= 0) {
                    return fallback(templateType, req, facts, "TIMEOUT", snapshotAt, startMs);
                }
                useResponseFormat = false;
                response = sendChatCompletion(
                        endpoint, apiKey, templateType, req, facts, snapshotAt, false, deadlineMs, null);
                status = response.statusCode();
            }

            if (status == 429) {
                return fallback(templateType, req, facts, "RATE_LIMITED", snapshotAt, startMs);
            }
            if (status < 200 || status >= 300) {
                return fallback(templateType, req, facts, "HTTP_" + status, snapshotAt, startMs);
            }

            int maxChars = properties.getDraftMaxOutputChars() > 0 ? properties.getDraftMaxOutputChars() : 3200;
            ParsedDraft firstParsed = parseDraftResponse(response.body(), templateType, req, facts, snapshotAt, maxChars);
            if (firstParsed.errorReason != null) {
                return fallback(templateType, req, facts, firstParsed.errorReason, snapshotAt, startMs);
            }

            String draftText = firstParsed.draftText;
            List<DraftSectionDTO> sections = firstParsed.sections;
            List<AiFactDTO> verificationFacts = buildVerificationFacts(facts, req.getScenarioSnapshot());
            VerificationResult verification = numberVerifier.verify(draftText, verificationFacts);

            if (hasVerificationIssue(verification)) {
                List<String> firstBlockedTokens = collectBlockedTokens(verification);
                long remainingMs = deadlineMs - clockMs.getAsLong();
                if (remainingMs < MIN_RETRY_BUDGET_MS) {
                    log.warn("ai_draft_review number_mismatch_retry_skipped template={} remainingMs={} minBudgetMs={} unverifiedTokens={} invalidRefs={}",
                            templateType, remainingMs, MIN_RETRY_BUDGET_MS, verification.unverifiedNumbers(), verification.invalidRefs());
                    return fallback(templateType, req, facts, DEGRADE_NUMBER_MISMATCH, snapshotAt, startMs, firstBlockedTokens);
                }

                log.warn("ai_draft_review number_mismatch_first_attempt template={} remainingMs={} unverifiedTokens={} invalidRefs={}",
                        templateType, remainingMs, verification.unverifiedNumbers(), verification.invalidRefs());

                String correctionPrompt = buildCorrectionPrompt(firstBlockedTokens, useResponseFormat);
                try {
                    HttpResponse<String> retryResponse = sendChatCompletion(
                            endpoint, apiKey, templateType, req, facts, snapshotAt, useResponseFormat, deadlineMs, correctionPrompt);
                    int retryStatus = retryResponse.statusCode();
                    if (retryStatus < 200 || retryStatus >= 300) {
                        log.warn("ai_draft_review number_mismatch_retry_http_error template={} status={} unverifiedTokens={}",
                                templateType, retryStatus, firstBlockedTokens);
                        return fallback(templateType, req, facts, DEGRADE_NUMBER_MISMATCH, snapshotAt, startMs, firstBlockedTokens);
                    }
                    ParsedDraft retryParsed = parseDraftResponse(retryResponse.body(), templateType, req, facts, snapshotAt, maxChars);
                    if (retryParsed.errorReason != null) {
                        log.warn("ai_draft_review number_mismatch_retry_incomplete template={} reason={} unverifiedTokens={}",
                                templateType, retryParsed.errorReason, firstBlockedTokens);
                        return fallback(templateType, req, facts, DEGRADE_NUMBER_MISMATCH, snapshotAt, startMs, firstBlockedTokens);
                    }
                    VerificationResult retryVerification = numberVerifier.verify(retryParsed.draftText, verificationFacts);
                    if (hasVerificationIssue(retryVerification)) {
                        List<String> retryBlockedTokens = collectBlockedTokens(retryVerification);
                        log.warn("ai_draft_review number_mismatch_after_retry template={} unverifiedTokens={} invalidRefs={}",
                                templateType, retryVerification.unverifiedNumbers(), retryVerification.invalidRefs());
                        return fallback(templateType, req, facts, DEGRADE_NUMBER_MISMATCH, snapshotAt, startMs, retryBlockedTokens);
                    }
                    draftText = retryParsed.draftText;
                    sections = retryParsed.sections;
                    log.info("ai_draft_review number_mismatch_retry_recovered template={}", templateType);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    log.warn("ai_draft_review number_mismatch_retry_interrupted template={} unverifiedTokens={}",
                            templateType, firstBlockedTokens);
                    return fallback(templateType, req, facts, DEGRADE_NUMBER_MISMATCH, snapshotAt, startMs, firstBlockedTokens);
                } catch (Exception retryEx) {
                    log.warn("ai_draft_review number_mismatch_retry_failed template={} type={} unverifiedTokens={}",
                            templateType, retryEx.getClass().getSimpleName(), firstBlockedTokens);
                    return fallback(templateType, req, facts, DEGRADE_NUMBER_MISMATCH, snapshotAt, startMs, firstBlockedTokens);
                }
            }

            long latencyMs = clockMs.getAsLong() - startMs;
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

    private HttpResponse<String> sendChatCompletion(
            String endpoint,
            String apiKey,
            String templateType,
            AiDraftReviewRequestDTO req,
            List<AiFactDTO> facts,
            String snapshotAt,
            boolean includeResponseFormat,
            long deadlineMs,
            String correctionPrompt) throws Exception {
        Map<String, Object> payload = buildPayload(templateType, req, facts, snapshotAt, includeResponseFormat, correctionPrompt);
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

    private boolean isResponseFormatRejected(int status) {
        return status == 400 || status == 415 || status == 422;
    }

    private AiDraftReviewResponseDTO fallback(
            String templateType,
            AiDraftReviewRequestDTO req,
            List<AiFactDTO> facts,
            String reason,
            String snapshotAt,
            long startMs) {
        return fallback(templateType, req, facts, reason, snapshotAt, startMs, null);
    }

    private AiDraftReviewResponseDTO fallback(
            String templateType,
            AiDraftReviewRequestDTO req,
            List<AiFactDTO> facts,
            String reason,
            String snapshotAt,
            long startMs,
            List<String> unverifiedNumbers) {
        List<DraftSectionDTO> sections = AiDraftTemplates.buildFallbackSections(
                templateType,
                req.getCustomerId(),
                facts,
                req.getScenarioSnapshot(),
                req.getAnalysisContext(),
                snapshotAt);
        String draftText = AiDraftTemplates.joinSections(sections);
        long latencyMs = clockMs.getAsLong() - startMs;

        log.info("ai_draft_review mode=fallback template={} reason={} latencyMs={}", templateType, reason, latencyMs);

        SourceMetaDTO.SourceMetaDTOBuilder metaBuilder = SourceMetaDTO.builder()
                .mode("fallback")
                .provider(PROVIDER_RULE)
                .ruleVersion(RULE_VERSION)
                .snapshotAt(snapshotAt)
                .latencyMs(latencyMs)
                .degradeReason(reason);
        if (DEGRADE_NUMBER_MISMATCH.equals(reason) && unverifiedNumbers != null && !unverifiedNumbers.isEmpty()) {
            metaBuilder.unverifiedNumbers(unverifiedNumbers);
        }

        return AiDraftReviewResponseDTO.builder()
                .templateType(templateType)
                .draftText(draftText)
                .sections(sections)
                .facts(facts)
                .sourceMeta(metaBuilder.build())
                .watermark(AiDraftTemplates.WATERMARK)
                .sideEffect(false)
                .build();
    }

    private Map<String, Object> buildPayload(
            String templateType,
            AiDraftReviewRequestDTO req,
            List<AiFactDTO> facts,
            String snapshotAt,
            boolean includeResponseFormat,
            String correctionPrompt) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", properties.getModel());
        int draftMaxTokens = properties.getDraftMaxTokens() > 0 ? properties.getDraftMaxTokens() : 1200;
        payload.put("max_tokens", Math.max(512, Math.min(draftMaxTokens, 4096)));
        payload.put("temperature", 0.2);
        payload.put("stream", false);

        if (includeResponseFormat) {
            payload.put("response_format", buildResponseFormat());
        }

        if (isNvidiaNim(properties.getBaseUrl())) {
            Map<String, Object> kwargs = new LinkedHashMap<>();
            kwargs.put("enable_thinking", false);
            payload.put("chat_template_kwargs", kwargs);
        }

        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", SYSTEM_PROMPT));
        String userContent = buildUserPrompt(templateType, req, facts, snapshotAt, includeResponseFormat);
        if (correctionPrompt != null && !correctionPrompt.isBlank()) {
            userContent = userContent + "\n" + correctionPrompt;
        }
        messages.add(Map.of("role", "user", "content", userContent));
        payload.put("messages", messages);
        return payload;
    }

    Map<String, Object> buildResponseFormat() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put(FIELD_CONCLUSION, Map.of("type", "string", "description", AiDraftTemplates.SEC_1 + "（不超过 2-3 句）"));
        props.put(FIELD_CORE_METRICS, Map.of("type", "string", "description", AiDraftTemplates.SEC_2 + "（仅引用真实 facts 数值，金额原样照抄 displayValue，单位为元，严禁换算万元/亿元）"));
        props.put(FIELD_RISKS, Map.of("type", "string", "description", AiDraftTemplates.SEC_3));
        props.put(FIELD_MITIGATION, Map.of("type", "string", "description", AiDraftTemplates.SEC_4 + "（必须包含 [待人工补充] 占位）"));
        props.put(FIELD_DATA_BASIS, Map.of("type", "string", "description", AiDraftTemplates.SEC_5));

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", props);
        schema.put("required", REQUIRED_SCHEMA_FIELDS);
        schema.put("additionalProperties", false);

        Map<String, Object> jsonSchema = new LinkedHashMap<>();
        jsonSchema.put("name", SCHEMA_NAME);
        jsonSchema.put("strict", true);
        jsonSchema.put("schema", schema);

        Map<String, Object> responseFormat = new LinkedHashMap<>();
        responseFormat.put("type", "json_schema");
        responseFormat.put("json_schema", jsonSchema);
        return responseFormat;
    }

    private String buildUserPrompt(
            String templateType,
            AiDraftReviewRequestDTO req,
            List<AiFactDTO> facts,
            String snapshotAt,
            boolean includeResponseFormat) {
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
        sb.append("数字与单位硬约束：金额必须原样照抄 facts 的 displayValue（含 ¥ 与千分位），单位为元，")
                .append("严禁自行换算为万元/亿元，严禁四舍五入、截断或改写任何数字；百分比、户数、条数同样原样照抄 displayValue。\n");
        if (includeResponseFormat) {
            sb.append("输出要求：精炼紧凑，每段不超过 2-3 句，严格按 JSON Schema 返回 5 个字段，且 ")
                    .append(FIELD_MITIGATION).append(" 包含 [待人工补充]。\n");
        } else {
            sb.append("输出要求：精炼紧凑，每段不超过 2-3 句，必须完整包含一至五段标题，且第四段包含 [待人工补充]。\n");
        }
        return sb.toString();
    }

    List<DraftSectionDTO> tryParseStructuredSections(String rawContent) {
        if (rawContent == null || rawContent.isBlank()) {
            return null;
        }
        String candidate = stripMarkdownFence(rawContent.trim());
        if (!candidate.startsWith("{")) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(candidate);
            if (!node.isObject()) {
                return null;
            }
            String[] values = new String[REQUIRED_SCHEMA_FIELDS.size()];
            for (int i = 0; i < REQUIRED_SCHEMA_FIELDS.size(); i++) {
                JsonNode field = node.path(REQUIRED_SCHEMA_FIELDS.get(i));
                if (!field.isTextual() || field.asText().isBlank()) {
                    return null;
                }
                values[i] = field.asText().trim();
            }
            if (!values[3].contains(MANUAL_PLACEHOLDER)) {
                return null;
            }
            List<DraftSectionDTO> sections = new ArrayList<>(5);
            sections.add(DraftSectionDTO.builder().title(AiDraftTemplates.SEC_1).content(values[0]).build());
            sections.add(DraftSectionDTO.builder().title(AiDraftTemplates.SEC_2).content(values[1]).build());
            sections.add(DraftSectionDTO.builder().title(AiDraftTemplates.SEC_3).content(values[2]).build());
            sections.add(DraftSectionDTO.builder().title(AiDraftTemplates.SEC_4).content(values[3]).build());
            sections.add(DraftSectionDTO.builder().title(AiDraftTemplates.SEC_5).content(values[4]).build());
            return sections;
        } catch (Exception e) {
            return null;
        }
    }

    private String stripMarkdownFence(String text) {
        if (text.startsWith("```") && text.endsWith("```") && text.length() > 6) {
            int firstNewline = text.indexOf('\n');
            if (firstNewline > 0 && firstNewline < text.length() - 3) {
                return text.substring(firstNewline + 1, text.length() - 3).trim();
            }
        }
        return text;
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

    private List<AiFactDTO> buildVerificationFacts(List<AiFactDTO> facts, Map<String, Object> scenarioSnapshot) {
        List<AiFactDTO> merged = new ArrayList<>();
        if (facts != null) {
            merged.addAll(facts);
        }
        if (scenarioSnapshot != null && !scenarioSnapshot.isEmpty()) {
            merged.addAll(extractNumericFacts(scenarioSnapshot, "scenario"));
        }
        return merged;
    }

    static List<AiFactDTO> extractNumericFacts(Map<String, Object> data, String prefix) {
        List<AiFactDTO> out = new ArrayList<>();
        if (data == null || data.isEmpty()) {
            return out;
        }
        collectNumericFacts(data, prefix, out);
        return out;
    }

    private static void collectNumericFacts(Object node, String path, List<AiFactDTO> out) {
        if (node == null) {
            return;
        }
        if (node instanceof Number num) {
            try {
                BigDecimal val = new BigDecimal(num.toString());
                out.add(AiFactDTO.builder().id(path).rawValue(val).displayValue(num.toString()).build());
            } catch (NumberFormatException ignored) {
            }
            return;
        }
        if (node instanceof String str) {
            Matcher m = EXTRACT_NUMBER_PATTERN.matcher(str);
            int idx = 0;
            while (m.find()) {
                String cleaned = m.group(0).replace("¥", "").replace(",", "").replaceAll("\\s+", "");
                if (cleaned.isEmpty() || "+".equals(cleaned) || "-".equals(cleaned)) {
                    continue;
                }
                try {
                    BigDecimal val = new BigDecimal(cleaned);
                    out.add(AiFactDTO.builder().id(path + "_" + idx).rawValue(val).displayValue(m.group(0).trim()).build());
                    idx++;
                } catch (NumberFormatException ignored) {
                }
            }
            return;
        }
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = entry.getKey() != null ? String.valueOf(entry.getKey()) : "k";
                collectNumericFacts(entry.getValue(), path + "_" + key, out);
            }
            return;
        }
        if (node instanceof Iterable<?> list) {
            int i = 0;
            for (Object item : list) {
                collectNumericFacts(item, path + "_" + i, out);
                i++;
            }
        }
    }

    private ParsedDraft parseDraftResponse(
            String responseBody,
            String templateType,
            AiDraftReviewRequestDTO req,
            List<AiFactDTO> facts,
            String snapshotAt,
            int maxChars) throws Exception {
        JsonNode root = objectMapper.readTree(responseBody);
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            return ParsedDraft.error("EMPTY_RESPONSE");
        }
        JsonNode firstChoice = choices.get(0);
        String finishReason = firstChoice.path("finish_reason").asText("");
        String content = firstChoice.path("message").path("content").asText("");
        if (content == null || content.isBlank()) {
            return ParsedDraft.error("EMPTY_RESPONSE");
        }
        String rawContent = content.trim();
        if ("length".equalsIgnoreCase(finishReason)) {
            return ParsedDraft.error(DEGRADE_INCOMPLETE_OUTPUT);
        }
        List<DraftSectionDTO> sections = tryParseStructuredSections(rawContent);
        String draftText;
        if (sections != null) {
            draftText = AiDraftTemplates.joinSections(sections);
            if (draftText.length() > maxChars) {
                return ParsedDraft.error(DEGRADE_INCOMPLETE_OUTPUT);
            }
        } else {
            draftText = rawContent;
            if (!isDraftComplete(draftText, finishReason) || draftText.length() > maxChars) {
                return ParsedDraft.error(DEGRADE_INCOMPLETE_OUTPUT);
            }
            sections = parseSectionsOrWrap(draftText, templateType, req, facts, snapshotAt);
        }
        return ParsedDraft.ok(draftText, sections);
    }

    static boolean hasVerificationIssue(VerificationResult verification) {
        return verification != null
                && (!verification.unverifiedNumbers().isEmpty() || !verification.invalidRefs().isEmpty());
    }

    static List<String> collectBlockedTokens(VerificationResult verification) {
        List<String> tokens = new ArrayList<>();
        if (verification == null) {
            return tokens;
        }
        for (String t : verification.unverifiedNumbers()) {
            if (tokens.size() >= MAX_UNVERIFIED_TOKENS) {
                break;
            }
            tokens.add(t);
        }
        for (String ref : verification.invalidRefs()) {
            if (tokens.size() >= MAX_UNVERIFIED_TOKENS) {
                break;
            }
            tokens.add("invalidRef:" + ref);
        }
        return tokens;
    }

    private String buildCorrectionPrompt(List<String> blockedTokens, boolean includeResponseFormat) {
        StringBuilder sb = new StringBuilder();
        sb.append("【纠正指令】上一版输出中以下数字与 facts 对不上、不得再出现：")
                .append(String.join("、", blockedTokens)).append("。\n");
        sb.append("金额只能原样照抄 facts 的 displayValue（单位为元、含 ¥ 与千分位），严禁换算为万元/亿元，严禁四舍五入、截断或改写任何数字；百分比、户数、条数同样照抄 displayValue。\n");
        if (includeResponseFormat) {
            sb.append("请严格按 JSON Schema 重新返回 5 个字段，且 ")
                    .append(FIELD_MITIGATION).append(" 必须包含 [待人工补充]。");
        } else {
            sb.append("请完整包含一至五段标题重新输出，且第四段必须包含 [待人工补充]。");
        }
        return sb.toString();
    }

    private record ParsedDraft(String draftText, List<DraftSectionDTO> sections, String errorReason) {
        static ParsedDraft ok(String draftText, List<DraftSectionDTO> sections) {
            return new ParsedDraft(draftText, sections, null);
        }
        static ParsedDraft error(String reason) {
            return new ParsedDraft(null, null, reason);
        }
    }
}
