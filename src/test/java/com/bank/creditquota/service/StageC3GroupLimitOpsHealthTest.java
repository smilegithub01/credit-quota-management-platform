package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.controller.OpsHealthController;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditOccupancy;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.enums.ApprovalVersionStatus;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditOccupancyMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import com.bank.creditquota.spi.ControlRuleResult;
import com.bank.creditquota.spi.ExposureContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 阶段 C · C-3 验收单测：
 * - 严禁个人客户作集团祖先拦截
 * - 集团父子共享上限超额阻断（含 ControlRule SPI）
 * - RUNOFF 旧批复存量计入且严禁双计
 * - 外部备份健康位新鲜(UP) / 过期(DEGRADED) / 缺失(DOWN) 三种状态，不泄露敏感连接串
 * - 运维监控指标只读汇总与阈值告警输出
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StageC3GroupLimitOpsHealthTest {

    @Mock private CreditQuotaMapper creditQuotaMapper;
    @Mock private CustomerInfoMapper customerInfoMapper;
    @Mock private ApprovalCutoverService approvalCutoverService;
    @Mock private RiskWarningMapper riskWarningMapper;
    @Mock private CreditNodeLockMapper creditNodeLockMapper;
    @Mock private CreditOccupancyMapper creditOccupancyMapper;

    private CreditQuota quota(Long id, Long parentId, String customerId, String level,
                              String status, Long approvalId, BigDecimal limit, BigDecimal exposureOccupied) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(id);
        q.setParentQuotaId(parentId);
        q.setCustomerId(customerId);
        q.setQuotaLevel(level);
        q.setQuotaStatus(status);
        q.setApprovalId(approvalId);
        q.setTotalQuota(limit);
        q.setExposureLimitAmt(limit);
        q.setExposureOccupied(exposureOccupied);
        q.setUsedQuota(exposureOccupied);
        return q;
    }

    @Test
    void groupSharedLimit_blocksPersonalCustomerAsGroupAncestor() {
        CreditQuota parent = quota(1L, null, "CUST-PERSON-1", "GROUP", "ACTIVE", 100L,
                new BigDecimal("1000"), new BigDecimal("200"));
        CreditQuota child = quota(2L, 1L, "CUST-CORP-1", "CUSTOMER", "ACTIVE", 100L,
                new BigDecimal("500"), new BigDecimal("200"));
        CustomerInfo personal = new CustomerInfo();
        personal.setCustomerId("CUST-PERSON-1");
        personal.setCustomerType("PERSONAL");

        when(creditQuotaMapper.selectById(1L)).thenReturn(parent);
        when(creditQuotaMapper.selectById(2L)).thenReturn(child);
        when(customerInfoMapper.selectById("CUST-PERSON-1")).thenReturn(personal);

        GroupSharedLimitService service = new GroupSharedLimitService(creditQuotaMapper, customerInfoMapper, null, true);
        GroupSharedLimitService.GroupSharedLimitCheckResult res = service.checkGroupSharedLimit(2L, new BigDecimal("100"));
        assertFalse(res.allowed());
        assertEquals(UqmsErrorCode.B003, res.errorCode());
        assertTrue(res.message().contains("个人客户"));

        // ControlRule SPI 同步拦截
        ExposureContext ctx = new ExposureContext().setQuotaId(2L).setCnyNominalAmt(new BigDecimal("100"));
        ControlRuleResult spiResult = service.evaluate(ctx);
        assertTrue(spiResult.isBlocked());
        assertEquals(UqmsErrorCode.B003, spiResult.getErrorCode());
    }

    @Test
    void groupSharedLimit_blocksWhenExceedingSharedCeilingAndPassesWithinHeadroom() {
        CreditQuota root = quota(10L, null, "GRP-001", "GROUP", "ACTIVE", 200L,
                new BigDecimal("1000"), new BigDecimal("0"));
        CreditQuota childA = quota(11L, 10L, "MEM-A", "CUSTOMER", "ACTIVE", 200L,
                new BigDecimal("800"), new BigDecimal("500"));
        CreditQuota childB = quota(12L, 10L, "MEM-B", "CUSTOMER", "ACTIVE", 200L,
                new BigDecimal("800"), new BigDecimal("350"));

        CustomerInfo grp = new CustomerInfo();
        grp.setCustomerId("GRP-001");
        grp.setCustomerType("GROUP");

        when(creditQuotaMapper.selectById(10L)).thenReturn(root);
        when(creditQuotaMapper.selectById(11L)).thenReturn(childA);
        when(creditQuotaMapper.selectById(12L)).thenReturn(childB);
        when(creditQuotaMapper.selectByParentQuotaId(10L)).thenReturn(List.of(childA, childB));
        when(creditQuotaMapper.selectByParentQuotaId(11L)).thenReturn(List.of());
        when(creditQuotaMapper.selectByParentQuotaId(12L)).thenReturn(List.of());
        when(customerInfoMapper.selectById("GRP-001")).thenReturn(grp);

        GroupSharedLimitService service = new GroupSharedLimitService(creditQuotaMapper, customerInfoMapper, null, true);

        // 余量 150：申请 200 -> 阻断 (UQMS-B005)
        var blocked = service.checkGroupSharedLimit(11L, new BigDecimal("200"));
        assertFalse(blocked.allowed());
        assertEquals(UqmsErrorCode.B005, blocked.errorCode());
        assertEquals(0, blocked.aggregatedMemberExposure().compareTo(new BigDecimal("850")));
        assertEquals(0, blocked.availableHeadroom().compareTo(new BigDecimal("150")));

        // 申请 100 -> 通过
        var passed = service.checkGroupSharedLimit(11L, new BigDecimal("100"));
        assertTrue(passed.allowed());
        assertEquals(0, passed.projectedExposure().compareTo(new BigDecimal("950")));

        // 开关关闭 -> 放行
        service.setEnabled(false);
        var bypassed = service.evaluate(new ExposureContext().setQuotaId(11L).setCnyNominalAmt(new BigDecimal("999")));
        assertTrue(bypassed.isAllowed());
    }

    @Test
    void groupSharedLimit_includesRunoffWithoutDoubleCounting() {
        CreditQuota root = quota(20L, null, "GRP-002", "GROUP", "ACTIVE", 300L,
                new BigDecimal("1000"), new BigDecimal("0"));
        CreditQuota activeChild = quota(21L, 20L, "MEM-1", "CUSTOMER", "ACTIVE", 300L,
                new BigDecimal("800"), new BigDecimal("400"));
        CreditQuota runoffChild = quota(22L, 20L, "MEM-1", "CUSTOMER", "RUNOFF", 299L,
                new BigDecimal("500"), new BigDecimal("300"));

        when(creditQuotaMapper.selectById(20L)).thenReturn(root);
        when(creditQuotaMapper.selectById(21L)).thenReturn(activeChild);
        when(creditQuotaMapper.selectById(22L)).thenReturn(runoffChild);
        // 故意在父子查询返回重复引用，验证按 quotaId 去重且 RUNOFF 不双计
        when(creditQuotaMapper.selectByParentQuotaId(20L)).thenReturn(List.of(activeChild, runoffChild, runoffChild));
        when(creditQuotaMapper.selectByParentQuotaId(21L)).thenReturn(List.of());
        when(creditQuotaMapper.selectByParentQuotaId(22L)).thenReturn(List.of());
        when(approvalCutoverService.getVersionStatus(299L)).thenReturn(ApprovalVersionStatus.RUNOFF);
        when(approvalCutoverService.getRunoffExposureForSharedCeiling(300L)).thenReturn(new BigDecimal("300"));

        GroupSharedLimitService service = new GroupSharedLimitService(
                creditQuotaMapper, customerInfoMapper, approvalCutoverService, true);
        var res = service.checkGroupSharedLimit(21L, new BigDecimal("250"));

        assertEquals(0, res.runoffExposure().compareTo(new BigDecimal("300")));
        assertEquals(0, res.aggregatedMemberExposure().compareTo(new BigDecimal("700")));
        assertEquals(0, res.availableHeadroom().compareTo(new BigDecimal("300")));
        assertTrue(res.allowed());
    }

    @Test
    void opsHealth_backupCoversFreshStaleAndMissingStatesWithoutLeakingSecrets() {
        UqmsMetricsRegistry registry = new UqmsMetricsRegistry(null, null, null, null);
        Instant now = Instant.parse("2026-12-20T12:00:00Z");

        // 1) 新鲜备份（6 小时前 <= 26 小时）-> UP (200)
        OpsHealthController freshCtrl = new OpsHealthController(registry, 26L, now.minus(6, ChronoUnit.HOURS).toString());
        var freshResp = freshCtrl.checkBackupHealth(now);
        assertEquals(200, freshResp.getStatusCode().value());
        Map<String, Object> freshData = freshResp.getBody().getData();
        assertEquals("UP", freshData.get("status"));
        assertEquals(false, freshData.get("alert"));
        assertFalse(freshData.toString().toLowerCase().contains("jdbc"));
        assertFalse(freshData.toString().toLowerCase().contains("password"));

        // 2) 过期备份（30 小时前 > 26 小时）-> DEGRADED (503)
        OpsHealthController staleCtrl = new OpsHealthController(registry, 26L, now.minus(30, ChronoUnit.HOURS).toString());
        var staleResp = staleCtrl.checkBackupHealth(now);
        assertEquals(503, staleResp.getStatusCode().value());
        assertEquals("DEGRADED", staleResp.getBody().getData().get("status"));
        assertEquals(true, staleResp.getBody().getData().get("alert"));

        // 3) 缺失备份时间戳 -> DOWN (503)
        OpsHealthController missingCtrl = new OpsHealthController(registry, 26L, "");
        var missingResp = missingCtrl.checkBackupHealth(now);
        assertEquals(503, missingResp.getStatusCode().value());
        assertEquals("DOWN", missingResp.getBody().getData().get("status"));
        assertEquals(true, missingResp.getBody().getData().get("alert"));
    }

    @Test
    void opsMetrics_aggregatesAllFiveMetricsAndFlagsThresholdAlerts() {
        CreditQuota over1 = quota(1L, null, "C1", "CUSTOMER", "ACTIVE", 1L, new BigDecimal("100"), new BigDecimal("120"));
        over1.setOverLimitAmt(new BigDecimal("20"));
        CreditQuota normal = quota(2L, null, "C2", "CUSTOMER", "ACTIVE", 2L, new BigDecimal("100"), new BigDecimal("50"));
        normal.setOverLimitAmt(BigDecimal.ZERO);
        when(creditQuotaMapper.selectAll()).thenReturn(List.of(over1, normal));

        RiskWarning openRecon = new RiskWarning();
        openRecon.setWarningCode("RECON_BREAK");
        openRecon.setWarningStatus("UNHANDLED");
        RiskWarning closedRecon = new RiskWarning();
        closedRecon.setWarningCode("RECON_BREAK");
        closedRecon.setWarningStatus("RESOLVED");
        when(riskWarningMapper.selectAll()).thenReturn(List.of(openRecon, closedRecon));

        CreditOccupancy occ1 = new CreditOccupancy();
        occ1.setOccupancyId(901L);
        when(creditOccupancyMapper.selectExpiredPreOccupies(any(LocalDateTime.class))).thenReturn(List.of(occ1));

        CreditNodeLock lock1 = new CreditNodeLock();
        lock1.setLockId(701L);
        when(creditNodeLockMapper.selectExpiredActiveLocks(any(LocalDate.class))).thenReturn(List.of(lock1));

        UqmsMetricsRegistry registry = new UqmsMetricsRegistry(
                creditQuotaMapper, riskWarningMapper, creditNodeLockMapper, creditOccupancyMapper);
        registry.recordRedisLockFallback();
        registry.recordRedisLockFallback();
        registry.setAlertThresholds(1L, 0L, 0L, 0L, 0L);

        OpsHealthController controller = new OpsHealthController(registry, 26L, Instant.now().toString());
        var resp = controller.opsMetrics();
        assertEquals(200, resp.getStatusCode().value());

        UqmsMetricsRegistry.MetricsSnapshot snap = resp.getBody().getData();
        assertEquals("DEGRADED", snap.status());
        assertEquals(2L, snap.redisLockFallbackCount());
        assertEquals(1L, snap.overLimitQuotaCount());
        assertEquals(1L, snap.openReconBreakCount());
        assertEquals(1L, snap.overdueReservationCount());
        assertEquals(1L, snap.cureDeadlineOverdueCount());
        assertEquals(5, snap.alerts().size());
    }
}
