package com.bank.creditquota.service;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.controller.InboundIntegrationController;
import com.bank.creditquota.dto.QuotaRequestDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.entity.CreditLedgerTxn;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.enums.LedgerTxnType;
import com.bank.creditquota.enums.RevolvingType;
import com.bank.creditquota.mapper.CreditLedgerTxnMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import com.bank.creditquota.service.impl.UnifiedCreditServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 阶段 B1-3 验收单测：
 * - TC-L1: LockPolicy 解耦 FROZEN 与锁桶（仅 NEW_OCCUPY 被拦截；REPAY/MARGIN_SETTLE/补缓释/同日续作/PASSIVE_BOOK 允许）
 * - TC-E1: expire_date < today 拦截新增占用，允许还款与保证金结清
 * - TC-M1: MARGIN_SETTLE 同事务等额减名义与特定化缓释、敞口零波动、写 t_credit_ledger_txn
 * - Redis 降级至 DB 升序 FOR UPDATE、监控计数、PessimisticLockingFailureException 有界重试、fail-closed UQMS-S003
 * - InboundIntegrationController /occupancies/command 路由 MARGIN_SETTLE
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LockExpiryMarginSettleTest {

    @Mock private CreditQuotaMapper creditQuotaMapper;
    @Mock private QuotaUsageDetailMapper quotaUsageDetailMapper;
    @Mock private CreditLedgerTxnMapper creditLedgerTxnMapper;
    @Mock private CreditNodeLockMapper creditNodeLockMapper;
    @Mock private RedissonClient redissonClient;
    @Mock private TransactionTemplate transactionTemplate;
    @Mock private TransactionStatus txStatus;

    @InjectMocks
    private UnifiedCreditServiceImpl service;

    private List<CreditLedgerTxn> ledgerTxns;

    @BeforeEach
    void setUp() {
        ledgerTxns = new ArrayList<>();
        when(creditQuotaMapper.updateByIdWithVersion(any(CreditQuota.class))).thenReturn(1);
        when(creditNodeLockMapper.selectActiveByQuotaId(anyLong())).thenReturn(Collections.emptyList());
        when(creditLedgerTxnMapper.insert(any(CreditLedgerTxn.class))).thenAnswer(inv -> {
            ledgerTxns.add(inv.getArgument(0));
            return 1;
        });
        when(transactionTemplate.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(txStatus);
        });
    }

    private CreditQuota buildQuota(Long id, String status, LocalDateTime expireDate) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(id);
        q.setCustomerId("CUST-" + id);
        q.setQuotaType("CREDIT_LINE");
        q.setQuotaLevel("PRODUCT");
        q.setRevolvingType(RevolvingType.REVOLVING.name());
        q.setCurrency("CNY");
        q.setDataRealm("STORY");
        q.setQuotaStatus(status);
        q.setTotalQuota(new BigDecimal("1000"));
        q.setExposureLimitAmt(new BigDecimal("1000"));
        q.setUsedQuota(new BigDecimal("400"));
        q.setFrozenQuota(BigDecimal.ZERO);
        q.setAvailableQuota(new BigDecimal("600"));
        q.setPreOccupiedNominal(BigDecimal.ZERO);
        q.setConfirmedNominal(new BigDecimal("400"));
        q.setNominalOccupied(new BigDecimal("400"));
        q.setMitigantDeducted(new BigDecimal("200"));
        q.setPreOccupiedExposure(BigDecimal.ZERO);
        q.setConfirmedExposure(new BigDecimal("200"));
        q.setExposureOccupied(new BigDecimal("200"));
        q.setCumulativeDrawnNominal(new BigDecimal("400"));
        q.setCumulativeDrawnExposure(new BigDecimal("200"));
        q.setNominalOverLimitAmt(BigDecimal.ZERO);
        q.setOverLimitAmt(BigDecimal.ZERO);
        q.setAvailableExposure(new BigDecimal("800"));
        q.setEffectiveDate(LocalDateTime.now().minusDays(10));
        q.setExpireDate(expireDate);
        q.setVersion(0);
        return q;
    }

    private CreditNodeLock buildLock(Long quotaId, String scope, String source) {
        CreditNodeLock lock = new CreditNodeLock();
        lock.setQuotaId(quotaId);
        lock.setLockScope(scope);
        lock.setLockSource(source);
        lock.setLockStatus("ACTIVE");
        return lock;
    }

    private void mockRedisLockSuccess(Long quotaId) throws Exception {
        RLock lock = mock(RLock.class);
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(redissonClient.getLock("quota_lock_id_" + quotaId)).thenReturn(lock);
    }

    @Test
    void tcL1_lockPolicyDecouplesFrozenAndBucketsFromNonNewOccupyOps() {
        LocalDate today = LocalDate.now();
        CreditQuota activeQuota = buildQuota(1L, "ACTIVE", today.plusDays(30).atStartOfDay());
        CreditQuota frozenQuotaNoLock = buildQuota(2L, "FROZEN", today.plusDays(30).atStartOfDay());
        CreditQuota overLimitQuota = buildQuota(3L, "OVER_LIMIT", today.plusDays(30).atStartOfDay());

        List<CreditNodeLock> newOccupyLock = List.of(buildLock(1L, "NEW_OCCUPY", "EWS_HARD"));
        List<CreditNodeLock> allOutflowLock = List.of(buildLock(1L, "ALL_OUTFLOW", "JUDICIAL"));
        List<CreditNodeLock> allLock = List.of(buildLock(1L, "ALL", "MANUAL_RISK"));

        // NEW_OCCUPY 被三类活跃锁桶拦截
        assertTrue(LockPolicy.checkAllowed(activeQuota, newOccupyLock, LockPolicy.OpKind.NEW_OCCUPY, today).startsWith("UQMS-B007"));
        assertTrue(LockPolicy.checkAllowed(activeQuota, allOutflowLock, LockPolicy.OpKind.NEW_OCCUPY, today).startsWith("UQMS-B007"));
        assertTrue(LockPolicy.checkAllowed(activeQuota, allLock, LockPolicy.OpKind.NEW_OCCUPY, today).startsWith("UQMS-B007"));

        // 解耦验证：无锁桶时 FROZEN / OVER_LIMIT 也阻断 NEW_OCCUPY
        assertTrue(LockPolicy.checkAllowed(frozenQuotaNoLock, Collections.emptyList(), LockPolicy.OpKind.NEW_OCCUPY, today).startsWith("UQMS-B007"));
        assertTrue(LockPolicy.checkAllowed(overLimitQuota, Collections.emptyList(), LockPolicy.OpKind.NEW_OCCUPY, today).startsWith("UQMS-B007"));

        // 所有非 NEW_OCCUPY 操作在 FROZEN / 活跃锁桶下均允许
        for (LockPolicy.OpKind op : List.of(
                LockPolicy.OpKind.REPAY,
                LockPolicy.OpKind.MARGIN_SETTLE,
                LockPolicy.OpKind.ADD_MITIGANT,
                LockPolicy.OpKind.SAME_DAY_RENEWAL,
                LockPolicy.OpKind.PASSIVE_BOOK)) {
            assertNull(LockPolicy.checkAllowed(frozenQuotaNoLock, allLock, op, today), "op should be allowed: " + op);
            assertNull(LockPolicy.checkAllowed(overLimitQuota, allOutflowLock, op, today), "op should be allowed: " + op);
        }
    }

    @Test
    void tcE1_expiredQuotaBlocksNewOccupyButAllowsRepayAndMarginSettle() throws Exception {
        CreditQuota expiredByDate = buildQuota(101L, "ACTIVE", LocalDate.now().minusDays(1).atTime(23, 59));
        when(creditQuotaMapper.selectById(101L)).thenReturn(expiredByDate);
        mockRedisLockSuccess(101L);

        // 1) 新增实占被 expire_date < today 拦截（UQMS-B006）
        QuotaRequestDTO occReq = new QuotaRequestDTO();
        occReq.setQuotaId(101L);
        occReq.setAmount(new BigDecimal("100"));
        occReq.setReferenceId("OCC-EXP-1");
        QuotaResponseDTO occResp = service.occupyQuota(occReq);
        assertFalse(occResp.isSuccess());
        assertTrue(occResp.getMessage().contains("UQMS-B006"));

        // 2) 新增预占同样被拦截（UQMS-B006）
        QuotaRequestDTO preReq = new QuotaRequestDTO();
        preReq.setQuotaId(101L);
        preReq.setAmount(new BigDecimal("50"));
        preReq.setReferenceId("PRE-EXP-1");
        QuotaResponseDTO preResp = service.preOccupyQuota(preReq);
        assertFalse(preResp.isSuccess());
        assertTrue(preResp.getMessage().contains("UQMS-B006"));

        // 3) 保证金结清允许在到期额度上执行
        QuotaRequestDTO settleReq = new QuotaRequestDTO();
        settleReq.setQuotaId(101L);
        settleReq.setAmount(new BigDecimal("100"));
        settleReq.setReferenceId("MS-EXP-1");
        QuotaResponseDTO settleResp = service.marginSettle(settleReq);
        assertTrue(settleResp.isSuccess());

        // 4) 还款允许在到期额度上执行
        QuotaRequestDTO repayReq = new QuotaRequestDTO();
        repayReq.setQuotaId(101L);
        repayReq.setAmount(new BigDecimal("100"));
        repayReq.setReferenceId("REPAY-EXP-1");
        QuotaResponseDTO repayResp = service.repayQuota(repayReq);
        assertTrue(repayResp.isSuccess());
    }

    @Test
    void tcM1_marginSettleEqualReducesNominalAndMitigantWithZeroExposureChange() throws Exception {
        CreditQuota q = buildQuota(201L, "FROZEN", LocalDate.now().minusDays(2).atStartOfDay());
        when(creditQuotaMapper.selectById(201L)).thenReturn(q);
        when(creditNodeLockMapper.selectActiveByQuotaId(201L))
                .thenReturn(List.of(buildLock(201L, "ALL", "EWS_HARD")));
        mockRedisLockSuccess(201L);

        // 结清 150（初始：confirmedNominal=400, mitigantDeducted=200, confirmedExposure=200, exposureOccupied=200）
        QuotaRequestDTO req = new QuotaRequestDTO();
        req.setQuotaId(201L);
        req.setAmount(new BigDecimal("150"));
        req.setReferenceId("MS-TC-M1");
        QuotaResponseDTO resp = service.marginSettle(req);

        assertTrue(resp.isSuccess());
        assertEquals(0, q.getConfirmedNominal().compareTo(new BigDecimal("250")));
        assertEquals(0, q.getMitigantDeducted().compareTo(new BigDecimal("50")));
        // 敞口严格零波动
        assertEquals(0, q.getConfirmedExposure().compareTo(new BigDecimal("200")));
        assertEquals(0, q.getExposureOccupied().compareTo(new BigDecimal("200")));
        assertEquals(1, ledgerTxns.size());
        CreditLedgerTxn txn = ledgerTxns.get(0);
        assertEquals(LedgerTxnType.MARGIN_SETTLE.name(), txn.getTxnType());
        assertEquals(0, txn.getDeltaNominal().compareTo(new BigDecimal("-150")));
        assertEquals(0, txn.getDeltaMitigant().compareTo(new BigDecimal("-150")));
        assertEquals(0, txn.getDeltaExposure().compareTo(BigDecimal.ZERO));

        // 超额结清（超过剩余 mitigantDeducted=50）必须被 UQMS-B009 拒绝
        QuotaRequestDTO overReq = new QuotaRequestDTO();
        overReq.setQuotaId(201L);
        overReq.setAmount(new BigDecimal("80"));
        overReq.setReferenceId("MS-TC-M1-OVER");
        QuotaResponseDTO overResp = service.marginSettle(overReq);
        assertFalse(overResp.isSuccess());
        assertTrue(overResp.getMessage().contains("UQMS-B009"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisTimeoutFallsBackToDbAscendingForUpdateAndIncrementsCounter() throws Exception {
        CreditQuota parent = buildQuota(10L, "ACTIVE", LocalDate.now().plusDays(30).atStartOfDay());
        parent.setQuotaLevel("GROUP");
        parent.setParentQuotaId(null);
        CreditQuota child = buildQuota(30L, "ACTIVE", LocalDate.now().plusDays(30).atStartOfDay());
        child.setParentQuotaId(10L);

        when(creditQuotaMapper.selectById(10L)).thenReturn(parent);
        when(creditQuotaMapper.selectById(30L)).thenReturn(child);
        when(creditQuotaMapper.selectByIdsForUpdate(anyList())).thenReturn(List.of(parent, child));

        RLock timeoutLock = mock(RLock.class);
        when(timeoutLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(false);
        when(redissonClient.getLock(anyString())).thenReturn(timeoutLock);

        long beforeCount = service.getRedisFallbackCount();
        QuotaRequestDTO req = new QuotaRequestDTO();
        req.setQuotaId(30L);
        req.setAmount(new BigDecimal("100"));
        req.setReferenceId("REDIS-TIMEOUT-FALLBACK-1");

        QuotaResponseDTO resp = service.occupyQuota(req);
        assertTrue(resp.isSuccess());
        assertEquals(beforeCount + 1, service.getRedisFallbackCount());

        ArgumentCaptor<List<Long>> idsCaptor = ArgumentCaptor.forClass(List.class);
        verify(creditQuotaMapper).selectByIdsForUpdate(idsCaptor.capture());
        assertEquals(List.of(10L, 30L), idsCaptor.getValue());
    }

    @Test
    void dbPessimisticLockRetriesBoundedAndFailClosedOnExhaustion() throws Exception {
        CreditQuota q = buildQuota(401L, "ACTIVE", LocalDate.now().plusDays(30).atStartOfDay());
        when(creditQuotaMapper.selectById(401L)).thenReturn(q);
        RLock brokenLock = mock(RLock.class);
        when(brokenLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class)))
                .thenThrow(new RuntimeException("Redis connection refused"));
        when(redissonClient.getLock(anyString())).thenReturn(brokenLock);

        // 第 1 次抛出 PessimisticLockingFailureException，第 2 次成功
        when(creditQuotaMapper.selectByIdsForUpdate(List.of(401L)))
                .thenThrow(new PessimisticLockingFailureException("deadlock"))
                .thenReturn(List.of(q));

        QuotaRequestDTO req1 = new QuotaRequestDTO();
        req1.setQuotaId(401L);
        req1.setAmount(new BigDecimal("50"));
        req1.setReferenceId("DB-RETRY-OK-1");
        QuotaResponseDTO resp1 = service.occupyQuota(req1);
        assertTrue(resp1.isSuccess());
        verify(creditQuotaMapper, times(2)).selectByIdsForUpdate(List.of(401L));

        // 持续失败时必须 fail-closed 返回 UQMS-S003（严禁无锁放行）
        reset(creditQuotaMapper);
        when(creditQuotaMapper.selectById(401L)).thenReturn(q);
        when(creditQuotaMapper.selectByIdsForUpdate(List.of(401L)))
                .thenThrow(new PessimisticLockingFailureException("lock wait timeout"));

        QuotaRequestDTO req2 = new QuotaRequestDTO();
        req2.setQuotaId(401L);
        req2.setAmount(new BigDecimal("50"));
        req2.setReferenceId("DB-RETRY-FAIL-2");
        QuotaResponseDTO resp2 = service.occupyQuota(req2);
        assertFalse(resp2.isSuccess());
        assertTrue(resp2.getMessage().contains("UQMS-S003"));
        verify(creditQuotaMapper, never()).updateByIdWithVersion(any());
    }

    @Test
    void inboundControllerRoutesMarginSettleCommand() {
        InboundEnvelopeService envelopeService = mock(InboundEnvelopeService.class);
        MitigantSyncService mitigantSyncService = mock(MitigantSyncService.class);
        LockBucketService lockBucketService = mock(LockBucketService.class);
        UnifiedCreditService ucs = mock(UnifiedCreditService.class);

        when(envelopeService.execute(any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(inv -> ((Supplier<?>) inv.getArgument(6)).get());
        QuotaResponseDTO expected = new QuotaResponseDTO();
        expected.setSuccess(true);
        expected.setMessage("保证金结清成功");
        when(ucs.marginSettle(any(QuotaRequestDTO.class))).thenReturn(expected);

        InboundIntegrationController controller = new InboundIntegrationController(
                envelopeService, mitigantSyncService, lockBucketService, ucs, creditQuotaMapper, creditLedgerTxnMapper);

        Map<String, Object> body = new HashMap<>();
        body.put("command", "MARGIN_SETTLE");
        body.put("quotaId", "201");
        body.put("amount", "150");
        body.put("businessRefNo", "MS-INBOUND-1");
        body.put("eventId", "EVT-MS-1");

        MockHttpServletRequest request = new MockHttpServletRequest();
        ResponseEntity<ApiResponse<Map<String, Object>>> entity = controller.occupancyCommand(body, request);
        assertEquals(200, entity.getStatusCode().value());
        verify(ucs).marginSettle(any(QuotaRequestDTO.class));
    }
}
