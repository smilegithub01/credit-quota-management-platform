package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.dto.fx.FxRevalAuditTxnDTO;
import com.bank.creditquota.dto.fx.FxRevalExposureItem;
import com.bank.creditquota.dto.fx.FxRevalResult;
import com.bank.creditquota.entity.FxRate;
import com.bank.creditquota.enums.FxRevalDimension;
import com.bank.creditquota.enums.LedgerTxnType;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.mapper.FxRateMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FxRevalServiceTest {

    @Mock
    private FxRateMapper fxRateMapper;

    @InjectMocks
    private FxRevalService fxRevalService;

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);

    @Test
    @DisplayName("当日牌价查询: CNY 恒返 1.000000，缺失外币牌价抛 UQMS-B016")
    void getEffectiveRateCnyAndMissing() {
        assertEquals(new BigDecimal("1.000000"), fxRevalService.getEffectiveRate("CNY", TODAY));

        when(fxRateMapper.selectByCurrencyAndDate("EUR", TODAY)).thenReturn(null);
        when(fxRateMapper.selectLatestByCurrency("EUR")).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> fxRevalService.getEffectiveRate("EUR", TODAY));
        assertEquals(422, ex.getCode());
        assertTrue(ex.getMessage().contains("UQMS-B016"));
    }

    @Test
    @DisplayName("客户维度手动重算: 仅重估汇率变化的外币记录，产出升序 ID 集合、FX_REVAL 审计与被动超占锁")
    void customerDimensionRevalAndBreachDetection() {
        FxRate usdRate = new FxRate();
        usdRate.setCurrency("USD");
        usdRate.setRateDate(TODAY);
        usdRate.setFxRate(new BigDecimal("7.300000"));
        when(fxRateMapper.selectByCurrencyAndDate("USD", TODAY)).thenReturn(usdRate);

        // 1. 需重估项：quotaId=200，USD 100万，旧汇率 7.10 -> 新汇率 7.30，名义/敞口 +200,000.00，超限触发 FX_REVAL_BREACH
        FxRevalExposureItem item1 = new FxRevalExposureItem();
        item1.setOccupancyId(1L);
        item1.setQuotaId(200L);
        item1.setCustomerId("CUST-A");
        item1.setMitigantId(55L);
        item1.setCurrency("USD");
        item1.setOrigAmt(new BigDecimal("1000000.00"));
        item1.setOldFxRate(new BigDecimal("7.100000"));
        item1.setCcfRate(new BigDecimal("1.000000"));
        item1.setQuotaLimitAmt(new BigDecimal("7200000.00"));
        item1.setCurrentQuotaExposureOccupied(new BigDecimal("7100000.00"));

        // 2. 需重估项（较小 quotaId=100）：验证去重升序排序 + 外币缓释同步重估
        FxRevalExposureItem item2 = new FxRevalExposureItem();
        item2.setOccupancyId(2L);
        item2.setQuotaId(100L);
        item2.setCustomerId("CUST-A");
        item2.setMitigantId(12L);
        item2.setCurrency("USD");
        item2.setOrigAmt(new BigDecimal("1000000.00"));
        item2.setOldFxRate(new BigDecimal("7.100000"));
        item2.setMitigantCurrency("USD");
        item2.setMitigantOrigNetAmt(new BigDecimal("500000.00"));
        item2.setOldMitigantFxRate(new BigDecimal("7.100000"));
        item2.setCcfRate(new BigDecimal("1.000000"));
        item2.setQuotaLimitAmt(new BigDecimal("10000000.00"));
        item2.setCurrentQuotaExposureOccupied(new BigDecimal("3550000.00"));

        // 3. CNY 项：应直接跳过
        FxRevalExposureItem itemCny = new FxRevalExposureItem();
        itemCny.setOccupancyId(3L);
        itemCny.setQuotaId(150L);
        itemCny.setCustomerId("CUST-A");
        itemCny.setCurrency("CNY");
        itemCny.setOrigAmt(new BigDecimal("500000.00"));
        itemCny.setOldFxRate(new BigDecimal("1.000000"));

        // 4. 非目标客户：应过滤不计入扫描
        FxRevalExposureItem itemOtherCust = new FxRevalExposureItem();
        itemOtherCust.setOccupancyId(4L);
        itemOtherCust.setQuotaId(999L);
        itemOtherCust.setCustomerId("CUST-B");
        itemOtherCust.setCurrency("USD");
        itemOtherCust.setOrigAmt(new BigDecimal("100000.00"));
        itemOtherCust.setOldFxRate(new BigDecimal("7.000000"));

        FxRevalResult res = fxRevalService.orchestrateManualReval(
                FxRevalDimension.CUSTOMER, "CUST-A", TODAY,
                List.of(item1, item2, itemCny, itemOtherCust)
        );

        assertEquals(FxRevalDimension.CUSTOMER, res.getDimension());
        assertEquals(3, res.getScannedCount());
        assertEquals(2, res.getChangedCount());
        assertEquals(1, res.getSkippedCount());
        assertFalse(res.isIdempotentNoOp());
        assertEquals(List.of(100L, 200L), res.getAffectedQuotaIds());
        assertEquals(List.of(12L, 55L), res.getAffectedMitigantIds());
        assertEquals(List.of(200L), res.getBreachQuotaIds());
        assertEquals(LockSource.FX_REVAL_BREACH, res.getLockSource());
        assertEquals(2, res.getAuditTxns().size());

        FxRevalAuditTxnDTO txn1 = res.getAuditTxns().get(0);
        assertEquals(LedgerTxnType.FX_REVAL, txn1.getTxnType());
        assertEquals(new BigDecimal("200000.00"), txn1.getDeltaNominal());
        assertEquals(new BigDecimal("0.00"), txn1.getDeltaMitigant());
        assertEquals(new BigDecimal("200000.00"), txn1.getDeltaExposure());

        FxRevalAuditTxnDTO txn2 = res.getAuditTxns().get(1);
        assertEquals(new BigDecimal("200000.00"), txn2.getDeltaNominal());
        assertEquals(new BigDecimal("100000.00"), txn2.getDeltaMitigant());
        assertEquals(new BigDecimal("100000.00"), txn2.getDeltaExposure());
    }

    @Test
    @DisplayName("批复维度连点幂等: 汇率已等于当日牌价时全部跳过并标记 idempotentNoOp=true")
    void approvalDimensionIdempotentNoOp() {
        FxRate usdRate = new FxRate();
        usdRate.setCurrency("USD");
        usdRate.setRateDate(TODAY);
        usdRate.setFxRate(new BigDecimal("7.200000"));
        when(fxRateMapper.selectByCurrencyAndDate("USD", TODAY)).thenReturn(usdRate);

        FxRevalExposureItem alreadyUpdated = new FxRevalExposureItem();
        alreadyUpdated.setOccupancyId(11L);
        alreadyUpdated.setQuotaId(501L);
        alreadyUpdated.setApprovalId(8801L);
        alreadyUpdated.setCurrency("USD");
        alreadyUpdated.setOrigAmt(new BigDecimal("500000.00"));
        alreadyUpdated.setOldFxRate(new BigDecimal("7.200000"));

        FxRevalResult res = fxRevalService.orchestrateManualReval(
                FxRevalDimension.APPROVAL, "8801", TODAY, List.of(alreadyUpdated)
        );

        assertEquals(1, res.getScannedCount());
        assertEquals(0, res.getChangedCount());
        assertEquals(1, res.getSkippedCount());
        assertTrue(res.isIdempotentNoOp());
        assertTrue(res.getAffectedQuotaIds().isEmpty());
        assertTrue(res.getAuditTxns().isEmpty());
    }

    @Test
    @DisplayName("集团维度汇率回落: 回到限额内且原有 FX_REVAL_BREACH 锁时加入 unlockCandidateQuotaIds")
    void groupDimensionUnlockCandidateWhenRateDrops() {
        FxRate usdRate = new FxRate();
        usdRate.setCurrency("USD");
        usdRate.setRateDate(TODAY);
        usdRate.setFxRate(new BigDecimal("7.000000"));
        when(fxRateMapper.selectByCurrencyAndDate("USD", TODAY)).thenReturn(usdRate);

        FxRevalExposureItem item = new FxRevalExposureItem();
        item.setOccupancyId(21L);
        item.setQuotaId(701L);
        item.setGroupId("GRP-100");
        item.setCurrency("USD");
        item.setOrigAmt(new BigDecimal("1000000.00"));
        item.setOldFxRate(new BigDecimal("7.300000"));
        item.setCcfRate(new BigDecimal("1.000000"));
        item.setQuotaLimitAmt(new BigDecimal("7200000.00"));
        item.setCurrentQuotaExposureOccupied(new BigDecimal("7300000.00"));
        item.setHasActiveFxRevalLock(true);

        FxRevalResult res = fxRevalService.orchestrateManualReval(
                FxRevalDimension.GROUP, "GRP-100", TODAY, List.of(item)
        );

        assertEquals(1, res.getChangedCount());
        assertEquals(new BigDecimal("-300000.00"), res.getQuotaDeltaExposureMap().get(701L));
        assertTrue(res.getBreachQuotaIds().isEmpty());
        assertEquals(List.of(701L), res.getUnlockCandidateQuotaIds());
    }
}
