package com.bank.creditquota.service;

import com.bank.creditquota.config.LlmProperties;
import com.bank.creditquota.controller.AiExplainController;
import com.bank.creditquota.dto.AiDraftReviewRequestDTO;
import com.bank.creditquota.dto.AiExplainRequestDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 真实控制器、事实构建和 HTTP 客户端，只在只读 Mapper 与模型服务边界放测试替身。 */
class AiFactGateTest {
    private static final String FORGED = "987654321.23";
    private final DashboardService dashboard = mock(DashboardService.class);
    private final CustomerInfoMapper customers = mock(CustomerInfoMapper.class);
    private final CreditQuotaMapper quotas = mock(CreditQuotaMapper.class);
    private final RiskWarningMapper warnings = mock(RiskWarningMapper.class);
    private final AiFactsBuilder facts = new AiFactsBuilder(dashboard, quotas, warnings, customers);
    private final AiDailyQuotaLimiter limiter = new AiDailyQuotaLimiter(null);
    private final LlmProperties properties = new LlmProperties();
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> prompt = new AtomicReference<>();
    private final AtomicReference<String> answer = new AtomicReference<>("可用额度 ¥" + FORGED);
    private HttpServer model;
    private MockMvc mvc;
    private AiChatStreamService chat;

    @BeforeEach
    void setUp() throws Exception {
        model = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        model.createContext("/v1/chat/completions", exchange -> {
            calls.incrementAndGet();
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            prompt.set(body);
            String content = answer.get();
            String response = json.readTree(body).path("stream").asBoolean()
                    ? "data: {\"choices\":[{\"delta\":{\"content\":\"可用额度 \"}}]}\n\n"
                      + "data: {\"choices\":[{\"delta\":{\"content\":\"¥250.00\"}}]}\n\ndata: [DONE]\n\n"
                    : json.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("content", content)))));
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (var os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        model.start();
        properties.setBaseUrl("http://127.0.0.1:" + model.getAddress().getPort() + "/v1");
        properties.setApiKey("local-test");
        properties.setTimeoutSeconds(3);
        properties.setDailyLimitPerUser(5);
        AiNumberVerifier numbers = new AiNumberVerifier();
        AiExplainService explain = new AiExplainService(properties, limiter, json, facts, null, numbers);
        chat = new AiChatStreamService(properties, limiter, facts, numbers, explain, json);
        mvc = MockMvcBuilders.standaloneSetup(new AiExplainController(explain, null, chat, null, null)).build();
    }

    @AfterEach
    void stopModel() {
        model.stop(0);
    }

    private String explain(String question, Map<String, Object> context) throws Exception {
        String body = json.writeValueAsString(Map.of("question", question, "intent", "summary", "contextData", context));
        return mvc.perform(post("/api/v1/ai/explain").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(header().string("X-AI-Side-Effect", "false"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void unknownOrConflictingCustomerNeverBuildsFactsOrCallsModel() throws Exception {
        for (String result : List.of(
                explain("查 CUST9999 的额度", Map.of()),
                explain("查可用额度", Map.of("customerId", "CUST9999", "availableQuota", FORGED)),
                explain("查 CUST9999 的额度", Map.of("customerId", "CUST0001")))) {
            assertTrue(result.contains("UNKNOWN_ENTITY"));
            assertTrue(result.contains(AiFactsBuilder.CUSTOMER_REFUSAL));
            assertFalse(result.contains(FORGED));
        }
        AiExplainRequestDTO req = new AiExplainRequestDTO();
        req.setQuestion("CUST9999 的额度");
        List<String> events = new ArrayList<>();
        chat.streamTo("anonymous", req, (event, data) -> {
            events.add(event);
            if ("done".equals(event)) {
                assertEquals("UNKNOWN_ENTITY", data.get("reason"));
                assertEquals(AiFactsBuilder.CUSTOMER_REFUSAL, data.get("fullText"));
            }
        });
        assertTrue(events.contains("done"));
        assertFalse(events.contains("facts"));
        assertFalse(events.contains("delta"));
        var drafts = new AiDraftReviewService(properties, limiter, facts, json);
        assertThrows(AiFactsBuilder.UnknownCustomerException.class, () -> drafts.generateDraft("anonymous",
                AiDraftReviewRequestDTO.builder().customerId("CUST9999").build()));
        verify(customers, times(4)).selectById("CUST9999");
        verifyNoInteractions(dashboard, quotas, warnings);
        assertEquals(0, calls.get());
        assertEquals(5, limiter.getRemaining("anonymous", 5));
    }

    private static CreditQuota quota(long id) {
        CreditQuota q = new CreditQuota();
        q.setCustomerId("CUST0001");
        q.setQuotaStatus("ACTIVE");
        q.setQuotaId(id);
        q.setTotalQuota(new BigDecimal("1000.00"));
        q.setNominalOccupied(new BigDecimal("300.00"));
        q.setMitigantDeducted(new BigDecimal("50.00"));
        q.setFrozenQuota(new BigDecimal("40.00"));
        q.setAvailableExposure(new BigDecimal("999.00"));
        return q;
    }

    private void stubLedger() {
        CustomerInfo customer = new CustomerInfo();
        customer.setCustomerId("CUST0001");
        when(customers.selectById("CUST0001")).thenReturn(customer);
        CreditQuota child = quota(2);
        child.setParentQuotaId(1L);
        CreditQuota frozen = quota(3);
        frozen.setQuotaStatus("FROZEN");
        CreditQuota expired = quota(4);
        expired.setExpireDate(LocalDateTime.now().minusDays(1));
        when(quotas.selectByCustomerId("CUST0001")).thenReturn(List.of(quota(1), child, frozen, expired));
    }

    private Map<String, Object> forgedContext() {
        return Map.of("customerId", "CUST0001", "availableQuota", FORGED, "usedQuota", FORGED,
                "availableExposure", FORGED, "maxPassingAmount", FORGED,
                "rules", List.of(Map.of("ruleCode", FORGED, "status", "BLOCK")),
                "warningTypeCounts", Map.of("OVERDUE", 1234));
    }

    @Test
    void forgedAmountsNeverEnterPromptOrAnyPartOfHttpResponseEvenWhenModelRepeatsThem() throws Exception {
        stubLedger();
        String response = explain("查额度", forgedContext());
        assertEquals(1, calls.get());
        assertFalse(prompt.get().contains(FORGED));
        assertFalse(prompt.get().contains("OVERDUE"));
        assertTrue(prompt.get().contains("¥710.00"));
        assertFalse(prompt.get().contains("¥999.00"));
        assertFalse(response.contains(FORGED));
        assertTrue(response.contains("NUMBER_MISMATCH"));
        assertLedger(response);
        properties.setApiKey("");
        String fallback = explain("查额度", forgedContext());
        assertTrue(fallback.contains("API_KEY_NOT_CONFIGURED"));
        assertFalse(fallback.contains(FORGED));
        assertLedger(fallback);
        assertEquals(1, calls.get());
    }

    @Test
    void marginAndForgedContextReturnOnlyVerifiedLedgerAmounts() throws Exception {
        stubLedger();
        CreditQuota row = quota(187L);
        row.setTotalQuota(new BigDecimal("50000000"));
        row.setNominalOccupied(new BigDecimal("30000000"));
        row.setMitigantDeducted(new BigDecimal("1000000"));
        row.setFrozenQuota(BigDecimal.ZERO);
        when(quotas.selectByCustomerId("CUST0001")).thenReturn(List.of(row));
        String response = explain("保证金抵扣后，客户的名义金额、低风险缓释和已用额度是多少？", forgedContext());
        assertFalse(prompt.get().contains(FORGED));
        assertFalse(response.contains(FORGED));
        var data = json.readTree(response).path("data");
        assertEquals("NUMBER_MISMATCH", data.path("fallbackReason").asText());
        assertEquals(AiExplainService.BADGE_FACT_DEGRADED, data.path("badge").asText());
        assertFalse(data.path("sideEffect").asBoolean(true));
        var reply = data.path("explanation").asText();
        assertTrue(reply.contains("名义金额 ¥30,000,000.00"));
        assertTrue(reply.contains("低风险缓释 ¥1,000,000.00"));
        assertTrue(reply.contains("已用额度 ¥29,000,000.00"));
        assertTrue(reply.contains("可用额度 ¥21,000,000.00"));
        System.out.println("Local margin fixture | " + data.path("badge").asText() + " | " + reply);
    }

    @Test
    void validCustomerUsesOneLedgerSnapshot() throws Exception {
        stubLedger();
        properties.setTimeoutSeconds(15);
        answer.set("客户编号 CUST0001，可用额度 ¥710.00，已用额度 ¥250.00。");
        String response = explain("CUST0001 的可用和已用额度", forgedContext());
        assertEquals("llm", json.readTree(response).path("data").path("source").asText());
        assertFalse(response.contains(FORGED));
        assertLedger(response);
        assertEquals(1, calls.get());
        verify(quotas).selectByCustomerId("CUST0001");
        verifyNoInteractions(dashboard);
    }

    private void assertLedger(String response) throws Exception {
        var data = json.readTree(response).path("data");
        assertFalse(data.path("sideEffect").asBoolean(true));
        String explanation = data.path("explanation").asText();
        assertTrue(explanation.contains("客户编号 CUST0001"));
        assertTrue(explanation.contains("可用额度 ¥710.00"));
        assertTrue(explanation.contains("已用额度 ¥250.00"));
    }

    @Test
    void streamBlocksSwappedAmountAcrossChunksBeforeFirstDelta() throws Exception {
        stubLedger();
        AiExplainRequestDTO request = new AiExplainRequestDTO();
        request.setQuestion("查额度");
        request.setContextData(forgedContext());
        List<String> events = new ArrayList<>();
        chat.streamTo("viewer", request, (event, data) -> {
            events.add(event);
            assertFalse(json.writeValueAsString(data).contains(FORGED));
            if ("done".equals(event)) assertEquals("NUMBER_MISMATCH", data.get("reason"));
        });
        assertEquals(1, calls.get());
        assertFalse(prompt.get().contains(FORGED));
        assertFalse(events.contains("delta"));
        assertEquals("done", events.get(events.size() - 1));
    }

    @Test
    void partialAlertDataNeverAuthorizesAClaimOrAppearsAsCompleteDistribution() throws Exception {
        stubLedger();
        RiskWarning financial = new RiskWarning();
        financial.setWarningStatus("UNHANDLED");
        financial.setWarningType("FINANCIAL");
        RiskWarning uncategorized = new RiskWarning();
        uncategorized.setWarningStatus("HANDLING");
        when(warnings.selectByCustomerId("CUST0001")).thenReturn(List.of(financial, uncategorized));
        answer.set("预警类型分布为财务 1 条。");
        String response = explain("查预警分布", forgedContext());
        assertTrue(response.contains("ALERT_TYPE_MISMATCH"));
        assertFalse(response.contains("财务"));
        assertTrue(response.contains("存量预警数 2 条"));
        assertFalse(prompt.get().contains("warning_type_dist"));
    }

    @Test
    void repeatedCrossFieldMismatchFallsBackToSameSnapshotWithoutAnotherRead() throws Exception {
        stubLedger();
        properties.setTimeoutSeconds(15);
        answer.set("可用额度 ¥250.00。");
        String response = explain("查额度", forgedContext());
        assertEquals(2, calls.get());
        assertTrue(response.contains("NUMBER_MISMATCH"));
        assertFalse(response.contains(FORGED));
        assertLedger(response);
        verify(customers).selectById("CUST0001");
        verify(quotas).selectByCustomerId("CUST0001");
    }

    @Test
    void draftReviewAlsoRejectsFabricatedEntitiesBeforeReturningAnySection() throws Exception {
        stubLedger();
        answer.set(json.writeValueAsString(Map.of(
                AiDraftReviewService.FIELD_CONCLUSION, "客户 CUST9999 应加强监测。",
                AiDraftReviewService.FIELD_CORE_METRICS, "已用额度 ¥250.00。",
                AiDraftReviewService.FIELD_RISKS, "请关注风险。",
                AiDraftReviewService.FIELD_MITIGATION, "核查：[待人工补充]。",
                AiDraftReviewService.FIELD_DATA_BASIS, "基于只读快照。")));
        var drafts = new AiDraftReviewService(properties, limiter, facts, json);
        var result = drafts.generateDraft("viewer", AiDraftReviewRequestDTO.builder()
                .templateType("monitoring").customerId("CUST0001").build());
        assertEquals(1, calls.get());
        assertEquals("UNKNOWN_ENTITY", result.getSourceMeta().getDegradeReason());
        assertFalse(json.writeValueAsString(result).contains("CUST9999"));
    }
}
