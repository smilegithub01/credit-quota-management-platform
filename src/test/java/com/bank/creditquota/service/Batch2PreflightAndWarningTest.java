package com.bank.creditquota.service;

import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.dto.PreflightCandidateDTO;
import com.bank.creditquota.dto.PreflightLayerResultDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.mapper.ApprovalProcessMapper;
import com.bank.creditquota.mapper.CreditOccupancyMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import com.bank.creditquota.mapper.RiskMonitoringIndexMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Batch 2 轨道 A 验收矩阵单测：
 * 1. P1-5 四层校验（正常通过 / 单一不足 / 集团不足 / 不可串用阻断 / 可串用调剂通过）
 * 2. 保证金缓释四层同额、等于可用通过、可用+1元阻断缺口1元
 * 3. 候选列表（缺失 revolvingType 保持 null）、冻结阻断、重复试算一致
 * 4. 预警四处同源同数 + 互斥状态桶对账 + holdTimeoutAlerts 诚实空列表
 */
class Batch2PreflightAndWarningTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    private CreditQuota quota(Long id, String cid, String level, String limit,
                              String nominal, String mitigant, String frozen, String status, String revolving) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(id);
        q.setCustomerId(cid);
        q.setQuotaLevel(level);
        q.setQuotaType("WORKING_CAPITAL");
        q.setQuotaStatus(status);
        q.setTotalQuota(new BigDecimal(limit));
        q.setExposureLimitAmt(new BigDecimal(limit));
        q.setNominalOccupied(new BigDecimal(nominal));
        q.setMitigantDeducted(new BigDecimal(mitigant));
        BigDecimal expOcc = new BigDecimal(nominal).subtract(new BigDecimal(mitigant));
        q.setExposureOccupied(expOcc);
        q.setUsedQuota(expOcc);
        q.setFrozenQuota(new BigDecimal(frozen));
        q.setRevolvingType(revolving);
        q.setExpireDate(TODAY.plusDays(90).atStartOfDay());
        return q;
    }

    @Test
    void allFourLayersPass_withMarginMitigationCarriedIdentically() {
        // 名义 30M - 缓释 1M = 敞口 29M（四层传入同一笔拟占用敞口 29M）
        BigDecimal requestedExposure = new BigDecimal("30000000.00").subtract(new BigDecimal("1000000.00"));
        CreditQuota prod = quota(1L, "C1", "PRODUCT", "50000000.00", "10000000.00", "0.00", "0.00", "ACTIVE", "REVOLVING");
        CreditQuota appr = quota(2L, "C1", "APPROVAL", "60000000.00", "10000000.00", "0.00", "0.00", "ACTIVE", null);
        CreditQuota single = quota(3L, "C1", "L3", "80000000.00", "10000000.00", "0.00", "0.00", "ACTIVE", "NON_REVOLVING");
        CreditQuota group = quota(4L, "G1", "L1", "100000000.00", "20000000.00", "0.00", "0.00", "ACTIVE", "REVOLVING");

        PreflightLayerEvaluator.EvaluationSummary summary = PreflightLayerEvaluator.evaluate(
                new PreflightLayerEvaluator.EvaluationContext(
                        prod, appr, single, group, requestedExposure, false, List.of(), TODAY));

        assertTrue(summary.allPassed());
        assertNull(summary.blockedLayerCode());
        assertEquals(4, summary.layers().size());
        for (PreflightLayerResultDTO layer : summary.layers()) {
            assertEquals("PASS", layer.getStatus());
            assertEquals(0, layer.getRequestedExposure().compareTo(new BigDecimal("29000000.00")));
        }
        // 缺失 revolvingType 严格为 null，不编造
        assertNull(summary.layers().get(1).getRevolvingType());
    }

    @Test
    void approvalEnoughButSingleInsufficient_blocksAtSingleWithExactShortfall() {
        CreditQuota prod = quota(1L, "C1", "PRODUCT", "100.00", "0.00", "0.00", "0.00", "ACTIVE", "REVOLVING");
        CreditQuota appr = quota(2L, "C1", "APPROVAL", "100.00", "0.00", "0.00", "0.00", "ACTIVE", "REVOLVING");
        CreditQuota single = quota(3L, "C1", "L3", "50.00", "10.00", "0.00", "0.00", "ACTIVE", "REVOLVING");
        CreditQuota group = quota(4L, "G1", "L1", "200.00", "0.00", "0.00", "0.00", "ACTIVE", "REVOLVING");

        PreflightLayerEvaluator.EvaluationSummary s = PreflightLayerEvaluator.evaluate(
                new PreflightLayerEvaluator.EvaluationContext(
                        prod, appr, single, group, new BigDecimal("60.00"), false, List.of(), TODAY));

        assertFalse(s.allPassed());
        assertEquals("SINGLE", s.blockedLayerCode());
        assertEquals("单一", s.blockedLayerName());
        assertEquals(0, s.blockedShortfall().compareTo(new BigDecimal("20.00")));
    }

    @Test
    void singleEnoughButGroupInsufficient_blocksAtGroupWithExactShortfall() {
        CreditQuota prod = quota(1L, "C1", "PRODUCT", "100.00", "0.00", "0.00", "0.00", "ACTIVE", "REVOLVING");
        CreditQuota appr = quota(2L, "C1", "APPROVAL", "100.00", "0.00", "0.00", "0.00", "ACTIVE", "REVOLVING");
        CreditQuota single = quota(3L, "C1", "L3", "100.00", "0.00", "0.00", "0.00", "ACTIVE", "REVOLVING");
        CreditQuota group = quota(4L, "G1", "L1", "100.00", "70.00", "0.00", "0.00", "ACTIVE", "REVOLVING");

        PreflightLayerEvaluator.EvaluationSummary s = PreflightLayerEvaluator.evaluate(
                new PreflightLayerEvaluator.EvaluationContext(
                        prod, appr, single, group, new BigDecimal("50.00"), false, List.of(), TODAY));

        assertFalse(s.allPassed());
        assertEquals("GROUP", s.blockedLayerCode());
        assertEquals("集团", s.blockedLayerName());
        assertEquals(0, s.blockedShortfall().compareTo(new BigDecimal("20.00")));
    }

    @Test
    void productInterchange_blocksByDefaultAndPassesWhenAllowedWithSiblingBalance() {
        CreditQuota prod = quota(1L, "C1", "PRODUCT", "100.00", "80.00", "0.00", "0.00", "ACTIVE", "REVOLVING");
        CreditQuota sibling = quota(9L, "C1", "PRODUCT", "100.00", "20.00", "0.00", "0.00", "ACTIVE", "REVOLVING");

        // 默认不可串用 -> 阻断缺口 30
        PreflightLayerEvaluator.EvaluationSummary blocked = PreflightLayerEvaluator.evaluate(
                new PreflightLayerEvaluator.EvaluationContext(
                        prod, null, null, null, new BigDecimal("50.00"), false, List.of(prod, sibling), TODAY));
        assertFalse(blocked.allPassed());
        assertEquals(0, blocked.blockedShortfall().compareTo(new BigDecimal("30.00")));
        assertNull(blocked.layers().get(0).getTransferFromQuotaId());

        // 可串用且同批复分项充足 -> 通过并明示来源与调剂金额 30
        PreflightLayerEvaluator.EvaluationSummary passed = PreflightLayerEvaluator.evaluate(
                new PreflightLayerEvaluator.EvaluationContext(
                        prod, null, null, null, new BigDecimal("50.00"), true, List.of(prod, sibling), TODAY));
        assertTrue(passed.allPassed());
        assertEquals(9L, passed.layers().get(0).getTransferFromQuotaId());
        assertEquals(0, passed.layers().get(0).getTransferAmount().compareTo(new BigDecimal("30.00")));
    }

    @Test
    void exactBoundary_equalAvailablePasses_plusOneBlocksWithGapOne() {
        CreditQuota prod = quota(1L, "C1", "PRODUCT", "100.00", "40.00", "0.00", "10.00", "ACTIVE", "REVOLVING");
        // 可用 = 100 - 40 - 10 = 50
        PreflightLayerEvaluator.EvaluationSummary eq = PreflightLayerEvaluator.evaluate(
                new PreflightLayerEvaluator.EvaluationContext(
                        prod, null, null, null, new BigDecimal("50.00"), false, List.of(), TODAY));
        assertTrue(eq.allPassed());
        assertEquals(0, eq.layers().get(0).getProjectedRemaining().compareTo(BigDecimal.ZERO));

        PreflightLayerEvaluator.EvaluationSummary plusOne = PreflightLayerEvaluator.evaluate(
                new PreflightLayerEvaluator.EvaluationContext(
                        prod, null, null, null, new BigDecimal("51.00"), false, List.of(), TODAY));
        assertFalse(plusOne.allPassed());
        assertEquals(0, plusOne.blockedShortfall().compareTo(new BigDecimal("1.00")));

        // 重复试算结果完全一致
        PreflightLayerEvaluator.EvaluationSummary repeat = PreflightLayerEvaluator.evaluate(
                new PreflightLayerEvaluator.EvaluationContext(
                        prod, null, null, null, new BigDecimal("51.00"), false, List.of(), TODAY));
        assertEquals(plusOne.blockedShortfall(), repeat.blockedShortfall());
        assertEquals(plusOne.layers().get(0).getAvailable(), repeat.layers().get(0).getAvailable());
    }

    @Test
    void frozenQuotaBlocksAndCandidatesNeverFabricateRevolvingType() {
        CreditQuota frozen = quota(5L, "C1", "PRODUCT", "100.00", "0.00", "0.00", "0.00", "FROZEN", null);
        PreflightLayerEvaluator.EvaluationSummary s = PreflightLayerEvaluator.evaluate(
                new PreflightLayerEvaluator.EvaluationContext(
                        frozen, null, null, null, new BigDecimal("10.00"), false, List.of(), TODAY));
        assertFalse(s.allPassed());
        assertEquals("BLOCK", s.layers().get(0).getStatus());
        assertEquals(0, s.layers().get(0).getAvailable().compareTo(BigDecimal.ZERO));

        List<PreflightCandidateDTO> candidates = PreflightLayerEvaluator.buildCandidates(
                List.of(frozen), "WORKING_CAPITAL", TODAY);
        assertEquals(1, candidates.size());
        assertNull(candidates.get(0).getRevolvingType());
        assertEquals(0, candidates.get(0).getAvailable().compareTo(BigDecimal.ZERO));
    }

    @Test
    void warningCountSingleSource_matchesAcrossSummaryDashboardAndAiFacts() {
        RiskWarningMapper warningMapper = mock(RiskWarningMapper.class);
        CreditOccupancyMapper occMapper = mock(CreditOccupancyMapper.class);
        when(occMapper.selectExpiredPreOccupies(any())).thenReturn(Collections.emptyList());

        RiskWarning w1 = new RiskWarning();
        w1.setWarningStatus("UNHANDLED");
        RiskWarning w2 = new RiskWarning();
        w2.setWarningStatus("HANDLING");
        RiskWarning w3 = new RiskWarning();
        w3.setWarningStatus("HANDLED");
        RiskWarning w4 = new RiskWarning();
        w4.setWarningStatus("IGNORED");
        when(warningMapper.selectAll()).thenReturn(List.of(w1, w2, w3, w4));
        when(warningMapper.selectByCustomerId("C1")).thenReturn(List.of(w1, w2, w3, w4));

        WarningCountService wcs = new WarningCountService(warningMapper, occMapper, null);
        Map<String, Object> summary = wcs.summary(null);
        assertEquals(4L, summary.get("total"));
        assertEquals(2L, summary.get("activeCount"));
        assertEquals(0, summary.get("holdTimeoutCount"));
        assertEquals(List.of(), summary.get("holdTimeoutAlerts"));

        @SuppressWarnings("unchecked")
        Map<String, Long> buckets = (Map<String, Long>) summary.get("statusCounts");
        long bucketSum = buckets.values().stream().mapToLong(Long::longValue).sum();
        assertEquals(4L, bucketSum);

        // DashboardService 同源一致
        CustomerInfoMapper custMapper = mock(CustomerInfoMapper.class);
        CreditQuotaMapper quotaMapper = mock(CreditQuotaMapper.class);
        ApprovalProcessMapper procMapper = mock(ApprovalProcessMapper.class);
        RiskMonitoringIndexMapper idxMapper = mock(RiskMonitoringIndexMapper.class);
        QuotaUsageDetailMapper detailMapper = mock(QuotaUsageDetailMapper.class);
        when(custMapper.selectAll()).thenReturn(List.of(new CustomerInfo()));
        when(quotaMapper.selectAll()).thenReturn(Collections.emptyList());
        when(procMapper.selectAll()).thenReturn(Collections.emptyList());

        DashboardService dashboardService = new DashboardService(
                custMapper, quotaMapper, procMapper, warningMapper, idxMapper, detailMapper);
        dashboardService.setWarningCountService(wcs);
        Map<String, Object> dash = dashboardService.summary();
        assertEquals(2L, dash.get("unhandledWarnings"));
        assertEquals(0, dash.get("holdTimeoutCount"));

        // AiFactsBuilder 同源一致
        AiFactsBuilder factsBuilder = new AiFactsBuilder(dashboardService, quotaMapper, warningMapper, custMapper);
        List<AiFactDTO> facts = factsBuilder.build("/dashboard", null, null);
        AiFactDTO warnFact = facts.stream().filter(f -> "warning_count".equals(f.getId())).findFirst().orElseThrow();
        assertEquals(0, warnFact.getRawValue().compareTo(BigDecimal.valueOf(2L)));
    }

    @Test
    void missingLayers_explainApprovalGapAndKeepAmountsNull() {
        CreditQuota prod = quota(3L, "CUST0002", "PRODUCT", "30000000.00", "8000000.00", "0.00", "1000000.00", "ACTIVE", "REVOLVING");
        PreflightLayerEvaluator.EvaluationSummary summary = PreflightLayerEvaluator.evaluate(
                new PreflightLayerEvaluator.EvaluationContext(
                        prod, null, null, null, new BigDecimal("5000000.00"), false, List.of(), TODAY));

        assertTrue(summary.allPassed());
        assertNull(summary.blockedLayerCode());
        assertEquals(4, summary.layers().size());
        assertEquals("PRODUCT", summary.layers().get(0).getLayerCode());
        assertEquals("PASS", summary.layers().get(0).getStatus());
        assertEquals(0, summary.layers().get(0).getAvailable().compareTo(new BigDecimal("21000000.00")));

        String[] expectedCodes = {"APPROVAL", "SINGLE", "GROUP"};
        String[] expectedNames = {"批复", "单一", "集团"};
        for (int i = 0; i < 3; i++) {
            PreflightLayerResultDTO row = summary.layers().get(i + 1);
            assertEquals(expectedCodes[i], row.getLayerCode());
            assertEquals(expectedNames[i], row.getLayerName());
            if (i == 0) {
                assertEquals("MODEL_GAP", row.getStatus());
                assertTrue(row.getNote().contains("未校验批复层"));
            } else {
                assertEquals(PreflightLayerEvaluator.STATUS_NOT_APPLICABLE, row.getStatus());
                assertEquals(PreflightLayerEvaluator.NOTE_NOT_APPLICABLE, row.getNote());
            }
            assertNull(row.getLimit());
            assertNull(row.getOccupied());
            assertNull(row.getFrozenOccupied());
            assertNull(row.getAvailable());
            assertNull(row.getRequestedExposure());
            assertNull(row.getProjectedRemaining());
            assertNull(row.getShortfall());
        }
    }
}
