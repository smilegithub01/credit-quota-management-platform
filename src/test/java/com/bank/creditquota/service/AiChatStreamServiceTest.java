package com.bank.creditquota.service;

import com.bank.creditquota.config.LlmProperties;
import com.bank.creditquota.dto.AiExplainRequestDTO;
import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.dto.SourceMetaDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiChatStreamServiceTest {

    private HttpServer server;
    private int port;
    private ObjectMapper objectMapper;
    private AiFactsBuilder factsBuilder;
    private AiNumberVerifier numberVerifier;

    @BeforeEach
    void setUp() throws IOException {
        objectMapper = new ObjectMapper();
        factsBuilder = mock(AiFactsBuilder.class);
        numberVerifier = new AiNumberVerifier();

        when(factsBuilder.build(any(), any(), any())).thenReturn(List.of(
                AiFactDTO.builder().id("total_quota").label("授信总额").rawValue(new BigDecimal("1000000.00")).displayValue("¥1,000,000.00").unit("元").build(),
                AiFactDTO.builder().id("used_quota").label("已用额度").rawValue(new BigDecimal("600000.00")).displayValue("¥600,000.00").unit("元").build(),
                AiFactDTO.builder().id("available_quota").label("可用额度").rawValue(new BigDecimal("400000.00")).displayValue("¥400,000.00").unit("元").build(),
                AiFactDTO.builder().id("usage_rate").label("额度使用率").rawValue(new BigDecimal("60.00")).displayValue("60.00%").unit("%").build(),
                AiFactDTO.builder().id("warning_count").label("存量预警数").rawValue(new BigDecimal("2")).displayValue("2 条").unit("条").build()
        ));

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private LlmProperties baseProps(String apiKey) {
        LlmProperties props = new LlmProperties();
        props.setBaseUrl("http://127.0.0.1:" + port + "/nvidia/v1");
        props.setModel("qwen/qwen4-35b-a3b");
        props.setApiKey(apiKey);
        props.setDailyLimitPerUser(30);
        props.setTimeoutSeconds(5);
        props.setMaxTokens(600);
        props.setMaxOutputChars(1800);
        return props;
    }

    private record RecordedEvent(String name, Map<String, Object> payload) {
    }

    @Test
    void emptyApiKey_shouldFollowRealEventSequenceAndFallbackWithoutDelta() throws IOException {
        LlmProperties props = baseProps("");
        AiDailyQuotaLimiter limiter = new AiDailyQuotaLimiter(null);
        AiExplainService explainService = new AiExplainService(props, limiter, objectMapper, factsBuilder, null, numberVerifier);
        AiChatStreamService streamService = new AiChatStreamService(
                props, limiter, factsBuilder, numberVerifier, explainService, objectMapper);

        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("总结当前全行额度态势");

        List<RecordedEvent> events = new ArrayList<>();
        streamService.streamTo("viewer-1", req, (name, payload) -> events.add(new RecordedEvent(name, payload)));

        List<String> names = events.stream().map(RecordedEvent::name).toList();
        assertTrue(names.contains("facts"));
        assertTrue(names.contains("error"));
        assertTrue(names.contains("verify"));
        assertEquals("done", names.get(names.size() - 1));
        assertFalse(names.contains("delta"), "Fallback must not fake token streaming deltas");

        RecordedEvent errorEvent = events.stream().filter(e -> "error".equals(e.name())).findFirst().orElseThrow();
        assertEquals(true, errorEvent.payload().get("fallback"));
        assertEquals("API_KEY_NOT_CONFIGURED", errorEvent.payload().get("reason"));

        RecordedEvent doneEvent = events.get(events.size() - 1);
        assertEquals(false, doneEvent.payload().get("sideEffect"));
        SourceMetaDTO meta = (SourceMetaDTO) doneEvent.payload().get("sourceMeta");
        assertEquals("fallback", meta.getMode());
        assertEquals("API_KEY_NOT_CONFIGURED", meta.getDegradeReason());
        assertTrue(String.valueOf(doneEvent.payload().get("fullText")).contains("{{fact:total_quota}}"));
    }

    @Test
    void realUpstreamSse_shouldForwardDeltaChunksAndVerify() throws IOException {
        AtomicReference<String> capturedBody = new AtomicReference<>("");
        server.createContext("/nvidia/v1/chat/completions", exchange -> {
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String sse = "data: {\"choices\":[{\"delta\":{\"content\":\"授信总额 \"}}]}\n\n"
                    + "data: {\"choices\":[{\"delta\":{\"content\":\"{{fact:total_quota}}\"}}]}\n\n"
                    + "data: {\"choices\":[{\"delta\":{\"content\":\"，预警 {{fact:warning_count}}。\"},\"finish_reason\":\"stop\"}]}\n\n"
                    + "data: [DONE]\n\n";
            byte[] body = sse.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("test-placeholder-key");
        AiDailyQuotaLimiter limiter = new AiDailyQuotaLimiter(null);
        AiExplainService explainService = new AiExplainService(props, limiter, objectMapper, factsBuilder, null, numberVerifier);
        AiChatStreamService streamService = new AiChatStreamService(
                props, limiter, factsBuilder, numberVerifier, explainService, objectMapper);

        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("总结当前全行额度态势");

        List<RecordedEvent> events = new ArrayList<>();
        streamService.streamTo("u-sse", req, (name, payload) -> events.add(new RecordedEvent(name, payload)));

        assertTrue(capturedBody.get().contains("\"stream\":true"));
        assertTrue(capturedBody.get().contains("\"enable_thinking\":false"));
        assertTrue(capturedBody.get().contains("\"max_tokens\":600"));

        long deltaCount = events.stream().filter(e -> "delta".equals(e.name())).count();
        assertEquals(3, deltaCount);

        RecordedEvent verifyEvent = events.stream().filter(e -> "verify".equals(e.name())).findFirst().orElseThrow();
        assertEquals(2, verifyEvent.payload().get("verifiedRefs"));
        assertEquals(List.of(), verifyEvent.payload().get("unverifiedNumbers"));

        RecordedEvent doneEvent = events.get(events.size() - 1);
        SourceMetaDTO meta = (SourceMetaDTO) doneEvent.payload().get("sourceMeta");
        assertEquals("llm", meta.getMode());
        assertEquals(false, doneEvent.payload().get("sideEffect"));
        assertEquals(false, doneEvent.payload().get("interrupted"));
        assertEquals("授信总额 {{fact:total_quota}}，预警 {{fact:warning_count}}。", doneEvent.payload().get("fullText"));
    }

    @Test
    void buildStreamPayload_shouldExcludeUntrustedContextData() {
        LlmProperties props = baseProps("test-placeholder-key");
        AiDailyQuotaLimiter limiter = new AiDailyQuotaLimiter(null);
        AiExplainService explainService = new AiExplainService(props, limiter, objectMapper, factsBuilder, null, numberVerifier);
        AiChatStreamService streamService = new AiChatStreamService(
                props, limiter, factsBuilder, numberVerifier, explainService, objectMapper);

        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("解释最近一次预检结果");
        req.setContextData(Map.of(
                "verdict", "BLOCK",
                "allocationMode", "PRE_ALLOCATED",
                "maxPassingAmount", 250000
        ));

        Map<String, Object> payload = streamService.buildStreamPayload(req, "preflight", factsBuilder.build("chat", null, null));
        @SuppressWarnings("unchecked")
        List<Map<String, String>> messages = (List<Map<String, String>>) payload.get("messages");
        String userPrompt = messages.get(1).get("content");

        assertTrue(userPrompt.contains("服务端事实包"));
        assertTrue(userPrompt.contains("¥400,000.00"));
        assertFalse(userPrompt.contains("BLOCK"));
        assertFalse(userPrompt.contains("PRE_ALLOCATED"));
        assertFalse(userPrompt.contains("250000"));
    }

    @Test
    void streamErrorAfterDelta_shouldNotFallbackToTemplate() throws IOException {
        // 先发出一条有效 delta，再发出非法 JSON 触发流中断异常
        server.createContext("/nvidia/v1/chat/completions", exchange -> {
            String sse = "data: {\"choices\":[{\"delta\":{\"content\":\"授信总额 {{fact:total_quota}}，\"}}]}\n\n"
                    + "data: {BROKEN_JSON_MID_STREAM\n\n";
            byte[] body = sse.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("test-placeholder-key");
        AiDailyQuotaLimiter limiter = new AiDailyQuotaLimiter(null);
        AiExplainService explainService = new AiExplainService(props, limiter, objectMapper, factsBuilder, null, numberVerifier);
        AiChatStreamService streamService = new AiChatStreamService(
                props, limiter, factsBuilder, numberVerifier, explainService, objectMapper);

        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("解释最近一次预检结果");
        req.setContextData(Map.of("verdict", "WARN", "passCount", 2));

        List<RecordedEvent> events = new ArrayList<>();
        streamService.streamTo("u-mid-err", req, (name, payload) -> events.add(new RecordedEvent(name, payload)));

        assertEquals(1, events.stream().filter(e -> "delta".equals(e.name())).count());

        RecordedEvent generateErrStep = events.stream()
                .filter(e -> "step".equals(e.name()) && "generate".equals(e.payload().get("step")) && "error".equals(e.payload().get("status")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Expected generate step with status=error"));
        assertEquals("CLIENT_ERROR", generateErrStep.payload().get("reason"));

        RecordedEvent errorEvent = events.stream().filter(e -> "error".equals(e.name())).findFirst().orElseThrow();
        assertEquals(false, errorEvent.payload().get("fallback"));
        assertEquals(true, errorEvent.payload().get("interrupted"));

        RecordedEvent doneEvent = events.get(events.size() - 1);
        assertEquals(true, doneEvent.payload().get("interrupted"));
        assertEquals(true, doneEvent.payload().get("truncated"));
        assertEquals("授信总额 {{fact:total_quota}}，", doneEvent.payload().get("fullText"));
        assertFalse(String.valueOf(doneEvent.payload().get("fullText")).contains("基于给定预检数据"));

        SourceMetaDTO meta = (SourceMetaDTO) doneEvent.payload().get("sourceMeta");
        assertEquals("llm", meta.getMode());
        assertEquals("CLIENT_ERROR", meta.getDegradeReason());
    }

    @Test
    void upstreamHttp429_shouldEmitRateLimitedErrorAndFallback() throws IOException {
        server.createContext("/nvidia/v1/chat/completions", exchange -> {
            byte[] body = "{\"error\":\"rate limit\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(429, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("test-placeholder-key");
        AiDailyQuotaLimiter limiter = new AiDailyQuotaLimiter(null);
        AiExplainService explainService = new AiExplainService(props, limiter, objectMapper, factsBuilder, null, numberVerifier);
        AiChatStreamService streamService = new AiChatStreamService(
                props, limiter, factsBuilder, numberVerifier, explainService, objectMapper);

        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("解释最近一次预检结果");

        List<RecordedEvent> events = new ArrayList<>();
        streamService.streamTo("u-429", req, (name, payload) -> events.add(new RecordedEvent(name, payload)));

        RecordedEvent errorEvent = events.stream().filter(e -> "error".equals(e.name())).findFirst().orElseThrow();
        assertEquals("RATE_LIMITED", errorEvent.payload().get("reason"));
        assertEquals(true, errorEvent.payload().get("fallback"));

        RecordedEvent doneEvent = events.get(events.size() - 1);
        SourceMetaDTO meta = (SourceMetaDTO) doneEvent.payload().get("sourceMeta");
        assertEquals("fallback", meta.getMode());
        assertEquals("RATE_LIMITED", meta.getDegradeReason());
    }

    @Test
    void streamWithUnknownEntity_shouldBlockDeltaAndDegradeWithRealFacts() throws IOException {
        when(factsBuilder.build(any(), any(), any())).thenReturn(List.of(
                AiFactDTO.builder().id("total_quota").label("授信总额").rawValue(new BigDecimal("1708600000.00")).displayValue("¥1,708,600,000.00").unit("元").build(),
                AiFactDTO.builder().id("warning_count").label("存量预警数").rawValue(new BigDecimal("7")).displayValue("7 条").unit("条").build(),
                AiFactDTO.builder().id("warning_type_dist").label("存量预警类型分布").rawValue(new BigDecimal("7")).displayValue("财务 5 / 集中 1 / 质押 1").unit("条").build(),
                AiFactDTO.builder().id("warning_type_FINANCIAL").label("财务预警").rawValue(new BigDecimal("5")).displayValue("5 条").unit("条").build(),
                AiFactDTO.builder().id("warning_type_CONCENTRATION").label("集中预警").rawValue(new BigDecimal("1")).displayValue("1 条").unit("条").build(),
                AiFactDTO.builder().id("warning_type_PLEDGE").label("质押预警").rawValue(new BigDecimal("1")).displayValue("1 条").unit("条").build()
        ));

        server.createContext("/nvidia/v1/chat/completions", exchange -> {
            String sse = "data: {\"choices\":[{\"delta\":{\"content\":\"CUST9999 可用 13.83 亿\"},\"finish_reason\":\"stop\"}]}\n\n"
                    + "data: [DONE]\n\n";
            byte[] body = sse.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("test-placeholder-key");
        AiDailyQuotaLimiter limiter = new AiDailyQuotaLimiter(null);
        AiExplainService explainService = new AiExplainService(props, limiter, objectMapper, factsBuilder, null, numberVerifier);
        AiChatStreamService streamService = new AiChatStreamService(
                props, limiter, factsBuilder, numberVerifier, explainService, objectMapper);

        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("当前的可用额度是多少？");

        List<RecordedEvent> events = new ArrayList<>();
        streamService.streamTo("u-block-entity", req, (name, payload) -> events.add(new RecordedEvent(name, payload)));

        assertFalse(events.stream().anyMatch(e -> "delta".equals(e.name())),
                "Fabricated output must NEVER be emitted as SSE delta");

        RecordedEvent errorEvent = events.stream().filter(e -> "error".equals(e.name())).findFirst().orElseThrow();
        assertEquals(AiFactVerifier.REASON_UNKNOWN_ENTITY, errorEvent.payload().get("reason"));
        assertEquals(AiFactVerifier.BADGE_FACT_DEGRADED, errorEvent.payload().get("badge"));
        assertEquals(true, errorEvent.payload().get("fallback"));

        RecordedEvent doneEvent = events.get(events.size() - 1);
        SourceMetaDTO meta = (SourceMetaDTO) doneEvent.payload().get("sourceMeta");
        assertEquals("fallback", meta.getMode());
        assertEquals(AiFactVerifier.REASON_UNKNOWN_ENTITY, meta.getDegradeReason());
        assertEquals(AiFactVerifier.BADGE_FACT_DEGRADED, meta.getBadge());
        assertTrue(String.valueOf(doneEvent.payload().get("fullText")).contains("{{fact:warning_type_dist}}"));
        assertFalse(String.valueOf(doneEvent.payload().get("fullText")).contains("CUST9999"));
    }

    @Test
    void streamWithFabricatedOverdueAlertType_shouldBlockDeltaAndDegrade() throws IOException {
        when(factsBuilder.build(any(), any(), any())).thenReturn(List.of(
                AiFactDTO.builder().id("warning_count").label("存量预警数").rawValue(new BigDecimal("7")).displayValue("7 条").unit("条").build(),
                AiFactDTO.builder().id("warning_type_dist").label("存量预警类型分布").rawValue(new BigDecimal("7")).displayValue("财务 5 / 集中 1 / 质押 1").unit("条").build(),
                AiFactDTO.builder().id("warning_type_FINANCIAL").label("财务预警").rawValue(new BigDecimal("5")).displayValue("5 条").unit("条").build(),
                AiFactDTO.builder().id("warning_type_CONCENTRATION").label("集中预警").rawValue(new BigDecimal("1")).displayValue("1 条").unit("条").build(),
                AiFactDTO.builder().id("warning_type_PLEDGE").label("质押预警").rawValue(new BigDecimal("1")).displayValue("1 条").unit("条").build()
        ));

        server.createContext("/nvidia/v1/chat/completions", exchange -> {
            String sse = "data: {\"choices\":[{\"delta\":{\"content\":\"存量预警 7 条全部为逾期\"},\"finish_reason\":\"stop\"}]}\n\n"
                    + "data: [DONE]\n\n";
            byte[] body = sse.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("test-placeholder-key");
        AiDailyQuotaLimiter limiter = new AiDailyQuotaLimiter(null);
        AiExplainService explainService = new AiExplainService(props, limiter, objectMapper, factsBuilder, null, numberVerifier);
        AiChatStreamService streamService = new AiChatStreamService(
                props, limiter, factsBuilder, numberVerifier, explainService, objectMapper);

        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("预警类型分布是什么？");

        List<RecordedEvent> events = new ArrayList<>();
        streamService.streamTo("u-block-alert", req, (name, payload) -> events.add(new RecordedEvent(name, payload)));

        assertFalse(events.stream().anyMatch(e -> "delta".equals(e.name())));
        RecordedEvent doneEvent = events.get(events.size() - 1);
        SourceMetaDTO meta = (SourceMetaDTO) doneEvent.payload().get("sourceMeta");
        assertEquals("fallback", meta.getMode());
        assertEquals(AiFactVerifier.REASON_ALERT_TYPE_MISMATCH, meta.getDegradeReason());
        assertEquals(AiFactVerifier.BADGE_FACT_DEGRADED, meta.getBadge());
        assertFalse(String.valueOf(doneEvent.payload().get("fullText")).contains("逾期"));
    }
}
