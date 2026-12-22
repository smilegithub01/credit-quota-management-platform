package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.controller.DemoController;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.SysOperationLog;
import com.bank.creditquota.mapper.SysOperationLogMapper;
import com.bank.creditquota.service.QuotaBalanceCalculator.QuotaBalance;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuotaBalanceCalculatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    @Test
    void shouldSatisfyFiveWordIdentityAndMitigantDeduction() {
        // Case A: 30M limit, 2M nominal, 1M low-risk mitigant -> 1M exposure, 29M available
        CreditQuota marginRow = buildQuota(1L, null, "ACTIVE", "30000000", "2000000", "0", TODAY.plusDays(90));
        marginRow.setNominalOccupied(new BigDecimal("2000000"));
        marginRow.setMitigantDeducted(new BigDecimal("1000000"));

        QuotaBalance bal = QuotaBalanceCalculator.calculate(marginRow, TODAY);
        assertEquals(new BigDecimal("30000000.00"), bal.limit());
        assertEquals(new BigDecimal("2000000.00"), bal.nominalOccupied());
        assertEquals(new BigDecimal("1000000.00"), bal.mitigantDeducted());
        assertEquals(new BigDecimal("1000000.00"), bal.exposureOccupied());
        assertEquals(new BigDecimal("0.00"), bal.frozenOccupied());
        assertEquals(new BigDecimal("29000000.00"), bal.available());
        assertEquals(new BigDecimal("0.00"), bal.frozenOrExpiredUnavailable());
        assertEquals(bal.limit(), bal.exposureOccupied().add(bal.frozenOccupied()).add(bal.available()));
        assertFalse(bal.frozenOrExpired());

        // Case B: 30M limit, 30M nominal, 1M mitigant -> 29M exposure, 1M available
        CreditQuota marginFull = buildQuota(2L, null, "ACTIVE", "30000000", "30000000", "0", TODAY.plusDays(90));
        marginFull.setNominalOccupied(new BigDecimal("30000000"));
        marginFull.setMitigantDeducted(new BigDecimal("1000000"));
        QuotaBalance balFull = QuotaBalanceCalculator.calculate(marginFull, TODAY);
        assertEquals(new BigDecimal("29000000.00"), balFull.exposureOccupied());
        assertEquals(new BigDecimal("1000000.00"), balFull.available());
        assertEquals(balFull.limit(), balFull.exposureOccupied().add(balFull.frozenOccupied()).add(balFull.available()));
    }

    @Test
    void shouldDeductFrozenFromAvailableAndExcludeFrozenOrExpiredRows() {
        // Overview row: 30M limit, 8M exposure, 1M frozen -> 21M available (sum = 30M)
        CreditQuota activeWithFreeze = buildQuota(3L, null, "ACTIVE", "30000000", "8000000", "1000000", TODAY.plusDays(30));
        QuotaBalance activeBal = QuotaBalanceCalculator.calculate(activeWithFreeze, TODAY);
        assertEquals(new BigDecimal("21000000.00"), activeBal.available());
        assertEquals(activeBal.limit(), activeBal.exposureOccupied().add(activeBal.frozenOccupied()).add(activeBal.available()));

        // Frozen & expired row #7: 30M limit, 0 exposure -> 0 available, 30M frozenOrExpiredUnavailable
        CreditQuota frozenExpired = buildQuota(7L, null, "FROZEN", "30000000", "0", "0", TODAY.minusDays(5));
        QuotaBalance frozenBal = QuotaBalanceCalculator.calculate(frozenExpired, TODAY);
        assertTrue(frozenBal.frozenOrExpired());
        assertEquals(new BigDecimal("0.00"), frozenBal.available());
        assertEquals(new BigDecimal("30000000.00"), frozenBal.frozenOrExpiredUnavailable());

        // Expired status only
        CreditQuota expiredOnly = buildQuota(8L, null, "EXPIRED", "10000000", "2000000", "0", TODAY.plusDays(10));
        QuotaBalance expBal = QuotaBalanceCalculator.calculate(expiredOnly, TODAY);
        assertTrue(expBal.frozenOrExpired());
        assertEquals(new BigDecimal("0.00"), expBal.available());
        assertEquals(new BigDecimal("8000000.00"), expBal.frozenOrExpiredUnavailable());
    }

    @Test
    void shouldAggregateOnlyTopLevelQuotasWithoutDoubleCounting() {
        CreditQuota groupL1 = buildQuota(10L, null, "ACTIVE", "500000000", "200000000", "0", TODAY.plusDays(180));
        CreditQuota memberL3 = buildQuota(11L, 10L, "ACTIVE", "300000000", "120000000", "0", TODAY.plusDays(180));
        CreditQuota productL5 = buildQuota(12L, 11L, "ACTIVE", "100000000", "50000000", "0", TODAY.plusDays(180));
        CreditQuota singleL3 = buildQuota(20L, null, "ACTIVE", "100000000", "40000000", "10000000", TODAY.plusDays(180));

        List<CreditQuota> topLevel = QuotaBalanceCalculator.filterTopLevel(List.of(groupL1, memberL3, productL5, singleL3));
        assertEquals(2, topLevel.size());

        QuotaBalance total = QuotaBalanceCalculator.summarize(topLevel, TODAY);
        assertEquals(new BigDecimal("600000000.00"), total.limit());
        assertEquals(new BigDecimal("240000000.00"), total.exposureOccupied());
        assertEquals(new BigDecimal("10000000.00"), total.frozenOccupied());
        assertEquals(new BigDecimal("350000000.00"), total.available());
        assertEquals(new BigDecimal("40.00"), total.utilizationRate());
    }

    @Test
    void shouldFailClosedForDemoWriteEndpointsAndRequireExplicitConfirm() {
        DemoController controller = new DemoController();
        ReflectionTestUtils.setField(controller, "demoWriteEnabled", false);

        BusinessException genBlocked = assertThrows(BusinessException.class, () -> controller.generate(null, true));
        assertEquals(403, genBlocked.getCode());
        BusinessException resetBlocked = assertThrows(BusinessException.class, () -> controller.reset(true));
        assertEquals(403, resetBlocked.getCode());

        ReflectionTestUtils.setField(controller, "demoWriteEnabled", true);
        BusinessException genUnconfirmed = assertThrows(BusinessException.class, () -> controller.generate(null, false));
        assertEquals(400, genUnconfirmed.getCode());
        BusinessException resetUnconfirmed = assertThrows(BusinessException.class, () -> controller.reset(false));
        assertEquals(400, resetUnconfirmed.getCode());
    }

    @Test
    void shouldReturnRealAuditOrNullWithoutFabricatingInDataVersionService() {
        DataVersionService emptySvc = new DataVersionService(null);
        Map<String, Object> emptyMeta = emptySvc.getMetadata();
        assertEquals(QuotaBalanceCalculator.FORMULA_VERSION, emptyMeta.get("formulaVersion"));
        assertEquals(Boolean.FALSE, emptyMeta.get("demoWriteEnabled"));
        assertNull(emptyMeta.get("generatedAt"));
        assertNull(emptyMeta.get("lastWriteAuditTime"));
        assertNull(emptyMeta.get("lastWriteAuditSource"));

        SysOperationLogMapper mapper = mock(SysOperationLogMapper.class);
        SysOperationLog readLog = new SysOperationLog();
        readLog.setMethod("GET");
        readLog.setPath("/api/v1/dashboard/summary");
        SysOperationLog writeLog = new SysOperationLog();
        writeLog.setMethod("POST");
        writeLog.setPath("/api/v1/quotas/1/occupy");
        writeLog.setOperator("operator1");
        writeLog.setCreatedTime(LocalDateTime.of(2026, 12, 22, 10, 0, 0));
        when(mapper.selectPage(0, 20)).thenReturn(List.of(readLog, writeLog));

        DataVersionService liveSvc = new DataVersionService(mapper);
        Map<String, Object> liveMeta = liveSvc.getMetadata();
        assertEquals("/api/v1/quotas/1/occupy", liveMeta.get("lastWriteAuditSource"));
        assertEquals("operator1", liveMeta.get("lastWriteAuditOperator"));
        assertEquals("POST", liveMeta.get("lastWriteAuditMethod"));
        assertEquals("2026-12-22T10:00", liveMeta.get("lastWriteAuditTime"));
    }

    private CreditQuota buildQuota(Long id, Long parentId, String status,
                                   String total, String used, String frozen, LocalDate expireDate) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(id);
        q.setParentQuotaId(parentId);
        q.setQuotaStatus(status);
        q.setTotalQuota(new BigDecimal(total));
        q.setUsedQuota(new BigDecimal(used));
        q.setFrozenQuota(new BigDecimal(frozen));
        q.setExpireDate(expireDate.atStartOfDay());
        return q;
    }
}
