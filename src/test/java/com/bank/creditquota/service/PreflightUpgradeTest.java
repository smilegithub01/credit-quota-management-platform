package com.bank.creditquota.service;

import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.dto.PreflightCheckRequestDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import com.bank.creditquota.dto.RescuePlanOption;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.PrecheckSnapshot;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.PrecheckSnapshotMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PreflightUpgradeTest {

    @Mock
    private CreditQuotaMapper creditQuotaMapper;

    @Mock
    private CustomerInfoMapper customerInfoMapper;

    @Mock
    private QuotaUsageDetailMapper quotaUsageDetailMapper;

    @Mock
    private ProductQuotaConfigService productQuotaConfigService;

    @Mock
    private CreditNodeLockMapper creditNodeLockMapper;

    @Mock
    private PrecheckSnapshotMapper precheckSnapshotMapper;

    @Spy
    private RescuePlanSolver rescuePlanSolver = new RescuePlanSolver();

    @InjectMocks
    private PreflightCheckService preflightCheckService;

    private CreditQuota quota;

    @BeforeEach
    void setUp() {
        quota = new CreditQuota();
        quota.setQuotaId(100L);
        quota.setCustomerId("CUST-TC");
        quota.setQuotaLevel("PRODUCT");
        quota.setQuotaType("BANK_ACCEPTANCE");
        quota.setQuotaStatus("ACTIVE");
        quota.setTotalQuota(new BigDecimal("60000000.00"));
        quota.setUsedQuota(new BigDecimal("25000000.00"));
        quota.setNominalOccupied(new BigDecimal("25000000.00"));
        quota.setMitigantDeducted(BigDecimal.ZERO);
        quota.setFrozenQuota(BigDecimal.ZERO);
        quota.setAvailableQuota(new BigDecimal("35000000.00"));
        quota.setExposureLimitAmt(new BigDecimal("60000000.00"));
        quota.setConfirmedExposure(new BigDecimal("25000000.00"));
        quota.setPreOccupiedExposure(BigDecimal.ZERO);
        quota.setExposureOccupied(new BigDecimal("25000000.00"));
        quota.setAvailableExposure(new BigDecimal("35000000.00"));
        quota.setCcfRate(new BigDecimal("1.000000"));
        quota.setMinMarginRatio(BigDecimal.ZERO);
        quota.setEffectiveDate(LocalDateTime.now().minusMonths(1));
        quota.setExpireDate(LocalDateTime.now().plusMonths(11));
        quota.setSingleBizMaxMaturity(LocalDate.now().plusDays(180));
        quota.setMaxTenorDays(180);
        quota.setQuotaCleanUpDate(LocalDate.now().plusDays(200));

        when(creditQuotaMapper.selectById(100L)).thenReturn(quota);
        when(creditNodeLockMapper.selectActiveByQuotaId(100L)).thenReturn(Collections.emptyList());
        when(quotaUsageDetailMapper.selectByQuotaId(100L)).thenReturn(Collections.emptyList());
        when(precheckSnapshotMapper.insert(any(PrecheckSnapshot.class))).thenReturn(1);
    }

    private PreflightCheckRequestDTO baseReq(String nominal, String margin) {
        PreflightCheckRequestDTO req = new PreflightCheckRequestDTO();
        req.setQuotaId(100L);
        req.setCustomerId("CUST-TC");
        req.setProductType("BANK_ACCEPTANCE");
        req.setActionType("OCCUPY");
        req.setAmount(new BigDecimal(nominal));
        req.setMarginAmount(new BigDecimal(margin));
        req.setValueDate(LocalDate.now());
        req.setBusinessMaturityDate(LocalDate.now().plusDays(90));
        req.setOperator("risk_officer");
        return req;
    }

    @Test
    void tc01_normalPass_persistsSnapshotAndReturnsSnapshotNo() {
        // 名义 3,000万，保证金 1,000万 -> 敞口 2,000万 <= 可用敞口 3,500万
        PreflightCheckResponseDTO resp = preflightCheckService.check(baseReq("30000000.00", "10000000.00"));

        assertEquals("PASS", resp.getDecision());
        assertEquals("PASS", resp.getVerdict());
        assertNull(resp.getErrorCode());
        assertNotNull(resp.getSnapshotNo());
        assertTrue(resp.getSnapshotNo().startsWith("PCK-"));
        assertFalse(resp.isSideEffect());
        assertEquals(0, new BigDecimal("20000000.00").compareTo(resp.getCnyExposureAmount()));
        assertTrue(resp.getRescuePlans().isEmpty());

        ArgumentCaptor<PrecheckSnapshot> captor = ArgumentCaptor.forClass(PrecheckSnapshot.class);
        verify(precheckSnapshotMapper, times(1)).insert(captor.capture());
        assertEquals(resp.getSnapshotNo(), captor.getValue().getSnapshotNo());
        assertEquals("PASS", captor.getValue().getCheckDecision());
        assertEquals("risk_officer", captor.getValue().getCreatedBy());
        // 严格不修改真实额度表
        verify(creditQuotaMapper, never()).updateById(any());
        verify(creditQuotaMapper, never()).updateByIdWithVersion(any());
    }

    @Test
    void tc02a_exposureInsufficient_blocksWithB001AndRescueAddMargin500Wan() {
        // 名义 5,000万，保证金 1,000万 -> 敞口 4,000万 > 可用敞口 3,500万 -> 缺口 500万
        PreflightCheckResponseDTO resp = preflightCheckService.check(baseReq("50000000.00", "10000000.00"));

        assertEquals("BLOCK", resp.getDecision());
        assertEquals("UQMS-B001", resp.getErrorCode());
        assertNotNull(resp.getSnapshotNo());

        RescuePlanOption addMargin = resp.getRescuePlans().stream()
                .filter(p -> "ADD_MARGIN".equals(p.getPlanType()) && "UQMS-B001".equals(p.getErrorCode()))
                .findFirst()
                .orElseThrow();
        assertEquals(0, new BigDecimal("5000000.00").compareTo(addMargin.getRequiredAmount()));
    }

    @Test
    void tc02b_minMarginRatioBreach_blocksWithB023AndRescueAddMargin1000Wan() {
        // 最低保证金比例 30%：5,000万 * 30% = 1,500万，已缴 500万 -> 需补足 1,000万
        quota.setMinMarginRatio(new BigDecimal("0.300000"));
        quota.setAvailableExposure(new BigDecimal("60000000.00"));

        PreflightCheckResponseDTO resp = preflightCheckService.check(baseReq("50000000.00", "5000000.00"));

        assertEquals("BLOCK", resp.getDecision());
        assertEquals("UQMS-B023", resp.getErrorCode());
        assertTrue(resp.getRules().stream().anyMatch(r ->
                "MIN_MARGIN_RATIO".equals(r.getRuleCode()) && "BLOCK".equals(r.getStatus())));

        RescuePlanOption addMargin = resp.getRescuePlans().stream()
                .filter(p -> "ADD_MARGIN".equals(p.getPlanType()) && "UQMS-B023".equals(p.getErrorCode()))
                .findFirst()
                .orElseThrow();
        assertEquals(0, new BigDecimal("10000000.00").compareTo(addMargin.getRequiredAmount()));
    }

    @Test
    void tc03_withExpectedBasisMode_returnsConditionalPass() {
        // 敞口 4,000万 > 实占可用 3,500万；但 WITH_EXPECTED 含预计释放 600万 -> 4,100万 >= 4,000万
        PreflightCheckRequestDTO req = baseReq("50000000.00", "10000000.00");
        req.setExposureBasisMode("WITH_EXPECTED");
        req.setExpectedReleaseAmount(new BigDecimal("6000000.00"));

        PreflightCheckResponseDTO resp = preflightCheckService.check(req);

        assertEquals("CONDITIONAL_PASS", resp.getDecision());
        assertEquals("CONDITIONAL_PASS", resp.getVerdict());
        assertEquals("WITH_EXPECTED", resp.getExposureBasisMode());
        assertEquals(0, new BigDecimal("41000000.00").compareTo(resp.getEffectiveAvailableExposure()));
        assertNull(resp.getErrorCode());
        verify(precheckSnapshotMapper, times(1)).insert(any(PrecheckSnapshot.class));
    }

    @Test
    void tc18_failClosed_onDbTimeoutOrException_forcesBlockWithS003() {
        when(creditQuotaMapper.selectById(100L)).thenThrow(new RuntimeException("Redis/DB connection timed out"));

        PreflightCheckResponseDTO resp = preflightCheckService.check(baseReq("1000000.00", "0.00"));

        assertEquals("BLOCK", resp.getDecision());
        assertEquals("BLOCK", resp.getVerdict());
        assertEquals("UQMS-S003", resp.getErrorCode());
        assertEquals(1, resp.getBlockCount());
        assertFalse(resp.isSideEffect());
        assertNotEquals("PASS", resp.getDecision());
    }

    @Test
    void threeTimelineAndLockBucketChecks_blockAppropriately() {
        CreditNodeLock lock = new CreditNodeLock();
        lock.setLockSource("FX_REVAL_BREACH");
        lock.setLockStatus("ACTIVE");
        when(creditNodeLockMapper.selectActiveByQuotaId(100L)).thenReturn(List.of(lock));

        PreflightCheckRequestDTO req = baseReq("10000000.00", "0.00");
        req.setBusinessMaturityDate(LocalDate.now().plusDays(250)); // 超过 180/200 天

        PreflightCheckResponseDTO resp = preflightCheckService.check(req);

        assertEquals("BLOCK", resp.getDecision());
        assertTrue(resp.getRules().stream().anyMatch(r -> "NODE_LOCK_BUCKET".equals(r.getRuleCode())));
        assertTrue(resp.getRules().stream().anyMatch(r -> "TIMELINE_MAX_MATURITY".equals(r.getRuleCode())));
        assertTrue(resp.getRules().stream().anyMatch(r -> "TIMELINE_MAX_TENOR".equals(r.getRuleCode())));
        assertTrue(resp.getRules().stream().anyMatch(r -> "TIMELINE_CLEAN_UP_DATE".equals(r.getRuleCode())));
    }

    @Test
    void aiFactsBuilder_readsFourElementLedgerAndLatestSnapshotReadOnly() {
        DashboardService dashboardService = mock(DashboardService.class);
        RiskWarningMapper riskWarningMapper = mock(RiskWarningMapper.class);

        CreditQuota q = new CreditQuota();
        q.setQuotaStatus("ACTIVE");
        q.setTotalQuota(new BigDecimal("100000000.00"));
        q.setUsedQuota(new BigDecimal("20000000.00"));
        q.setNominalOccupied(new BigDecimal("30000000.00"));
        q.setMitigantDeducted(new BigDecimal("5000000.00"));
        q.setExposureOccupied(new BigDecimal("25000000.00"));
        q.setAvailableExposure(new BigDecimal("35000000.00"));

        PrecheckSnapshot latest = new PrecheckSnapshot();
        latest.setSnapshotNo("PCK-20261219-ABC12345");
        latest.setCheckDecision("CONDITIONAL_PASS");
        latest.setCnyExposureAmt(new BigDecimal("40000000.00"));

        when(creditQuotaMapper.selectByCustomerId("CUST-TC")).thenReturn(List.of(q));
        when(customerInfoMapper.selectById("CUST-TC")).thenReturn(new CustomerInfo());
        when(riskWarningMapper.selectByCustomerId("CUST-TC")).thenReturn(Collections.emptyList());
        when(precheckSnapshotMapper.selectLatestByCustomerId("CUST-TC")).thenReturn(latest);

        AiFactsBuilder builder = new AiFactsBuilder(
                dashboardService, creditQuotaMapper, riskWarningMapper, customerInfoMapper);
        builder.setPrecheckSnapshotMapper(precheckSnapshotMapper);

        List<AiFactDTO> facts = builder.build("preflight", "CUST-TC", null);
        Map<String, AiFactDTO> byId = facts.stream()
                .collect(Collectors.toMap(AiFactDTO::getId, Function.identity()));

        assertEquals(0, new BigDecimal("30000000.00").compareTo(byId.get("nominal_occupied").getRawValue()));
        assertEquals(0, new BigDecimal("5000000.00").compareTo(byId.get("mitigant_deducted").getRawValue()));
        assertEquals(0, new BigDecimal("25000000.00").compareTo(byId.get("exposure_occupied").getRawValue()));
        // 存储的旧 available_exposure 不应取代同刻账本计算值。
        assertEquals(new BigDecimal("75000000.00"), byId.get("available_exposure").getRawValue());
        assertEquals(byId.get("available_quota").getRawValue(), byId.get("available_exposure").getRawValue());
        assertEquals("CONDITIONAL_PASS", byId.get("latest_precheck_decision").getDisplayValue());
        assertEquals(0, new BigDecimal("40000000.00").compareTo(byId.get("latest_precheck_exposure").getRawValue()));

        verify(precheckSnapshotMapper, never()).insert(any());
        verify(creditQuotaMapper, never()).updateById(any());
    }
}
