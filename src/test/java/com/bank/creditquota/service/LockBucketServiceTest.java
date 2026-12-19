package com.bank.creditquota.service;

import com.bank.creditquota.entity.CreditLedgerTxn;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.enums.LedgerTxnType;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.mapper.CreditLedgerTxnMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 多源锁桶单元测试：
 * - TC-13：各解各的锁（全部 7 类锁源独立加解锁，仅在活跃锁清零且未超占时恢复 ACTIVE）
 * - TC-12：减额超占锁死（LIMIT_REDUCTION_LOCK + nominalOverLimitAmt + 可用额清零 + 禁止未压降解锁恢复）
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LockBucketServiceTest {

    @Mock private CreditNodeLockMapper nodeLockMapper;
    @Mock private CreditQuotaMapper creditQuotaMapper;
    @Mock private CreditLedgerTxnMapper ledgerTxnMapper;

    private LockBucketService service;
    private List<CreditNodeLock> lockStore;
    private List<CreditLedgerTxn> ledgerStore;
    private AtomicLong idSeq;
    private CreditQuota quota;

    @BeforeEach
    void setUp() {
        service = new LockBucketService(nodeLockMapper, creditQuotaMapper, ledgerTxnMapper, null);
        lockStore = new ArrayList<>();
        ledgerStore = new ArrayList<>();
        idSeq = new AtomicLong(1);

        quota = new CreditQuota();
        quota.setQuotaId(100L);
        quota.setCustomerId("CUST-001");
        quota.setQuotaType("CREDIT_LINE");
        quota.setTotalQuota(new BigDecimal("1000.00"));
        quota.setUsedQuota(new BigDecimal("700.00"));
        quota.setFrozenQuota(BigDecimal.ZERO);
        quota.setAvailableQuota(new BigDecimal("300.00"));
        quota.setQuotaStatus("ACTIVE");
        quota.setRevolvingType("REVOLVING");
        quota.setConfirmedNominal(new BigDecimal("700.00"));
        quota.setConfirmedExposure(new BigDecimal("700.00"));
        quota.setPreOccupiedNominal(BigDecimal.ZERO);
        quota.setPreOccupiedExposure(BigDecimal.ZERO);
        quota.setNominalOccupied(new BigDecimal("700.00"));
        quota.setExposureOccupied(new BigDecimal("700.00"));
        quota.setCumulativeDrawnNominal(new BigDecimal("700.00"));
        quota.setCumulativeDrawnExposure(new BigDecimal("700.00"));
        quota.setVersion(0);
        quota.setEffectiveDate(LocalDateTime.now().minusDays(10));
        quota.setExpireDate(LocalDateTime.now().plusDays(100));

        when(creditQuotaMapper.selectById(100L)).thenReturn(quota);
        when(creditQuotaMapper.updateByIdWithVersion(any(CreditQuota.class))).thenReturn(1);

        when(nodeLockMapper.insert(any(CreditNodeLock.class))).thenAnswer(inv -> {
            CreditNodeLock l = inv.getArgument(0);
            l.setLockId(idSeq.getAndIncrement());
            lockStore.add(l);
            return 1;
        });

        when(nodeLockMapper.selectActiveByQuotaId(anyLong())).thenAnswer(inv -> {
            Long qid = inv.getArgument(0);
            return lockStore.stream()
                    .filter(l -> qid.equals(l.getQuotaId()) && "ACTIVE".equals(l.getLockStatus()))
                    .toList();
        });

        when(nodeLockMapper.selectActiveByQuotaIdSourceAndRef(anyLong(), anyString(), any())).thenAnswer(inv -> {
            Long qid = inv.getArgument(0);
            String src = inv.getArgument(1);
            String ref = inv.getArgument(2);
            return lockStore.stream()
                    .filter(l -> qid.equals(l.getQuotaId())
                            && src.equals(l.getLockSource())
                            && "ACTIVE".equals(l.getLockStatus())
                            && ((ref == null || ref.isBlank())
                                ? (l.getSourceRefNo() == null || l.getSourceRefNo().isBlank())
                                : ref.equals(l.getSourceRefNo())))
                    .toList();
        });

        when(nodeLockMapper.releaseLock(anyLong(), anyString(), anyString())).thenAnswer(inv -> {
            Long lid = inv.getArgument(0);
            String by = inv.getArgument(1);
            String reason = inv.getArgument(2);
            for (CreditNodeLock l : lockStore) {
                if (lid.equals(l.getLockId()) && "ACTIVE".equals(l.getLockStatus())) {
                    l.setLockStatus("RELEASED");
                    l.setUnlockedBy(by);
                    l.setUnlockReason(reason);
                    return 1;
                }
            }
            return 0;
        });

        when(nodeLockMapper.countActiveByQuotaId(anyLong())).thenAnswer(inv -> {
            Long qid = inv.getArgument(0);
            return (int) lockStore.stream()
                    .filter(l -> qid.equals(l.getQuotaId()) && "ACTIVE".equals(l.getLockStatus()))
                    .count();
        });

        when(ledgerTxnMapper.insert(any(CreditLedgerTxn.class))).thenAnswer(inv -> {
            ledgerStore.add(inv.getArgument(0));
            return 1;
        });
    }

    @Test
    void tc13_independentMultiSourceLocksOnlyRestoreWhenAllCleared() {
        // 依次挂载 3 把不同锁源的锁
        service.lock(100L, LockSource.EWS_HARD, "EWS-01", "NEW_OCCUPY", "预警硬拦截", "SYSTEM");
        service.lock(100L, LockSource.MANUAL_RISK, "RISK-01", "NEW_OCCUPY", "人工风控冻结", "risk_user");
        service.lock(100L, LockSource.JUDICIAL, "COURT-01", "ALL_OUTFLOW", "司法冻结", "legal_ops");

        assertEquals("FROZEN", quota.getQuotaStatus());
        assertEquals(3, service.listActiveLocks(100L).size());

        // 同源同参考号重复加锁幂等，不新增记录
        service.lock(100L, LockSource.EWS_HARD, "EWS-01", "NEW_OCCUPY", "重复预警", "SYSTEM");
        assertEquals(3, service.listActiveLocks(100L).size());

        // 解锁 EWS_HARD：仍剩 2 把锁，保持 FROZEN
        boolean restored1 = service.unlock(100L, LockSource.EWS_HARD, "EWS-01", "SYSTEM", "预警解除");
        assertFalse(restored1);
        assertEquals("FROZEN", quota.getQuotaStatus());
        assertEquals(2, service.listActiveLocks(100L).size());

        // 尝试用错误参考号解锁 MANUAL_RISK：不影响 RISK-01
        boolean restoredWrongRef = service.unlock(100L, LockSource.MANUAL_RISK, "RISK-OTHER", "risk_user", "误操作");
        assertFalse(restoredWrongRef);
        assertEquals(2, service.listActiveLocks(100L).size());

        // 解锁 MANUAL_RISK：仍剩 JUDICIAL，保持 FROZEN
        boolean restored2 = service.unlock(100L, LockSource.MANUAL_RISK, "RISK-01", "risk_user", "人工解除");
        assertFalse(restored2);
        assertEquals("FROZEN", quota.getQuotaStatus());
        assertEquals(1, service.listActiveLocks(100L).size());

        // 最后解锁 JUDICIAL 且节点未超占：全部锁清空，恢复 ACTIVE
        boolean restored3 = service.unlock(100L, LockSource.JUDICIAL, "COURT-01", "legal_ops", "法院解冻文书");
        assertTrue(restored3);
        assertEquals("ACTIVE", quota.getQuotaStatus());
        assertEquals(0, service.listActiveLocks(100L).size());

        // 验证只追加流水包含 LOCK/UNLOCK
        assertTrue(ledgerStore.stream().anyMatch(t -> LedgerTxnType.LOCK.name().equals(t.getTxnType())));
        assertTrue(ledgerStore.stream().anyMatch(t -> LedgerTxnType.UNLOCK.name().equals(t.getTxnType())));
    }

    @Test
    void tc12_limitReductionOverOccupiedLocksNodeAndBlocksRestore() {
        // 原总额度 1000，已实占 700 -> 调减至 500（超占 200）
        CreditQuota updated = service.applyLimitReductionLock(
                100L, new BigDecimal("500.00"), "LIM-RED-01", "approver", "授信年审调减");

        assertEquals(new BigDecimal("500.00"), updated.getTotalQuota());
        assertEquals(new BigDecimal("200.00"), updated.getNominalOverLimitAmt());
        assertEquals(new BigDecimal("200.00"), updated.getOverLimitAmt());
        assertEquals(0, updated.getAvailableQuota().compareTo(BigDecimal.ZERO));
        assertEquals("FROZEN", updated.getQuotaStatus());

        // 自动挂上 LIMIT_REDUCTION_LOCK
        List<CreditNodeLock> locks = service.listActiveLocks(100L);
        assertEquals(1, locks.size());
        assertEquals(LockSource.LIMIT_REDUCTION_LOCK.name(), locks.get(0).getLockSource());

        // 记录了 LIMIT_REDUCE 账本流水
        assertTrue(ledgerStore.stream().anyMatch(t -> LedgerTxnType.LIMIT_REDUCE.name().equals(t.getTxnType())));

        // 在仍超占（700 > 500）的情况下强行解锁 LIMIT_REDUCTION_LOCK，不得恢复 ACTIVE
        boolean restoredWhileOver = service.unlock(
                100L, LockSource.LIMIT_REDUCTION_LOCK, "LIM-RED-01", "approver", "提前解锁尝试");
        assertFalse(restoredWhileOver);
        assertEquals("FROZEN", quota.getQuotaStatus());
    }

    @Test
    void allSevenLockSourcesSupported() {
        for (LockSource src : LockSource.values()) {
            service.lock(100L, src, "REF-" + src.name(), "NEW_OCCUPY", src.getLabel(), "SYSTEM");
        }
        assertEquals(7, service.listActiveLocks(100L).size());
        assertEquals("FROZEN", quota.getQuotaStatus());
    }
}
