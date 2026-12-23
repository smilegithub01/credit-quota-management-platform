package com.bank.creditquota.service;

import com.bank.creditquota.dto.PreflightCheckRequestDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import com.bank.creditquota.dto.ProductQuotaConfigDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PreflightCheckServiceTest {

    @Mock
    private CreditQuotaMapper creditQuotaMapper;

    @Mock
    private CustomerInfoMapper customerInfoMapper;

    @Mock
    private QuotaUsageDetailMapper quotaUsageDetailMapper;

    @Mock
    private ProductQuotaConfigService productQuotaConfigService;

    @InjectMocks
    private PreflightCheckService preflightCheckService;

    private CreditQuota groupQuota;
    private CreditQuota customerQuota;
    private CreditQuota siblingQuota;
    private ProductQuotaConfigDTO activeProduct;

    @BeforeEach
    void setUp() {
        groupQuota = new CreditQuota();
        groupQuota.setQuotaId(1L);
        groupQuota.setCustomerId("GRP001");
        groupQuota.setQuotaLevel("GROUP");
        groupQuota.setQuotaType("GROUP_CREDIT");
        groupQuota.setQuotaStatus("ACTIVE");
        groupQuota.setTotalQuota(new BigDecimal("10000000.00"));
        groupQuota.setUsedQuota(new BigDecimal("2000000.00"));
        groupQuota.setFrozenQuota(BigDecimal.ZERO);
        groupQuota.setAvailableQuota(new BigDecimal("8000000.00"));
        groupQuota.setEffectiveDate(LocalDateTime.now().minusMonths(1));
        groupQuota.setExpireDate(LocalDateTime.now().plusMonths(11));

        customerQuota = new CreditQuota();
        customerQuota.setQuotaId(10L);
        customerQuota.setParentQuotaId(1L);
        customerQuota.setCustomerId("CUST001");
        customerQuota.setQuotaLevel("CUSTOMER");
        customerQuota.setQuotaType("WORKING_CAPITAL");
        customerQuota.setQuotaStatus("ACTIVE");
        customerQuota.setTotalQuota(new BigDecimal("5000000.00"));
        customerQuota.setUsedQuota(new BigDecimal("2000000.00"));
        customerQuota.setFrozenQuota(BigDecimal.ZERO);
        customerQuota.setAvailableQuota(new BigDecimal("3000000.00"));
        customerQuota.setEffectiveDate(LocalDateTime.now().minusMonths(1));
        customerQuota.setExpireDate(LocalDateTime.now().plusMonths(11));

        siblingQuota = new CreditQuota();
        siblingQuota.setQuotaId(11L);
        siblingQuota.setParentQuotaId(1L);
        siblingQuota.setCustomerId("CUST002");
        siblingQuota.setQuotaLevel("CUSTOMER");
        siblingQuota.setQuotaType("WORKING_CAPITAL");
        siblingQuota.setQuotaStatus("ACTIVE");
        siblingQuota.setTotalQuota(new BigDecimal("4000000.00"));
        siblingQuota.setUsedQuota(new BigDecimal("1000000.00"));
        siblingQuota.setFrozenQuota(BigDecimal.ZERO);
        siblingQuota.setAvailableQuota(new BigDecimal("3000000.00"));

        activeProduct = new ProductQuotaConfigDTO();
        activeProduct.setProductCode("WORKING_CAPITAL");
        activeProduct.setProductName("流动资金贷款");
        activeProduct.setStatus("ACTIVE");
        activeProduct.setAllowPreOccupy(true);
        activeProduct.setMaxSingleRatio(new BigDecimal("0.80"));
        activeProduct.setDefaultTermMonths(12);
        activeProduct.setGuaranteeRequired(false);

        when(creditQuotaMapper.selectById(1L)).thenReturn(groupQuota);
        when(creditQuotaMapper.selectById(10L)).thenReturn(customerQuota);
        when(creditQuotaMapper.selectByCustomerIdAndQuotaType("CUST001", "WORKING_CAPITAL")).thenReturn(customerQuota);
        when(creditQuotaMapper.selectByCustomerId("CUST001")).thenReturn(List.of(customerQuota));
        when(creditQuotaMapper.selectByParentQuotaId(1L)).thenReturn(List.of(customerQuota, siblingQuota));
        when(quotaUsageDetailMapper.selectByQuotaId(any())).thenReturn(Collections.emptyList());
        when(productQuotaConfigService.getByCode("WORKING_CAPITAL")).thenReturn(activeProduct);

        CustomerInfo cust = new CustomerInfo();
        cust.setCustomerId("CUST001");
        cust.setCustomerName("星辰制造有限公司");
        when(customerInfoMapper.selectById("CUST001")).thenReturn(cust);
        CustomerInfo grp = new CustomerInfo();
        grp.setCustomerId("GRP001");
        grp.setCustomerName("星辰控股集团");
        when(customerInfoMapper.selectById("GRP001")).thenReturn(grp);
    }

    private PreflightCheckRequestDTO baseRequest(String action, String amount) {
        PreflightCheckRequestDTO req = new PreflightCheckRequestDTO();
        req.setCustomerId("CUST001");
        req.setProductType("WORKING_CAPITAL");
        req.setActionType(action);
        req.setAmount(new BigDecimal(amount));
        return req;
    }

    @Test
    void testPassWithoutAnySideEffect() {
        PreflightCheckResponseDTO resp = preflightCheckService.check(baseRequest("OCCUPY", "1000000"));

        assertEquals("PASS", resp.getVerdict());
        assertFalse(resp.isSideEffect());
        assertEquals(0, resp.getBlockCount());
        assertEquals(0, resp.getWarnCount());
        assertTrue(resp.getPassCount() >= 4);
        assertEquals(2, resp.getHierarchyTrace().size());
        assertEquals("GROUP", resp.getHierarchyTrace().get(0).getQuotaLevel());
        assertTrue(resp.getHierarchyTrace().get(1).isTargetNode());
        verify(creditQuotaMapper, never()).insert(any());
        verify(creditQuotaMapper, never()).updateById(any());
        verify(quotaUsageDetailMapper, never()).insert(any());
    }

    @Test
    void testWarnOnGuaranteeAndTerm() {
        activeProduct.setGuaranteeRequired(true);
        activeProduct.setDefaultTermMonths(12);
        PreflightCheckRequestDTO req = baseRequest("OCCUPY", "500000");
        req.setGuaranteeMode("CREDIT");
        req.setTermMonths(24);

        PreflightCheckResponseDTO resp = preflightCheckService.check(req);

        assertEquals("WARN", resp.getVerdict());
        assertEquals(0, resp.getBlockCount());
        assertEquals(2, resp.getWarnCount());
        assertTrue(resp.getRules().stream().anyMatch(r -> "PRODUCT_GUARANTEE".equals(r.getRuleCode()) && "WARN".equals(r.getStatus())));
        assertTrue(resp.getRules().stream().anyMatch(r -> "PRODUCT_TERM".equals(r.getRuleCode()) && "WARN".equals(r.getStatus())));
        verify(creditQuotaMapper, never()).updateById(any());
    }

    @Test
    void testBlockInsufficientBalanceWithFillAndDonorSuggestions() {
        PreflightCheckResponseDTO resp = preflightCheckService.check(baseRequest("OCCUPY", "3500000"));

        assertEquals("BLOCK", resp.getVerdict());
        assertEquals(new BigDecimal("3000000.00"), resp.getMaxPassingAmount());
        assertTrue(resp.getRules().stream().anyMatch(r -> "SELF_BALANCE".equals(r.getRuleCode()) && "BLOCK".equals(r.getStatus())));
        assertTrue(resp.getSuggestions().stream().anyMatch(s -> "FILL_AMOUNT".equals(s.getType())
                && new BigDecimal("3000000.00").compareTo(s.getRecommendedAmount()) == 0));
        assertTrue(resp.getSuggestions().stream().anyMatch(s -> "GROUP_TRANSFER".equals(s.getType())
                && Long.valueOf(11L).equals(s.getRelatedQuotaId())));
    }

    @Test
    void testBlockInactiveProductAndPreOccupyDisallowed() {
        activeProduct.setStatus("INACTIVE");
        activeProduct.setAllowPreOccupy(false);

        PreflightCheckResponseDTO resp = preflightCheckService.check(baseRequest("PRE_OCCUPY", "100000"));

        assertEquals("BLOCK", resp.getVerdict());
        assertTrue(resp.getRules().stream().anyMatch(r -> "PRODUCT_STATUS".equals(r.getRuleCode()) && "BLOCK".equals(r.getStatus())));
        assertTrue(resp.getRules().stream().anyMatch(r -> "PRODUCT_PRE_OCCUPY".equals(r.getRuleCode()) && "BLOCK".equals(r.getStatus())));
    }

    @Test
    void testBlockSingleRatioBreach() {
        activeProduct.setMaxSingleRatio(new BigDecimal("0.30")); // 5,000,000 * 0.30 = 1,500,000

        PreflightCheckResponseDTO resp = preflightCheckService.check(baseRequest("OCCUPY", "2000000"));

        assertEquals("BLOCK", resp.getVerdict());
        assertEquals(new BigDecimal("1500000.00"), resp.getMaxPassingAmount());
        assertTrue(resp.getRules().stream().anyMatch(r -> "PRODUCT_SINGLE_RATIO".equals(r.getRuleCode()) && "BLOCK".equals(r.getStatus())));
    }

    @Test
    void testBlockParentSharedCapBreach() {
        groupQuota.setUsedQuota(new BigDecimal("9500000.00"));
        groupQuota.setAvailableQuota(new BigDecimal("500000.00"));

        PreflightCheckResponseDTO resp = preflightCheckService.check(baseRequest("OCCUPY", "1000000"));

        assertEquals("BLOCK", resp.getVerdict());
        assertEquals(new BigDecimal("500000.00"), resp.getMaxPassingAmount());
        assertTrue(resp.getRules().stream().anyMatch(r -> "ANCESTOR_CAP_1".equals(r.getRuleCode()) && "BLOCK".equals(r.getStatus())));
        assertEquals("BLOCK", resp.getHierarchyTrace().get(0).getStatus());
        assertTrue(resp.getSuggestions().stream().anyMatch(s -> "GROUP_TRANSFER".equals(s.getType())));
    }

    @Test
    void testBlockFrozenParent() {
        groupQuota.setQuotaStatus("FROZEN");

        PreflightCheckResponseDTO resp = preflightCheckService.check(baseRequest("OCCUPY", "100000"));

        assertEquals("BLOCK", resp.getVerdict());
        assertTrue(resp.getRules().stream().anyMatch(r -> "ANCESTOR_STATUS_1".equals(r.getRuleCode()) && "BLOCK".equals(r.getStatus())));
    }

    @Test
    void testBlockReleaseExceedingUsed() {
        PreflightCheckResponseDTO resp = preflightCheckService.check(baseRequest("RELEASE", "2500000"));

        assertEquals("BLOCK", resp.getVerdict());
        assertEquals(new BigDecimal("2000000.00"), resp.getMaxPassingAmount());
        assertTrue(resp.getRules().stream().anyMatch(r -> "SELF_USED".equals(r.getRuleCode()) && "BLOCK".equals(r.getStatus())));
        assertTrue(resp.getSuggestions().stream().anyMatch(s -> "FILL_AMOUNT".equals(s.getType())));
    }
}
