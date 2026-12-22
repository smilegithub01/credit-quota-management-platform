package com.bank.creditquota.service;

import com.bank.creditquota.dto.ApprovalCutoverRequest;
import com.bank.creditquota.dto.ApprovalCutoverResult;
import com.bank.creditquota.dto.CpGateCheckResult;
import com.bank.creditquota.dto.ExpiringQuotaItem;
import com.bank.creditquota.dto.ReservationFsmRequest;
import com.bank.creditquota.dto.ReservationRecord;
import com.bank.creditquota.dto.TempLimitRecord;
import com.bank.creditquota.dto.TempLimitRequest;
import com.bank.creditquota.entity.ApprovalAction;
import com.bank.creditquota.entity.CreditLedgerTxn;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditOccupancy;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.enums.ApprovalActionStatus;
import com.bank.creditquota.enums.ApprovalVersionStatus;
import com.bank.creditquota.enums.ReservationStatus;
import com.bank.creditquota.enums.TempLimitStatus;
import com.bank.creditquota.mapper.ApprovalActionMapper;
import com.bank.creditquota.mapper.CreditLedgerTxnMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditOccupancyMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 阶段 B2-2 验收单测：
 * 临时额度到期只收不放、批复版本切换零双计/在途预占兼容、预占状态机全分支与 30/7 天到期清单。
 */
class StageB2LifecycleTest {

    private CreditQuotaMapper creditQuotaMapper;
    private ApprovalActionMapper approvalActionMapper;
    private CreditNodeLockMapper creditNodeLockMapper;
    private CreditOccupancyMapper creditOccupancyMapper;
    private CpGateService cpGateService;
    private CreditLedgerTxnMapper ledgerTxnMapper;
    private RiskWarningMapper riskWarningMapper;

    private TempLimitService tempLimitService;
    private ReservationFsmService reservationFsmService;
    private ApprovalCutoverService approvalCutoverService;

    @BeforeEach
    void setUp() {
        creditQuotaMapper = mock(CreditQuotaMapper.class);
        approvalActionMapper = mock(ApprovalActionMapper.class);
        creditNodeLockMapper = mock(CreditNodeLockMapper.class);
        creditOccupancyMapper = mock(CreditOccupancyMapper.class);
        cpGateService = mock(CpGateService.class);
        ledgerTxnMapper = mock(CreditLedgerTxnMapper.class);
        riskWarningMapper = mock(RiskWarningMapper.class);

        when(cpGateService.checkGate(any(), any())).thenReturn(CpGateCheckResult.pass("OK"));
        when(creditNodeLockMapper.selectActiveByQuotaId(any())).thenReturn(Collections.emptyList());

        tempLimitService = new TempLimitService(creditQuotaMapper, approvalActionMapper, creditNodeLockMapper);
        reservationFsmService = new ReservationFsmService(
                creditQuotaMapper, creditNodeLockMapper, cpGateService, ledgerTxnMapper, riskWarningMapper);
        approvalCutoverService = new ApprovalCutoverService(
                creditQuotaMapper, creditOccupancyMapper, reservationFsmService);
    }

