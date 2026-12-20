package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.config.LockCureEscalationJob;
import com.bank.creditquota.controller.FxRevalController;
import com.bank.creditquota.dto.fx.FxRevalExposureItem;
import com.bank.creditquota.dto.fx.FxRevalResult;
import com.bank.creditquota.entity.CreditLedgerTxn;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditOccupancy;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.FxRate;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.enums.FxRevalDimension;
import com.bank.creditquota.enums.LedgerTxnType;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.mapper.CreditLedgerTxnMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditOccupancyMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.FxRateMapper;
import com.bank.creditquota.mapper.GroupRelationshipMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 阶段 B2 · B2-3 验收单测：
 * - PAD_CONVERSION 零双计差额公式与超子限额必入账挂锁
 * - INTEREST_CAPITALIZATION 无条件入账与超限挂锁
 * - JUDICIAL 司法扣划与严禁补同额自动解锁（无冻结令 + Maker-Checker 双人复核）
 * - FxReval 三档容差（<=2% && <=50万 WARN、2%-5% T+5 cure_deadline、>5% 硬锁）、limit_amt 判空/0、STORY 过滤、祖先集团敞口重算
 * - LockCureEscalationJob 每日扫描超期 cure_deadline 锁并升级硬锁产出告警
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StageB23PassiveFxCureTest {

    @Mock private CreditQuotaMapper creditQuotaMapper;
    @Mock private CreditLedgerTxnMapper creditLedgerTxnMapper;
    @Mock private CreditNodeLockMapper creditNodeLockMapper;
    @Mock private LockBucketService lockBucketService;
    @Mock private FxRateMapper fxRateMapper;
    @Mock private CreditOccupancyMapper creditOccupancyMapper;
    @Mock private GroupRelationshipMapper groupRelationshipMapper;
    @Mock private RiskWarningMapper riskWarningMapper;

    private PassiveBookingService passiveBookingService;
    private FxRevalService fxRevalService;
    private List<CreditLedgerTxn> txns;

    @BeforeEach
    void setUp() {
        txns = new ArrayList<>();
        passiveBookingService = new PassiveBookingService(creditQuotaMapper, lockBucketService, creditLedgerTxnMapper, null);
        fxRevalService = new FxRevalService(fxRateMapper);
        when(creditQuotaMapper.updateByIdWithVersion(any(CreditQuota.class))).thenReturn(1);
        when(creditLedgerTxnMapper.insert(any(CreditLedgerTxn.class))).thenAnswer(inv -> {
            txns.add(inv.getArgument(0));
            return 1;
        });
    }

    private CreditQuota quota(Long id, Long parentId, String realm, BigDecimal limit, BigDecimal confirmedNom, BigDecimal confirmedExp) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(id);
        q.setParentQuotaId(parentId);
        q.setCustomerId("CUST-" + id);
        q.setDataRealm(realm);
        q.setQuotaStatus("ACTIVE");
        q.setCurrency("CNY");
        q.setTotalQuota(limit);
        q.setExposureLimitAmt(limit);
        q.setUsedQuota(confirmedNom);
        q.setFrozenQuota(BigDecimal.ZERO);
        q.setPreOccupiedNominal(BigDecimal.ZERO);
        q.setConfirmedNominal(confirmedNom);
        q.setNominalOccupied(confirmedNom);
        q.setPreOccupiedExposure(BigDecimal.ZERO);
        q.setConfirmedExposure(confirmedExp);
        q.setExposureOccupied(confirmedExp);
        q.setCumulativeDrawnNominal(confirmedNom);
        q.setCumulativeDrawnExposure(confirmedExp);
        q.setMitigantDeducted(BigDecimal.ZERO);
        q.setNominalOverLimitAmt(BigDecimal.ZERO);
        q.setOverLimitAmt(BigDecimal.ZERO);
        q.setAvailableQuota(limit.subtract(confirmedNom).max(BigDecimal.ZERO));
        q.setAvailableExposure(limit.subtract(confirmedExp).max(BigDecimal.ZERO));
        q.setVersion(0);
        return q;
    }

    @Test
    void padConversion_zeroDoubleCountingAndOverLimitMustBookAndLock() {
        // 1) 100% CCF 同保证金：原表外敞口=800，表内新本金=1000，保留保证金=200 -> Δexposure = 0（零双计）
        CreditQuota q1 = quota(1L, null, "STORY", new BigDecimal("1000"), new BigDecimal("800"), new BigDecimal("800"));
        when(creditQuotaMapper.selectById(1L)).thenReturn(q1);

        PassiveBookingService.PassiveBookingResult r1 = passiveBookingService.bookPadConversion(
                1L, "PAD-REF-1", new BigDecimal("1000"), new BigDecimal("200"), new BigDecimal("800"), "OPS", "等额转表内");
        assertEquals(0, r1.deltaExposure().compareTo(BigDecimal.ZERO));
        assertEquals(0, q1.getConfirmedExposure().compareTo(new BigDecimal("800")));
        assertFalse(r1.overLimit());
        verify(lockBucketService, never()).lock(eq(1L), any(), any(), any(), any(), any());
        assertEquals(LedgerTxnType.PAD_CONVERSION.name(), txns.get(0).getTxnType());

        // 2) 超子限额必入账：原表外敞口=800，表内新本金=1200，保证金=100 -> Δexposure = +300 -> 1100 > 1000
        CreditQuota q2 = quota(2L, null, "STORY", new BigDecimal("1000"), new BigDecimal("800"), new BigDecimal("800"));
        when(creditQuotaMapper.selectById(2L)).thenReturn(q2);

        PassiveBookingService.PassiveBookingResult r2 = passiveBookingService.bookPadConversion(
                2L, "PAD-REF-2", new BigDecimal("1200"), new BigDecimal("100"), new BigDecimal("800"), "OPS", "超额垫款");
        assertEquals(0, r2.deltaExposure().compareTo(new BigDecimal("300")));
        assertTrue(r2.overLimit());
        assertEquals(0, q2.getOverLimitAmt().compareTo(new BigDecimal("100")));
        verify(lockBucketService).lock(eq(2L), eq(LockSource.MANUAL_RISK), eq("PAD-REF-2"), eq("NEW_OCCUPY"), anyString(), eq("OPS"));
    }

    @Test
    void interestCapitalization_booksUnconditionallyAndLocksWhenOverLimit() {
        CreditQuota q = quota(10L, null, "STORY", new BigDecimal("500"), new BigDecimal("480"), new BigDecimal("480"));
        when(creditQuotaMapper.selectById(10L)).thenReturn(q);

        PassiveBookingService.PassiveBookingResult r = passiveBookingService.bookInterestCapitalization(
                10L, "INT-CAP-1", new BigDecimal("50"), "CORE", "季度利息资本化");
        assertTrue(r.overLimit());
        assertEquals(0, q.getConfirmedExposure().compareTo(new BigDecimal("530")));
        assertEquals(0, q.getOverLimitAmt().compareTo(new BigDecimal("30")));
        assertEquals(LedgerTxnType.INTEREST_CAPITALIZATION.name(), txns.get(0).getTxnType());
        verify(lockBucketService).lock(eq(10L), eq(LockSource.MANUAL_RISK), eq("INT-CAP-1"), eq("NEW_OCCUPY"), anyString(), eq("CORE"));
    }

    @Test
    void judicial_passiveBookingAndStrictUnlockForbidsAutoUnlock() {
        CreditQuota q = quota(20L, null, "STORY", new BigDecimal("1000"), new BigDecimal("950"), new BigDecimal("950"));
        when(creditQuotaMapper.selectById(20L)).thenReturn(q);

        PassiveBookingService.PassiveBookingResult r = passiveBookingService.bookJudicialDeduction(
                20L, "JUD-1", new BigDecimal("100"), "COURT_SYS", "司法扣划");
        assertTrue(r.overLimit());
        assertEquals(LockSource.JUDICIAL, r.appliedLockSource());
        verify(lockBucketService).lock(eq(20L), eq(LockSource.JUDICIAL), eq("JUD-1"), eq("ALL_OUTFLOW"), anyString(), eq("COURT_SYS"));

        // 1) 超限状态下禁止解锁
        assertThrows(BusinessException.class, () ->
                passiveBookingService.unlockJudicialStrict(20L, "JUD-1", true, "maker1", "checker1", true, "attempt"));

        // 2) 补回差额至限额内，但冻结令仍在效 -> 严禁自动解锁
        q.setConfirmedNominal(new BigDecimal("900"));
        q.setConfirmedExposure(new BigDecimal("900"));
        LedgerSupport.refreshDerivedFields(q);
        assertThrows(BusinessException.class, () ->
                passiveBookingService.unlockJudicialStrict(20L, "JUD-1", false, "maker1", "checker1", true, "no clearance"));

        // 3) 同人自批（非 Maker-Checker）或未审批通过 -> 禁止解锁
        assertThrows(BusinessException.class, () ->
                passiveBookingService.unlockJudicialStrict(20L, "JUD-1", true, "userA", "userA", true, "self approve"));
        assertThrows(BusinessException.class, () ->
                passiveBookingService.unlockJudicialStrict(20L, "JUD-1", true, "maker1", "checker1", false, "not approved"));

        // 4) 三条件齐全 -> 允许解锁
        when(lockBucketService.unlock(eq(20L), eq(LockSource.JUDICIAL), eq("JUD-1"), eq("checker1"), anyString()))
                .thenReturn(true);
        assertTrue(passiveBookingService.unlockJudicialStrict(20L, "JUD-1", true, "maker1", "checker1", true, "双人复核通过"));
    }

    @Test
    void fxReval_threeTierToleranceAndNullZeroLimitGuard() {
        FxRate usd = new FxRate();
        usd.setCurrency("USD");
        usd.setFxRate(new BigDecimal("7.200000"));
        when(fxRateMapper.selectByCurrencyAndDate(eq("USD"), any())).thenReturn(usd);

        LocalDate friday = LocalDate.of(2026, 12, 18); // Friday -> T+5 business days = next Friday 2026-12-25
        LocalDate expectedCure = FxRevalService.addBusinessDays(friday, 5);
        assertEquals(DayOfWeek.FRIDAY, expectedCure.getDayOfWeek());
        assertEquals(LocalDate.of(2026, 12, 25), expectedCure);

        // Tier 1 (WARN_ONLY): limit=10,000,000, delta=+100,000 -> over=100,000 (1% <= 2% 且 <= 50万)
        FxRevalExposureItem t1 = fxItem(1L, "CUST-1", new BigDecimal("10000000"), new BigDecimal("10000000"), new BigDecimal("500000"), new BigDecimal("7.00"));
        // Tier 2 (CURE_REQUIRED): limit=10,000,000, delta=+300,000 -> over=300,000 (3% in (2%,5%])
        FxRevalExposureItem t2 = fxItem(2L, "CUST-1", new BigDecimal("10000000"), new BigDecimal("10000000"), new BigDecimal("1500000"), new BigDecimal("7.00"));
        // Tier 3 (HARD_LOCK): limit=10,000,000, delta=+600,000 -> over=600,000 (6% > 5%)
        FxRevalExposureItem t3 = fxItem(3L, "CUST-1", new BigDecimal("10000000"), new BigDecimal("10000000"), new BigDecimal("3000000"), new BigDecimal("7.00"));
        // Null/Zero limit_amt guard -> HARD_LOCK
        FxRevalExposureItem t0 = fxItem(4L, "CUST-1", BigDecimal.ZERO, new BigDecimal("100000"), new BigDecimal("100000"), new BigDecimal("7.00"));

        FxRevalResult res = fxRevalService.orchestrateManualReval(FxRevalDimension.CUSTOMER, "CUST-1", friday, List.of(t1, t2, t3, t0));
        assertEquals(List.of(1L), res.getWarnQuotaIds());
        assertEquals(List.of(2L), res.getCureQuotaIds());
        assertEquals(List.of(3L, 4L), res.getHardLockQuotaIds());
        assertEquals(expectedCure, res.getQuotaCureDeadlineMap().get(2L));
        assertEquals(FxRevalService.TIER_WARN_ONLY, res.getQuotaTierMap().get(1L));
        assertEquals(FxRevalService.TIER_CURE_REQUIRED, res.getQuotaTierMap().get(2L));
        assertEquals(FxRevalService.TIER_HARD_LOCK, res.getQuotaTierMap().get(3L));
    }

    @Test
    void fxRevalController_filtersStoryOnlyAndRecalculatesAncestorGroupExposure() {
        FxRate usd = new FxRate();
        usd.setCurrency("USD");
        usd.setFxRate(new BigDecimal("7.200000"));
        when(fxRateMapper.selectByCurrencyAndDate(eq("USD"), any())).thenReturn(usd);

        CreditQuota parent = quota(100L, null, "STORY", new BigDecimal("50000000"), new BigDecimal("10000000"), new BigDecimal("10000000"));
        CreditQuota storyChild = quota(101L, 100L, "STORY", new BigDecimal("10000000"), new BigDecimal("10000000"), new BigDecimal("10000000"));
        storyChild.setCustomerId("CUST-G1");
        CreditQuota simChild = quota(102L, 100L, "SIM", new BigDecimal("10000000"), new BigDecimal("10000000"), new BigDecimal("10000000"));
        simChild.setCustomerId("CUST-G1");

        when(creditQuotaMapper.selectByCustomerId("CUST-G1")).thenReturn(List.of(storyChild, simChild));
        when(creditQuotaMapper.selectById(100L)).thenReturn(parent);
        when(creditQuotaMapper.selectById(101L)).thenReturn(storyChild);
        when(creditQuotaMapper.selectById(102L)).thenReturn(simChild);

        CreditOccupancy occStory = new CreditOccupancy();
        occStory.setQuotaId(101L);
        occStory.setOrigCurrency("USD");
        occStory.setOrigAmt(new BigDecimal("1500000"));
        occStory.setFxRate(new BigDecimal("7.000000"));
        occStory.setCcfRate(BigDecimal.ONE);
        when(creditOccupancyMapper.selectByQuotaIdAndStatus(101L, "CONFIRMED")).thenReturn(List.of(occStory));

        FxRevalController controller = new FxRevalController(
                fxRevalService, lockBucketService, creditQuotaMapper,
                creditOccupancyMapper, creditLedgerTxnMapper, groupRelationshipMapper, riskWarningMapper);

        var resp = controller.recalculateFx(Map.of(
                "dimension", "CUSTOMER",
                "targetId", "CUST-G1",
                "rateDate", "2026-12-18"
        ));
        assertEquals(200, resp.getStatusCode().value());
        FxRevalResult body = resp.getBody().getData();
        // SIM 额度必须被过滤掉，未出现在 affectedQuotaIds
        assertEquals(List.of(101L), body.getAffectedQuotaIds());
        // 第二档(3%): 1,500,000 * (7.2 - 7.0) = +300,000 -> 写入 T+5 cure_deadline
        verify(lockBucketService).lock(eq(101L), eq(LockSource.FX_REVAL_BREACH), anyString(),
                eq("NEW_OCCUPY"), anyString(), anyString(), eq(LocalDate.of(2026, 12, 25)));
        // 祖先集团敞口同步增加 300,000
        assertEquals(0, parent.getConfirmedExposure().compareTo(new BigDecimal("10300000.00")));
        verify(creditQuotaMapper).updateByIdWithVersion(parent);
    }

    @Test
    void lockCureEscalationJob_escalatesExpiredLocksAndCreatesWarnings() {
        CreditNodeLock overdue = new CreditNodeLock();
        overdue.setLockId(501L);
        overdue.setQuotaId(101L);
        overdue.setLockSource("FX_REVAL_BREACH");
        overdue.setLockScope("NEW_OCCUPY");
        overdue.setLockStatus("ACTIVE");
        overdue.setCureDeadline(LocalDate.of(2026, 12, 19));

        CreditNodeLock alreadyHard = new CreditNodeLock();
        alreadyHard.setLockId(502L);
        alreadyHard.setQuotaId(102L);
        alreadyHard.setLockScope("ALL_OUTFLOW");
        alreadyHard.setLockStatus("ACTIVE");
        alreadyHard.setCureDeadline(LocalDate.of(2026, 12, 18));

        CreditQuota q = quota(101L, null, "STORY", new BigDecimal("1000"), new BigDecimal("500"), new BigDecimal("500"));
        when(creditNodeLockMapper.selectExpiredActiveLocks(LocalDate.of(2026, 12, 20)))
                .thenReturn(List.of(overdue, alreadyHard));
        when(creditQuotaMapper.selectById(101L)).thenReturn(q);

        LockCureEscalationJob job = new LockCureEscalationJob(
                creditNodeLockMapper, creditQuotaMapper, riskWarningMapper, null);
        int escalated = job.escalateExpiredLocks(LocalDate.of(2026, 12, 20));
        assertEquals(1, escalated);
        verify(creditNodeLockMapper).escalateLockScope(eq(501L), eq("ALL_OUTFLOW"), contains("2026-12-19"));
        verify(creditNodeLockMapper, never()).escalateLockScope(eq(502L), anyString(), anyString());

        ArgumentCaptor<RiskWarning> warnCaptor = ArgumentCaptor.forClass(RiskWarning.class);
        verify(riskWarningMapper).insert(warnCaptor.capture());
        assertEquals("LOCK_CURE_EXPIRED", warnCaptor.getValue().getWarningType());
        assertEquals("HIGH", warnCaptor.getValue().getRiskLevel());
    }

    private FxRevalExposureItem fxItem(Long quotaId, String customerId, BigDecimal limit, BigDecimal occupied, BigDecimal origUsd, BigDecimal oldRate) {
        FxRevalExposureItem item = new FxRevalExposureItem();
        item.setQuotaId(quotaId);
        item.setCustomerId(customerId);
        item.setCurrency("USD");
        item.setOrigAmt(origUsd);
        item.setOldFxRate(oldRate);
        item.setCcfRate(BigDecimal.ONE);
        item.setQuotaLimitAmt(limit);
        item.setCurrentQuotaExposureOccupied(occupied);
        return item;
    }
}
