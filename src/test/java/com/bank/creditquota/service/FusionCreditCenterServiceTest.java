package com.bank.creditquota.service;

import com.bank.creditquota.dto.ApprovalActionRequest;
import com.bank.creditquota.entity.ApprovalAction;
import com.bank.creditquota.entity.ControlRulePolicy;
import com.bank.creditquota.entity.CreditOccupancy;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.ReconBreak;
import com.bank.creditquota.mapper.ControlRulePolicyMapper;
import com.bank.creditquota.mapper.CreditOccupancyMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FusionCreditCenterServiceTest {

    @Mock
    private CreditQuotaMapper creditQuotaMapper;
    @Mock
    private CreditOccupancyMapper occupancyMapper;
    @Mock
    private ReconBreakService reconBreakService;
    @Mock
    private ApprovalActionService approvalActionService;
    @Mock
    private ControlRulePolicyMapper policyMapper;

    private ControlRulePolicyService policyService;
    private FusionCreditCenterService fusionService;

    @BeforeEach
    void setUp() {
        policyService = new ControlRulePolicyService(policyMapper, approvalActionService);
        fusionService = new FusionCreditCenterService(
                creditQuotaMapper, occupancyMapper, reconBreakService, approvalActionService, policyService);
    }

    @Test
    void newCreditTrial_computesReadOnlyFormulaOnSingleLedger() {
        CreditQuota story = new CreditQuota();
        story.setQuotaId(1L);
        story.setCustomerId("CUST001");
        story.setQuotaStatus("ACTIVE");
        story.setDataRealm("STORY");
        story.setTotalQuota(new BigDecimal("1000.00"));
        story.setConfirmedNominal(new BigDecimal("400.00"));
        story.setPreOccupiedNominal(new BigDecimal("150.00"));
        story.setFrozenQuota(new BigDecimal("50.00"));

        CreditQuota sim = new CreditQuota();
        sim.setQuotaId(2L);
        sim.setCustomerId("CUST001");
        sim.setQuotaStatus("ACTIVE");
        sim.setDataRealm("SIM");
        sim.setTotalQuota(new BigDecimal("500.00"));
        sim.setConfirmedNominal(new BigDecimal("100.00"));
        sim.setPreOccupiedNominal(BigDecimal.ZERO);
        sim.setFrozenQuota(BigDecimal.ZERO);

        when(creditQuotaMapper.selectByCustomerId("CUST001")).thenReturn(Arrays.asList(story, sim));

        Map<String, Object> res = fusionService.simulateAvailableNewCredit(
                "CUST001", new BigDecimal("350.00"), false);

        assertEquals(true, res.get("readOnly"));
        assertEquals(false, res.get("ledgerWritten"));
        assertEquals("SINGLE_LEDGER", res.get("dataRealm"));
        assertEquals(new BigDecimal("800.00"), res.get("availableNewCredit"));
        assertEquals(true, res.get("pass"));
        assertEquals(BigDecimal.ZERO, res.get("shortfall"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aggregateAlerts_coversAllFourCategories() {
        CreditQuota overLimit = new CreditQuota();
        overLimit.setQuotaId(10L);
        overLimit.setCustomerId("CUST010");
        overLimit.setQuotaStatus("ACTIVE");
        overLimit.setDataRealm("STORY");
        overLimit.setTotalQuota(new BigDecimal("100.00"));
        overLimit.setUsedQuota(new BigDecimal("110.00"));
        overLimit.setOverLimitAmt(new BigDecimal("10.00"));
        overLimit.setExpireDate(LocalDateTime.now().plusDays(5));

        CreditOccupancy expiredOcc = new CreditOccupancy();
        expiredOcc.setQuotaId(10L);
        expiredOcc.setCustomerId("CUST010");
        expiredOcc.setBusinessRefNo("REF-001");
        expiredOcc.setCnyNominalAmt(new BigDecimal("20.00"));

        when(creditQuotaMapper.selectAll()).thenReturn(Collections.singletonList(overLimit));
        when(occupancyMapper.selectExpiredPreOccupies(any(LocalDateTime.class)))
                .thenReturn(Collections.singletonList(expiredOcc));

        Map<String, Object> res = fusionService.aggregateAlerts(false, null);
        Map<String, Long> counts = (Map<String, Long>) res.get("categoryCounts");

        assertEquals(1L, counts.get(FusionCreditCenterService.CAT_OVER_LIMIT));
        assertEquals(1L, counts.get(FusionCreditCenterService.CAT_USAGE_RATE));
        assertEquals(1L, counts.get(FusionCreditCenterService.CAT_EXPIRING_SOON));
        assertEquals(1L, counts.get(FusionCreditCenterService.CAT_PRE_OCCUPY_TIMEOUT));
        assertEquals(4, res.get("totalCount"));
    }

    @Test
    void reconSummary_aggregatesOpenBreaksWithoutAutoMutation() {
        ReconBreak b1 = new ReconBreak();
        b1.setBreakId(1L);
        b1.setBreakStatus("OPEN");
        b1.setDiffAmt(new BigDecimal("120.00"));

        ReconBreak b2 = new ReconBreak();
        b2.setBreakId(2L);
        b2.setBreakStatus("RESOLVED");
        b2.setDiffAmt(new BigDecimal("30.00"));

        when(reconBreakService.listBreaks(null, null)).thenReturn(Arrays.asList(b1, b2));

        Map<String, Object> res = fusionService.reconSummary(null, null);
        assertEquals(2, res.get("totalCount"));
        assertEquals(1L, res.get("openCount"));
        assertEquals(1L, res.get("resolvedCount"));
        assertEquals(new BigDecimal("120.00"), res.get("totalOpenDiffAmt"));
        assertEquals(false, res.get("autoLedgerMutation"));
    }

    @Test
    void policyService_routesWhitelistChangeToMakerChecker() {
        ControlRulePolicy existing = new ControlRulePolicy();
        existing.setRuleCode("USAGE_RATE_WARN");
        existing.setControlLevel("SOFT_WARN");
        existing.setRequiresReview(false);
        existing.setEnabled(true);

        ApprovalAction submitted = new ApprovalAction();
        submitted.setActionId(99L);
        submitted.setStatus("PENDING");

        when(policyMapper.selectByCode("USAGE_RATE_WARN")).thenReturn(existing);
        when(approvalActionService.submit(any(ApprovalActionRequest.class), eq("alice"))).thenReturn(submitted);

        Map<String, Object> res = policyService.updateOrSubmitPolicy(
                "USAGE_RATE_WARN", "WHITELIST", null, null, true, null, "申请白名单", "alice");

        assertFalse((Boolean) res.get("appliedDirectly"));
        assertTrue((Boolean) res.get("requiresReview"));
        assertEquals(99L, res.get("approvalActionId"));
        verify(approvalActionService).submit(any(ApprovalActionRequest.class), anyString());
    }
}
