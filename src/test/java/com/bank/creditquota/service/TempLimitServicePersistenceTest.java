package com.bank.creditquota.service;

import com.bank.creditquota.dto.TempLimitRecord;
import com.bank.creditquota.dto.TempLimitRequest;
import com.bank.creditquota.entity.ApprovalAction;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.enums.ApprovalActionStatus;
import com.bank.creditquota.enums.TempLimitStatus;
import com.bank.creditquota.mapper.ApprovalActionMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * TempLimitService 数据库持久化单元测试：
 * 模拟内存态数据库，验证创建/复核生效/撤销/到期回退均落库，且重建服务实例（重启）后读取完全一致。
 */
class TempLimitServicePersistenceTest {

    private Map<Long, CreditQuota> quotaDb;
    private Map<Long, ApprovalAction> actionDb;
    private List<CreditNodeLock> lockDb;
    private AtomicLong actionSeq;

    private CreditQuotaMapper creditQuotaMapper;
    private ApprovalActionMapper approvalActionMapper;
    private CreditNodeLockMapper creditNodeLockMapper;

    @BeforeEach
    void setUp() {
        quotaDb = new HashMap<>();
        actionDb = new HashMap<>();
        lockDb = new ArrayList<>();
        actionSeq = new AtomicLong(100L);

        creditQuotaMapper = mock(CreditQuotaMapper.class);
        approvalActionMapper = mock(ApprovalActionMapper.class);
        creditNodeLockMapper = mock(CreditNodeLockMapper.class);

        when(creditQuotaMapper.selectById(anyLong())).thenAnswer(inv -> quotaDb.get(inv.getArgument(0)));
        when(creditQuotaMapper.updateTempLimit(anyLong(), any(), any(), anyString(), any()))
                .thenAnswer(inv -> {
                    Long id = inv.getArgument(0);
                    CreditQuota q = quotaDb.get(id);
                    if (q == null) {
                        return 0;
                    }
                    q.setTempLimitAmt(inv.getArgument(1));
                    q.setTempExpireDate(inv.getArgument(2));
                    q.setTempStatus(inv.getArgument(3));
                    q.setUpdatedBy(inv.getArgument(4));
                    q.setUpdatedTime(LocalDateTime.now());
                    return 1;
                });
        when(creditQuotaMapper.selectByTempStatusAndExpireBefore(anyString(), any(LocalDate.class)))
                .thenAnswer(inv -> {
                    String status = inv.getArgument(0);
                    LocalDate before = inv.getArgument(1);
                    List<CreditQuota> out = new ArrayList<>();
                    for (CreditQuota q : quotaDb.values()) {
                        if (status.equalsIgnoreCase(q.getTempStatus())
                                && q.getTempExpireDate() != null
                                && q.getTempExpireDate().isBefore(before)) {
                            out.add(q);
                        }
                    }
                    return out;
                });

        when(approvalActionMapper.insert(any(ApprovalAction.class))).thenAnswer(inv -> {
            ApprovalAction a = inv.getArgument(0);
            if (a.getActionId() == null) {
                a.setActionId(actionSeq.incrementAndGet());
            }
            actionDb.put(a.getActionId(), a);
            return 1;
        });
        when(approvalActionMapper.selectById(anyLong())).thenAnswer(inv -> actionDb.get(inv.getArgument(0)));
        when(approvalActionMapper.selectList(any(), anyString(), anyLong())).thenAnswer(inv -> {
            String status = inv.getArgument(0);
            String targetType = inv.getArgument(1);
            Long targetId = inv.getArgument(2);
            List<ApprovalAction> out = new ArrayList<>();
            for (ApprovalAction a : actionDb.values()) {
                if (targetType.equalsIgnoreCase(a.getTargetType())
                        && targetId.equals(a.getTargetId())
                        && (status == null || status.equalsIgnoreCase(a.getStatus()))) {
                    out.add(a);
                }
            }
            out.sort(Comparator.comparingLong(ApprovalAction::getActionId).reversed());
            return out;
        });
        when(approvalActionMapper.cancelAction(anyLong(), anyString(), any())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            String requestedBy = inv.getArgument(1);
            String reason = inv.getArgument(2);
            ApprovalAction a = actionDb.get(id);
            if (a != null && ApprovalActionStatus.PENDING.name().equalsIgnoreCase(a.getStatus())
                    && requestedBy.equals(a.getRequestedBy())) {
                a.setStatus(ApprovalActionStatus.CANCELLED.name());
                a.setReason(reason);
                a.setConfirmedTime(LocalDateTime.now());
                return 1;
            }
            return 0;
        });

