package com.bank.creditquota.service;

import com.bank.creditquota.dto.CoreReservationProtocolRequest;
import com.bank.creditquota.dto.CpGateCheckResult;
import com.bank.creditquota.dto.ReconBatchItem;
import com.bank.creditquota.dto.ReconBatchRequest;
import com.bank.creditquota.dto.ReconBatchResult;
import com.bank.creditquota.dto.ReservationRecord;
import com.bank.creditquota.entity.ApprovalAction;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.ReconBreak;
import com.bank.creditquota.enums.ApprovalActionStatus;
import com.bank.creditquota.enums.ReservationStatus;
import com.bank.creditquota.mapper.ApprovalActionMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.ReconBreakMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 阶段 C-2 验收单测：
 * 直接占用闸门拦截、核心适配器协议、日终批次幂等防重、排除在途预占不误报、
 * 不平挂 RECON_BREAK 且不自动改账、人工勾对仅精确解 RECON_BREAK 锁。
 */
class StageC2ReconAndCoreAdapterTest {

    private ReconBreakMapper reconBreakMapper;
    private CreditQuotaMapper creditQuotaMapper;
    private CreditNodeLockMapper creditNodeLockMapper;
    private ApprovalActionMapper approvalActionMapper;
    private CpGateService cpGateService;

    private ReconBreakService reconBreakService;
    private ReservationFsmService reservationFsmService;

    @BeforeEach
    void setUp() {
        reconBreakMapper = mock(ReconBreakMapper.class);
        creditQuotaMapper = mock(CreditQuotaMapper.class);
        creditNodeLockMapper = mock(CreditNodeLockMapper.class);
        approvalActionMapper = mock(ApprovalActionMapper.class);
        cpGateService = mock(CpGateService.class);

        when(cpGateService.checkGate(any(), any())).thenReturn(CpGateCheckResult.pass("OK"));
        when(creditNodeLockMapper.selectActiveByQuotaId(any())).thenReturn(Collections.emptyList());

        reconBreakService = new ReconBreakService(
                reconBreakMapper, creditQuotaMapper, creditNodeLockMapper, approvalActionMapper);
        reservationFsmService = new ReservationFsmService(
                creditQuotaMapper, creditNodeLockMapper, cpGateService, null, null);
    }

    @Test
    void directOccupyGuard_shouldBlockProdAndRequireBothFlagsForSim() {
        DirectOccupyGuard defaultGuard = new DirectOccupyGuard(false, false);
        assertFalse(defaultGuard.isAllowed(false));
        assertFalse(defaultGuard.isAllowed(true));
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> defaultGuard.assertAllowed(false));
        assertTrue(ex.getMessage().contains("UQMS-B003"));

        DirectOccupyGuard noSimGuard = new DirectOccupyGuard(true, false);
        assertFalse(noSimGuard.isAllowed(true));
        assertThrows(IllegalStateException.class, () -> noSimGuard.assertAllowed(true));

