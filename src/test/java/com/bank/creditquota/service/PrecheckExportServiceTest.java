package com.bank.creditquota.service;

import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO.RuleCheckItem;
import com.bank.creditquota.dto.RescuePlanOption;
import com.bank.creditquota.entity.PrecheckSnapshot;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PrecheckExportServiceTest {

    private PrecheckExportService exportService;
    private ObjectMapper objectMapper;
    private PrecheckSnapshot snapshot;

    @BeforeEach
    void setUp() throws Exception {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        exportService = new PrecheckExportService(null, objectMapper);

        PreflightCheckResponseDTO resp = new PreflightCheckResponseDTO();
        resp.setSnapshotNo("PCK-20261219-TEST0001");
        resp.setDecision("BLOCK");
        resp.setVerdict("BLOCK");
        resp.setErrorCode("UQMS-B001");
        resp.setExposureBasisMode("CONFIRMED_ONLY");
        resp.setSummary("=cmd|' /C calc'!A0 <script>alert('xss')</script>");

        RuleCheckItem rule = new RuleCheckItem();
        rule.setRuleCode("SELF_BALANCE");
        rule.setRuleName("+SUM(1,2) 敞口校验");
        rule.setCurrentValue("@evil-value");
        rule.setThresholdAndSource("-100+200");
        rule.setProjectedValue("-5000000.00");
        rule.setStatus("BLOCK");
        rule.setMessage("<img src=x onerror=\"alert(1)\">");
        resp.setRules(List.of(rule));

        RescuePlanOption plan = RescuePlanOption.builder()
                .planType("ADD_MARGIN")
                .errorCode("UQMS-B001")
                .title("补足保证金 500万")
                .description("补充低风险保证金")
                .requiredAmount(new BigDecimal("5000000.00"))
                .formula("=5000000")
                .recommended(true)
                .build();
        resp.setRescuePlans(List.of(plan));

        snapshot = new PrecheckSnapshot();
        snapshot.setSnapshotNo("PCK-20261219-TEST0001");
        snapshot.setCustomerId("CUST\"001<script>");
        snapshot.setQuotaId(10L);
        snapshot.setProductCode("WORKING_CAPITAL");
        snapshot.setOrigCurrency("CNY");
        snapshot.setOrigAmt(new BigDecimal("50000000.00"));
        snapshot.setFxRate(new BigDecimal("1.000000"));
        snapshot.setCnyNominalAmt(new BigDecimal("50000000.00"));
        snapshot.setCnyExposureAmt(new BigDecimal("40000000.00"));
        snapshot.setCheckDecision("BLOCK");
        snapshot.setRequestJson("{\"customerId\":\"CUST001\",\"amount\":50000000}");
        snapshot.setResultJson(objectMapper.writeValueAsString(resp));
        snapshot.setCreatedBy("tester'1");
        snapshot.setCreatedTime(LocalDateTime.of(2026, 12, 19, 10, 0, 0));
    }

    @Test
    void exportHtml_escapesAllXssPayloads() {
        String html = exportService.exportHtml(snapshot);

        assertFalse(html.contains("<script>alert('xss')</script>"));
        assertFalse(html.contains("<img src=x onerror=\"alert(1)\">"));
        assertTrue(html.contains("&lt;script&gt;alert(&#x27;xss&#x27;)&lt;/script&gt;"));
        assertTrue(html.contains("&lt;img src=x onerror=&quot;alert(1)&quot;&gt;"));
        assertTrue(html.contains("CUST&quot;001&lt;script&gt;"));
        assertTrue(html.contains("@media print"));
    }

    @Test
    void exportCsv_neutralizesFormulaInjectionAndHasBom() {
        String csv = exportService.exportCsv(snapshot);

        assertTrue(csv.startsWith("\uFEFF"));
        assertTrue(csv.contains("\"'=cmd|' /C calc'!A0"));
        assertTrue(csv.contains("\"'+SUM(1,2) 敞口校验\""));
        assertTrue(csv.contains("\"'@evil-value\""));
        assertTrue(csv.contains("\"'-100+200\""));
        assertTrue(csv.contains("\"'-5000000.00\""));
        assertTrue(csv.contains("\"'=5000000\""));
        // RFC-4180 双引号转义
        assertTrue(csv.contains("\"CUST\"\"001<script>\""));
    }

    @Test
    void exportJson_producesValidUnescapedStructuredJson() throws Exception {
        String json = exportService.exportJson(snapshot);
        JsonNode root = objectMapper.readTree(json);

        assertEquals("PCK-20261219-TEST0001", root.get("snapshotNo").asText());
        assertEquals("BLOCK", root.get("checkDecision").asText());
        assertTrue(root.get("request").isObject());
        assertTrue(root.get("result").isObject());
        assertEquals("UQMS-B001", root.get("result").get("errorCode").asText());
    }
}