    @Test
    void tempLimit_shouldIncreaseAfterMakerCheckerAndLockNewOccupyOnlyOnExpiryOverBase() {
        CreditQuota quota = buildQuota(1L, 100L, "C001", "1000.00", "1150.00", LocalDate.of(2027, 6, 30));
        when(creditQuotaMapper.selectById(1L)).thenReturn(quota);

        final ApprovalAction[] persistedAction = new ApprovalAction[1];
        doAnswer(inv -> {
            ApprovalAction a = inv.getArgument(0);
            a.setActionId(9001L);
            persistedAction[0] = a;
            return 1;
        }).when(approvalActionMapper).insert(any(ApprovalAction.class));
        when(approvalActionMapper.selectList(any(), eq("TEMP_LIMIT"), eq(1L)))
                .thenAnswer(inv -> persistedAction[0] != null ? List.of(persistedAction[0]) : Collections.emptyList());
        when(creditQuotaMapper.updateTempLimit(eq(1L), any(), any(), anyString(), any()))
                .thenAnswer(inv -> {
                    quota.setTempLimitAmt(inv.getArgument(1));
                    quota.setTempExpireDate(inv.getArgument(2));
                    quota.setTempStatus(inv.getArgument(3));
                    return 1;
                });

        TempLimitRequest req = new TempLimitRequest();
        req.setQuotaId(1L);
        req.setTempLimitAmt(new BigDecimal("300.00"));
        req.setEffectiveDate(LocalDate.of(2026, 12, 1));
        req.setExpireDate(LocalDate.of(2026, 12, 15));
        req.setReason("季节性备货");

        TempLimitRecord pending = tempLimitService.submitTempLimitIncrease(req, "maker_01");
        assertEquals(TempLimitStatus.PENDING, pending.getTempStatus());
        assertEquals(new BigDecimal("1000.00"), tempLimitService.getEffectiveLimit(1L, LocalDate.of(2026, 12, 10)));

        // Maker-Checker 复核通过（保留 DB 持久化后的 payloadJson / targetId）
        persistedAction[0].setStatus(ApprovalActionStatus.APPROVED.name());
        persistedAction[0].setConfirmedBy("checker_02");
        when(approvalActionMapper.selectById(9001L)).thenReturn(persistedAction[0]);

        TempLimitRecord active = tempLimitService.activateApprovedTempLimit(9001L);
        assertEquals(TempLimitStatus.ACTIVE, active.getTempStatus());
        assertEquals(new BigDecimal("1300.00"), tempLimitService.getEffectiveLimit(1L, LocalDate.of(2026, 12, 10)));

        // 到期扫描：存量 1150 > 基础 1000，不动存量、清零临时额、挂 TEMP_EXPIRED 锁、只停新增允许还款
        when(creditQuotaMapper.selectByTempStatusAndExpireBefore(eq("ACTIVE"), eq(LocalDate.of(2026, 12, 20))))
                .thenReturn(List.of(quota));
        when(creditNodeLockMapper.selectActiveByQuotaIdSourceAndRef(eq(1L), eq("TEMP_EXPIRED"), any()))
                .thenReturn(Collections.emptyList());

        List<TempLimitRecord> expired = tempLimitService.scanAndExpireTempLimits(LocalDate.of(2026, 12, 20));
        assertEquals(1, expired.size());
        TempLimitRecord exp = expired.get(0);
        assertEquals(TempLimitStatus.EXPIRED, exp.getTempStatus());
        assertEquals(0, exp.getTempLimitAmt().compareTo(BigDecimal.ZERO));
        assertEquals(0, exp.getOverBaseAmt().compareTo(new BigDecimal("150.00")));
        assertTrue(exp.isLockAddedOnExpiry());
        // 存量占用未被篡改
        assertEquals(0, quota.getExposureOccupied().compareTo(new BigDecimal("1150.00")));

        ArgumentCaptor<CreditNodeLock> lockCaptor = ArgumentCaptor.forClass(CreditNodeLock.class);
        verify(creditNodeLockMapper).insert(lockCaptor.capture());
        CreditNodeLock addedLock = lockCaptor.getValue();
        assertEquals("TEMP_EXPIRED", addedLock.getLockSource());
        assertEquals("NEW_OCCUPY", addedLock.getLockScope());

        // 挂载 TEMP_EXPIRED 锁后：拦截新增，允许还款
        when(creditNodeLockMapper.selectActiveByQuotaId(1L)).thenReturn(List.of(addedLock));
        assertNotNull(tempLimitService.checkOperationAllowed(1L, LockPolicy.OpKind.NEW_OCCUPY, LocalDate.of(2026, 12, 20)));
        assertNull(tempLimitService.checkOperationAllowed(1L, LockPolicy.OpKind.REPAY, LocalDate.of(2026, 12, 20)));
    }

