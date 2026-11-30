package com.bank.creditquota.service;

import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.QuotaUsageDetail;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import com.bank.creditquota.service.impl.UnifiedCreditServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 维护任务测试：
 * 1) 过期额度自动置 EXPIRED
 * 2) 超时预占自动释放冻结额度
 * 3) 使用率巡检生成预警
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MaintenanceServiceTest {

    @Mock private CreditQuotaMapper creditQuotaMapper;
    @Mock private QuotaUsageDetailMapper quotaUsageDetailMapper;
    @Mock private RiskWarningMapper riskWarningMapper;
    @Mock private UnifiedCreditServiceImpl unifiedCreditService;

    private MaintenanceService service() {
        return new MaintenanceService(creditQuotaMapper, quotaUsageDetailMapper, riskWarningMapper, unifiedCreditService);
    }

    @Test
    void expireOverdueQuotas_marksExpired() {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(1L);
        q.setQuotaStatus("ACTIVE");
        q.setExpireDate(LocalDateTime.now().minusDays(1));
        when(creditQuotaMapper.selectByStatus("ACTIVE")).thenReturn(List.of(q));

        int count = service().expireOverdueQuotas();

        assertEquals(1, count);
        verify(creditQuotaMapper).updateQuotaStatus(1L, "EXPIRED");
    }

    @Test
    void expireOverdueQuotas_notExpired_untouched() {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(1L);
        q.setExpireDate(LocalDateTime.now().plusDays(5));
        when(creditQuotaMapper.selectByStatus("ACTIVE")).thenReturn(List.of(q));

        int count = service().expireOverdueQuotas();

        assertEquals(0, count);
        verify(creditQuotaMapper, never()).updateQuotaStatus(anyLong(), anyString());
    }

    @Test
    void releaseExpiredPreOccupies_releasesFrozenAmount() {
        QuotaUsageDetail pre = new QuotaUsageDetail();
        pre.setDetailId(10L);
        pre.setQuotaId(1L);
        pre.setCustomerId("C1");
        pre.setBusinessRefNo("REF-PRE-1");
        pre.setTransactionType("PRE_OCCUPY");
        pre.setTransactionAmount(new BigDecimal("100"));
        pre.setTransactionTime(LocalDateTime.now().minusHours(48));
        when(quotaUsageDetailMapper.selectByTransactionType("PRE_OCCUPY")).thenReturn(List.of(pre));
        when(quotaUsageDetailMapper.selectByBusinessRefNoAndType("REF-PRE-1", "CANCEL_PRE_OCCUPY")).thenReturn(null);
        when(quotaUsageDetailMapper.selectByBusinessRefNoAndType("REF-PRE-1", "OCCUPY")).thenReturn(null);
        when(quotaUsageDetailMapper.selectByBusinessRefNoAndType("REF-PRE-1", "PRE_OCCUPY_EXPIRE")).thenReturn(null);

        CreditQuota q = new CreditQuota();
        q.setQuotaId(1L);
        q.setAvailableQuota(new BigDecimal("900"));
        q.setFrozenQuota(new BigDecimal("100"));
        q.setUsedQuota(BigDecimal.ZERO);
        q.setTotalQuota(new BigDecimal("1000"));
        when(creditQuotaMapper.selectById(1L)).thenReturn(q);

        int count = service().releaseExpiredPreOccupies(24);

        assertEquals(1, count);
        verify(creditQuotaMapper).updateById(argThat(x ->
            x.getFrozenQuota().compareTo(BigDecimal.ZERO) == 0
                && x.getAvailableQuota().compareTo(new BigDecimal("1000")) == 0));
        verify(quotaUsageDetailMapper).insert(argThat(d -> "PRE_OCCUPY_EXPIRE".equals(d.getTransactionType())));
    }

    @Test
    void releaseExpiredPreOccupies_alreadyConvertedToOccupy_skipped() {
        QuotaUsageDetail pre = new QuotaUsageDetail();
        pre.setDetailId(10L);
        pre.setQuotaId(1L);
        pre.setBusinessRefNo("REF-PRE-1");
        pre.setTransactionAmount(new BigDecimal("100"));
        pre.setTransactionTime(LocalDateTime.now().minusHours(48));
        when(quotaUsageDetailMapper.selectByTransactionType("PRE_OCCUPY")).thenReturn(List.of(pre));
        QuotaUsageDetail occupy = new QuotaUsageDetail();
        when(quotaUsageDetailMapper.selectByBusinessRefNoAndType("REF-PRE-1", "OCCUPY")).thenReturn(occupy);

        int count = service().releaseExpiredPreOccupies(24);

        assertEquals(0, count);
        verify(creditQuotaMapper, never()).updateById(any());
    }

    @Test
    void patrolUsageRate_highUsage_generatesWarning() {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(1L);
        q.setCustomerId("C1");
        q.setQuotaStatus("ACTIVE");
        q.setTotalQuota(new BigDecimal("100"));
        q.setUsedQuota(new BigDecimal("90"));
        when(creditQuotaMapper.selectByStatus("ACTIVE")).thenReturn(List.of(q));
        when(riskWarningMapper.selectByCustomerId("C1")).thenReturn(List.of());

        int count = service().patrolUsageRate(0.8);

        assertEquals(1, count);
        verify(riskWarningMapper).insert(argThat(w -> "AUTO_USAGE_1".equals(w.getWarningCode())));
    }
}
