package com.bank.creditquota.service;

import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.mapper.ApprovalProcessMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import com.bank.creditquota.mapper.RiskMonitoringIndexMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DashboardQaTest {
    private final ApprovalProcessMapper approvals = mock(ApprovalProcessMapper.class);
    private final CreditQuotaMapper quotas = mock(CreditQuotaMapper.class);
    private final DashboardService dashboard = new DashboardService(
            mock(CustomerInfoMapper.class), quotas, approvals, mock(RiskWarningMapper.class),
            mock(RiskMonitoringIndexMapper.class), mock(QuotaUsageDetailMapper.class));

    @Test
    @DisplayName("UQMS-03 工作台待办使用全部业务类型的进行中流程分页总数")
    void pendingApprovalsMatchRunningListTotal() {
        when(approvals.countPage("RUNNING", null)).thenReturn(13L, 0L);
        assertEquals(13L, dashboard.summary().get("pendingApprovals"));
        assertEquals(0L, dashboard.summary().get("pendingApprovals"));
    }

    @Test
    @DisplayName("UQMS-14 授信总额等于缓释后已用、冻结占用与可用之和")
    void dashboardSeparatesFrozenOccupancy() {
        CreditQuota quota = new CreditQuota();
        quota.setQuotaId(1L);
        quota.setQuotaStatus("ACTIVE");
        quota.setTotalQuota(new BigDecimal("1448600001.00"));
        quota.setNominalOccupied(new BigDecimal("273053247.00"));
        quota.setMitigantDeducted(new BigDecimal("1000000.00"));
        quota.setFrozenQuota(new BigDecimal("4000000.00"));
        when(quotas.selectAll()).thenReturn(List.of(quota));

        Map<String, Object> summary = dashboard.summary();
        BigDecimal used = (BigDecimal) summary.get("usedQuota");
        BigDecimal frozen = (BigDecimal) summary.get("frozenQuota");
        BigDecimal available = (BigDecimal) summary.get("availableQuota");
        assertEquals(new BigDecimal("272053247.00"), used);
        assertEquals(new BigDecimal("4000000.00"), frozen);
        assertEquals(new BigDecimal("1172546754.00"), available);
        assertEquals(summary.get("totalQuota"), used.add(frozen).add(available));
    }
}
