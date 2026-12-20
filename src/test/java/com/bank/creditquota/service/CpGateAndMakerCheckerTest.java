package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.ApprovalActionRequest;
import com.bank.creditquota.dto.CpGateCheckResult;
import com.bank.creditquota.entity.ApprovalAction;
import com.bank.creditquota.entity.CreditApprovalCp;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.enums.ApprovalActionStatus;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.mapper.ApprovalActionMapper;
import com.bank.creditquota.mapper.CreditApprovalCpMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.spi.ControlRuleResult;
import com.bank.creditquota.spi.ExposureContext;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 阶段 B1-2 验收单测：覆盖 TC-C1（CP 闸门）与 TC-C2（Maker-Checker 双人复核）。
 */
class CpGateAndMakerCheckerTest {

    // ==================== TC-C1: CP 闸门 ====================

    @Test
    void tcC1_orderIsBeforeBalanceCheck_andApprovalLevelHardPreCpBlocks() {
        CreditApprovalCpMapper cpMapper = mock(CreditApprovalCpMapper.class);
        CreditQuotaMapper quotaMapper = mock(CreditQuotaMapper.class);
        CreditApprovalCp cp = buildCp(1L, 10L, null, "CP-APP-01", "PRE_DISBURSEMENT", 1, "PENDING", null);
        when(cpMapper.selectApplicableCps(10L, 100L)).thenReturn(List.of(cp));

        CpGateService service = new CpGateService(cpMapper, quotaMapper, "WARN");
        assertEquals("CP_HARD_BLOCK", service.ruleId());
        assertEquals(10, service.order());

        ExposureContext ctx = new ExposureContext().setApprovalId("10").setQuotaId(100L);
        ControlRuleResult spiResult = service.evaluate(ctx);
        assertTrue(spiResult.isBlocked());
        assertEquals(UqmsErrorCode.B023, spiResult.getErrorCode());
        assertTrue(spiResult.getMessage().contains("CP_HARD_BLOCK"));
        assertTrue(spiResult.getMessage().contains("批复级"));
    }

    @Test
    void tcC1_quotaLevelHardPreCpBlocksOnlyMatchingQuota() {
        CreditApprovalCpMapper cpMapper = mock(CreditApprovalCpMapper.class);
        CreditApprovalCp cp = buildCp(2L, 10L, 200L, "CP-Q-200", "PRE_DISBURSEMENT", 1, "PENDING", null);
        when(cpMapper.selectApplicableCps(10L, 200L)).thenReturn(List.of(cp));
        when(cpMapper.selectApplicableCps(10L, 300L)).thenReturn(List.of(cp));

        CpGateService service = new CpGateService(cpMapper, null, "WARN");

        CpGateCheckResult blocked = service.checkGate(10L, 200L);
        assertFalse(blocked.isAllowed());
        assertEquals("BLOCK", blocked.getDecision());
        assertTrue(blocked.getMessage().contains("单笔级"));

        CpGateCheckResult passed = service.checkGate(10L, 300L);
        assertTrue(passed.isAllowed());
        assertEquals("PASS", passed.getDecision());
    }

    @Test
    void tcC1_postDisbursementOverdueDefaultsToWarn_andCanBlockViaConfig() {
        CreditApprovalCpMapper cpMapper = mock(CreditApprovalCpMapper.class);
        CreditApprovalCp overduePostCp = buildCp(
                3L, 10L, 100L, "CP-POST-01", "POST_DISBURSEMENT", 1, "PENDING", LocalDate.of(2026, 12, 1));
        when(cpMapper.selectApplicableCps(10L, 100L)).thenReturn(List.of(overduePostCp));

        CpGateService warnService = new CpGateService(cpMapper, null, "WARN");
        CpGateCheckResult warnResult = warnService.checkGate(10L, 100L, LocalDate.of(2026, 12, 20));
        assertTrue(warnResult.isAllowed());
        assertEquals("WARN", warnResult.getDecision());
        assertEquals(1, warnResult.getWarningCps().size());

        CpGateService blockService = new CpGateService(cpMapper, null, "BLOCK");
        CpGateCheckResult blockResult = blockService.checkGate(10L, 100L, LocalDate.of(2026, 12, 20));
        assertFalse(blockResult.isAllowed());
        assertEquals("BLOCK", blockResult.getDecision());
        assertEquals(1, blockResult.getBlockedCps().size());
    }

    // ==================== TC-C2: Maker-Checker 双人复核 ====================