    @Test
    void approvalCutover_shouldMigrateZeroDoubleCountKeepRunoffAndPreserveInFlightReservations() {
        CreditQuota oldMapped = buildQuota(10L, 100L, "C001", "5000.00", "2000.00", LocalDate.of(2027, 1, 1));
        CreditQuota oldRunoff = buildQuota(11L, 100L, "C001", "3000.00", "1000.00", LocalDate.of(2027, 1, 1));
        CreditQuota newTarget = buildQuota(20L, 200L, "C001", "8000.00", "500.00", LocalDate.of(2028, 1, 1));

        when(creditQuotaMapper.selectAll()).thenReturn(List.of(oldMapped, oldRunoff, newTarget));
        when(creditQuotaMapper.selectById(10L)).thenReturn(oldMapped);
        when(creditQuotaMapper.selectById(20L)).thenReturn(newTarget);

        CreditOccupancy mappedOcc = buildOccupancy(1L, 10L, 100L, "BIZ-MIG-01", "2000.00", "2000.00");
        CreditOccupancy runoffOcc = buildOccupancy(2L, 11L, 100L, "BIZ-RUNOFF-01", "1000.00", "1000.00");
        when(creditOccupancyMapper.selectByQuotaIdAndStatus(10L, "CONFIRMED")).thenReturn(List.of(mappedOcc));
        when(creditOccupancyMapper.selectByQuotaIdAndStatus(11L, "CONFIRMED")).thenReturn(List.of(runoffOcc));

        // 切换前在旧批复下存在 1 笔在途预占
        ReservationFsmRequest rsvReq = new ReservationFsmRequest();
        rsvReq.setRequestId("REQ-INFLIGHT-1");
        rsvReq.setQuotaId(10L);
        rsvReq.setApprovalId(100L);
        rsvReq.setNominalAmt(new BigDecimal("300.00"));
        rsvReq.setExpireAt(LocalDateTime.of(2026, 12, 25, 12, 0));
        ReservationRecord inFlight = reservationFsmService.reserve(rsvReq, LocalDate.of(2026, 12, 20));

        ApprovalCutoverRequest cutoverReq = new ApprovalCutoverRequest();
        cutoverReq.setOldApprovalId(100L);
        cutoverReq.setNewApprovalId(200L);
        cutoverReq.setQuotaIdMapping(Map.of(10L, 20L));
        cutoverReq.setKeepRunoff(true);
        cutoverReq.setOperator("risk_admin");

        ApprovalCutoverResult result = approvalCutoverService.cutover(cutoverReq);

        assertEquals(ApprovalVersionStatus.RUNOFF, result.getOldVersionStatus());
        assertEquals(1, result.getMigratedOccupancyCount());
        assertEquals(0, result.getMigratedExposureAmt().compareTo(new BigDecimal("2000.00")));
        assertEquals(1, result.getRunoffOccupancyCount());
        assertEquals(0, result.getRunoffExposureAmt().compareTo(new BigDecimal("1000.00")));
        assertEquals(1, result.getInFlightReservedCount());
        assertTrue(result.getInFlightReservationRefs().contains(inFlight.getReservationNo()));
        assertFalse(result.isDoubleCountDetected());

        // 零双计校验：旧额度清零，新额度 = 原 500 + 迁入 2000 = 2500
        assertEquals(0, oldMapped.getExposureOccupied().compareTo(BigDecimal.ZERO));
        assertEquals(0, newTarget.getExposureOccupied().compareTo(new BigDecimal("2500.00")));
        assertEquals(200L, mappedOcc.getApprovalId());
        assertEquals(20L, mappedOcc.getQuotaId());
        assertEquals("BIZ-MIG-01", mappedOcc.getBusinessRefNo());

        // 共享上限保留 RUNOFF 敞口 1000
        assertEquals(0, approvalCutoverService.getRunoffExposureForSharedCeiling(200L)
                .compareTo(new BigDecimal("1000.00")));

        // 旧批复禁止新预占，但旧债还款不受旧 PRE CP 污染
        ReservationFsmRequest blockedReq = new ReservationFsmRequest();
        blockedReq.setRequestId("REQ-AFTER-CUTOVER");
        blockedReq.setQuotaId(10L);
        blockedReq.setApprovalId(100L);
        blockedReq.setNominalAmt(new BigDecimal("100.00"));
        assertThrows(IllegalStateException.class,
                () -> reservationFsmService.reserve(blockedReq, LocalDate.of(2026, 12, 20)));
        assertTrue(approvalCutoverService.canRepayOldDebt(100L, 11L));
    }

