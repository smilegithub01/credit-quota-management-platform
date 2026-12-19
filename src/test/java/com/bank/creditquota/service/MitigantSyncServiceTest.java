package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.dto.mitigant.MitigantAllocationRequest;
import com.bank.creditquota.dto.mitigant.MitigantAllocationResult;
import com.bank.creditquota.dto.mitigant.MitigantSyncRequest;
import com.bank.creditquota.dto.mitigant.MitigantSyncResult;
import com.bank.creditquota.entity.MitigantAllocation;
import com.bank.creditquota.entity.MitigantLedger;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.enums.MitigantMode;
import com.bank.creditquota.mapper.MitigantAllocationMapper;
import com.bank.creditquota.mapper.MitigantLedgerMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MitigantSyncServiceTest {

    @Mock
    private MitigantLedgerMapper mitigantLedgerMapper;

    @Mock
    private MitigantAllocationMapper mitigantAllocationMapper;

    @InjectMocks
    private MitigantSyncService mitigantSyncService;

    @Test
    @DisplayName("TC-05: USD 300万 × 7.20 × (1 - 0.03) = 20,952,000.00，超额部分记为溢出金额")
    void tc05_crossCurrencyHaircutAndCappedDeduction() {
        when(mitigantLedgerMapper.selectByExternalRefNo("EXT-USD-001")).thenReturn(null);
        when(mitigantLedgerMapper.selectByQuotaId(101L)).thenReturn(List.of());
        doAnswer(invocation -> {
            MitigantLedger arg = invocation.getArgument(0);
            arg.setMitigantId(1L);
            return 1;
        }).when(mitigantLedgerMapper).insert(any(MitigantLedger.class));

        MitigantSyncRequest req = new MitigantSyncRequest();
        req.setExternalRefNo("EXT-USD-001");
        req.setCustomerId("CUST-001");
        req.setQuotaId(101L);
        req.setMitigantType("CASH_MARGIN");
        req.setPoolMode(MitigantMode.PER_CONTRACT);
        req.setOrigCurrency("USD");
        req.setOrigFaceAmt(new BigDecimal("3000000.00"));
        req.setFxRate(new BigDecimal("7.200000"));
        req.setHaircutRate(new BigDecimal("0.030000"));
        req.setTargetExposureAmt(new BigDecimal("20000000.00"));
        req.setOperator("CORE_SYNC");

        MitigantSyncResult res = mitigantSyncService.syncMitigant(req);

        assertEquals(MitigantSyncService.STATUS_SYNCED, res.getStatus());
        assertEquals(new BigDecimal("20952000.00"), res.getNetCnyAmt());
        assertEquals(new BigDecimal("20000000.00"), res.getAppliedDeductAmt());
        assertEquals(new BigDecimal("952000.00"), res.getOverflowAmt());
        assertEquals(new BigDecimal("20952000.00"), res.getAvailableCnyAmt());
        assertNull(res.getLockSource());
        verify(mitigantLedgerMapper).insert(any(MitigantLedger.class));
    }

    @Test
    @DisplayName("TC-06: 一担保多笔总量守卫，累计分摊超 net_cny_amt 拒 UQMS-B022")
    void tc06_totalAllocationGuardRejectsB022() {
        MitigantLedger ledger = new MitigantLedger();
        ledger.setMitigantId(10L);
        ledger.setMitigantType("GOV_BOND");
        ledger.setPoolMode(MitigantMode.POOL_NETTING.name());
        ledger.setNetCnyAmt(new BigDecimal("10000000.00"));
        ledger.setAllocatedCnyAmt(new BigDecimal("7000000.00"));
        ledger.setAvailableCnyAmt(new BigDecimal("3000000.00"));

        when(mitigantLedgerMapper.selectById(10L)).thenReturn(ledger);
        when(mitigantLedgerMapper.selectByQuotaId(202L)).thenReturn(List.of());
        when(mitigantAllocationMapper.sumActiveAllocatedByMitigantId(10L))
                .thenReturn(new BigDecimal("7000000.00"));

        MitigantAllocationRequest req = new MitigantAllocationRequest();
        req.setMitigantId(10L);
        req.setQuotaId(202L);
        req.setOccupancyId(9001L);
        req.setRequestAmt(new BigDecimal("3000000.01"));
        req.setPoolMode(MitigantMode.POOL_NETTING);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> mitigantSyncService.allocateMitigant(req));
        assertEquals(409, ex.getCode());
        assertTrue(ex.getMessage().contains("UQMS-B022"));
        verify(mitigantAllocationMapper, never()).insert(any());
    }

    @Test
    @DisplayName("TC-06 正向: 一担保多笔分摊未超净额时成功落库并更新可用余额")
    void tc06_allocationWithinLimitSucceeds() {
        MitigantLedger ledger = new MitigantLedger();
        ledger.setMitigantId(10L);
        ledger.setMitigantType("CD_PLEDGE");
        ledger.setPoolMode(MitigantMode.POOL_NETTING.name());
        ledger.setNetCnyAmt(new BigDecimal("10000000.00"));
        ledger.setAllocatedCnyAmt(new BigDecimal("7000000.00"));

        when(mitigantLedgerMapper.selectById(10L)).thenReturn(ledger);
        when(mitigantLedgerMapper.selectByQuotaId(202L)).thenReturn(List.of());
        when(mitigantAllocationMapper.sumActiveAllocatedByMitigantId(10L))
                .thenReturn(new BigDecimal("7000000.00"));
        doAnswer(invocation -> {
            MitigantAllocation a = invocation.getArgument(0);
            a.setAllocationId(88L);
            return 1;
        }).when(mitigantAllocationMapper).insert(any(MitigantAllocation.class));

        MitigantAllocationRequest req = new MitigantAllocationRequest();
        req.setMitigantId(10L);
        req.setQuotaId(202L);
        req.setOccupancyId(9002L);
        req.setRequestAmt(new BigDecimal("3000000.00"));
        req.setPoolMode(MitigantMode.POOL_NETTING);
        req.setOperator("RISK_USER");

        MitigantAllocationResult res = mitigantSyncService.allocateMitigant(req);
        assertEquals(88L, res.getAllocationId());
        assertEquals(new BigDecimal("10000000.00"), res.getTotalAllocatedCnyAmt());
        assertEquals(new BigDecimal("0.00"), res.getRemainingAvailableAmt());
        assertEquals("ACTIVE", res.getStatus());
        verify(mitigantLedgerMapper).updateById(any(MitigantLedger.class));
    }

    @Test
    @DisplayName("TC-07: 一般押品（REAL_ESTATE_MORTGAGE / EQUITY_PLEDGE）一律拒 UQMS-B020")
    void tc07_generalCollateralRejectedB020() {
        for (String forbiddenType : List.of("REAL_ESTATE_MORTGAGE", "EQUITY_PLEDGE", "EQUIPMENT_PLEDGE")) {
            MitigantSyncRequest req = new MitigantSyncRequest();
            req.setMitigantType(forbiddenType);
            req.setCustomerId("CUST-001");
            req.setOrigFaceAmt(new BigDecimal("1000000.00"));

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> mitigantSyncService.syncMitigant(req));
            assertEquals(409, ex.getCode());
            assertTrue(ex.getMessage().contains("UQMS-B020"),
                    "期望包含 UQMS-B020，实际=" + ex.getMessage());
        }
        verifyNoInteractions(mitigantLedgerMapper);
    }

    @Test
    @DisplayName("TC-07 白名单: 5 类低风险缓释品全部放行")
    void tc07_allFiveLowRiskWhitelistTypesAllowed() {
        List<String> allowed = List.of(
                "CASH_MARGIN", "CD_PLEDGE", "GOV_BOND", "BANK_GUARANTEE_SBLC", "LOW_RISK_LC"
        );
        for (String type : allowed) {
            assertDoesNotThrow(() -> mitigantSyncService.validateLowRiskType(type));
        }
    }

    @Test
    @DisplayName("TC-08: 同额度节点 PER_CONTRACT 与 POOL_NETTING 混用拒 UQMS-B021")
    void tc08_modeConflictRejectedB021() {
        MitigantLedger existingOnNode = new MitigantLedger();
        existingOnNode.setMitigantId(50L);
        existingOnNode.setQuotaId(303L);
        existingOnNode.setPoolMode(MitigantMode.PER_CONTRACT.name());
        existingOnNode.setMitigantStatus(MitigantSyncService.STATUS_VALID);

        when(mitigantLedgerMapper.selectByQuotaId(303L)).thenReturn(List.of(existingOnNode));

        MitigantSyncRequest req = new MitigantSyncRequest();
        req.setCustomerId("CUST-001");
        req.setQuotaId(303L);
        req.setMitigantType("BANK_GUARANTEE_SBLC");
        req.setPoolMode(MitigantMode.POOL_NETTING);
        req.setOrigFaceAmt(new BigDecimal("500000.00"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> mitigantSyncService.syncMitigant(req));
        assertEquals(409, ex.getCode());
        assertTrue(ex.getMessage().contains("UQMS-B021"));
        verify(mitigantLedgerMapper, never()).insert(any());
    }

    @Test
    @DisplayName("TC-16: 缓释先到未绑定 quotaId 时暂挂 PENDING_MATCH")
    void tc16_mitigantArrivesFirstPendingMatch() {
        doAnswer(invocation -> {
            MitigantLedger arg = invocation.getArgument(0);
            arg.setMitigantId(99L);
            return 1;
        }).when(mitigantLedgerMapper).insert(any(MitigantLedger.class));

        MitigantSyncRequest req = new MitigantSyncRequest();
        req.setCustomerId("CUST-009");
        req.setQuotaId(null);
        req.setMitigantType("LOW_RISK_LC");
        req.setPoolMode(MitigantMode.PER_CONTRACT);
        req.setOrigCurrency("CNY");
        req.setOrigFaceAmt(new BigDecimal("2000000.00"));
        req.setFxRate(new BigDecimal("1.000000"));
        req.setHaircutRate(new BigDecimal("0.000000"));

        MitigantSyncResult res = mitigantSyncService.syncMitigant(req);
        assertEquals(MitigantSyncService.STATUS_PENDING_MATCH, res.getStatus());
        assertEquals(99L, res.getMitigantId());
        assertNull(res.getQuotaId());
        assertEquals(new BigDecimal("2000000.00"), res.getNetCnyAmt());
    }

    @Test
    @DisplayName("TC-04: 净额全量覆盖为 0（失效/司法查封）时产出 COLLATERAL_BREACH 缺口")
    void tc04_netOverwriteZeroTriggersCollateralBreach() {
        MitigantLedger existing = new MitigantLedger();
        existing.setMitigantId(77L);
        existing.setMitigantNo("MIT-EXIST-77");
        existing.setExternalRefNo("EXT-SEIZED-77");
        existing.setCustomerId("CUST-001");
        existing.setQuotaId(404L);
        existing.setMitigantType("CASH_MARGIN");
        existing.setPoolMode(MitigantMode.PER_CONTRACT.name());
        existing.setNetCnyAmt(new BigDecimal("5000000.00"));
        existing.setAllocatedCnyAmt(new BigDecimal("4200000.00"));
        existing.setAvailableCnyAmt(new BigDecimal("800000.00"));
        existing.setMitigantStatus(MitigantSyncService.STATUS_VALID);

        when(mitigantLedgerMapper.selectByExternalRefNo("EXT-SEIZED-77")).thenReturn(existing);
        when(mitigantLedgerMapper.selectByQuotaId(404L)).thenReturn(List.of(existing));

        MitigantSyncRequest req = new MitigantSyncRequest();
        req.setExternalRefNo("EXT-SEIZED-77");
        req.setCustomerId("CUST-001");
        req.setQuotaId(404L);
        req.setMitigantType("CASH_MARGIN");
        req.setPoolMode(MitigantMode.PER_CONTRACT);
        req.setOverrideNetCnyAmt(BigDecimal.ZERO);
        req.setOperator("JUDICIAL_SYNC");

        MitigantSyncResult res = mitigantSyncService.syncMitigant(req);
        assertEquals(MitigantSyncService.STATUS_BREACH_DETECTED, res.getStatus());
        assertEquals(LockSource.COLLATERAL_BREACH, res.getLockSource());
        assertEquals(new BigDecimal("0.00"), res.getNetCnyAmt());
        assertEquals(new BigDecimal("4200000.00"), res.getBreachShortfallAmt());
        assertEquals(new BigDecimal("0.00"), res.getAvailableCnyAmt());
        verify(mitigantLedgerMapper).updateById(any(MitigantLedger.class));
    }
}
