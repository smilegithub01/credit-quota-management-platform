package com.bank.creditquota.service;

import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.dto.AiInsightItemDTO;
import com.bank.creditquota.dto.AiInsightsResponseDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiInsightServiceTest {

    private DashboardService dashboardService;
    private CreditQuotaMapper creditQuotaMapper;
    private RiskWarningMapper riskWarningMapper;
    private CustomerInfoMapper customerInfoMapper;
    private AiFactsBuilder factsBuilder;
    private AiInsightService insightService;

    @BeforeEach
    void setUp() {
        dashboardService = mock(DashboardService.class);
        creditQuotaMapper = mock(CreditQuotaMapper.class);
        riskWarningMapper = mock(RiskWarningMapper.class);
        customerInfoMapper = mock(CustomerInfoMapper.class);
        factsBuilder = new AiFactsBuilder(
                dashboardService, creditQuotaMapper, riskWarningMapper, customerInfoMapper);
        insightService = new AiInsightService(factsBuilder);
    }

    @Test
    void fullBankSummary_shouldCalculateFactsHeadroomAndSortBySeverity() {
        when(dashboardService.summary()).thenReturn(Map.of(
                "totalQuota", new BigDecimal("1000000.00"),
                "usedQuota", new BigDecimal("700000.00"),
                "customerCount", 12,
                "unhandledWarnings", 6L
        ));

        AiInsightsResponseDTO resp = insightService.getInsights("dashboard", null, null, false);

        assertFalse(resp.isSideEffect());
        assertNotNull(resp.getSourceMeta());
        assertEquals("rule", resp.getSourceMeta().getMode());
        assertEquals(AiInsightService.RULE_VERSION, resp.getSourceMeta().getRuleVersion());
        assertNotNull(resp.getSourceMeta().getSnapshotAt());
        assertNotNull(resp.getSourceMeta().getLatencyMs());

        Map<String, AiFactDTO> byId = resp.getFacts().stream()
                .collect(Collectors.toMap(AiFactDTO::getId, Function.identity()));

        assertEquals(0, new BigDecimal("1000000.00").compareTo(byId.get("total_quota").getRawValue()));
        assertEquals(0, new BigDecimal("700000.00").compareTo(byId.get("used_quota").getRawValue()));
        assertEquals(0, new BigDecimal("300000.00").compareTo(byId.get("available_quota").getRawValue()));
        assertEquals(0, new BigDecimal("70.00").compareTo(byId.get("usage_rate").getRawValue()));
        assertEquals(0, new BigDecimal("12").compareTo(byId.get("customer_count").getRawValue()));
        assertEquals(0, new BigDecimal("6").compareTo(byId.get("warning_count").getRawValue()));
        assertEquals(0, new BigDecimal("-100000.00").compareTo(byId.get("headroom_60").getRawValue()));
        assertEquals(0, new BigDecimal("100000.00").compareTo(byId.get("headroom_80").getRawValue()));

        List<AiInsightItemDTO> items = resp.getItems();
        assertTrue(items.size() >= 2 && items.size() <= 3);
        assertEquals("CRITICAL", items.get(0).getSeverity());
        assertEquals("WARN", items.get(1).getSeverity());
        assertEquals("INFO", items.get(2).getSeverity());
        assertTrue(items.get(0).getSummary().contains("{{fact:warning_count}}"));
        assertTrue(items.get(1).getSummary().contains("{{fact:usage_rate}}"));

        // 严格只读：不调用任何写入方法
        verify(creditQuotaMapper, never()).insert(any());
        verify(creditQuotaMapper, never()).updateById(any());
        verify(riskWarningMapper, never()).insert(any());
        verify(riskWarningMapper, never()).updateById(any());
    }

    @Test
    void zeroTotalQuota_shouldAvoidDivisionByZeroAndReturnInfo() {
        when(dashboardService.summary()).thenReturn(Map.of(
                "totalQuota", BigDecimal.ZERO,
                "usedQuota", BigDecimal.ZERO,
                "customerCount", 0,
                "unhandledWarnings", 0L
        ));

        AiInsightsResponseDTO resp = insightService.getInsights("dashboard", null, "empty", true);

        Map<String, AiFactDTO> byId = resp.getFacts().stream()
                .collect(Collectors.toMap(AiFactDTO::getId, Function.identity()));

        assertEquals(0, BigDecimal.ZERO.compareTo(byId.get("usage_rate").getRawValue()));
        assertEquals("0.00%", byId.get("usage_rate").getDisplayValue());
        assertEquals(0, BigDecimal.ZERO.compareTo(byId.get("headroom_60").getRawValue()));
        assertEquals(0, BigDecimal.ZERO.compareTo(byId.get("headroom_80").getRawValue()));
        assertEquals("INFO", resp.getItems().get(0).getSeverity());
        assertFalse(resp.isSideEffect());
    }

    @Test
    void cacheHitAndRefresh_shouldSwitchSourceMetaModeAndAvoidExtraQueries() {
        when(dashboardService.summary()).thenReturn(Map.of(
                "totalQuota", new BigDecimal("500000.00"),
                "usedQuota", new BigDecimal("420000.00"),
                "customerCount", 5,
                "unhandledWarnings", 1L
        ));

        AiInsightsResponseDTO first = insightService.getInsights("dashboard", null, "f1", false);
        AiInsightsResponseDTO second = insightService.getInsights("dashboard", null, "f1", false);
        AiInsightsResponseDTO refreshed = insightService.getInsights("dashboard", null, "f1", true);

        assertEquals("rule", first.getSourceMeta().getMode());
        assertEquals("cache", second.getSourceMeta().getMode());
        assertEquals(first.getSourceMeta().getSnapshotAt(), second.getSourceMeta().getSnapshotAt());
        assertEquals("rule", refreshed.getSourceMeta().getMode());
        assertEquals("CRITICAL", first.getItems().get(0).getSeverity());

        // 第一次与强刷各查一次，命中缓存不重复查库
        verify(dashboardService, times(2)).summary();
    }

    @Test
    void customerScopedFacts_shouldFilterByCustomerIdReadOnly() {
        CreditQuota q1 = new CreditQuota();
        q1.setQuotaStatus("ACTIVE");
        q1.setTotalQuota(new BigDecimal("200000.00"));
        q1.setUsedQuota(new BigDecimal("50000.00"));

        RiskWarning w1 = new RiskWarning();
        w1.setWarningStatus("UNHANDLED");
        RiskWarning w2 = new RiskWarning();
        w2.setWarningStatus("HANDLED");

        when(creditQuotaMapper.selectByCustomerId("CUST-001")).thenReturn(List.of(q1));
        when(customerInfoMapper.selectById("CUST-001")).thenReturn(new CustomerInfo());
        when(riskWarningMapper.selectByCustomerId("CUST-001")).thenReturn(List.of(w1, w2));

        AiInsightsResponseDTO resp = insightService.getInsights("quota", "CUST-001", null, false);

        Map<String, AiFactDTO> byId = resp.getFacts().stream()
                .collect(Collectors.toMap(AiFactDTO::getId, Function.identity()));

        assertEquals(0, new BigDecimal("200000.00").compareTo(byId.get("total_quota").getRawValue()));
        assertEquals(0, new BigDecimal("50000.00").compareTo(byId.get("used_quota").getRawValue()));
        assertEquals(0, new BigDecimal("25.00").compareTo(byId.get("usage_rate").getRawValue()));
        assertEquals(0, new BigDecimal("1").compareTo(byId.get("customer_count").getRawValue()));
        assertEquals(0, new BigDecimal("1").compareTo(byId.get("warning_count").getRawValue()));
        assertEquals("/quota?customerId=CUST-001", byId.get("total_quota").getDrillPath());
        assertEquals("/risk/warning?customerId=CUST-001", byId.get("warning_count").getDrillPath());
        verify(dashboardService, never()).summary();
    }
}
