package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.PreflightCandidateDTO;
import com.bank.creditquota.dto.PreflightCheckRequestDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 批 2：定位与候选用同一个匹配集：
 * 1. 保持 decision = BLOCK 与 errorCode = UQMS-B002；
 * 2. message 与 rules[].message 不泄漏任何其他 quotaId；
 * 3. B002 不允许其他产品成为可选目标，未选产品或多条同品种时才展示匹配候选；
 * 4. 产品中文别名（如「流动资金贷款」/「流贷」）安全标准化映射为 WORKING_CAPITAL。
 */
class PreflightB002CandidatesTest {

    private CreditQuotaMapper creditQuotaMapper;
    private PreflightCheckService preflightService;

    @BeforeEach
    void setUp() {
        creditQuotaMapper = mock(CreditQuotaMapper.class);
        CustomerInfoMapper customerInfoMapper = mock(CustomerInfoMapper.class);
        QuotaUsageDetailMapper usageDetailMapper = mock(QuotaUsageDetailMapper.class);
        QuotaResolver resolver = new QuotaResolver(creditQuotaMapper, customerInfoMapper, false);

        preflightService = new PreflightCheckService();
        ReflectionTestUtils.setField(preflightService, "creditQuotaMapper", creditQuotaMapper);
        ReflectionTestUtils.setField(preflightService, "customerInfoMapper", customerInfoMapper);
        ReflectionTestUtils.setField(preflightService, "quotaUsageDetailMapper", usageDetailMapper);
        ReflectionTestUtils.setField(preflightService, "quotaResolver", resolver);
    }