    @Test
    void reservationFsm_shouldSupportAllBranchesIdempotencyAndLateConfirmedForceBook() {
        CreditQuota quota = buildQuota(50L, 500L, "C005", "1000.00", "900.00", LocalDate.of(2027, 12, 31));
        when(creditQuotaMapper.selectById(50L)).thenReturn(quota);

        // 强制幂等键缺失 -> B001
        ReservationFsmRequest missingKey = new ReservationFsmRequest();
        missingKey.setQuotaId(50L);
        missingKey.setNominalAmt(new BigDecimal("100.00"));
        assertThrows(IllegalArgumentException.class,
                () -> reservationFsmService.reserve(missingKey, LocalDate.of(2026, 12, 20)));

        // 预占 + requestId 幂等重放
        ReservationFsmRequest r1 = new ReservationFsmRequest();
        r1.setRequestId("REQ-PARTIAL-01");
        r1.setQuotaId(50L);
        r1.setApprovalId(500L);
        r1.setNominalAmt(new BigDecimal("200.00"));
        r1.setExpireAt(LocalDateTime.of(2026, 12, 21, 12, 0));

        ReservationRecord reserved = reservationFsmService.reserve(r1, LocalDate.of(2026, 12, 20));
        assertEquals(ReservationStatus.RESERVED, reserved.getStatus());
        assertFalse(reserved.isIdempotentReplay());

        ReservationRecord replayReserve = reservationFsmService.reserve(r1, LocalDate.of(2026, 12, 20));
        assertEquals(reserved.getReservationNo(), replayReserve.getReservationNo());
        assertTrue(replayReserve.isIdempotentReplay());

        // 部分确认 + 释放余量 + coreTxnNo 幂等重放
        ReservationFsmRequest partialConfirm = new ReservationFsmRequest();
        partialConfirm.setReservationNo(reserved.getReservationNo());
        partialConfirm.setCoreTxnNo("CORE-TXN-PARTIAL-1");
        partialConfirm.setNominalAmt(new BigDecimal("120.00"));
        partialConfirm.setExposureAmt(new BigDecimal("120.00"));

        ReservationRecord partial = reservationFsmService.confirm(partialConfirm, LocalDateTime.of(2026, 12, 20, 15, 0));
        assertEquals(ReservationStatus.PARTIAL_CONFIRMED, partial.getStatus());
        assertEquals(0, partial.getReleasedNominalAmt().compareTo(new BigDecimal("80.00")));

        ReservationRecord replayConfirm = reservationFsmService.confirm(partialConfirm, LocalDateTime.of(2026, 12, 20, 15, 5));
        assertTrue(replayConfirm.isIdempotentReplay());
        assertEquals(ReservationStatus.PARTIAL_CONFIRMED, replayConfirm.getStatus());

        // 取消分支
        ReservationFsmRequest r2 = new ReservationFsmRequest();
        r2.setRequestId("REQ-CANCEL-01");
        r2.setQuotaId(50L);
        r2.setApprovalId(500L);
        r2.setNominalAmt(new BigDecimal("100.00"));
        ReservationRecord toCancel = reservationFsmService.reserve(r2, LocalDate.of(2026, 12, 20));
        ReservationRecord cancelled = reservationFsmService.cancel(toCancel.getReservationNo(), "maker_01", "客户撤单");
        assertEquals(ReservationStatus.CANCELLED, cancelled.getStatus());
        assertEquals(0, cancelled.getReleasedNominalAmt().compareTo(new BigDecimal("100.00")));

        // 超时 -> EXPIRED -> LATE_CONFIRMED 强入账（抬 over_limit_amt + RECON_BREAK 告警 + 账本流水）
        ReservationFsmRequest r3 = new ReservationFsmRequest();
        r3.setRequestId("REQ-LATE-01");
        r3.setQuotaId(50L);
        r3.setApprovalId(500L);
        r3.setNominalAmt(new BigDecimal("250.00"));
        r3.setExpireAt(LocalDateTime.of(2026, 12, 20, 10, 0));
        ReservationRecord toExpire = reservationFsmService.reserve(r3, LocalDate.of(2026, 12, 20));

        List<ReservationRecord> expiredList = reservationFsmService.scanAndExpire(LocalDateTime.of(2026, 12, 20, 11, 0));
        assertEquals(1, expiredList.size());
        assertEquals(ReservationStatus.EXPIRED, expiredList.get(0).getStatus());

        ReservationFsmRequest lateReq = new ReservationFsmRequest();
        lateReq.setReservationNo(toExpire.getReservationNo());
        lateReq.setCoreTxnNo("CORE-TXN-LATE-1");
        lateReq.setNominalAmt(new BigDecimal("250.00"));
        lateReq.setExposureAmt(new BigDecimal("250.00"));

        ReservationRecord late = reservationFsmService.confirm(lateReq, LocalDateTime.of(2026, 12, 20, 11, 30));
        assertEquals(ReservationStatus.LATE_CONFIRMED, late.getStatus());
        // 原 900 + 250 = 1150 > 限额 1000 => 超限 150
        assertEquals(0, late.getOverLimitAmt().compareTo(new BigDecimal("150.00")));
        assertEquals("RECON_BREAK", late.getAlertCode());
        verify(riskWarningMapper, times(1)).insert(any(RiskWarning.class));
        verify(ledgerTxnMapper, times(1)).insert(any(CreditLedgerTxn.class));
    }

