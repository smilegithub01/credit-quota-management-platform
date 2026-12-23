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
 * Batch 4 #3: 验证未传 quotaId 命中 UQMS-B002 时：
 * 1. 保持 decision = BLOCK 与 errorCode = UQMS-B002；
 * 2. message 与 rules[].message 不泄漏任何其他 quotaId；
 * 3. candidates 结构化返回该客户名下真实存在的额度列表，供前端点选回填；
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
    void cust0001WorkingCapital_blocksWithB002_noLeakInMessages_returnsCandidates() {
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

        // 结构化返回客户名下真实候选额度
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

        // 用中文别名「流贷」发起 CUST0001 预检，仍标准化为 WORKING_CAPITAL 并命中 B002 + 返回候选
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
        assertEquals(1, resp.getCandidates().size());
        assertEquals(101L, resp.getCandidates().get(0).getQuotaId());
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

        // 统一单账本不删记录，仅优化排序
        List<Long> orderedIds = resp.getCandidates().stream().map(PreflightCandidateDTO::getQuotaId).toList();
        assertEquals(List.of(1L, 5L, 2L, 3L, 200L, 212L), orderedIds);
        assertEquals("CREDIT_LINE", resp.getCandidates().get(0).getProductType());
    }
}
