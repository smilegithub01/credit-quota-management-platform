package com.bank.creditquota.service;

import com.bank.creditquota.config.LlmProperties;
import com.bank.creditquota.dto.AiExplainRequestDTO;
import com.bank.creditquota.dto.AiExplainResponseDTO;
import com.bank.creditquota.dto.AiFactDTO;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiExplainServiceTest {

    private HttpServer server;
    private int port;
    private ObjectMapper objectMapper;
    private AiFactsBuilder factsBuilder;

    @BeforeEach
    void setUp() throws IOException {
        objectMapper = new ObjectMapper();
        factsBuilder = mock(AiFactsBuilder.class);
        when(factsBuilder.build(any(), any(), any())).thenReturn(List.of(
                AiFactDTO.builder().id("available_quota").label("可用额度").unit("元")
                        .displayValue("¥500,000.00").rawValue(new BigDecimal("500000")).build()));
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

    private LlmProperties baseProps(String baseUrl) {
        LlmProperties props = new LlmProperties();
        props.setBaseUrl(baseUrl);
        props.setModel("qwen/qwen4-35b-a3b");
        props.setApiKey("test-placeholder-key");
        props.setDailyLimitPerUser(30);
        props.setTimeoutSeconds(1);
        props.setMaxTokens(600);
        props.setMaxOutputChars(120);
        return props;
    }

    private AiExplainRequestDTO samplePreflightRequest() {
        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("解释最近一次预检结果");
        req.setIntent("preflight");
        req.setRoleView("handler");
        req.setContextData(Map.of(
                "verdict", "BLOCK",
                "passCount", 3,
                "warnCount", 1,
                "blockCount", 1,
                "allocationMode", "SHARED",
                "maxPassingAmount", 500000,
                "rules", List.of(
                        Map.of("ruleCode", "PRODUCT_SINGLE_RATIO", "ruleName", "单笔比例上限", "status", "BLOCK")
                )
        ));
        return req;
    }

    @Test
    void timeout_shouldFallbackToTemplate() {
        server.createContext("/v1/chat/completions", exchange -> {
            try {
                Thread.sleep(2200);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setTimeoutSeconds(1);
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainResponseDTO resp = service.explain("u-timeout", samplePreflightRequest());

        assertEquals(AiExplainService.SOURCE_TEMPLATE, resp.getSource());
        assertEquals("TIMEOUT", resp.getFallbackReason());
        assertFalse(resp.isSideEffect());
        assertFalse(resp.getExplanation().contains("PRODUCT_SINGLE_RATIO"));
        assertFalse(resp.getExplanation().contains("BLOCK"));
        assertTrue(resp.getExplanation().contains("请以预检原文为准"));
    }

    @Test
    void http429_shouldFallbackToTemplate() {
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] body = "{\"error\":\"rate limit exceeded\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(429, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setTimeoutSeconds(5);
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainResponseDTO resp = service.explain("u-429", samplePreflightRequest());

        assertEquals(AiExplainService.SOURCE_TEMPLATE, resp.getSource());
        assertEquals("RATE_LIMITED", resp.getFallbackReason());
        assertFalse(resp.isSideEffect());
        assertNotNull(resp.getExplanation());
        assertFalse(resp.getExplanation().isBlank());
    }

    @Test
    void emptyResponse_shouldFallbackToTemplate() {
        server.createContext("/v1/chat/completions", exchange -> {
            String json = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"   \"}}]}";
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setTimeoutSeconds(5);
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainResponseDTO resp = service.explain("u-empty", samplePreflightRequest());

        assertEquals(AiExplainService.SOURCE_TEMPLATE, resp.getSource());
        assertEquals("EMPTY_RESPONSE", resp.getFallbackReason());
        assertFalse(resp.isSideEffect());
        assertTrue(resp.getExplanation().contains("可用额度 ¥500,000.00"));
    }

    @Test
    void overlyLongOutput_shouldBeSafelyTruncated() {
        String longContent = "规".repeat(300);
        server.createContext("/v1/chat/completions", exchange -> {
            String json = "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"role\":\"assistant\",\"content\":\""
                    + longContent + "\"}}],"
                    + "\"usage\":{\"prompt_tokens\":100,\"completion_tokens\":650,\"total_tokens\":750}}";
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setTimeoutSeconds(5);
        props.setMaxOutputChars(100);
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainResponseDTO resp = service.explain("u-long", samplePreflightRequest());

        assertEquals(AiExplainService.SOURCE_LLM, resp.getSource());
        assertTrue(resp.isTruncated());
        assertFalse(resp.isSideEffect());
        assertTrue(resp.getExplanation().contains("安全截断"));
        assertTrue(resp.getExplanation().length() <= 120);
        assertNotNull(resp.getUsage());
        assertEquals(650, resp.getUsage().getCompletionTokens());
    }

    @Test
    void emptyApiKey_shouldFallbackWithoutCallingRemote() {
        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setApiKey("");
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainResponseDTO resp = service.explain("u-nokey", samplePreflightRequest());

        assertEquals(AiExplainService.SOURCE_TEMPLATE, resp.getSource());
        assertEquals("API_KEY_NOT_CONFIGURED", resp.getFallbackReason());
        assertFalse(resp.isSideEffect());
    }

    @Test
    void dailyLimitExceeded_shouldFallbackToTemplate() {
        server.createContext("/v1/chat/completions", exchange -> {
            String json = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"结论正常\"}}],"
                    + "\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":5,\"total_tokens\":15}}";
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setTimeoutSeconds(5);
        props.setDailyLimitPerUser(1);
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainResponseDTO first = service.explain("u-limit", samplePreflightRequest());
        AiExplainResponseDTO second = service.explain("u-limit", samplePreflightRequest());

        assertEquals(AiExplainService.SOURCE_LLM, first.getSource());
        assertEquals(AiExplainService.SOURCE_TEMPLATE, second.getSource());
        assertEquals("DAILY_LIMIT_EXCEEDED", second.getFallbackReason());
    }

    @Test
    void nvidiaRequest_shouldCarryDisableThinkingKwargsAndGroundingPrompt() {
        AtomicReference<String> capturedBody = new AtomicReference<>("");
        server.createContext("/nvidia/v1/chat/completions", exchange -> {
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String json = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"已根据给定数据解读。\"}}]}";
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/nvidia/v1");
        props.setTimeoutSeconds(5);
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainResponseDTO resp = service.explain("u-nvidia", samplePreflightRequest());

        assertEquals(AiExplainService.SOURCE_LLM, resp.getSource());
        assertTrue(capturedBody.get().contains("\"enable_thinking\":false"));
        assertTrue(capturedBody.get().contains("只能引用给定结构化数据中的数字和规则编号"));
        assertTrue(capturedBody.get().contains("\"max_tokens\":600"));
    }

    @Test
    void wrongNumberInLlmOutput_shouldFallbackToNumberMismatch() {
        AtomicInteger calls = new AtomicInteger(0);
        server.createContext("/v1/chat/completions", exchange -> {
            calls.incrementAndGet();
            String json = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"最大可通过金额为 5.0 亿元。\"}}]}";
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setTimeoutSeconds(15);
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainResponseDTO resp = service.explain("u-mismatch", samplePreflightRequest());

        assertEquals(2, calls.get());
        assertEquals(AiExplainService.SOURCE_TEMPLATE, resp.getSource());
        assertEquals(AiExplainService.DEGRADE_NUMBER_MISMATCH, resp.getFallbackReason());
        assertNull(resp.getUnverifiedNumbers(), "拦截明细不得回显给客户端");
        assertFalse(resp.isSideEffect());
    }

    @Test
    void explainRetrySucceedsAfterFirstNumberMismatch() {
        AtomicInteger calls = new AtomicInteger(0);
        AtomicReference<String> secondRequestBody = new AtomicReference<>("");
        server.createContext("/v1/chat/completions", exchange -> {
            int n = calls.incrementAndGet();
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (n == 2) {
                secondRequestBody.set(reqBody);
            }
            String content = (n == 1) ? "最大可通过金额为 5.0 亿元。" : "可用额度为 ¥500,000.00。";
            String json = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"" + content + "\"}}]}";
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setTimeoutSeconds(15);
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainResponseDTO resp = service.explain("u-retry-ok", samplePreflightRequest());

        assertEquals(2, calls.get());
        assertTrue(secondRequestBody.get().contains("5.0"), "Retry prompt must mention blocked token");
        assertEquals(AiExplainService.SOURCE_LLM, resp.getSource());
        assertNull(resp.getUnverifiedNumbers());
        assertFalse(resp.isSideEffect());
    }

    @Test
    void explainSkipsRetryWhenRemainingBudgetBelowThreshold() {
        AtomicInteger calls = new AtomicInteger(0);
        AtomicLong nowMs = new AtomicLong(2_000_000L);
        server.createContext("/v1/chat/completions", exchange -> {
            calls.incrementAndGet();
            // Simulate 11s elapsed during 1st call -> remaining budget 4s < 5s
            nowMs.addAndGet(11_000L);
            String json = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"最大可通过金额为 5.0 亿元。\"}}]}";
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setTimeoutSeconds(15);
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier(), nowMs::get);

        AiExplainResponseDTO resp = service.explain("u-budget-skip", samplePreflightRequest());

        assertEquals(1, calls.get());
        assertEquals(AiExplainService.SOURCE_TEMPLATE, resp.getSource());
        assertEquals(AiExplainService.DEGRADE_NUMBER_MISMATCH, resp.getFallbackReason());
        assertNull(resp.getUnverifiedNumbers(), "拦截明细不得回显给客户端");
    }

    @Test
    void unknownEntityCust9999_shouldInterceptAndDegradeWithBadge() {
        server.createContext("/v1/chat/completions", exchange -> {
            String json = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"客户 CUST9999 当前可用 13.83 亿元。\"}}]}";
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setTimeoutSeconds(1); // skip retry to assert direct degrade
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("当前的可用额度是多少？");
        req.setIntent("summary");
        req.setContextData(Map.of(
                "totalQuota", "1708600000.00",
                "usedQuota", "500000000.00",
                "usageRate", "29.26%",
                "customerCount", 12,
                "pendingApprovals", 1,
                "unhandledWarnings", 7
        ));

        AiExplainResponseDTO resp = service.explain("u-cust9999", req);

        assertEquals(AiExplainService.SOURCE_TEMPLATE, resp.getSource());
        assertEquals(AiExplainService.DEGRADE_UNKNOWN_ENTITY, resp.getFallbackReason());
        assertEquals(AiExplainService.DEGRADE_UNKNOWN_ENTITY, resp.getReason());
        assertEquals(AiExplainService.BADGE_FACT_DEGRADED, resp.getBadge());
        assertFalse(resp.getExplanation().contains("CUST9999"));
        assertFalse(resp.getExplanation().contains("13.83"));
        assertNull(resp.getUnverifiedNumbers());
    }

    @Test
    void fabricatedAlertTypeOverdue_shouldInterceptAndQuoteRealDistribution() {
        server.createContext("/v1/chat/completions", exchange -> {
            String json = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"当前存量预警全称「逾期」，共 7 条。\"}}]}";
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setTimeoutSeconds(1);
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("当前存量预警有哪些类型？");
        req.setIntent("summary");
        req.setContextData(Map.of("warningTypeCounts", Map.of("OVERDUE", 7)));
        when(factsBuilder.build(any(), any(), any())).thenReturn(List.of(
                AiFactDTO.builder().id("warning_type_dist").label("存量预警类型分布")
                        .displayValue("财务 5 / 集中 1 / 质押 1").unit("条").build()));

        AiExplainResponseDTO resp = service.explain("u-alert-type", req);

        assertEquals(AiExplainService.SOURCE_TEMPLATE, resp.getSource());
        assertEquals(AiExplainService.DEGRADE_ALERT_TYPE_MISMATCH, resp.getFallbackReason());
        assertEquals(AiExplainService.BADGE_FACT_DEGRADED, resp.getBadge());
        assertTrue(resp.getExplanation().contains("财务 5 / 集中 1 / 质押 1"));
        assertFalse(resp.getExplanation().contains("逾期"));
    }

    @Test
    void contradictoryMarginExposure_shouldInterceptAndQuoteAuthoritativeExposure() {
        server.createContext("/v1/chat/completions", exchange -> {
            String json = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"预检结论通过，保证金敞口为 1400万。\"}}]}";
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setTimeoutSeconds(1);
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("解释预检保证金敞口");
        req.setIntent("preflight");
        req.setContextData(Map.of("customerId", "CUST0001", "availableExposure", "1400万"));
        when(factsBuilder.build("explain", "CUST0001", null)).thenReturn(List.of(
                AiFactDTO.builder().id("available_quota").label("可用额度").unit("元")
                        .displayValue("¥29,000,000.00").rawValue(new BigDecimal("29000000")).build(),
                AiFactDTO.builder().id("nominal_occupied").label("名义金额").unit("元")
                        .displayValue("¥50,000,000.00").rawValue(new BigDecimal("50000000")).build(),
                AiFactDTO.builder().id("mitigant_deducted").label("低风险缓释").unit("元")
                        .displayValue("¥21,000,000.00").rawValue(new BigDecimal("21000000")).build()));

        AiExplainResponseDTO resp = service.explain("u-margin", req);

        assertEquals(AiExplainService.SOURCE_TEMPLATE, resp.getSource());
        assertEquals(AiExplainService.DEGRADE_NUMBER_MISMATCH, resp.getFallbackReason());
        assertEquals(AiExplainService.BADGE_FACT_DEGRADED, resp.getBadge());
        assertTrue(resp.getExplanation().contains("¥29,000,000.00"));
        assertTrue(resp.getExplanation().contains("名义金额 ¥50,000,000.00；低风险缓释 ¥21,000,000.00"));
        assertFalse(resp.getExplanation().contains("1400"));
    }

    @Test
    void validLlmExplainMatchingAllFacts_shouldPassWithoutDegrade() {
        server.createContext("/v1/chat/completions", exchange -> {
            String json = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"客户 CUST0001 预检结论 PASS，可用敞口 ¥29,000,000.00。\"}}]}";
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        LlmProperties props = baseProps("http://127.0.0.1:" + port + "/v1");
        props.setTimeoutSeconds(5);
        AiExplainService service = new AiExplainService(props, new AiDailyQuotaLimiter(null), objectMapper, factsBuilder, null, new AiNumberVerifier());

        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("解释预检结果");
        req.setIntent("preflight");
        req.setContextData(Map.of("customerId", "CUST0001", "availableExposure", "1400万"));
        when(factsBuilder.build("explain", "CUST0001", null)).thenReturn(List.of(
                AiFactDTO.builder().id("available_exposure").label("可用敞口").unit("元")
                        .source("customerId=CUST0001").displayValue("¥29,000,000.00")
                        .rawValue(new BigDecimal("29000000")).build(),
                AiFactDTO.builder().id("latest_precheck_decision").label("最新预检结论").displayValue("PASS").build()));

        AiExplainResponseDTO resp = service.explain("u-clean", req);

        assertEquals(AiExplainService.SOURCE_LLM, resp.getSource());
        assertNull(resp.getFallbackReason());
        assertNull(resp.getBadge());
        assertTrue(resp.getExplanation().contains("CUST0001"));
    }
}