    @Test
    void expiringQuotas_shouldFilter30And7DaysReadOnly() {
        LocalDate today = LocalDate.of(2026, 12, 20);
        CreditQuota in5Days = buildQuota(1L, 10L, "C1", "1000.00", "200.00", today.plusDays(5));
        CreditQuota in20Days = buildQuota(2L, 10L, "C2", "1000.00", "200.00", today.plusDays(20));
        CreditQuota in45Days = buildQuota(3L, 10L, "C3", "1000.00", "200.00", today.plusDays(45));
        CreditQuota past = buildQuota(4L, 10L, "C4", "1000.00", "200.00", today.minusDays(2));

        when(creditQuotaMapper.selectAll()).thenReturn(List.of(in5Days, in20Days, in45Days, past));

        List<ExpiringQuotaItem> within7 = tempLimitService.getExpiringQuotas(7, today);
        assertEquals(1, within7.size());
        assertEquals(1L, within7.get(0).getQuotaId());
        assertEquals("7D", within7.get(0).getWindowBucket());

        List<ExpiringQuotaItem> within30 = tempLimitService.getExpiringQuotas(30, today);
        assertEquals(2, within30.size());
        assertEquals(1L, within30.get(0).getQuotaId());
        assertEquals(2L, within30.get(1).getQuotaId());
        assertEquals("30D", within30.get(1).getWindowBucket());
    }

    private CreditQuota buildQuota(Long quotaId, Long approvalId, String customerId,
                                   String limit, String occupied, LocalDate expireDate) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(quotaId);
        q.setApprovalId(approvalId);
        q.setCustomerId(customerId);
        q.setQuotaType("WORKING_CAPITAL");
        q.setQuotaStatus("ACTIVE");
        q.setTotalQuota(new BigDecimal(limit));
        q.setExposureLimitAmt(new BigDecimal(limit));
        q.setUsedQuota(new BigDecimal(occupied));
        q.setNominalOccupied(new BigDecimal(occupied));
        q.setConfirmedNominal(new BigDecimal(occupied));
        q.setExposureOccupied(new BigDecimal(occupied));
        q.setConfirmedExposure(new BigDecimal(occupied));
        q.setAvailableExposure(new BigDecimal(limit).subtract(new BigDecimal(occupied)));
        q.setExpireDate(expireDate.atStartOfDay());
        q.setVersion(0);
        return q;
    }

    private CreditOccupancy buildOccupancy(Long occId, Long quotaId, Long approvalId,
                                           String refNo, String nominal, String exposure) {
        CreditOccupancy o = new CreditOccupancy();
        o.setOccupancyId(occId);
        o.setQuotaId(quotaId);
        o.setApprovalId(approvalId);
        o.setBusinessRefNo(refNo);
        o.setOccupancyStatus("CONFIRMED");
        o.setCnyNominalAmt(new BigDecimal(nominal));
        o.setExposureAmt(new BigDecimal(exposure));
        o.setReleasedNominalAmt(BigDecimal.ZERO);
        o.setReleasedExposureAmt(BigDecimal.ZERO);
        o.setVersion(0);
        return o;
    }
}