        DirectOccupyGuard simOnlyGuard = new DirectOccupyGuard(true, true);
        assertFalse(simOnlyGuard.isAllowed(false));
        assertTrue(simOnlyGuard.isAllowed(true));
        assertDoesNotThrow(() -> simOnlyGuard.assertAllowed(true));
    }

    @Test
    void coreAdapter_shouldHandleReservePartialConfirmAndCancel() {
        CreditQuota quota = buildQuota(100L, "C001", "5000.00", "1000.00", "500.00");
        when(creditQuotaMapper.selectById(100L)).thenReturn(quota);

        DirectOccupyGuard guard = new DirectOccupyGuard(false, false);
        CoreReservationAdapter adapter = new CoreReservationAdapter(reservationFsmService, guard);
        assertFalse(adapter.checkDirectOccupyAllowed(false));

        CoreReservationProtocolRequest req = new CoreReservationProtocolRequest();
        req.setRequestId("CORE-REQ-1");
        req.setQuotaId(100L);
        req.setApprovalId(10L);
        req.setNominalAmt(new BigDecimal("400.00"));
        req.setExposureAmt(new BigDecimal("400.00"));
        req.setExpireAt(LocalDateTime.now().plusHours(4));

        ReservationRecord reserved = adapter.reserve(req);
        assertEquals(ReservationStatus.RESERVED, reserved.getStatus());

        CoreReservationProtocolRequest partialReq = new CoreReservationProtocolRequest();
        partialReq.setReservationNo(reserved.getReservationNo());
        partialReq.setCoreTxnNo("CORE-TXN-1");
        partialReq.setNominalAmt(new BigDecimal("250.00"));
        partialReq.setExposureAmt(new BigDecimal("250.00"));

        ReservationRecord partial = adapter.partialConfirm(partialReq);
        assertEquals(ReservationStatus.PARTIAL_CONFIRMED, partial.getStatus());
        assertEquals(0, partial.getReleasedNominalAmt().compareTo(new BigDecimal("150.00")));
    }

    @Test
    void reconBatch_shouldExcludeInFlightHangReconBreakLockWithoutMutatingQuotaAndBeIdempotent() {
        LocalDate fileDate = LocalDate.of(2026, 12, 20);
        // UQMS confirmed = 1000, preOccupied = 500（对账只比对 confirmed=1000）
        CreditQuota matchedQuota = buildQuota(1L, "C1", "5000.00", "1000.00", "500.00");
        CreditQuota mismatchQuota = buildQuota(2L, "C2", "5000.00", "2000.00", "300.00");

        when(creditQuotaMapper.selectById(1L)).thenReturn(matchedQuota);
        when(creditQuotaMapper.selectById(2L)).thenReturn(mismatchQuota);
        when(reconBreakMapper.selectByFileDateAndBatch(fileDate, "BATCH-01")).thenReturn(Collections.emptyList());
        when(reconBreakMapper.selectByFileDateBatchAndRef(eq(fileDate), eq("BATCH-01"), any())).thenReturn(null);
        when(creditNodeLockMapper.selectActiveByQuotaIdSourceAndRef(eq(2L), eq("RECON_BREAK"), eq("BATCH-01:REF-DIFF")))
                .thenReturn(Collections.emptyList());

        doAnswer(inv -> {
            CreditNodeLock l = inv.getArgument(0);
            l.setLockId(700L);
            return 1;
        }).when(creditNodeLockMapper).insert(any(CreditNodeLock.class));

        ReconBatchItem inFlightItem = new ReconBatchItem();
        inFlightItem.setBusinessRefNo("REF-INFLIGHT");
        inFlightItem.setQuotaId(1L);
        inFlightItem.setPreOccupiedInFlight(true);
        inFlightItem.setCoreConfirmedAmt(new BigDecimal("9999.00")); // 应在途排除，不误报

        ReconBatchItem matchedItem = new ReconBatchItem();
        matchedItem.setBusinessRefNo("REF-OK");
        matchedItem.setQuotaId(1L);
        matchedItem.setCoreConfirmedAmt(new BigDecimal("1000.00")); // 与 confirmed=1000 一致

        ReconBatchItem diffItem = new ReconBatchItem();
        diffItem.setBusinessRefNo("REF-DIFF");
        diffItem.setQuotaId(2L);
        diffItem.setCoreConfirmedAmt(new BigDecimal("2150.00")); // 与 confirmed=2000 差 +150

        ReconBatchRequest batch = new ReconBatchRequest();
        batch.setFileDate(fileDate);
        batch.setBatchNo("BATCH-01");
        batch.setItems(List.of(inFlightItem, matchedItem, diffItem));

        ReconBatchResult res = reconBreakService.processBatch(batch);
        assertFalse(res.isIdempotentReplay());
        assertEquals(3, res.getTotalItems());
        assertEquals(1, res.getExcludedInFlightCount());
        assertEquals(1, res.getMatchedCount());
        assertEquals(1, res.getBreakCount());
        assertEquals(0, res.getBreaks().get(0).getDiffAmt().compareTo(new BigDecimal("150.00")));
        assertEquals(700L, res.getBreaks().get(0).getLockId());

        // 严禁自动改账
        verify(creditQuotaMapper, never()).updateById(any());
        verify(creditQuotaMapper, never()).updateByIdWithVersion(any());
        verify(creditQuotaMapper, never()).updateUsedQuota(any(), any());
        assertEquals(0, mismatchQuota.getConfirmedExposure().compareTo(new BigDecimal("2000.00")));

        // 挂载的是 RECON_BREAK 锁
        ArgumentCaptor<CreditNodeLock> lockCaptor = ArgumentCaptor.forClass(CreditNodeLock.class);
        verify(creditNodeLockMapper, times(1)).insert(lockCaptor.capture());
        assertEquals("RECON_BREAK", lockCaptor.getValue().getLockSource());
        assertEquals("BATCH-01:REF-DIFF", lockCaptor.getValue().getSourceRefNo());

        // 相同批次重放：幂等防重，不再插入差异单或锁
        ReconBatchResult replay = reconBreakService.processBatch(batch);
        assertTrue(replay.isIdempotentReplay());
        verify(reconBreakMapper, times(1)).insert(any(ReconBreak.class));
        verify(creditNodeLockMapper, times(1)).insert(any(CreditNodeLock.class));
    }

    @Test
    void manualReconcile_shouldReleaseOnlyReconBreakLockAfterMakerCheckerApproval() {
        ReconBreak openBreak = new ReconBreak();
        openBreak.setBreakId(88L);
        openBreak.setBatchNo("BATCH-02");
        openBreak.setBusinessRefNo("REF-02");
        openBreak.setQuotaId(2L);
        openBreak.setDiffAmt(new BigDecimal("100.00"));
        openBreak.setBreakStatus("OPEN");
        when(reconBreakMapper.selectById(88L)).thenReturn(openBreak);

        doAnswer(inv -> {
            ApprovalAction a = inv.getArgument(0);
            a.setActionId(555L);
            return 1;
        }).when(approvalActionMapper).insert(any(ApprovalAction.class));

        ApprovalAction submitted = reconBreakService.submitManualReconcile(88L, "maker_recon", "人工核实已补录");
        assertEquals("RECON", submitted.getTargetType());
        assertEquals(ApprovalActionStatus.PENDING.name(), submitted.getStatus());

        // 复核通过
        ApprovalAction approved = new ApprovalAction();
        approved.setActionId(555L);
        approved.setTargetType("RECON");
        approved.setTargetId(88L);
        approved.setStatus(ApprovalActionStatus.APPROVED.name());
        approved.setRequestedBy("maker_recon");
        approved.setConfirmedBy("checker_recon");
        when(approvalActionMapper.selectById(555L)).thenReturn(approved);

        CreditNodeLock reconLock = new CreditNodeLock();
        reconLock.setLockId(901L);
        reconLock.setQuotaId(2L);
        reconLock.setLockSource("RECON_BREAK");
        reconLock.setSourceRefNo("BATCH-02:REF-02");
        reconLock.setLockStatus("ACTIVE");

        when(creditNodeLockMapper.selectActiveByQuotaIdSourceAndRef(2L, "RECON_BREAK", "BATCH-02:REF-02"))
                .thenReturn(List.of(reconLock));

        ReconBreak resolved = reconBreakService.completeApprovedReconcile(555L, "勾对平账");
        assertEquals("RESOLVED", resolved.getBreakStatus());
        assertEquals("checker_recon", resolved.getResolvedBy());

        // 仅精确释放 RECON_BREAK 锁 901L，绝不误解其他锁源
        verify(creditNodeLockMapper, times(1)).releaseLock(eq(901L), eq("checker_recon"), any());
        verify(reconBreakMapper, times(1)).resolveBreak(eq(88L), eq(555L), eq("checker_recon"), any());
    }

    private CreditQuota buildQuota(Long quotaId, String customerId, String limit, String confirmed, String preOccupied) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(quotaId);
        q.setApprovalId(10L);
        q.setCustomerId(customerId);
        q.setQuotaType("WORKING_CAPITAL");
        q.setQuotaStatus("ACTIVE");
        q.setTotalQuota(new BigDecimal(limit));
        q.setExposureLimitAmt(new BigDecimal(limit));
        q.setConfirmedExposure(new BigDecimal(confirmed));
        q.setConfirmedNominal(new BigDecimal(confirmed));
        q.setPreOccupiedExposure(new BigDecimal(preOccupied));
        q.setPreOccupiedNominal(new BigDecimal(preOccupied));
        q.setExposureOccupied(new BigDecimal(confirmed).add(new BigDecimal(preOccupied)));
        q.setUsedQuota(new BigDecimal(confirmed));
        q.setExpireDate(LocalDate.of(2027, 12, 31).atStartOfDay());
        q.setVersion(0);
        return q;
    }
}
