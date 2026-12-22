package com.bank.creditquota.service;

import com.bank.creditquota.config.LlmProperties;
import com.bank.creditquota.dto.AiDraftReviewRequestDTO;
import com.bank.creditquota.dto.AiDraftReviewResponseDTO;
import com.bank.creditquota.dto.AiFactDTO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.Map;
import java.util.concurrent.Flow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiDraftReviewServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private LlmProperties properties;
    private AiDailyQuotaLimiter quotaLimiter;
    private AiFactsBuilder factsBuilder;
    private AiDraftReviewService service;

    @BeforeEach
    void setUp() {
        properties = new LlmProperties();
        properties.setApiKey(""); // 默认模拟未配置 Key，走确定性兜底模板
        properties.setDailyLimitPerUser(50);
        properties.setTimeoutSeconds(5);

        quotaLimiter = Mockito.mock(AiDailyQuotaLimiter.class);
        factsBuilder = Mockito.mock(AiFactsBuilder.class);
        when(factsBuilder.build(any(), any(), any())).thenReturn(sampleFacts());

        service = new AiDraftReviewService(properties, quotaLimiter, factsBuilder, objectMapper);
    }

    @Test
    void monitoringTemplateFallbackContainsFiveSectionsAndRealNumbers() {
        AiDraftReviewRequestDTO req = AiDraftReviewRequestDTO.builder()
                .templateType("monitoring")
                .build();

        AiDraftReviewResponseDTO res = service.generateDraft("viewer1", req);

        assertFalse(res.isSideEffect());
        assertEquals("monitoring", res.getTemplateType());
        assertEquals("fallback", res.getSourceMeta().getMode());
        assertEquals("API_KEY_NOT_CONFIGURED", res.getSourceMeta().getDegradeReason());
        assertEquals(5, res.getSections().size());
        assertTrue(res.getDraftText().contains("一、结论建议"));
        assertTrue(res.getDraftText().contains("二、核心指标核对"));
        assertTrue(res.getDraftText().contains("三、主要风险与预警点"));
        assertTrue(res.getDraftText().contains("四、缓释及后续动作"));
        assertTrue(res.getDraftText().contains("五、数据依据与时点"));
        assertTrue(res.getDraftText().contains("[待人工补充]"));
        assertTrue(res.getDraftText().contains("¥1,000,000.00"));
        assertTrue(res.getDraftText().contains("60.00%"));
        assertNotNull(res.getWatermark());
        assertTrue(res.getWatermark().contains("AI 审查意见草稿"));
    }

    @Test
    void warningTemplateHighlightsWarningCount() {
        AiDraftReviewRequestDTO req = AiDraftReviewRequestDTO.builder()
                .templateType("warning")
                .customerId("CUST-001")
                .build();

        AiDraftReviewResponseDTO res = service.generateDraft("viewer1", req);

        assertFalse(res.isSideEffect());
        assertEquals("warning", res.getTemplateType());
        assertEquals("fallback", res.getSourceMeta().getMode());
        assertEquals(5, res.getSections().size());
        assertTrue(res.getDraftText().contains("CUST-001"));
        assertTrue(res.getDraftText().contains("3 条"));
        assertTrue(res.getDraftText().contains("预警处置建议"));
    }

    @Test
    void scenarioTemplateIncludesScenarioSnapshotDetails() {
        AiDraftReviewRequestDTO req = AiDraftReviewRequestDTO.builder()
                .templateType("scenario")
                .scenarioSnapshot(Map.of(
                        "totalQuota", "1200000",
                        "usedQuota", "600000",
                        "usageRate", "50.0%",
                        "waterline", "正常",
                        "overLimit", false
                ))
                .build();

        AiDraftReviewResponseDTO res = service.generateDraft("viewer1", req);

        assertFalse(res.isSideEffect());
        assertEquals("scenario", res.getTemplateType());
        assertEquals("fallback", res.getSourceMeta().getMode());
        assertEquals(5, res.getSections().size());
        assertTrue(res.getDraftText().contains("沙箱测算快照"));
        assertTrue(res.getDraftText().contains("1200000"));
        assertTrue(res.getDraftText().contains("50.0%"));
        assertTrue(res.getDraftText().contains("未超额"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void nvidiaRequestIncludesJsonSchemaAndDisablesThinkingAndParsesStructuredJson() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setBaseUrl("https://integrate.api.nvidia.com/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);

        String structuredContent = objectMapper.writeValueAsString(Map.of(
                AiDraftReviewService.FIELD_CONCLUSION, "当前整体使用率 60.00%，建议持续监测。",
                AiDraftReviewService.FIELD_CORE_METRICS, "总额 ¥1,000,000.00，已用 ¥600,000.00。",
                AiDraftReviewService.FIELD_RISKS, "存量预警 3 条，距 80% 预警线余量 ¥200,000.00。",
                AiDraftReviewService.FIELD_MITIGATION, "补充核实客户现金流：[待人工补充]。",
                AiDraftReviewService.FIELD_DATA_BASIS, "基于 UQMS 只读事实包快照。"
        ));
        String apiResponse = objectMapper.writeValueAsString(Map.of(
                "choices", List.of(Map.of(
                        "finish_reason", "stop",
                        "message", Map.of("content", structuredContent)
                ))
        ));

        HttpClient mockClient = Mockito.mock(HttpClient.class);
        HttpResponse<String> mockResp = Mockito.mock(HttpResponse.class);
        when(mockResp.statusCode()).thenReturn(200);
        when(mockResp.body()).thenReturn(apiResponse);
        ArgumentCaptor<HttpRequest> reqCaptor = ArgumentCaptor.forClass(HttpRequest.class);
        when(mockClient.send(reqCaptor.capture(), any(HttpResponse.BodyHandler.class))).thenReturn(mockResp);

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient);
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder().templateType("monitoring").build());

        assertFalse(res.isSideEffect());
        assertEquals("llm", res.getSourceMeta().getMode());
        assertEquals("qwen/qwen4-35b-a3b", res.getSourceMeta().getModel());
        assertEquals(5, res.getSections().size());
        assertEquals(AiDraftTemplates.SEC_1, res.getSections().get(0).getTitle());
        assertEquals(AiDraftTemplates.SEC_2, res.getSections().get(1).getTitle());
        assertEquals(AiDraftTemplates.SEC_3, res.getSections().get(2).getTitle());
        assertEquals(AiDraftTemplates.SEC_4, res.getSections().get(3).getTitle());
        assertEquals(AiDraftTemplates.SEC_5, res.getSections().get(4).getTitle());
        assertTrue(res.getSections().get(3).getContent().contains("[待人工补充]"));
        assertTrue(res.getDraftText().contains("基于 UQMS 只读事实包快照。"));

        JsonNode reqBody = objectMapper.readTree(readRequestBody(reqCaptor.getValue()));
        assertEquals("qwen/qwen4-35b-a3b", reqBody.path("model").asText());
        assertFalse(reqBody.path("chat_template_kwargs").path("enable_thinking").asBoolean(true));
        JsonNode rf = reqBody.path("response_format");
        assertEquals("json_schema", rf.path("type").asText());
        assertTrue(rf.path("json_schema").path("strict").asBoolean(false));
        assertFalse(rf.path("json_schema").path("schema").path("additionalProperties").asBoolean(true));
        JsonNode required = rf.path("json_schema").path("schema").path("required");
        assertEquals(5, required.size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void malformedJsonContentFallsBackSafelyToDeterministicTemplate() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setBaseUrl("https://integrate.api.nvidia.com/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);

        String apiResponse = objectMapper.writeValueAsString(Map.of(
                "choices", List.of(Map.of(
                        "finish_reason", "stop",
                        "message", Map.of("content", "{\"conclusion\":\"只输出了一半")
                ))
        ));

        HttpClient mockClient = Mockito.mock(HttpClient.class);
        HttpResponse<String> mockResp = Mockito.mock(HttpResponse.class);
        when(mockResp.statusCode()).thenReturn(200);
        when(mockResp.body()).thenReturn(apiResponse);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResp);

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient);
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder().templateType("monitoring").build());

        assertFalse(res.isSideEffect());
        assertEquals("fallback", res.getSourceMeta().getMode());
        assertEquals(AiDraftReviewService.DEGRADE_INCOMPLETE_OUTPUT, res.getSourceMeta().getDegradeReason());
        assertEquals(5, res.getSections().size());
        assertTrue(res.getDraftText().contains("[待人工补充]"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void http400RetriesWithoutResponseFormatAndFallsBackToPlainTextParsing() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setBaseUrl("https://integrate.api.nvidia.com/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);

        HttpResponse<String> errResp = Mockito.mock(HttpResponse.class);
        when(errResp.statusCode()).thenReturn(400);
        when(errResp.body()).thenReturn("{\"error\":\"response_format not supported\"}");

        String plainText = "一、结论建议\n整体使用率 60.00%。\n"
                + "二、核心指标核对\n总额 ¥1,000,000.00。\n"
                + "三、主要风险与预警点\n存量预警 3 条。\n"
                + "四、缓释及后续动作\n请核查：[待人工补充]。\n"
                + "五、数据依据与时点\n基于 UQMS 只读事实包。";
        String okBody = objectMapper.writeValueAsString(Map.of(
                "choices", List.of(Map.of(
                        "finish_reason", "stop",
                        "message", Map.of("content", plainText)
                ))
        ));
        HttpResponse<String> okResp = Mockito.mock(HttpResponse.class);
        when(okResp.statusCode()).thenReturn(200);
        when(okResp.body()).thenReturn(okBody);

        HttpClient mockClient = Mockito.mock(HttpClient.class);
        ArgumentCaptor<HttpRequest> reqCaptor = ArgumentCaptor.forClass(HttpRequest.class);
        when(mockClient.send(reqCaptor.capture(), any(HttpResponse.BodyHandler.class)))
                .thenReturn(errResp, okResp);

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient);
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder().templateType("monitoring").build());

        verify(mockClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        assertFalse(res.isSideEffect());
        assertEquals("llm", res.getSourceMeta().getMode());
        assertEquals(5, res.getSections().size());
        assertTrue(res.getDraftText().contains("[待人工补充]"));

        List<HttpRequest> sent = reqCaptor.getAllValues();
        JsonNode firstBody = objectMapper.readTree(readRequestBody(sent.get(0)));
        JsonNode secondBody = objectMapper.readTree(readRequestBody(sent.get(1)));
        assertTrue(firstBody.has("response_format"));
        assertFalse(secondBody.has("response_format"));
        assertFalse(secondBody.path("chat_template_kwargs").path("enable_thinking").asBoolean(true));
    }

    @Test
    @SuppressWarnings("unchecked")
    void http400OnBothAttemptsFallsBackToTemplateWithoutThrowing() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setBaseUrl("https://integrate.api.nvidia.com/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);

        HttpResponse<String> errResp = Mockito.mock(HttpResponse.class);
        when(errResp.statusCode()).thenReturn(400);
        when(errResp.body()).thenReturn("{\"error\":\"bad request\"}");

        HttpClient mockClient = Mockito.mock(HttpClient.class);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(errResp, errResp);

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient);
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder().templateType("monitoring").build());

        assertFalse(res.isSideEffect());
        assertEquals("fallback", res.getSourceMeta().getMode());
        assertEquals("HTTP_400", res.getSourceMeta().getDegradeReason());
        assertEquals(5, res.getSections().size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void truncatedAtFourthSectionFallsBackToCompleteFiveSections() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setBaseUrl("http://localhost:8080/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);

        HttpClient mockClient = Mockito.mock(HttpClient.class);
        HttpResponse<String> mockResp = Mockito.mock(HttpResponse.class);
        String truncatedJson = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\""
                + "一、结论建议\\n建议关注。\\n"
                + "二、核心指标核对\\n总额 ¥1,000,000.00。\\n"
                + "三、主要风险与预警点\\n存量预警 3 条。\\n"
                + "四、缓释及后续动作\\n需进一步核实"
                + "\"}}]}";
        when(mockResp.statusCode()).thenReturn(200);
        when(mockResp.body()).thenReturn(truncatedJson);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResp);

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient);
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder().templateType("monitoring").build());

        assertFalse(res.isSideEffect());
        assertEquals("fallback", res.getSourceMeta().getMode());
        assertEquals(AiDraftReviewService.DEGRADE_INCOMPLETE_OUTPUT, res.getSourceMeta().getDegradeReason());
        assertEquals(5, res.getSections().size());
        assertTrue(res.getDraftText().contains("五、数据依据与时点"));
        assertTrue(res.getDraftText().contains("[待人工补充]"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void finishReasonLengthTriggersFallbackToFiveSections() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setBaseUrl("http://localhost:8080/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);

        HttpClient mockClient = Mockito.mock(HttpClient.class);
        HttpResponse<String> mockResp = Mockito.mock(HttpResponse.class);
        String lengthJson = "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\""
                + "一、结论建议\\nok\\n"
                + "二、核心指标核对\\nok\\n"
                + "三、主要风险与预警点\\nok\\n"
                + "四、缓释及后续动作\\n[待人工补充]\\n"
                + "五、数据依据与时点\\n半截"
                + "\"}}]}";
        when(mockResp.statusCode()).thenReturn(200);
        when(mockResp.body()).thenReturn(lengthJson);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResp);

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient);
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder().templateType("monitoring").build());

        assertEquals("fallback", res.getSourceMeta().getMode());
        assertEquals(AiDraftReviewService.DEGRADE_INCOMPLETE_OUTPUT, res.getSourceMeta().getDegradeReason());
        assertEquals(5, res.getSections().size());
        assertTrue(res.getDraftText().contains("五、数据依据与时点"));
        assertTrue(res.getDraftText().contains("[待人工补充]"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void completeFiveSectionsWithPlaceholderPreservesLlmMode() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setBaseUrl("http://localhost:8080/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);

        HttpClient mockClient = Mockito.mock(HttpClient.class);
        HttpResponse<String> mockResp = Mockito.mock(HttpResponse.class);
        String fullJson = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\""
                + "一、结论建议\\n当前整体使用率 60.00%，建议持续监测。\\n"
                + "二、核心指标核对\\n总额 ¥1,000,000.00，已用 ¥600,000.00。\\n"
                + "三、主要风险与预警点\\n存量预警 3 条。\\n"
                + "四、缓释及后续动作\\n核实经营情况：[待人工补充]。\\n"
                + "五、数据依据与时点\\n基于 UQMS 只读事实包。"
                + "\"}}]}";
        when(mockResp.statusCode()).thenReturn(200);
        when(mockResp.body()).thenReturn(fullJson);
        ArgumentCaptor<HttpRequest> reqCaptor = ArgumentCaptor.forClass(HttpRequest.class);
        when(mockClient.send(reqCaptor.capture(), any(HttpResponse.BodyHandler.class))).thenReturn(mockResp);

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient);
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder().templateType("monitoring").build());

        assertFalse(res.isSideEffect());
        assertEquals("llm", res.getSourceMeta().getMode());
        assertEquals(5, res.getSections().size());
        assertTrue(res.getDraftText().contains("[待人工补充]"));
        assertTrue(res.getDraftText().contains("基于 UQMS 只读事实包。"));
        assertEquals(1200, properties.getDraftMaxTokens());
        assertEquals(3200, properties.getDraftMaxOutputChars());
    }

    private String readRequestBody(HttpRequest request) {
        StringBuilder sb = new StringBuilder();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<>() {
            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(ByteBuffer item) {
                sb.append(StandardCharsets.UTF_8.decode(item));
            }

            @Override
            public void onError(Throwable throwable) {
                throw new RuntimeException(throwable);
            }

            @Override
            public void onComplete() {
            }
        });
        return sb.toString();
    }

    private List<AiFactDTO> sampleFacts() {
        return List.of(
                AiFactDTO.builder().id("total_quota").label("授信总额")
                        .displayValue("¥1,000,000.00").rawValue(new BigDecimal("1000000.00")).unit("元").build(),
                AiFactDTO.builder().id("used_quota").label("已用额度")
                        .displayValue("¥600,000.00").rawValue(new BigDecimal("600000.00")).unit("元").build(),
                AiFactDTO.builder().id("available_quota").label("可用额度")
                        .displayValue("¥400,000.00").rawValue(new BigDecimal("400000.00")).unit("元").build(),
                AiFactDTO.builder().id("usage_rate").label("额度使用率")
                        .displayValue("60.00%").rawValue(new BigDecimal("60.00")).unit("%").build(),
                AiFactDTO.builder().id("warning_count").label("存量预警数")
                        .displayValue("3 条").rawValue(new BigDecimal("3")).unit("条").build(),
                AiFactDTO.builder().id("headroom_60").label("距 60% 关注线余量")
                        .displayValue("¥0.00").rawValue(new BigDecimal("0.00")).unit("元").build(),
                AiFactDTO.builder().id("headroom_80").label("距 80% 预警线余量")
                        .displayValue("¥200,000.00").rawValue(new BigDecimal("200000.00")).unit("元").build()
        );
    }

    @Test
    @SuppressWarnings("unchecked")
    void structuredJsonWithWrongUnitConversionDegradesToNumberMismatch() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setTimeoutSeconds(15);
        properties.setBaseUrl("https://integrate.api.nvidia.com/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);
        when(factsBuilder.build(any(), any(), any())).thenReturn(incidentFacts());

        String structuredContent = objectMapper.writeValueAsString(Map.of(
                AiDraftReviewService.FIELD_CONCLUSION, "当前整体使用率 25.61%，建议持续监测。",
                AiDraftReviewService.FIELD_CORE_METRICS, "总额 2.55 亿元，已用 0.65 亿元，可用 1.90 亿元，客户 18 户。",
                AiDraftReviewService.FIELD_RISKS, "距 60% 关注线余量 0.88 亿元，距 80% 预警线余量 1.39 亿元。",
                AiDraftReviewService.FIELD_MITIGATION, "核实客户经营情况：[待人工补充]。",
                AiDraftReviewService.FIELD_DATA_BASIS, "基于 UQMS 只读事实包。"
        ));
        String apiResponse = objectMapper.writeValueAsString(Map.of(
                "choices", List.of(Map.of(
                        "finish_reason", "stop",
                        "message", Map.of("content", structuredContent)
                ))
        ));

        HttpClient mockClient = Mockito.mock(HttpClient.class);
        HttpResponse<String> mockResp = Mockito.mock(HttpResponse.class);
        when(mockResp.statusCode()).thenReturn(200);
        when(mockResp.body()).thenReturn(apiResponse);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResp);

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient, new AiNumberVerifier());
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder().templateType("monitoring").build());

        assertFalse(res.isSideEffect());
        assertEquals("fallback", res.getSourceMeta().getMode());
        verify(mockClient, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        assertEquals(AiDraftReviewService.DEGRADE_NUMBER_MISMATCH, res.getSourceMeta().getDegradeReason());
        assertNotNull(res.getSourceMeta().getUnverifiedNumbers());
        assertFalse(res.getSourceMeta().getUnverifiedNumbers().isEmpty());
        assertTrue(res.getSourceMeta().getUnverifiedNumbers().stream().anyMatch(s -> s.contains("2.55")));
        assertEquals(5, res.getSections().size());
        assertTrue(res.getDraftText().contains("[待人工补充]"));
        assertTrue(res.getDraftText().contains("¥2,554,600,000.00"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void structuredJsonCopyingYuanDisplayValuePassesVerifierInLlmMode() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setBaseUrl("https://integrate.api.nvidia.com/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);
        when(factsBuilder.build(any(), any(), any())).thenReturn(incidentFacts());

        String structuredContent = objectMapper.writeValueAsString(Map.of(
                AiDraftReviewService.FIELD_CONCLUSION, "当前整体使用率 25.61%，建议持续监测。",
                AiDraftReviewService.FIELD_CORE_METRICS, "总额 ¥2,554,600,000.00，已用 ¥654,253,247.00，可用 ¥1,900,346,753.00，客户 18 户。",
                AiDraftReviewService.FIELD_RISKS, "距 60% 关注线余量 ¥878,506,753.00，距 80% 预警线余量 ¥1,389,426,753.00。",
                AiDraftReviewService.FIELD_MITIGATION, "补充核实客户现金流：[待人工补充]。",
                AiDraftReviewService.FIELD_DATA_BASIS, "基于 UQMS 只读事实包。"
        ));
        String apiResponse = objectMapper.writeValueAsString(Map.of(
                "choices", List.of(Map.of(
                        "finish_reason", "stop",
                        "message", Map.of("content", structuredContent)
                ))
        ));

        HttpClient mockClient = Mockito.mock(HttpClient.class);
        HttpResponse<String> mockResp = Mockito.mock(HttpResponse.class);
        when(mockResp.statusCode()).thenReturn(200);
        when(mockResp.body()).thenReturn(apiResponse);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResp);

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient, new AiNumberVerifier());
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder().templateType("monitoring").build());

        assertFalse(res.isSideEffect());
        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        assertEquals("llm", res.getSourceMeta().getMode());
        assertNull(res.getSourceMeta().getUnverifiedNumbers());
        assertEquals(5, res.getSections().size());
        assertTrue(res.getDraftText().contains("¥2,554,600,000.00"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void plainTextRetryPathWithWrongConversionDegradesToNumberMismatch() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setTimeoutSeconds(15);
        properties.setBaseUrl("https://integrate.api.nvidia.com/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);
        when(factsBuilder.build(any(), any(), any())).thenReturn(incidentFacts());

        HttpResponse<String> errResp = Mockito.mock(HttpResponse.class);
        when(errResp.statusCode()).thenReturn(400);
        when(errResp.body()).thenReturn("{\"error\":\"response_format not supported\"}");

        String plainText = "一、结论建议\n整体使用率 25.61%。\n"
                + "二、核心指标核对\n总额 2.55 亿元。\n"
                + "三、主要风险与预警点\n存量客户 18 户。\n"
                + "四、缓释及后续动作\n请核查：[待人工补充]。\n"
                + "五、数据依据与时点\n基于 UQMS 只读事实包。";
        String okBody = objectMapper.writeValueAsString(Map.of(
                "choices", List.of(Map.of(
                        "finish_reason", "stop",
                        "message", Map.of("content", plainText)
                ))
        ));
        HttpResponse<String> okResp = Mockito.mock(HttpResponse.class);
        when(okResp.statusCode()).thenReturn(200);
        when(okResp.body()).thenReturn(okBody);

        HttpClient mockClient = Mockito.mock(HttpClient.class);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(errResp, okResp);

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient, new AiNumberVerifier());
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder().templateType("monitoring").build());

        // 1st structured JSON -> 400 format rejection, 2nd plain text -> blocked, 3rd plain text retry -> still blocked
        verify(mockClient, times(3)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        assertFalse(res.isSideEffect());
        assertEquals("fallback", res.getSourceMeta().getMode());
        assertEquals(AiDraftReviewService.DEGRADE_NUMBER_MISMATCH, res.getSourceMeta().getDegradeReason());
        assertNotNull(res.getSourceMeta().getUnverifiedNumbers());
        assertFalse(res.getSourceMeta().getUnverifiedNumbers().isEmpty());
        assertEquals(5, res.getSections().size());
        assertTrue(res.getDraftText().contains("[待人工补充]"));
    }

    @Test
    void numberVerifierAllowsAccurateYiConversion() {
        AiNumberVerifier verifier = new AiNumberVerifier();
        AiNumberVerifier.VerificationResult result = verifier.verify("授信总额 25.55 亿元。", incidentFacts());
        assertTrue(result.unverifiedNumbers().isEmpty(),
                "Accurate conversion 25.55 亿 should not be blocked, got: " + result.unverifiedNumbers());
        assertTrue(result.invalidRefs().isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    void scenarioSnapshotNumbersAreAcceptedByVerifierWithoutFalsePositive() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setBaseUrl("https://integrate.api.nvidia.com/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);

        String structuredContent = objectMapper.writeValueAsString(Map.of(
                AiDraftReviewService.FIELD_CONCLUSION, "测算使用率 50.0%，未超额。",
                AiDraftReviewService.FIELD_CORE_METRICS, "沙箱总额 ¥1,200,000.00，正式总额 ¥1,000,000.00。",
                AiDraftReviewService.FIELD_RISKS, "存量预警 3 条。",
                AiDraftReviewService.FIELD_MITIGATION, "进一步核查：[待人工补充]。",
                AiDraftReviewService.FIELD_DATA_BASIS, "基于 scenarioSnapshot 与只读事实包。"
        ));
        String apiResponse = objectMapper.writeValueAsString(Map.of(
                "choices", List.of(Map.of(
                        "finish_reason", "stop",
                        "message", Map.of("content", structuredContent)
                ))
        ));

        HttpClient mockClient = Mockito.mock(HttpClient.class);
        HttpResponse<String> mockResp = Mockito.mock(HttpResponse.class);
        when(mockResp.statusCode()).thenReturn(200);
        when(mockResp.body()).thenReturn(apiResponse);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResp);

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient, new AiNumberVerifier());
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder()
                        .templateType("scenario")
                        .scenarioSnapshot(Map.of("totalQuota", "1200000", "usageRate", "50.0%"))
                        .build());

        assertEquals("llm", res.getSourceMeta().getMode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void structuredJsonRetrySucceedsAfterFirstNumberMismatch() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setTimeoutSeconds(15);
        properties.setBaseUrl("https://integrate.api.nvidia.com/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);
        when(factsBuilder.build(any(), any(), any())).thenReturn(incidentFacts());

        String badContent = objectMapper.writeValueAsString(Map.of(
                AiDraftReviewService.FIELD_CONCLUSION, "当前整体使用率 25.61%，建议持续监测。",
                AiDraftReviewService.FIELD_CORE_METRICS, "总额 2.55 亿元，已用 0.65 亿元。",
                AiDraftReviewService.FIELD_RISKS, "客户 18 户。",
                AiDraftReviewService.FIELD_MITIGATION, "核实客户经营情况：[待人工补充]。",
                AiDraftReviewService.FIELD_DATA_BASIS, "基于 UQMS 只读事实包。"
        ));
        String goodContent = objectMapper.writeValueAsString(Map.of(
                AiDraftReviewService.FIELD_CONCLUSION, "当前整体使用率 25.61%，建议持续监测。",
                AiDraftReviewService.FIELD_CORE_METRICS, "总额 ¥2,554,600,000.00，已用 ¥654,253,247.00，可用 ¥1,900,346,753.00，客户 18 户。",
                AiDraftReviewService.FIELD_RISKS, "距 60% 关注线余量 ¥878,506,753.00，距 80% 预警线余量 ¥1,389,426,753.00。",
                AiDraftReviewService.FIELD_MITIGATION, "核实客户经营情况：[待人工补充]。",
                AiDraftReviewService.FIELD_DATA_BASIS, "基于 UQMS 只读事实包。"
        ));

        HttpResponse<String> badResp = Mockito.mock(HttpResponse.class);
        when(badResp.statusCode()).thenReturn(200);
        when(badResp.body()).thenReturn(objectMapper.writeValueAsString(Map.of(
                "choices", List.of(Map.of("finish_reason", "stop", "message", Map.of("content", badContent)))
        )));

        HttpResponse<String> goodResp = Mockito.mock(HttpResponse.class);
        when(goodResp.statusCode()).thenReturn(200);
        when(goodResp.body()).thenReturn(objectMapper.writeValueAsString(Map.of(
                "choices", List.of(Map.of("finish_reason", "stop", "message", Map.of("content", goodContent)))
        )));

        HttpClient mockClient = Mockito.mock(HttpClient.class);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(badResp, goodResp);

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient, new AiNumberVerifier());
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder().templateType("monitoring").build());

        ArgumentCaptor<HttpRequest> reqCaptor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(mockClient, times(2)).send(reqCaptor.capture(), any(HttpResponse.BodyHandler.class));
        verify(quotaLimiter, times(1)).tryConsume(any(), any(Integer.class));

        String secondBody = readRequestBody(reqCaptor.getAllValues().get(1));
        assertTrue(secondBody.contains("2.55"), "Retry prompt must list blocked token, got: " + secondBody);

        assertFalse(res.isSideEffect());
        assertEquals("llm", res.getSourceMeta().getMode());
        assertNull(res.getSourceMeta().getUnverifiedNumbers());
        assertEquals(5, res.getSections().size());
        assertTrue(res.getDraftText().contains("¥2,554,600,000.00"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void structuredJsonSkipsRetryWhenRemainingBudgetBelowThreshold() throws Exception {
        properties.setApiKey("dummy-test-key");
        properties.setTimeoutSeconds(15);
        properties.setBaseUrl("https://integrate.api.nvidia.com/v1");
        when(quotaLimiter.tryConsume(any(), any(Integer.class))).thenReturn(true);
        when(factsBuilder.build(any(), any(), any())).thenReturn(incidentFacts());

        String badContent = objectMapper.writeValueAsString(Map.of(
                AiDraftReviewService.FIELD_CONCLUSION, "当前整体使用率 25.61%。",
                AiDraftReviewService.FIELD_CORE_METRICS, "总额 2.55 亿元。",
                AiDraftReviewService.FIELD_RISKS, "客户 18 户。",
                AiDraftReviewService.FIELD_MITIGATION, "待核查：[待人工补充]。",
                AiDraftReviewService.FIELD_DATA_BASIS, "基于 UQMS 只读事实包。"
        ));
        HttpResponse<String> badResp = Mockito.mock(HttpResponse.class);
        when(badResp.statusCode()).thenReturn(200);
        when(badResp.body()).thenReturn(objectMapper.writeValueAsString(Map.of(
                "choices", List.of(Map.of("finish_reason", "stop", "message", Map.of("content", badContent)))
        )));

        AtomicLong nowMs = new AtomicLong(1_000_000L);
        HttpClient mockClient = Mockito.mock(HttpClient.class);
        when(mockClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(inv -> {
            // Simulate 11s spent on 1st call -> only 4s left (< MIN_RETRY_BUDGET_MS = 5s)
            nowMs.addAndGet(11_000L);
            return badResp;
        });

        AiDraftReviewService llmService = new AiDraftReviewService(
                properties, quotaLimiter, factsBuilder, objectMapper, mockClient, new AiNumberVerifier(), nowMs::get);
        AiDraftReviewResponseDTO res = llmService.generateDraft("viewer1",
                AiDraftReviewRequestDTO.builder().templateType("monitoring").build());

        verify(mockClient, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        assertEquals("fallback", res.getSourceMeta().getMode());
        assertEquals(AiDraftReviewService.DEGRADE_NUMBER_MISMATCH, res.getSourceMeta().getDegradeReason());
        assertNotNull(res.getSourceMeta().getUnverifiedNumbers());
        assertFalse(res.getSourceMeta().getUnverifiedNumbers().isEmpty());
    }

    private List<AiFactDTO> incidentFacts() {
        return List.of(
                AiFactDTO.builder().id("total_quota").label("授信总额")
                        .displayValue("¥2,554,600,000.00").rawValue(new BigDecimal("2554600000.00")).unit("元").build(),
                AiFactDTO.builder().id("used_quota").label("已用额度")
                        .displayValue("¥654,253,247.00").rawValue(new BigDecimal("654253247.00")).unit("元").build(),
                AiFactDTO.builder().id("available_quota").label("可用额度")
                        .displayValue("¥1,900,346,753.00").rawValue(new BigDecimal("1900346753.00")).unit("元").build(),
                AiFactDTO.builder().id("usage_rate").label("额度使用率")
                        .displayValue("25.61%").rawValue(new BigDecimal("25.61")).unit("%").build(),
                AiFactDTO.builder().id("customer_count").label("客户数")
                        .displayValue("18 户").rawValue(new BigDecimal("18")).unit("户").build(),
                AiFactDTO.builder().id("headroom_60").label("距 60% 关注线余量")
                        .displayValue("¥878,506,753.00").rawValue(new BigDecimal("878506753.00")).unit("元").build(),
                AiFactDTO.builder().id("headroom_80").label("距 80% 预警线余量")
                        .displayValue("¥1,389,426,753.00").rawValue(new BigDecimal("1389426753.00")).unit("元").build()
        );
    }
}