        when(creditNodeLockMapper.selectActiveByQuotaIdSourceAndRef(anyLong(), anyString(), anyString()))
                .thenReturn(Collections.emptyList());
        when(creditNodeLockMapper.insert(any(CreditNodeLock.class))).thenAnswer(inv -> {
            lockDb.add(inv.getArgument(0));
            return 1;
        });
        when(creditNodeLockMapper.selectActiveByQuotaId(anyLong())).thenAnswer(inv -> {
            Long qid = inv.getArgument(0);
            List<CreditNodeLock> out = new ArrayList<>();
            for (CreditNodeLock l : lockDb) {
                if (qid.equals(l.getQuotaId())) {
                    out.add(l);
                }
            }
            return out;
        });
    }

    private TempLimitService newServiceInstance() {
        return new TempLimitService(creditQuotaMapper, approvalActionMapper, creditNodeLockMapper);
    }

    private CreditQuota seedQuota(Long quotaId, String baseLimit, String occupied) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(quotaId);
        q.setCustomerId("CUST001");
        q.setTotalQuota(new BigDecimal(baseLimit));
        q.setExposureLimitAmt(new BigDecimal(baseLimit));
        q.setUsedQuota(new BigDecimal(occupied));
        q.setExposureOccupied(new BigDecimal(occupied));
        q.setTempLimitAmt(BigDecimal.ZERO);
        q.setTempStatus("NONE");
        q.setQuotaStatus("ACTIVE");
        q.setVersion(1);
        quotaDb.put(quotaId, q);
        return q;
    }

    @Test
    void submitAndActivate_shouldSurviveServiceRestart() {
        seedQuota(10L, "1000.00", "200.00");
        TempLimitService writer = newServiceInstance();

        TempLimitRequest req = new TempLimitRequest();
        req.setQuotaId(10L);
        req.setTempLimitAmt(new BigDecimal("300.00"));
        req.setEffectiveDate(LocalDate.of(2026, 12, 1));
        req.setExpireDate(LocalDate.of(2026, 12, 31));
        req.setReason("年末备货");

        TempLimitRecord pending = writer.submitTempLimitIncrease(req, "maker_a");
        assertEquals(TempLimitStatus.PENDING, pending.getTempStatus());

        // 模拟进程重启：重建全新实例，仍能读出 PENDING 申请且未计入有效限额
        TempLimitService restartedAfterSubmit = newServiceInstance();
        TempLimitRecord reloadedPending = restartedAfterSubmit.getLatestRecord(10L);
        assertNotNull(reloadedPending);
        assertEquals(TempLimitStatus.PENDING, reloadedPending.getTempStatus());
        assertEquals(0, reloadedPending.getTempLimitAmt().compareTo(new BigDecimal("300.00")));
        assertEquals(0, restartedAfterSubmit.getEffectiveLimit(10L, LocalDate.of(2026, 12, 15))
                .compareTo(new BigDecimal("1000.00")));

        // 模拟 Maker-Checker 复核通过
        ApprovalAction action = actionDb.get(pending.getApprovalActionId());
        action.setStatus(ApprovalActionStatus.APPROVED.name());
        action.setConfirmedBy("checker_b");

        TempLimitRecord active = restartedAfterSubmit.activateApprovedTempLimit(action.getActionId());
        assertEquals(TempLimitStatus.ACTIVE, active.getTempStatus());

        // 再次重启读取：状态、金额、有效限额全部来自 DB
        TempLimitService restartedAfterActivate = newServiceInstance();
        TempLimitRecord reloadedActive = restartedAfterActivate.getLatestRecord(10L);
        assertEquals(TempLimitStatus.ACTIVE, reloadedActive.getTempStatus());
        assertEquals(0, reloadedActive.getTempLimitAmt().compareTo(new BigDecimal("300.00")));
        assertEquals(0, restartedAfterActivate.getEffectiveLimit(10L, LocalDate.of(2026, 12, 15))
                .compareTo(new BigDecimal("1300.00")));
    }

    @Test
    void activate_shouldRejectSelfApproval() {
        seedQuota(11L, "1000.00", "0.00");
        TempLimitService svc = newServiceInstance();

        TempLimitRequest req = new TempLimitRequest();
        req.setQuotaId(11L);
        req.setTempLimitAmt(new BigDecimal("100.00"));
        req.setEffectiveDate(LocalDate.of(2026, 12, 1));
        req.setExpireDate(LocalDate.of(2026, 12, 20));
        TempLimitRecord pending = svc.submitTempLimitIncrease(req, "same_user");

        ApprovalAction action = actionDb.get(pending.getApprovalActionId());
        action.setStatus(ApprovalActionStatus.APPROVED.name());
        action.setConfirmedBy("same_user");

        assertThrows(IllegalStateException.class, () -> svc.activateApprovedTempLimit(action.getActionId()));
    }

    @Test
    void expireScan_shouldPersistRollbackAndAttachLockOnlyWhenOverBase() {
        CreditQuota overBaseQuota = seedQuota(20L, "1000.00", "1150.00");
        CreditQuota normalQuota = seedQuota(21L, "1000.00", "800.00");
        TempLimitService writer = newServiceInstance();

        TempLimitRequest req1 = new TempLimitRequest();
        req1.setQuotaId(20L);
        req1.setTempLimitAmt(new BigDecimal("300.00"));
        req1.setEffectiveDate(LocalDate.of(2026, 12, 1));
        req1.setExpireDate(LocalDate.of(2026, 12, 10));
        TempLimitRecord p1 = writer.submitTempLimitIncrease(req1, "maker_1");
        ApprovalAction a1 = actionDb.get(p1.getApprovalActionId());
        a1.setStatus(ApprovalActionStatus.APPROVED.name());
        a1.setConfirmedBy("checker_1");
        writer.activateApprovedTempLimit(a1.getActionId());

        TempLimitRequest req2 = new TempLimitRequest();
        req2.setQuotaId(21L);
        req2.setTempLimitAmt(new BigDecimal("200.00"));
        req2.setEffectiveDate(LocalDate.of(2026, 12, 1));
        req2.setExpireDate(LocalDate.of(2026, 12, 10));
        TempLimitRecord p2 = writer.submitTempLimitIncrease(req2, "maker_1");
        ApprovalAction a2 = actionDb.get(p2.getApprovalActionId());
        a2.setStatus(ApprovalActionStatus.APPROVED.name());
        a2.setConfirmedBy("checker_1");
        writer.activateApprovedTempLimit(a2.getActionId());

        // 重启后由新实例扫描到期
        TempLimitService restarted = newServiceInstance();
        List<TempLimitRecord> expired = restarted.scanAndExpireTempLimits(LocalDate.of(2026, 12, 15));
        assertEquals(2, expired.size());

        assertEquals("EXPIRED", overBaseQuota.getTempStatus());
        assertEquals(0, overBaseQuota.getTempLimitAmt().compareTo(BigDecimal.ZERO));
        assertEquals(0, overBaseQuota.getExposureOccupied().compareTo(new BigDecimal("1150.00")));
        assertEquals("EXPIRED", normalQuota.getTempStatus());
        assertEquals(0, normalQuota.getTempLimitAmt().compareTo(BigDecimal.ZERO));

        // 仅存量超基础额的 quota 20 挂载 TEMP_EXPIRED 锁
        assertEquals(1, lockDb.size());
        assertEquals(20L, lockDb.get(0).getQuotaId());
        assertEquals("TEMP_EXPIRED", lockDb.get(0).getLockSource());
    }

    @Test
    void cancelTempLimit_shouldPersistCancelledStatusAcrossRestart() {
        CreditQuota q = seedQuota(30L, "1000.00", "100.00");
        TempLimitService writer = newServiceInstance();

        TempLimitRequest req = new TempLimitRequest();
        req.setQuotaId(30L);
        req.setTempLimitAmt(new BigDecimal("200.00"));
        req.setEffectiveDate(LocalDate.of(2026, 12, 1));
        req.setExpireDate(LocalDate.of(2026, 12, 31));
        TempLimitRecord p = writer.submitTempLimitIncrease(req, "maker_c");
        ApprovalAction a = actionDb.get(p.getApprovalActionId());
        a.setStatus(ApprovalActionStatus.APPROVED.name());
        a.setConfirmedBy("checker_d");
        writer.activateApprovedTempLimit(a.getActionId());

        TempLimitService restarted = newServiceInstance();
        TempLimitRecord cancelled = restarted.cancelTempLimit(30L, "ops_e", "业务取消");
        assertEquals(TempLimitStatus.CANCELLED, cancelled.getTempStatus());
        assertEquals("CANCELLED", q.getTempStatus());
        assertEquals(0, q.getTempLimitAmt().compareTo(BigDecimal.ZERO));
        assertEquals(0, newServiceInstance().getEffectiveLimit(30L, LocalDate.of(2026, 12, 15))
                .compareTo(new BigDecimal("1000.00")));
    }
}