    private CreditQuota quota(Long id, String cid, String level, String type,
                              String limit, String used, String frozen, String status, String revolving) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(id);
        q.setCustomerId(cid);
        q.setQuotaLevel(level);
        q.setQuotaType(type);
        q.setQuotaSubtype(type);
        q.setCurrency("CNY");
        q.setDataRealm("STORY");
        q.setTotalQuota(new BigDecimal(limit));
        q.setExposureLimitAmt(new BigDecimal(limit));
        q.setUsedQuota(new BigDecimal(used));
        q.setNominalOccupied(new BigDecimal(used));
        q.setMitigantDeducted(BigDecimal.ZERO);
        q.setExposureOccupied(new BigDecimal(used));
        q.setFrozenQuota(new BigDecimal(frozen));
        q.setQuotaStatus(status);
        q.setRevolvingType(revolving);
        q.setExpireDate(LocalDate.now().plusDays(90).atStartOfDay());
        return q;
    }

    @Test
    void cust0001WorkingCapital_blocksWithB002_noUnrelatedCandidates() {
        CreditQuota creditLine = quota(101L, "CUST0001", "CUSTOMER", "CREDIT_LINE",
                "100000000.00", "20000000.00", "0.00", "ACTIVE", "REVOLVING");
        CreditQuota fixedAsset = quota(102L, "CUST0001", "PRODUCT", "FIXED_ASSET_LOAN",
                "50000000.00", "10000000.00", "2000000.00", "ACTIVE", "NON_REVOLVING");
        when(creditQuotaMapper.selectByCustomerId("CUST0001")).thenReturn(List.of(creditLine, fixedAsset));

        PreflightCheckRequestDTO req = new PreflightCheckRequestDTO();
        req.setCustomerId("CUST0001");
        req.setProductType("WORKING_CAPITAL");
        req.setActionType("OCCUPY");
        req.setAmount(new BigDecimal("1000000.00"));
        req.setRealm("STORY");

        PreflightCheckResponseDTO resp = preflightService.check(req);

        assertEquals(PreflightCheckService.STATUS_BLOCK, resp.getDecision());
        assertNull(resp.getQuotaId());
        assertTrue(resp.getRules().stream().anyMatch(r -> UqmsErrorCode.B002.getCode().equals(r.getErrorCode())));
        // 严格不泄漏其他 quotaId 到 rules[].message 或 summary
        assertTrue(resp.getRules().stream().noneMatch(r ->
                r.getMessage() != null && (r.getMessage().contains("101") || r.getMessage().contains("102"))));
        assertFalse(resp.getSummary() != null && (resp.getSummary().contains("101") || resp.getSummary().contains("102")));

        assertTrue(resp.getCandidates().isEmpty());

        req.setProductType(null);
        resp = preflightService.check(req);
        assertEquals("WARN", resp.getDecision());
        assertTrue(resp.getSummary().contains("尚未校验"));
        assertEquals(2, resp.getCandidates().size());
        PreflightCandidateDTO c1 = resp.getCandidates().get(0);
        assertEquals(101L, c1.getQuotaId());
        assertEquals("CREDIT_LINE", c1.getProductType());
        assertEquals(0, c1.getAvailable().compareTo(new BigDecimal("80000000.00")));
        assertEquals("REVOLVING", c1.getRevolvingType());

        PreflightCandidateDTO c2 = resp.getCandidates().get(1);
        assertEquals(102L, c2.getQuotaId());
        assertEquals("FIXED_ASSET_LOAN", c2.getProductType());
        assertEquals(0, c2.getAvailable().compareTo(new BigDecimal("38000000.00")));
        assertEquals("NON_REVOLVING", c2.getRevolvingType());
    }

    @Test
    void chineseProductAlias_normalizesToCanonicalCode_beforeMatching() {
        assertEquals("WORKING_CAPITAL", PreflightCheckService.normalizeProductType("流动资金贷款"));
        assertEquals("WORKING_CAPITAL", PreflightCheckService.normalizeProductType(" 流贷 "));
        assertEquals("TRADE_FINANCE", PreflightCheckService.normalizeProductType("贸易融资"));
        assertEquals("FIXED_ASSET_LOAN", PreflightCheckService.normalizeProductType("固定资产贷款"));
        assertEquals("BANK_ACCEPTANCE", PreflightCheckService.normalizeProductType("银票"));

        // 用中文别名「流贷」发起 CUST0001 预检，仍标准化为 WORKING_CAPITAL 并命中 B002，不返回综合授信
        CreditQuota creditLine = quota(101L, "CUST0001", "CUSTOMER", "CREDIT_LINE",
                "100000000.00", "20000000.00", "0.00", "ACTIVE", "REVOLVING");
        when(creditQuotaMapper.selectByCustomerId("CUST0001")).thenReturn(List.of(creditLine));

        PreflightCheckRequestDTO req = new PreflightCheckRequestDTO();
        req.setCustomerId("CUST0001");
        req.setProductType("流贷");
        req.setActionType("OCCUPY");
        req.setAmount(new BigDecimal("1000000.00"));
        req.setRealm("STORY");

        PreflightCheckResponseDTO resp = preflightService.check(req);
        assertEquals("WORKING_CAPITAL", resp.getProductType());
        assertEquals(PreflightCheckService.STATUS_BLOCK, resp.getDecision());
        assertTrue(resp.getRules().stream().anyMatch(r -> UqmsErrorCode.B002.getCode().equals(r.getErrorCode())));
        assertTrue(resp.getCandidates().isEmpty());
        when(creditQuotaMapper.selectById(101L)).thenReturn(creditLine);
        req.setQuotaId(101L);
        assertEquals("UQMS-B002", preflightService.check(req).getErrorCode());
    }

    @Test
    void candidatesSort_realActivePositiveBeforeDemoAndZeroAndByQuotaId() {
        CreditQuota demoFirst = quota(212L, "CUST0001", "GROUP", "DEMO_GRP_A",
                "100000000.00", "10000000.00", "0.00", "ACTIVE", "REVOLVING");
        CreditQuota zeroAvail = quota(2L, "CUST0001", "PRODUCT", "TRADE_FINANCE",
                "20000000.00", "20000000.00", "0.00", "ACTIVE", "REVOLVING");
        CreditQuota frozenReal = quota(3L, "CUST0001", "PRODUCT", "GUARANTEE_QUOTA",
                "20000000.00", "0.00", "0.00", "FROZEN", "REVOLVING");
        CreditQuota realFixed = quota(5L, "CUST0001", "PRODUCT", "FIXED_ASSET_LOAN",
                "50000000.00", "10000000.00", "0.00", "ACTIVE", "NON_REVOLVING");
        CreditQuota realCreditLine = quota(1L, "CUST0001", "CUSTOMER", "CREDIT_LINE",
                "100000000.00", "20000000.00", "0.00", "ACTIVE", "REVOLVING");
        CreditQuota demoSecond = quota(200L, "CUST0001", "GROUP", "DEMO_GRP_B",
                "100000000.00", "10000000.00", "0.00", "ACTIVE", "REVOLVING");
        when(creditQuotaMapper.selectByCustomerId("CUST0001"))
                .thenReturn(List.of(demoFirst, zeroAvail, frozenReal, realFixed, realCreditLine, demoSecond));

        PreflightCheckRequestDTO req = new PreflightCheckRequestDTO();
        req.setCustomerId("CUST0001");
        req.setProductType("WORKING_CAPITAL");
        req.setActionType("OCCUPY");
        req.setAmount(new BigDecimal("1000000.00"));
        req.setRealm("STORY");

        PreflightCheckResponseDTO resp = preflightService.check(req);

        assertEquals(PreflightCheckService.STATUS_BLOCK, resp.getDecision());
        assertNull(resp.getQuotaId());
        assertTrue(resp.getRules().stream().anyMatch(r -> UqmsErrorCode.B002.getCode().equals(r.getErrorCode())));
        assertTrue(resp.getRules().stream().noneMatch(r ->
                r.getMessage() != null && (r.getMessage().contains("212") || r.getMessage().contains("200"))));
        assertFalse(resp.getSummary() != null && (resp.getSummary().contains("212") || resp.getSummary().contains("200")));

        assertTrue(resp.getCandidates().isEmpty());
        req.setProductType(null);
        resp = preflightService.check(req);
        assertEquals("WARN", resp.getDecision());
        assertEquals(List.of(1L, 5L, 2L), resp.getCandidates().stream().map(PreflightCandidateDTO::getQuotaId).toList());

        // 独立校验展示排序，含不可用于新增占用的行。
        resp.setCandidates(PreflightLayerEvaluator.buildCandidates(
                List.of(demoFirst, zeroAvail, frozenReal, realFixed, realCreditLine, demoSecond), null, LocalDate.now()));
        List<Long> orderedIds = resp.getCandidates().stream().map(PreflightCandidateDTO::getQuotaId).toList();
        assertEquals(List.of(1L, 5L, 2L, 3L, 200L, 212L), orderedIds);
        assertEquals("CREDIT_LINE", resp.getCandidates().get(0).getProductType());
    }

    @Test
    void workingCapitalOnlyOffersMatchingProductsAndRecheckUsesSameBalance() {
        CreditQuota q = quota(3L, "C1", "PRODUCT", "LOAN", "30000000", "8000000", "1000000", "ACTIVE", null);
        q.setProductCode("WORKING_CAPITAL");
        q.setApprovalId(88L);
        CreditQuota alias = quota(4L, "C1", "PRODUCT", "流贷", "1000", "10", "0", "ACTIVE", null);
        CreditQuota usd = quota(5L, "C1", "PRODUCT", "流贷", "1000", "10", "0", "ACTIVE", null);
        usd.setCurrency("USD");
        CreditQuota sim = quota(6L, "C1", "PRODUCT", "流贷", "1000", "10", "0", "ACTIVE", null);
        sim.setDataRealm("SIM");
        CreditQuota expired = quota(7L, "C1", "PRODUCT", "流贷", "1000", "10", "0", "ACTIVE", null);
        expired.setExpireDate(LocalDate.now().minusDays(1).atStartOfDay());
        CreditQuota parent = quota(8L, "C1", "CUSTOMER", "流贷", "60000000", "0", "0", "ACTIVE", null);
        q.setParentQuotaId(8L);
        when(creditQuotaMapper.selectById(8L)).thenReturn(parent);
        when(creditQuotaMapper.selectById(3L)).thenReturn(q);
        when(creditQuotaMapper.selectByCustomerId("C1")).thenReturn(List.of(q, alias, usd, sim, expired, parent));
        PreflightCheckRequestDTO req = new PreflightCheckRequestDTO();
        req.setCustomerId("C1");
        req.setActionType("OCCUPY");
        req.setAmount(new BigDecimal("5000000"));
        req.setProductType(" 流动资金 ");
        req.setOrigCurrency("CNY");
        var pending = preflightService.check(req);
        assertEquals("WARN", pending.getDecision());
        assertEquals(List.of(3L, 4L), pending.getCandidates().stream().map(PreflightCandidateDTO::getQuotaId).toList());
        assertTrue(pending.getCandidates().stream().allMatch(c -> "WORKING_CAPITAL".equals(c.getProductType())));
        req.setQuotaId(3L);
        var result = preflightService.check(req);
        assertEquals("PASS", result.getDecision());
        assertEquals("WORKING_CAPITAL", result.getProductType());
        assertEquals(pending.getCandidates().get(0).getAvailable(), result.getAvailableExposure());
        assertEquals(new BigDecimal("21000000.00"), result.getAvailableExposure());
        assertEquals(new BigDecimal("16000000.00"), result.getLayerResults().get(0).getProjectedRemaining());
        assertEquals("MODEL_GAP", result.getLayerResults().get(1).getStatus());
        assertNull(result.getLayerResults().get(1).getAvailable());
        assertEquals(8L, result.getLayerResults().get(2).getQuotaId());
        assertTrue(result.getSummary().contains("批复层未校验"));
        req.setQuotaId(null);
        when(creditQuotaMapper.selectByCustomerId("C1")).thenReturn(List.of(expired, parent));
        var outOfDate = preflightService.check(req);
        assertEquals("BLOCK", outOfDate.getVerdict());
        assertEquals("UQMS-B006", outOfDate.getErrorCode());
        assertTrue(outOfDate.getCandidates().isEmpty());
        req.setRealm("SIM");
        var blocked = preflightService.check(req);
        assertEquals("BLOCK", blocked.getDecision());
        assertTrue(blocked.getCandidates().isEmpty());
    }

    @Test
    void workingCapitalGapIsProductBlockAndSharedChildChecksBothBalances() {
        var line = quota(1L, "CUST0001", "CUSTOMER", "CREDIT_LINE", "80000000", "46463246", "2000000", "ACTIVE", "REVOLVING");
        var fixed = quota(7L, "CUST0001", "PRODUCT", "FIXED_ASSET_LOAN", "40000000", "40000000", "0", "FROZEN", "NON_REVOLVING");
        when(creditQuotaMapper.selectById(1L)).thenReturn(line);
        when(creditQuotaMapper.selectByCustomerId("CUST0001")).thenReturn(List.of(line, fixed));
        var req = new PreflightCheckRequestDTO();
        req.setCustomerId("CUST0001");
        req.setActionType("OCCUPY");
        req.setProductType("流贷");
        req.setAmount(new BigDecimal("700000"));
        req.setOrigCurrency("CNY");
        var gap = preflightService.check(req);
        assertEquals("BLOCK", gap.getDecision());
        assertEquals("UQMS-B002", gap.getErrorCode());
        assertEquals("PRODUCT", gap.getBlockedLayer());
        assertEquals("BLOCK", gap.getLayerResults().get(0).getStatus());
        assertNull(gap.getLayerResults().get(0).getAvailable());
        assertEquals("品种分项层（流动资金贷款）：当前客户与币种下没有匹配的产品额度。", gap.getSummary());
        assertTrue(gap.getCandidates().isEmpty());
        req.setQuotaId(1L);
        assertTrue(preflightService.check(req).getSummary().contains("指定额度与申请产品不匹配"));
        req.setQuotaId(null);
        var wc = quota(9L, "CUST0001", "PRODUCT", "WORKING_CAPITAL", "2000000", "0", "0", "ACTIVE", "REVOLVING");
        wc.setParentQuotaId(1L);
        when(creditQuotaMapper.selectByCustomerId("CUST0001")).thenReturn(List.of(line, fixed, wc));
        var pass = preflightService.check(req);
        assertEquals("PASS", pass.getDecision());
        assertEquals(9L, pass.getQuotaId());
        assertEquals(new BigDecimal("700000.00"), pass.getCnyExposureAmount());
        assertEquals(new BigDecimal("1300000.00"), pass.getLayerResults().get(0).getProjectedRemaining());
        assertEquals(new BigDecimal("30836754.00"), pass.getLayerResults().get(2).getProjectedRemaining());
        assertEquals("MODEL_GAP", pass.getLayerResults().get(1).getStatus());
    }

    @Test
    void frozenProductCannotFallThroughToActiveCustomerQuota() {
        var product = quota(9L, "C1", "PRODUCT", "流贷", "100", "0", "0", "FROZEN", null);
        var parent = quota(1L, "C1", "CUSTOMER", "WORKING_CAPITAL", "1000", "0", "0", "ACTIVE", null);
        when(creditQuotaMapper.selectByCustomerId("C1")).thenReturn(List.of(product, parent));
        var req = new PreflightCheckRequestDTO();
        req.setCustomerId("C1");
        req.setProductType("WORKING_CAPITAL");
        req.setActionType("OCCUPY");
        req.setAmount(BigDecimal.ONE);
        var result = preflightService.check(req);
        assertEquals("BLOCK", result.getDecision());
        assertEquals("PRODUCT", result.getBlockedLayer());
        assertEquals("UQMS-B007", result.getErrorCode());
        assertTrue(result.getSummary().contains("已冻结"));
        assertNull(result.getQuotaId());
    }
}
