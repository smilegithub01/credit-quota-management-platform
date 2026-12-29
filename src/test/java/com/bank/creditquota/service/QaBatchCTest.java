package com.bank.creditquota.service;

import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.mapper.RiskWarningMapper;
import com.bank.creditquota.service.impl.UnifiedCreditServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QaBatchCTest {
    private UnifiedCreditServiceImpl service(RiskWarningMapper mapper) throws Exception {
        UnifiedCreditServiceImpl service = new UnifiedCreditServiceImpl();
        Field field = UnifiedCreditServiceImpl.class.getDeclaredField("riskWarningMapper");
        field.setAccessible(true);
        field.set(service, mapper);
        return service;
    }

    @Test
    @DisplayName("UQMS-08 认领以期望状态 CAS 流转并回读处理人")
    void claimTransitionsWithExpectedStatus() throws Exception {
        RiskWarningMapper mapper = mock(RiskWarningMapper.class);
        RiskWarning updated = new RiskWarning();
        updated.setWarningStatus("HANDLING");
        updated.setHandler("admin");
        when(mapper.updateHandling(7L, "UNHANDLED", "HANDLING", "admin", null)).thenReturn(1);
        when(mapper.selectById(7L)).thenReturn(updated);
        RiskWarning result = service(mapper).transitionRiskWarning(7L, "UNHANDLED", "HANDLING", "admin", null);
        assertEquals("HANDLING", result.getWarningStatus());
        assertEquals("admin", result.getHandler());
    }

    @Test
    @DisplayName("UQMS-08 状态已变化时认领返回空供上层报 409")
    void claimConflictReturnsNull() throws Exception {
        RiskWarningMapper mapper = mock(RiskWarningMapper.class);
        when(mapper.updateHandling(7L, "UNHANDLED", "HANDLING", "admin", null)).thenReturn(0);
        assertNull(service(mapper).transitionRiskWarning(7L, "UNHANDLED", "HANDLING", "admin", null));
    }

    @Test
    @DisplayName("UQMS-08 回读不一致抛错回滚")
    void readbackMismatchThrows() throws Exception {
        RiskWarningMapper mapper = mock(RiskWarningMapper.class);
        RiskWarning stale = new RiskWarning();
        stale.setWarningStatus("UNHANDLED");
        when(mapper.updateHandling(7L, "UNHANDLED", "HANDLING", "admin", null)).thenReturn(1);
        when(mapper.selectById(7L)).thenReturn(stale);
        assertThrows(IllegalStateException.class,
                () -> service(mapper).transitionRiskWarning(7L, "UNHANDLED", "HANDLING", "admin", null));
    }
}