    @Test
    void tcC2_selfReviewRejected_andNonCheckerRoleRejected() {
        ApprovalActionMapper actionMapper = mock(ApprovalActionMapper.class);
        CreditApprovalCpMapper cpMapper = mock(CreditApprovalCpMapper.class);
        CreditNodeLockMapper lockMapper = mock(CreditNodeLockMapper.class);
        LockBucketService lockBucketService = mock(LockBucketService.class);

        ApprovalAction pending = buildPendingAction(50L, "CP", 1L, "WAIVE", "maker01", "PENDING", null);
        when(actionMapper.selectById(50L)).thenReturn(pending);

        ApprovalActionService service = new ApprovalActionService(
                actionMapper, cpMapper, lockMapper, lockBucketService, null, null);

        // 自审必须拒绝
        BusinessException selfEx = assertThrows(BusinessException.class,
                () -> service.approve(50L, "maker01", List.of("APPROVER"), "self approve"));
        assertEquals(403, selfEx.getCode());
        assertTrue(selfEx.getMessage().contains("禁止自审"));

        // 普通经办 OPERATOR 无 Checker 角色必须拒绝
        BusinessException roleEx = assertThrows(BusinessException.class,
                () -> service.approve(50L, "maker02", List.of("OPERATOR"), "peer approve"));
        assertEquals(403, roleEx.getCode());
        assertTrue(roleEx.getMessage().contains("Checker"));

        verify(cpMapper, never()).updateStatus(any(), any(), any(), any(), any());
        verify(actionMapper, never()).decideAction(any(), any(), any(), any(), any(), any());
    }

    @Test
    void tcC2_checkerApprovesCpWaive_andGateSubsequentlyPasses() {
        ApprovalActionMapper actionMapper = mock(ApprovalActionMapper.class);
        CreditApprovalCpMapper cpMapper = mock(CreditApprovalCpMapper.class);
        CreditNodeLockMapper lockMapper = mock(CreditNodeLockMapper.class);
        LockBucketService lockBucketService = mock(LockBucketService.class);

        CreditApprovalCp cp = buildCp(1L, 10L, null, "CP-APP-01", "PRE_DISBURSEMENT", 1, "PENDING", null);
        when(cpMapper.selectById(1L)).thenReturn(cp);
        when(cpMapper.updateStatus(eq(1L), eq("WAIVED"), eq("checker01"), eq("DOC-2026-001"), eq("checker01")))
                .thenAnswer(inv -> {
                    cp.setCpStatus("WAIVED");
                    return 1;
                });
        when(cpMapper.selectApplicableCps(10L, 100L)).thenReturn(List.of(cp));

        ApprovalAction pending = buildPendingAction(51L, "CP", 1L, "WAIVE", "maker01", "PENDING", null);
        pending.setEvidenceRef("DOC-2026-001");
        when(actionMapper.selectById(51L)).thenReturn(pending);
        when(actionMapper.decideAction(51L, "PENDING", "APPROVED", "checker01", "WAIVED", "符合豁免条件"))
                .thenReturn(1);

        ApprovalActionService actionService = new ApprovalActionService(
                actionMapper, cpMapper, lockMapper, lockBucketService, null, null);
        CpGateService gateService = new CpGateService(cpMapper, null, "WARN");

        assertFalse(gateService.checkGate(10L, 100L).isAllowed());

        ApprovalAction approved = actionService.approve(51L, "checker01", List.of("APPROVER"), "符合豁免条件");
        assertEquals(ApprovalActionStatus.APPROVED.name(), approved.getStatus());
        assertEquals("WAIVED", approved.getAfterState());

        assertTrue(gateService.checkGate(10L, 100L).isAllowed());
    }

    @Test
    void tcC2_judicialLockUnlockRejectedWithB008_onSubmitAndApprove() {
        ApprovalActionMapper actionMapper = mock(ApprovalActionMapper.class);
        CreditApprovalCpMapper cpMapper = mock(CreditApprovalCpMapper.class);
        CreditNodeLockMapper lockMapper = mock(CreditNodeLockMapper.class);
        LockBucketService lockBucketService = mock(LockBucketService.class);

        CreditNodeLock judicialLock = new CreditNodeLock();
        judicialLock.setLockId(900L);
        judicialLock.setQuotaId(100L);
        judicialLock.setLockSource(LockSource.JUDICIAL.name());
        judicialLock.setLockStatus("ACTIVE");
        judicialLock.setSourceRefNo("COURT-2026-01");
        when(lockMapper.selectById(900L)).thenReturn(judicialLock);

        ApprovalActionService service = new ApprovalActionService(
                actionMapper, cpMapper, lockMapper, lockBucketService, null, null);

        ApprovalActionRequest req = new ApprovalActionRequest();
        req.setTargetType("LOCK");
        req.setTargetId(900L);
        req.setAction("UNLOCK");

        BusinessException submitEx = assertThrows(BusinessException.class, () -> service.submit(req, "maker01"));
        assertTrue(submitEx.getMessage().contains(UqmsErrorCode.B008.getCode()));

        ApprovalAction pending = buildPendingAction(52L, "LOCK", 900L, "UNLOCK", "maker01", "JUDICIAL:ACTIVE", null);
        when(actionMapper.selectById(52L)).thenReturn(pending);

        BusinessException approveEx = assertThrows(BusinessException.class,
                () -> service.approve(52L, "checker01", List.of("RISK"), "try unlock"));
        assertTrue(approveEx.getMessage().contains(UqmsErrorCode.B008.getCode()));
        verify(lockBucketService, never()).unlock(any(), any(), any(), any(), any());
    }

