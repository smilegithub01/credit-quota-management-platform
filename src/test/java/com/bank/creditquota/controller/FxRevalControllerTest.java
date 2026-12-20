package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.dto.fx.FxRevalAuditTxnDTO;
import com.bank.creditquota.dto.fx.FxRevalResult;
import com.bank.creditquota.enums.FxRevalDimension;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.mapper.CreditLedgerTxnMapper;
import com.bank.creditquota.mapper.CreditOccupancyMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.service.FxRevalService;
import com.bank.creditquota.service.LockBucketService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FxRevalControllerTest {

    @Test
    void shouldRejectMissingOrInvalidDimension() {
        FxRevalController controller = new FxRevalController(
                mock(FxRevalService.class),
                mock(LockBucketService.class),
                mock(CreditQuotaMapper.class),
                mock(CreditOccupancyMapper.class),
                mock(CreditLedgerTxnMapper.class),
                null
        );

        BusinessException missingDim = assertThrows(BusinessException.class,
                () -> controller.recalculateFx(Map.of("targetId", "C001")));
        assertEquals(400, missingDim.getCode());
        assertTrue(missingDim.getMessage().contains("UQMS-B001"));

        BusinessException badDim = assertThrows(BusinessException.class,
                () -> controller.recalculateFx(Map.of("dimension", "INVALID", "targetId", "C001")));
        assertEquals(400, badDim.getCode());
        assertTrue(badDim.getMessage().contains("UQMS-B001"));

        BusinessException missingTarget = assertThrows(BusinessException.class,
                () -> controller.recalculateFx(Map.of("dimension", "CUSTOMER")));
        assertEquals(400, missingTarget.getCode());
        assertTrue(missingTarget.getMessage().contains("UQMS-B001"));
    }

    @Test
    void shouldPersistFxRevalLedgerAndToggleLocks() {
        FxRevalService fxRevalService = mock(FxRevalService.class);
        LockBucketService lockBucketService = mock(LockBucketService.class);
        CreditQuotaMapper quotaMapper = mock(CreditQuotaMapper.class);
        CreditOccupancyMapper occupancyMapper = mock(CreditOccupancyMapper.class);
        CreditLedgerTxnMapper ledgerTxnMapper = mock(CreditLedgerTxnMapper.class);

        FxRevalAuditTxnDTO audit = new FxRevalAuditTxnDTO();
        audit.setQuotaId(10L);
        audit.setOccupancyId(100L);
        audit.setCustomerId("C001");
        audit.setOrigCurrency("USD");
        audit.setOldFxRate(new BigDecimal("7.100000"));
        audit.setNewFxRate(new BigDecimal("7.300000"));
        audit.setDeltaNominal(new BigDecimal("200000.00"));
        audit.setDeltaMitigant(BigDecimal.ZERO);
        audit.setDeltaExposure(new BigDecimal("200000.00"));

        FxRevalResult revalResult = new FxRevalResult();
        revalResult.setDimension(FxRevalDimension.CUSTOMER);
        revalResult.setTargetId("C001");
        revalResult.setAuditTxns(List.of(audit));
        revalResult.setBreachQuotaIds(List.of(10L));
        revalResult.setUnlockCandidateQuotaIds(List.of(20L));

        when(quotaMapper.selectByCustomerId("C001")).thenReturn(List.of());
        when(fxRevalService.orchestrateManualReval(eq(FxRevalDimension.CUSTOMER), eq("C001"), any(), anyList()))
                .thenReturn(revalResult);

        FxRevalController controller = new FxRevalController(
                fxRevalService, lockBucketService, quotaMapper, occupancyMapper, ledgerTxnMapper, null);

        ResponseEntity<ApiResponse<FxRevalResult>> response = controller.recalculateFx(
                Map.of("dimension", "CUSTOMER", "targetId", "C001", "rateDate", "2026-12-19"));

        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertEquals(FxRevalDimension.CUSTOMER, response.getBody().getData().getDimension());
        verify(ledgerTxnMapper, times(1)).insert(argThat(t -> "FX_REVAL".equals(t.getTxnType()) && Long.valueOf(10L).equals(t.getQuotaId())));
        verify(lockBucketService, times(1)).lock(eq(10L), eq(LockSource.FX_REVAL_BREACH), anyString(), anyString(), anyString(), anyString());
        verify(lockBucketService, times(1)).unlock(eq(20L), eq(LockSource.FX_REVAL_BREACH), anyString(), anyString(), anyString());
    }
}
