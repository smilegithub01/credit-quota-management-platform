package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.config.ScheduledTasks;
import com.bank.creditquota.dto.QuotaRequestDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.entity.CreditLedgerTxn;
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
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Batch 1 · PR-2 核心账本引擎测试：
 * 1) 先锁（去重升序 quotaId + watchdog 无固定 30s 租约）后事务、finally 逆序解锁
 * 2) TC-09：NON_REVOLVING 正常实占还款（REPAY）不恢复可用额度，而预占撤单/超时释放（RELEASE/EXPIRE_RELEASE）必须恢复且不计入 cumulative_drawn
 * 3) 六大账本不变量校验
 * 4) 乐观锁 version 冲突兜底（UQMS-B024）
 * 5) 并发防超放
 * 6) ScheduledTasks 分布式防重锁
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LedgerEngineTest {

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
        when(creditNodeLockMapper.countActiveByQuotaId(anyLong())).thenReturn(0);
        when(creditLedgerTxnMapper.insert(any(CreditLedgerTxn.class))).thenAnswer(inv -> {
            ledgerTxns.add(inv.getArgument(0));
            return 1;
        });
        when(transactionTemplate.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(txStatus);
        });
    }

    private CreditQuota buildQuota(Long id, Long parentId, String revolvingType, BigDecimal total) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(id);
        q.setCustomerId("CUST-" + id);
        q.setQuotaType("CREDIT_LINE");
        q.setQuotaLevel(parentId == null ? "GROUP" : "PRODUCT");
        q.setParentQuotaId(parentId);
        q.setRevolvingType(revolvingType);
        q.setTotalQuota(total);
        q.setExposureLimitAmt(total);
        q.setUsedQuota(BigDecimal.ZERO);
        q.setFrozenQuota(BigDecimal.ZERO);
        q.setAvailableQuota(total);
        q.setPreOccupiedNominal(BigDecimal.ZERO);
        q.setConfirmedNominal(BigDecimal.ZERO);
        q.setNominalOccupied(BigDecimal.ZERO);
        q.setPreOccupiedExposure(BigDecimal.ZERO);
        q.setConfirmedExposure(BigDecimal.ZERO);
        q.setExposureOccupied(BigDecimal.ZERO);
        q.setMitigantDeducted(BigDecimal.ZERO);
        q.setCumulativeDrawnNominal(BigDecimal.ZERO);
        q.setCumulativeDrawnExposure(BigDecimal.ZERO);
        q.setNominalOverLimitAmt(BigDecimal.ZERO);
        q.setOverLimitAmt(BigDecimal.ZERO);
        q.setAvailableExposure(total);
        q.setQuotaStatus("ACTIVE");
        q.setCurrency("CNY");
        q.setVersion(0);
        q.setEffectiveDate(LocalDateTime.now().minusDays(5));
        q.setExpireDate(LocalDateTime.now().plusDays(90));
        return q;
    }

    @Test
    void lockBeforeTransaction_ascendingAcquireAndReverseReleaseWithWatchdog() throws Exception {
        CreditQuota group = buildQuota(10L, null, RevolvingType.REVOLVING.name(), new BigDecimal("1000"));
        CreditQuota child = buildQuota(30L, 10L, RevolvingType.REVOLVING.name(), new BigDecimal("500"));

        RLock lock10 = mock(RLock.class);
        RLock lock30 = mock(RLock.class);
        when(lock10.isHeldByCurrentThread()).thenReturn(true);
        when(lock30.isHeldByCurrentThread()).thenReturn(true);
        when(lock10.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(lock30.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(redissonClient.getLock("quota_lock_id_10")).thenReturn(lock10);
        when(redissonClient.getLock("quota_lock_id_30")).thenReturn(lock30);

        when(creditQuotaMapper.selectById(10L)).thenReturn(group);
        when(creditQuotaMapper.selectById(30L)).thenReturn(child);

        QuotaRequestDTO req = new QuotaRequestDTO();
        req.setQuotaId(30L);
        req.setAmount(new BigDecimal("100"));
        req.setReferenceId("ORD-LOCK-ORDER-1");

        QuotaResponseDTO resp = service.occupyQuota(req);
        assertTrue(resp.isSuccess());

        // 严格校验顺序：lock(10) -> lock(30) -> transactionTemplate.execute -> update -> unlock(30) -> unlock(10)
        InOrder inOrder = inOrder(lock10, lock30, transactionTemplate, creditQuotaMapper);
        inOrder.verify(lock10).tryLock(anyLong(), eq(-1L), eq(TimeUnit.SECONDS));
        inOrder.verify(lock30).tryLock(anyLong(), eq(-1L), eq(TimeUnit.SECONDS));
        inOrder.verify(transactionTemplate).execute(any());
        inOrder.verify(creditQuotaMapper, times(2)).updateByIdWithVersion(any(CreditQuota.class));
        inOrder.verify(lock30).unlock();
        inOrder.verify(lock10).unlock();

        // 确保未调用带固定 30s leaseTime 的 lock(long, TimeUnit)
        verify(lock10, never()).lock(anyLong(), any(TimeUnit.class));
        verify(lock30, never()).lock(anyLong(), any(TimeUnit.class));
    }

    @Test
    void tc09_nonRevolvingRepayDoesNotRestoreAvailableButPreOccupyReleaseDoes() {
        CreditQuota q = buildQuota(20L, null, RevolvingType.NON_REVOLVING.name(), new BigDecimal("1000"));
        RLock lock = mock(RLock.class);
        try {
            when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(redissonClient.getLock("quota_lock_id_20")).thenReturn(lock);
        when(creditQuotaMapper.selectById(20L)).thenReturn(q);

        // 1) 放款前预占 300 -> 不计入 cumulativeDrawn
        QuotaRequestDTO preReq = new QuotaRequestDTO();
        preReq.setQuotaId(20L);
        preReq.setAmount(new BigDecimal("300"));
        preReq.setReferenceId("PRE-NR-1");
        assertTrue(service.preOccupyQuota(preReq).isSuccess());
        assertEquals(0, q.getCumulativeDrawnNominal().compareTo(BigDecimal.ZERO));
        assertEquals(0, q.getAvailableQuota().compareTo(new BigDecimal("700")));
        assertEquals(0, q.getAvailableExposure().compareTo(new BigDecimal("700")));

        // 2) 放款前预占撤单释放（RELEASE）-> 必须恢复可用额度，且 cumulativeDrawn 仍为 0
        QuotaRequestDTO cancelReq = new QuotaRequestDTO();
        cancelReq.setQuotaId(20L);
        cancelReq.setAmount(new BigDecimal("200"));
        cancelReq.setReferenceId("PRE-NR-1");
        assertTrue(service.cancelPreOccupiedQuota(cancelReq).isSuccess());
        assertEquals(0, q.getAvailableQuota().compareTo(new BigDecimal("900")));
        assertEquals(0, q.getAvailableExposure().compareTo(new BigDecimal("900")));
        assertEquals(0, q.getCumulativeDrawnNominal().compareTo(BigDecimal.ZERO));
        assertEquals(0, q.getCumulativeDrawnExposure().compareTo(BigDecimal.ZERO));

        // 3) 放款前预占超时释放（EXPIRE_RELEASE）-> 同样恢复可用额度，且 cumulativeDrawn 仍为 0
        QuotaRequestDTO expireReq = new QuotaRequestDTO();
        expireReq.setQuotaId(20L);
        expireReq.setAmount(new BigDecimal("100"));
        expireReq.setReferenceId("PRE-NR-1");
        assertTrue(service.expirePreOccupiedQuota(expireReq).isSuccess());
        assertEquals(0, q.getAvailableQuota().compareTo(new BigDecimal("1000")));
        assertEquals(0, q.getAvailableExposure().compareTo(new BigDecimal("1000")));
        assertEquals(0, q.getCumulativeDrawnNominal().compareTo(BigDecimal.ZERO));

        // 4) 实占放款 600 -> cumulativeDrawn = 600, available = 400
        QuotaRequestDTO occReq = new QuotaRequestDTO();
        occReq.setQuotaId(20L);
        occReq.setAmount(new BigDecimal("600"));
        occReq.setReferenceId("OCC-NR-1");
        assertTrue(service.occupyQuota(occReq).isSuccess());
        assertEquals(0, q.getCumulativeDrawnNominal().compareTo(new BigDecimal("600")));
        assertEquals(0, q.getAvailableQuota().compareTo(new BigDecimal("400")));
        assertEquals(0, q.getAvailableExposure().compareTo(new BigDecimal("400")));

        // 5) 正常实占还款（REPAY）400 -> 保留 cumulativeDrawn = 600，不恢复可用额度（仍为 400）
        QuotaRequestDTO repayReq = new QuotaRequestDTO();
        repayReq.setQuotaId(20L);
        repayReq.setAmount(new BigDecimal("400"));
        repayReq.setReferenceId("REPAY-NR-1");
        assertTrue(service.repayQuota(repayReq).isSuccess());
        assertEquals(0, q.getConfirmedNominal().compareTo(new BigDecimal("200")));
        assertEquals(0, q.getCumulativeDrawnNominal().compareTo(new BigDecimal("600")));
        assertEquals(0, q.getCumulativeDrawnExposure().compareTo(new BigDecimal("600")));
        assertEquals(0, q.getAvailableQuota().compareTo(new BigDecimal("400")));
        assertEquals(0, q.getAvailableExposure().compareTo(new BigDecimal("400")));

        // 验证只追加账本流水同时记录了 PRE_OCCUPY / RELEASE / EXPIRE_RELEASE / DIRECT_CONFIRM / REPAY
        assertTrue(ledgerTxns.stream().anyMatch(t -> LedgerTxnType.PRE_OCCUPY.name().equals(t.getTxnType())));
        assertTrue(ledgerTxns.stream().anyMatch(t -> LedgerTxnType.RELEASE.name().equals(t.getTxnType())));
        assertTrue(ledgerTxns.stream().anyMatch(t -> LedgerTxnType.EXPIRE_RELEASE.name().equals(t.getTxnType())));
        assertTrue(ledgerTxns.stream().anyMatch(t -> LedgerTxnType.DIRECT_CONFIRM.name().equals(t.getTxnType())));
        assertTrue(ledgerTxns.stream().anyMatch(t -> LedgerTxnType.REPAY.name().equals(t.getTxnType())));
        ledgerTxns.forEach(t -> {
            assertNotNull(t.getBeforeSnapshotJson());
            assertNotNull(t.getAfterSnapshotJson());
        });
    }

    @Test
    void optimisticLockConflictReturnsB024AndMarksRollback() throws Exception {
        CreditQuota q = buildQuota(50L, null, RevolvingType.REVOLVING.name(), new BigDecimal("1000"));
        RLock lock = mock(RLock.class);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(redissonClient.getLock("quota_lock_id_50")).thenReturn(lock);
        when(creditQuotaMapper.selectById(50L)).thenReturn(q);
        when(creditQuotaMapper.updateByIdWithVersion(any(CreditQuota.class))).thenReturn(0);

        QuotaRequestDTO req = new QuotaRequestDTO();
        req.setQuotaId(50L);
        req.setAmount(new BigDecimal("100"));
        req.setReferenceId("OPT-CONFLICT-1");

        QuotaResponseDTO resp = service.occupyQuota(req);
        assertFalse(resp.isSuccess());
        assertTrue(resp.getMessage().contains("UQMS-B024"));
        verify(lock).unlock();
    }

    @Test
    void sixInvariantsDetectViolations() {
        CreditQuota valid = buildQuota(1L, null, RevolvingType.NON_REVOLVING.name(), new BigDecimal("500"));
        assertDoesNotThrow(() -> LedgerSupport.verifyInvariants(valid));

        // 1) 负余额违背
        CreditQuota neg = buildQuota(1L, null, RevolvingType.REVOLVING.name(), new BigDecimal("500"));
        neg.setConfirmedNominal(new BigDecimal("-1"));
        assertThrows(BusinessException.class, () -> LedgerSupport.verifyInvariants(neg));

        // 2) 名义平衡方程违背
        CreditQuota badNom = buildQuota(1L, null, RevolvingType.REVOLVING.name(), new BigDecimal("500"));
        badNom.setConfirmedNominal(new BigDecimal("100"));
        badNom.setNominalOccupied(new BigDecimal("99"));
        assertThrows(BusinessException.class, () -> LedgerSupport.verifyInvariants(badNom));

        // 3) 敞口平衡方程违背
        CreditQuota badExp = buildQuota(1L, null, RevolvingType.REVOLVING.name(), new BigDecimal("500"));
        badExp.setConfirmedNominal(new BigDecimal("100"));
        badExp.setNominalOccupied(new BigDecimal("100"));
        badExp.setConfirmedExposure(new BigDecimal("80"));
        badExp.setExposureOccupied(new BigDecimal("90"));
        assertThrows(BusinessException.class, () -> LedgerSupport.verifyInvariants(badExp));

        // 4) 敞口 > 名义违背
        CreditQuota expGtNom = buildQuota(1L, null, RevolvingType.REVOLVING.name(), new BigDecimal("500"));
        expGtNom.setConfirmedNominal(new BigDecimal("100"));
        expGtNom.setNominalOccupied(new BigDecimal("100"));
        expGtNom.setConfirmedExposure(new BigDecimal("120"));
        expGtNom.setExposureOccupied(new BigDecimal("120"));
        assertThrows(BusinessException.class, () -> LedgerSupport.verifyInvariants(expGtNom));

        // 5) NON_REVOLVING 累计提用下界违背
        CreditQuota badCum = buildQuota(1L, null, RevolvingType.NON_REVOLVING.name(), new BigDecimal("500"));
        badCum.setConfirmedNominal(new BigDecimal("200"));
        badCum.setNominalOccupied(new BigDecimal("200"));
        badCum.setConfirmedExposure(new BigDecimal("200"));
        badCum.setExposureOccupied(new BigDecimal("200"));
        badCum.setCumulativeDrawnNominal(new BigDecimal("100"));
        assertThrows(BusinessException.class, () -> LedgerSupport.verifyInvariants(badCum));

        // 6) 超限一致性违背
        CreditQuota badOver = buildQuota(1L, null, RevolvingType.REVOLVING.name(), new BigDecimal("100"));
        badOver.setConfirmedNominal(new BigDecimal("150"));
        badOver.setNominalOccupied(new BigDecimal("150"));
        badOver.setConfirmedExposure(new BigDecimal("150"));
        badOver.setExposureOccupied(new BigDecimal("150"));
        badOver.setNominalOverLimitAmt(BigDecimal.ZERO);
        assertThrows(BusinessException.class, () -> LedgerSupport.verifyInvariants(badOver));
    }

    @Test
    void concurrentOccupyPreventsOverAllocation() throws Exception {
        CreditQuota q = buildQuota(99L, null, RevolvingType.REVOLVING.name(), new BigDecimal("500"));
        ReentrantLock realLock = new ReentrantLock();
        RLock mockLock = mock(RLock.class);
        try {
            when(mockLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenAnswer(inv -> {
                realLock.lock();
                return true;
            });
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
        when(mockLock.isHeldByCurrentThread()).thenAnswer(inv -> realLock.isHeldByCurrentThread());
        doAnswer(inv -> { realLock.unlock(); return null; }).when(mockLock).unlock();

        when(redissonClient.getLock("quota_lock_id_99")).thenReturn(mockLock);
        when(creditQuotaMapper.selectById(99L)).thenReturn(q);
        Map<String, Boolean> refs = new ConcurrentHashMap<>();
        when(quotaUsageDetailMapper.selectByBusinessRefNoAndType(anyString(), anyString())).thenReturn(null);

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger successCount = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            pool.submit(() -> {
                try {
                    ready.countDown();
                    go.await();
                    QuotaRequestDTO req = new QuotaRequestDTO();
                    req.setQuotaId(99L);
                    req.setAmount(new BigDecimal("200"));
                    req.setReferenceId("CONC-" + idx);
                    refs.put(req.getReferenceId(), true);
                    if (service.occupyQuota(req).isSuccess()) {
                        successCount.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        ready.await();
        go.countDown();
        assertTrue(done.await(5, TimeUnit.SECONDS));
        pool.shutdownNow();

        // 总额 500，每笔 200 -> 最多只能成功 2 笔（已用 400，剩余 100），严禁超放
        assertEquals(2, successCount.get());
        assertEquals(0, q.getUsedQuota().compareTo(new BigDecimal("400")));
        assertEquals(0, q.getAvailableQuota().compareTo(new BigDecimal("100")));
    }

    @Test
    void scheduledTasksUsesDistributedAntiDuplicateLock() throws Exception {
        MaintenanceService maintenanceService = mock(MaintenanceService.class);
        RedissonClient schedulerRedis = mock(RedissonClient.class);
        RLock schedulerLock = mock(RLock.class);
        when(schedulerRedis.getLock(anyString())).thenReturn(schedulerLock);

        ScheduledTasks tasks = new ScheduledTasks(maintenanceService, schedulerRedis);

        // 场景 A：其他实例已持锁 -> 跳过执行
        when(schedulerLock.tryLock(0, TimeUnit.SECONDS)).thenReturn(false);
        tasks.releaseExpiredPreOccupies();
        verify(maintenanceService, never()).releaseExpiredPreOccupies(anyInt());
        verify(schedulerLock, never()).unlock();

        // 场景 B：获取防重锁成功 -> 执行并在 finally 解锁
        when(schedulerLock.tryLock(0, TimeUnit.SECONDS)).thenReturn(true);
        when(schedulerLock.isHeldByCurrentThread()).thenReturn(true);
        when(maintenanceService.releaseExpiredPreOccupies(anyInt())).thenReturn(2);
        tasks.releaseExpiredPreOccupies();
        verify(maintenanceService, times(1)).releaseExpiredPreOccupies(anyInt());
        verify(schedulerLock, times(1)).unlock();
    }
}
