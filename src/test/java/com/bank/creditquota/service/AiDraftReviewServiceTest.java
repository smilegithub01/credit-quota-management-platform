package com.bank.creditquota.service;

import com.bank.creditquota.config.LlmProperties;
import com.bank.creditquota.dto.AiDraftReviewRequestDTO;
import com.bank.creditquota.dto.AiDraftReviewResponseDTO;
import com.bank.creditquota.dto.AiFactDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class AiDraftReviewServiceTest {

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

        service = new AiDraftReviewService(properties, quotaLimiter, factsBuilder, new ObjectMapper());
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
                properties, quotaLimiter, factsBuilder, new ObjectMapper(), mockClient);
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
                properties, quotaLimiter, factsBuilder, new ObjectMapper(), mockClient);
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
                properties, quotaLimiter, factsBuilder, new ObjectMapper(), mockClient);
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
}