    @Test
    void tcC2_nonJudicialLockUnlockChecksExpectedVersion_andReturnsB024OnConflict() {
        ApprovalActionMapper actionMapper = mock(ApprovalActionMapper.class);
        CreditApprovalCpMapper cpMapper = mock(CreditApprovalCpMapper.class);
        CreditNodeLockMapper lockMapper = mock(CreditNodeLockMapper.class);
        LockBucketService lockBucketService = mock(LockBucketService.class);
        CreditQuotaMapper quotaMapper = mock(CreditQuotaMapper.class);

        CreditNodeLock riskLock = new CreditNodeLock();
        riskLock.setLockId(901L);
        riskLock.setQuotaId(100L);
        riskLock.setLockSource(LockSource.MANUAL_RISK.name());
        riskLock.setLockStatus("ACTIVE");
        riskLock.setSourceRefNo("RISK-01");
        when(lockMapper.selectById(901L)).thenReturn(riskLock);

        CreditQuota quota = new CreditQuota();
        quota.setQuotaId(100L);
        quota.setVersion(3);
        when(quotaMapper.selectById(100L)).thenReturn(quota);

        ApprovalAction pending = buildPendingAction(53L, "LOCK", 901L, "UNLOCK", "maker01", "MANUAL_RISK:ACTIVE", 2);
        when(actionMapper.selectById(53L)).thenReturn(pending);

        ApprovalActionService service = new ApprovalActionService(
                actionMapper, cpMapper, lockMapper, lockBucketService, quotaMapper, null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.approve(53L, "checker01", List.of("RISK"), "unlock"));
        assertTrue(ex.getMessage().contains(UqmsErrorCode.B024.getCode()));
        verify(lockBucketService, never()).unlock(any(), any(), any(), any(), any());
    }

    @Test
    void tcC2_stateMachineRejectAndCancelTransitionsWork() {
        ApprovalActionMapper actionMapper = mock(ApprovalActionMapper.class);
        ApprovalActionService service = new ApprovalActionService(
                actionMapper, mock(CreditApprovalCpMapper.class), mock(CreditNodeLockMapper.class),
                mock(LockBucketService.class), null, null);

        ApprovalAction pending = buildPendingAction(54L, "CP", 1L, "WAIVE", "maker01", "PENDING", null);
        when(actionMapper.selectById(54L)).thenReturn(pending);
        when(actionMapper.cancelAction(54L, "maker01", "撤回申请")).thenReturn(1);

        assertThrows(BusinessException.class, () -> service.cancel(54L, "otherUser", "hijack"));

        ApprovalAction cancelled = service.cancel(54L, "maker01", "撤回申请");
        assertEquals(ApprovalActionStatus.CANCELLED.name(), cancelled.getStatus());
        assertFalse(ApprovalActionStatus.CANCELLED.canTransitionTo(ApprovalActionStatus.APPROVED));
    }

    private CreditApprovalCp buildCp(Long cpId, Long approvalId, Long quotaId, String cpCode,
                                     String category, Integer isHardBlock, String status, LocalDate dueDate) {
        CreditApprovalCp cp = new CreditApprovalCp();
        cp.setCpId(cpId);
        cp.setApprovalId(approvalId);
        cp.setQuotaId(quotaId);
        cp.setCpCode(cpCode);
        cp.setCpCategory(category);
        cp.setCpDesc("测试前置条件 " + cpCode);
        cp.setIsHardBlock(isHardBlock);
        cp.setCpStatus(status);
        cp.setDueDate(dueDate);
        return cp;
    }

    private ApprovalAction buildPendingAction(Long actionId, String targetType, Long targetId, String action,
                                              String requestedBy, String beforeState, Integer expectedVersion) {
        ApprovalAction a = new ApprovalAction();
        a.setActionId(actionId);
        a.setTargetType(targetType);
        a.setTargetId(targetId);
        a.setAction(action);
        a.setStatus(ApprovalActionStatus.PENDING.name());
        a.setRequestedBy(requestedBy);
        a.setBeforeState(beforeState);
        a.setExpectedVersion(expectedVersion);
        return a;
    }
}
