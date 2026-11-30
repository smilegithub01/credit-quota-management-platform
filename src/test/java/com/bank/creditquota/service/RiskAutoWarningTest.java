package com.bank.creditquota.service;

import com.bank.creditquota.entity.RiskMonitoringIndex;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.mapper.RiskMonitoringIndexMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import com.bank.creditquota.service.impl.UnifiedCreditServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

/**
 * 风险自动检查测试：
 * 指标值超过阈值 → 自动生成预警；已有未处理同源预警 → 不重复生成。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RiskAutoWarningTest {

    @Mock private RiskMonitoringIndexMapper riskMonitoringIndexMapper;
    @Mock private RiskWarningMapper riskWarningMapper;

    @InjectMocks
    private UnifiedCreditServiceImpl service;

    private RiskMonitoringIndex index(BigDecimal value, BigDecimal threshold) {
        RiskMonitoringIndex idx = new RiskMonitoringIndex();
        idx.setIndexId(1L);
        idx.setCustomerId("C1");
        idx.setIndexCode("IDX_DEBT_RATIO");
        idx.setIndexName("资产负债率");
        idx.setIndexType("CREDIT");
        idx.setIndexValue(value);
        idx.setThresholdValue(threshold);
        idx.setRiskLevel("HIGH");
        return idx;
    }

    @Test
    void checkRiskIndexes_valueExceedsThreshold_generatesWarning() {
        RiskMonitoringIndex idx = index(new BigDecimal("0.95"), new BigDecimal("0.90"));
        when(riskMonitoringIndexMapper.selectByCustomerId("C1")).thenReturn(List.of(idx));
        when(riskWarningMapper.selectByCustomerId("C1")).thenReturn(List.of());

        List<RiskMonitoringIndex> exceeded = service.checkRiskIndexesByCustomer("C1");

        assertEquals(1, exceeded.size());
        verify(riskWarningMapper).insert(argThat(w ->
            "AUTO_IDX_DEBT_RATIO".equals(w.getWarningCode())
                && "UNHANDLED".equals(w.getWarningStatus())
                && "C1".equals(w.getCustomerId())));
    }

    @Test
    void checkRiskIndexes_existingUnhandledAutoWarning_doesNotDuplicate() {
        RiskMonitoringIndex idx = index(new BigDecimal("0.95"), new BigDecimal("0.90"));
        when(riskMonitoringIndexMapper.selectByCustomerId("C1")).thenReturn(List.of(idx));
        RiskWarning existing = new RiskWarning();
        existing.setWarningCode("AUTO_IDX_DEBT_RATIO");
        existing.setWarningStatus("UNHANDLED");
        when(riskWarningMapper.selectByCustomerId("C1")).thenReturn(List.of(existing));

        List<RiskMonitoringIndex> exceeded = service.checkRiskIndexesByCustomer("C1");

        assertEquals(1, exceeded.size());
        verify(riskWarningMapper, never()).insert(any());
    }

    @Test
    void checkRiskIndexes_valueBelowThreshold_noWarning() {
        RiskMonitoringIndex idx = index(new BigDecimal("0.50"), new BigDecimal("0.90"));
        when(riskMonitoringIndexMapper.selectByCustomerId("C1")).thenReturn(List.of(idx));

        List<RiskMonitoringIndex> exceeded = service.checkRiskIndexesByCustomer("C1");

        assertTrue(exceeded.isEmpty());
        verify(riskWarningMapper, never()).insert(any());
    }

    @Test
    void checkAllRiskIndexes_coversAllCustomers() {
        RiskMonitoringIndex idx1 = index(new BigDecimal("0.95"), new BigDecimal("0.90"));
        RiskMonitoringIndex idx2 = index(new BigDecimal("0.99"), new BigDecimal("0.90"));
        idx2.setCustomerId("C2");
        idx2.setIndexId(2L);
        when(riskMonitoringIndexMapper.selectAll()).thenReturn(List.of(idx1, idx2));
        when(riskWarningMapper.selectByCustomerId(any())).thenReturn(List.of());

        List<RiskMonitoringIndex> exceeded = service.checkAllRiskIndexes();

        assertEquals(2, exceeded.size());
        verify(riskWarningMapper, times(2)).insert(any());
    }
}
