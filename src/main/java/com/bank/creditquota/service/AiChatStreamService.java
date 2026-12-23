package com.bank.creditquota.service;

import com.bank.creditquota.config.LlmProperties;
import com.bank.creditquota.dto.AiExplainRequestDTO;
import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.dto.SourceMetaDTO;
import com.bank.creditquota.service.AiFactVerifier.FactVerificationResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 只读 AI SSE 流式编排服务（严格按真实执行阶段发事件，零伪造步骤、零假打字延迟、零写副作用）。
 */
@Service
public class AiChatStreamService {

    private static final Logger log = LoggerFactory.getLogger(AiChatStreamService.class);
    public static final long SSE_TIMEOUT_MS = 30_000L;
    private static final String TRUNCATION_SUFFIX = "…（内容过长已安全截断）";
    private static final int MAX_CONTEXT_JSON_CHARS = 4000;

    private final LlmProperties properties;
    private final AiDailyQuotaLimiter quotaLimiter;
    private final AiFactsBuilder factsBuilder;
    private final AiNumberVerifier numberVerifier;
    private final AiFactVerifier factVerifier;
    private final AiExplainService aiExplainService;
    private final ObjectMapper objectMapper;
    private final UqmsRuleKnowledgeService ruleKnowledgeService;
    private final HttpClient httpClient;
    private final ExecutorService executor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "ai-sse-worker");
        t.setDaemon(true);
        return t;
    });

    public AiChatStreamService(LlmProperties properties,
                               AiDailyQuotaLimiter quotaLimiter,
                               AiFactsBuilder factsBuilder,
                               AiNumberVerifier numberVerifier,
                               AiExplainService aiExplainService,
                               ObjectMapper objectMapper) {
        this(properties, quotaLimiter, factsBuilder, numberVerifier, aiExplainService, objectMapper, null);
    }

    @Autowired
    public AiChatStreamService(LlmProperties properties,
                               AiDailyQuotaLimiter quotaLimiter,
                               AiFactsBuilder factsBuilder,
                               AiNumberVerifier numberVerifier,
                               AiExplainService aiExplainService,
                               ObjectMapper objectMapper,
                               @Autowired(required = false) UqmsRuleKnowledgeService ruleKnowledgeService) {
        this.properties = properties;
        this.quotaLimiter = quotaLimiter;
        this.factsBuilder = factsBuilder;
        this.numberVerifier = numberVerifier;
        this.factVerifier = new AiFactVerifier(numberVerifier);
        this.aiExplainService = aiExplainService;
        this.objectMapper = objectMapper;
        this.ruleKnowledgeService = ruleKnowledgeService;
        int connectTimeout = Math.max(1, Math.min(properties.getTimeoutSeconds(), 15));
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(connectTimeout))
                .build();
    }

    public SseEmitter startStream(String userId, AiExplainRequestDTO request) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        executor.execute(() -> {
            try {
                streamTo(userId, request, (eventName, payload) -> {
                    emitter.send(SseEmitter.event()
                            .name(eventName)
                            .data(objectMapper.writeValueAsString(payload)));
                });
                emitter.complete();
            } catch (IOException e) {
                log.debug("ai_sse_client_closed");
                emitter.complete();
            } catch (Exception e) {
                log.warn("ai_sse_error type={}", e.getClass().getSimpleName());
                emitter.completeWithError(e);
            }
        });
        return emitter;
    }

    /**
     * 核心流式编排逻辑（抽离 EventSink 以便单测断言真实事件序列）。
     */
    void streamTo(String userId, AiExplainRequestDTO request, EventSink sink) throws IOException {
        long overallStart = System.currentTimeMillis();
        String messageId = UUID.randomUUID().toString();

        // 1) step: intent
        long intentStart = System.currentTimeMillis();
        sink.emit("step", stepPayload("intent", "running", "意图识别与只读口径校验", null, null));
        String intent = resolveIntent(request);
        String customerId = extractCustomerId(request);
        sink.emit("step", stepPayload("intent", "done", "意图识别完成：" + intent,
                System.currentTimeMillis() - intentStart, null));

        // 2) step: facts + event: facts
        long factsStart = System.currentTimeMillis();
        sink.emit("step", stepPayload("facts", "running", "检索授信台账与预警事实", null, null));
        List<AiFactDTO> facts = factsBuilder.build("chat", customerId, null);
        String snapshotAt = Instant.now().toString();
        sink.emit("step", stepPayload("facts", "done", "已构建 " + facts.size() + " 项事实快照",
                System.currentTimeMillis() - factsStart, null));

        Map<String, Object> factsPayload = new LinkedHashMap<>();
        factsPayload.put("facts", facts);
        factsPayload.put("snapshotAt", snapshotAt);
        sink.emit("facts", factsPayload);

        // 3) step: generate + real delta streaming (or honest degraded fallback)
        long genStart = System.currentTimeMillis();
        sink.emit("step", stepPayload("generate", "running", "生成只读规则解读", null, null));

        GenerationOutcome outcome = generateWithStreamOrFallback(userId, request, intent, facts, sink);
        long genLatency = System.currentTimeMillis() - genStart;
        if (outcome.interrupted) {
            sink.emit("step", stepPayload("generate", "error", "流式输出中断（已保留已接收内容，未回退模板）", genLatency, outcome.degradeReason));
        } else if ("llm".equals(outcome.mode)) {
            sink.emit("step", stepPayload("generate", "done", "已完成流式生成", genLatency, null));
        } else {
            sink.emit("step", stepPayload("generate", "degraded", "已降级为确定性规则模板", genLatency, outcome.degradeReason));
        }

        // 4) step: verify + event: verify（执行统一事实硬闸门）
        long verifyStart = System.currentTimeMillis();
        sink.emit("step", stepPayload("verify", "running", "执行事实硬闸门核验", null, null));
        FactVerificationResult verify = factVerifier.verify(outcome.fullText, facts, request.getContextData());
        sink.emit("step", stepPayload("verify", "done", "核验完成",
                System.currentTimeMillis() - verifyStart, null));

        boolean factGateTriggered = AiExplainService.isFactGateReason(outcome.degradeReason);
        List<String> blockedTokens = factGateTriggered && outcome.blockedTokens != null
                ? outcome.blockedTokens : verify.allBlockedTokens();

        Map<String, Object> verifyPayload = new LinkedHashMap<>();
        verifyPayload.put("verifiedRefs", verify.verifiedRefs());
        verifyPayload.put("invalidRefs", verify.invalidRefs());
        verifyPayload.put("unverifiedNumbers", verify.unverifiedNumbers());
        verifyPayload.put("unknownEntities", verify.unknownEntities());
        verifyPayload.put("alertTypeMismatches", verify.alertTypeMismatches());
        if (factGateTriggered) {
            verifyPayload.put("blocked", true);
            verifyPayload.put("reason", outcome.degradeReason);
            verifyPayload.put("badge", AiFactVerifier.BADGE_FACT_DEGRADED);
        }
        sink.emit("verify", verifyPayload);

        // 5) event: done
        SourceMetaDTO sourceMeta = SourceMetaDTO.builder()
                .mode(outcome.mode)
                .provider("llm".equals(outcome.mode) ? "openai-compatible" : AiInsightService.PROVIDER)
                .model("llm".equals(outcome.mode) ? properties.getModel() : null)
                .ruleVersion(AiInsightService.RULE_VERSION)
                .snapshotAt(snapshotAt)
                .latencyMs(System.currentTimeMillis() - overallStart)
                .degradeReason(outcome.degradeReason)
                .reason(outcome.degradeReason)
                .badge(factGateTriggered ? AiFactVerifier.BADGE_FACT_DEGRADED : null)
                .unverifiedNumbers(factGateTriggered && !blockedTokens.isEmpty() ? blockedTokens : null)
                .build();

        Map<String, Object> donePayload = new LinkedHashMap<>();
        donePayload.put("messageId", messageId);
        donePayload.put("sourceMeta", sourceMeta);
        donePayload.put("fullText", outcome.fullText);
        donePayload.put("truncated", outcome.truncated);
        donePayload.put("interrupted", outcome.interrupted);
        donePayload.put("verifiedRefs", verify.verifiedRefs());
        donePayload.put("invalidRefs", verify.invalidRefs());
        donePayload.put("unverifiedNumbers", verify.unverifiedNumbers());
        donePayload.put("unknownEntities", verify.unknownEntities());
        donePayload.put("alertTypeMismatches", verify.alertTypeMismatches());
        if (factGateTriggered) {
            donePayload.put("badge", AiFactVerifier.BADGE_FACT_DEGRADED);
            donePayload.put("reason", outcome.degradeReason);
        }
        donePayload.put("sideEffect", false);
        sink.emit("done", donePayload);

        log.info("ai_chat_stream mode={} intent={} reason={} interrupted={} latencyMs={} verifiedRefs={} unverifiedCount={}",
                outcome.mode, intent, outcome.degradeReason != null ? outcome.degradeReason : "NONE",
                outcome.interrupted, sourceMeta.getLatencyMs(), verify.verifiedRefs(), verify.unverifiedNumbers().size());
    }

    private GenerationOutcome generateWithStreamOrFallback(String userId,
                                                           AiExplainRequestDTO request,
                                                           String intent,
                                                           List<AiFactDTO> facts,
                                                           EventSink sink) throws IOException {
        String apiKey = properties.getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            return emitFallback(request, intent, facts, "API_KEY_NOT_CONFIGURED", sink);
        }

        if (!quotaLimiter.tryConsume(userId, properties.getDailyLimitPerUser())) {
            return emitFallback(request, intent, facts, "DAILY_LIMIT_EXCEEDED", sink);
        }

        StringBuilder accumulated = new StringBuilder();
        List<String> bufferedChunks = new ArrayList<>();
        boolean anyDeltaSent = false;
        boolean truncated = false;
        int maxChars = properties.getMaxOutputChars() > 0 ? properties.getMaxOutputChars() : 1800;

        try {
            String endpoint = buildChatCompletionsUrl(properties.getBaseUrl());
            Map<String, Object> payload = buildStreamPayload(request, intent, facts);
            String jsonBody = objectMapper.writeValueAsString(payload);

            int timeoutSec = Math.max(1, properties.getTimeoutSeconds());
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(timeoutSec))
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .header("Accept", "text/event-stream")
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<InputStream> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status == 429) {
                return emitFallback(request, intent, facts, "RATE_LIMITED", sink);
            }
            if (status < 200 || status >= 300) {
                return emitFallback(request, intent, facts, "HTTP_" + status, sink);
            }

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) {
                        continue;
                    }
                    String data = line.substring(5).trim();
                    if (data.isEmpty() || "[DONE]".equals(data)) {
                        if ("[DONE]".equals(data)) {
                            break;
                        }
                        continue;
                    }
                    JsonNode root = objectMapper.readTree(data);
                    JsonNode choices = root.path("choices");
                    if (!choices.isArray() || choices.isEmpty()) {
                        continue;
                    }
                    JsonNode first = choices.get(0);
                    String finishReason = first.path("finish_reason").asText("");
                    if ("length".equalsIgnoreCase(finishReason)) {
                        truncated = true;
                    }
                    String deltaText = first.path("delta").path("content").asText("");
                    if (deltaText != null && !deltaText.isEmpty()) {
                        int remaining = maxChars - accumulated.length();
                        if (remaining <= 0) {
                            truncated = true;
                            break;
                        }
                        String chunk = deltaText.length() > remaining ? deltaText.substring(0, remaining) : deltaText;
                        accumulated.append(chunk);
                        bufferedChunks.add(chunk);
                        if (deltaText.length() > remaining) {
                            truncated = true;
                            break;
                        }
                    }
                }
            }

            if (accumulated.toString().isBlank()) {
                return emitFallback(request, intent, facts, "EMPTY_RESPONSE", sink);
            }

            String finalText = truncated ? accumulated + TRUNCATION_SUFFIX : accumulated.toString();

            // 事实硬闸门：必须通过白名单/预警分类/数字行级校验后才向前端发出 delta，违规直接降级确定性模板
            FactVerificationResult gateResult = factVerifier.verify(finalText, facts, request.getContextData());
            if (gateResult.hasIssue()) {
                String gateReason = gateResult.primaryReason();
                List<String> blockedTokens = gateResult.allBlockedTokens();
                log.warn("ai_chat_stream fact_gate_blocked intent={} reason={} blocked={}",
                        intent, gateReason, blockedTokens);
                return emitFallback(request, intent, facts, gateReason, blockedTokens, sink);
            }

            for (String chunk : bufferedChunks) {
                sink.emit("delta", Map.of("content", chunk));
                anyDeltaSent = true;
            }
            if (truncated) {
                sink.emit("delta", Map.of("content", TRUNCATION_SUFFIX));
            }
            return new GenerationOutcome("llm", finalText, null, truncated, false, null);
        } catch (HttpTimeoutException e) {
            return handleStreamException(request, intent, facts, accumulated.toString(), bufferedChunks, anyDeltaSent, "TIMEOUT", sink);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return handleStreamException(request, intent, facts, accumulated.toString(), bufferedChunks, anyDeltaSent, "INTERRUPTED", sink);
        } catch (Exception e) {
            String msg = e.getMessage() != null ? e.getMessage().toLowerCase(Locale.ROOT) : "";
            String reason = msg.contains("timeout") || msg.contains("timed out") ? "TIMEOUT" : "CLIENT_ERROR";
            return handleStreamException(request, intent, facts, accumulated.toString(), bufferedChunks, anyDeltaSent, reason, sink);
        }
    }

    /**
     * 仅在尚未发出任何 delta 时才回退到确定性规则模板；
     * 若已发送过 delta 后断流/异常，则保留已发送片段并如实发出中断错误态（fallback=false）。
     */
    private GenerationOutcome handleStreamException(AiExplainRequestDTO request,
                                                    String intent,
                                                    List<AiFactDTO> facts,
                                                    String partialText,
                                                    List<String> bufferedChunks,
                                                    boolean anyDeltaSent,
                                                    String reason,
                                                    EventSink sink) throws IOException {
        if (!anyDeltaSent && (bufferedChunks == null || bufferedChunks.isEmpty())) {
            return emitFallback(request, intent, facts, reason, sink);
        }
        // 中断前若已有片段，仍需过事实硬闸门，防止半截编造输出漏出
        FactVerificationResult gateResult = factVerifier.verify(partialText, facts, request.getContextData());
        if (gateResult.hasIssue()) {
            return emitFallback(request, intent, facts, gateResult.primaryReason(), gateResult.allBlockedTokens(), sink);
        }
        if (!anyDeltaSent && bufferedChunks != null) {
            for (String chunk : bufferedChunks) {
                sink.emit("delta", Map.of("content", chunk));
            }
        }
        Map<String, Object> errPayload = new LinkedHashMap<>();
        errPayload.put("code", reason);
        errPayload.put("reason", reason);
        errPayload.put("fallback", false);
        errPayload.put("interrupted", true);
        sink.emit("error", errPayload);
        return new GenerationOutcome("llm", partialText, reason, true, true, null);
    }

    private GenerationOutcome emitFallback(AiExplainRequestDTO request,
                                           String intent,
                                           List<AiFactDTO> facts,
                                           String reason,
                                           EventSink sink) throws IOException {
        return emitFallback(request, intent, facts, reason, null, sink);
    }

    private GenerationOutcome emitFallback(AiExplainRequestDTO request,
                                           String intent,
                                           List<AiFactDTO> facts,
                                           String reason,
                                           List<String> blockedTokens,
                                           EventSink sink) throws IOException {
        boolean isFactGate = AiExplainService.isFactGateReason(reason);
        Map<String, Object> errPayload = new LinkedHashMap<>();
        errPayload.put("code", reason);
        errPayload.put("reason", reason);
        errPayload.put("fallback", true);
        if (isFactGate) {
            errPayload.put("badge", AiFactVerifier.BADGE_FACT_DEGRADED);
            if (blockedTokens != null && !blockedTokens.isEmpty()) {
                errPayload.put("blockedTokens", blockedTokens);
            }
        }
        sink.emit("error", errPayload);

        String fallbackText = buildFallbackText(request, intent, facts);
        return new GenerationOutcome("fallback", fallbackText, reason, false, false, blockedTokens);
    }

    private String buildFallbackText(AiExplainRequestDTO request, String intent, List<AiFactDTO> facts) {
        String route = aiExplainService.extractRoute(request.getContextData());
        if (ruleKnowledgeService != null && ("rules".equals(intent) || ruleKnowledgeService.isRuleQuestion(request.getQuestion()))) {
            String ruleAnswer = ruleKnowledgeService.buildRuleFallbackAnswer(request.getQuestion(), route);
            if (ruleAnswer != null && !ruleAnswer.isBlank()) {
                return ruleAnswer;
            }
        }
        if (request.getContextData() != null && !request.getContextData().isEmpty()) {
            return aiExplainService.buildTemplateExplanation(request, intent, facts);
        }
        if (facts == null || facts.isEmpty()) {
            return aiExplainService.buildTemplateExplanation(request, intent, facts);
        }
        StringBuilder sb = new StringBuilder("已按确定性规则模板返回当前实时事实快照（sideEffect=false）：");
        for (AiFactDTO fact : facts) {
            if ("total_quota".equals(fact.getId()) || "used_quota".equals(fact.getId())
                    || "available_quota".equals(fact.getId()) || "usage_rate".equals(fact.getId())
                    || "warning_count".equals(fact.getId())
                    || "available_exposure".equals(fact.getId())
                    || "nominal_occupied".equals(fact.getId())
                    || "mitigant_deducted".equals(fact.getId())
                    || "exposure_occupied".equals(fact.getId())
                    || AiFactVerifier.WARNING_TYPE_DIST_FACT_ID.equals(fact.getId())) {
                sb.append(fact.getLabel()).append(" {{fact:").append(fact.getId()).append("}}；");
            }
        }
        return sb.toString();
    }

    Map<String, Object> buildStreamPayload(AiExplainRequestDTO request, String intent, List<AiFactDTO> facts) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", properties.getModel());
        payload.put("max_tokens", Math.max(64, Math.min(properties.getMaxTokens(), 600)));
        payload.put("temperature", 0.2);
        payload.put("stream", true);

        if (isNvidiaNim(properties.getBaseUrl())) {
            Map<String, Object> kwargs = new LinkedHashMap<>();
            kwargs.put("enable_thinking", false);
            payload.put("chat_template_kwargs", kwargs);
        }

        StringBuilder userContent = new StringBuilder();
        userContent.append("意图分类：").append(intent).append("\n");
        userContent.append("用户问题：").append(request.getQuestion()).append("\n");
        if (ruleKnowledgeService != null) {
            String route = aiExplainService.extractRoute(request.getContextData());
            String ruleCtx = ruleKnowledgeService.buildRuleContext(request.getQuestion(), route);
            if (ruleCtx != null && !ruleCtx.isBlank()) {
                userContent.append(ruleCtx).append("\n");
            }
        }

        if (request.getContextData() != null && !request.getContextData().isEmpty()) {
            try {
                String contextJson = objectMapper.writeValueAsString(request.getContextData());
                if (contextJson.length() > MAX_CONTEXT_JSON_CHARS) {
                    contextJson = contextJson.substring(0, MAX_CONTEXT_JSON_CHARS);
                }
                userContent.append("给定结构化数据（仅可引用其中字段与数值）：\n").append(contextJson).append("\n");
            } catch (Exception ignored) {
                userContent.append("给定结构化数据：未查询\n");
            }
        } else {
            userContent.append("给定结构化数据：未查询\n");
        }

        try {
            String factsJson = objectMapper.writeValueAsString(facts);
            userContent.append("事实包（可用 {{fact:id}} 引用，只能引用其中数字）：\n").append(factsJson);
        } catch (Exception ignored) {
            userContent.append("事实包：未查询");
        }

        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", AiExplainService.SYSTEM_PROMPT));
        messages.add(Map.of("role", "user", "content", userContent.toString()));
        payload.put("messages", messages);
        return payload;
    }

    private Map<String, Object> stepPayload(String step, String status, String label, Long latencyMs, String reason) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("step", step);
        map.put("status", status);
        map.put("label", label);
        if (latencyMs != null) {
            map.put("latencyMs", latencyMs);
        }
        if (reason != null) {
            map.put("reason", reason);
        }
        return map;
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

    private String extractCustomerId(AiExplainRequestDTO request) {
        if (request.getContextData() == null) {
            return null;
        }
        Object cid = request.getContextData().get("customerId");
        return cid != null ? String.valueOf(cid).trim() : null;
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

    @FunctionalInterface
    interface EventSink {
        void emit(String eventName, Map<String, Object> payload) throws IOException;
    }

    private record GenerationOutcome(String mode, String fullText, String degradeReason,
                                     boolean truncated, boolean interrupted, List<String> blockedTokens) {
    }
}
