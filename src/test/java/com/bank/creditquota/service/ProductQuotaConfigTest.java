package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.dto.ProductQuotaConfigDTO;
import com.bank.creditquota.dto.QuotaRequestDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.SysParamConfig;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import com.bank.creditquota.mapper.SysParamConfigMapper;
import com.bank.creditquota.service.impl.UnifiedCreditServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 产品额度配置化与运行时规则校验测试
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProductQuotaConfigTest {

    @Mock private SysParamConfigMapper sysParamConfigMapper;
    @Mock private CreditQuotaMapper creditQuotaMapper;
    @Mock private QuotaUsageDetailMapper quotaUsageDetailMapper;
    @Mock private RedissonClient redissonClient;
    @Mock private RLock lock;

    private ProductQuotaConfigService configService;

    @InjectMocks
    private UnifiedCreditServiceImpl creditService;

    @BeforeEach
    void setUp() {
        configService = new ProductQuotaConfigService(sysParamConfigMapper);
        when(redissonClient.getLock(anyString())).thenReturn(lock);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(creditQuotaMapper.updateByIdWithVersion(any(CreditQuota.class))).thenReturn(1);
    }

    @Test
    void defaultCatalogShouldLoadAndSaveCustomProduct() {
        when(sysParamConfigMapper.selectAll()).thenReturn(Collections.emptyList());
        List<ProductQuotaConfigDTO> all = configService.listAll(null, null, null);
        assertTrue(all.size() >= 6);
        assertNotNull(configService.getByCode("WORKING_CAPITAL"));

        ProductQuotaConfigDTO custom = new ProductQuotaConfigDTO();
        custom.setProductCode("SUPPLY_CHAIN");
        custom.setProductName("供应链融资");
        custom.setCategory("TRADE");
        custom.setMaxSingleRatio(new BigDecimal("0.40"));
        custom.setAllowPreOccupy(false);

        when(sysParamConfigMapper.selectByCode("PQ_SUPPLY_CHAIN")).thenReturn(null);
        ProductQuotaConfigDTO saved = configService.saveOrUpdate(custom, true);
        assertEquals("SUPPLY_CHAIN", saved.getProductCode());
        verify(sysParamConfigMapper).insert(any(SysParamConfig.class));

        // 无效比例应抛出 BusinessException
        custom.setMaxSingleRatio(new BigDecimal("1.5"));
        assertThrows(BusinessException.class, () -> configService.saveOrUpdate(custom, false));
    }

    @Test
    void occupyAndPreOccupyShouldEnforceProductConfigRules() throws Exception {
        // 通过反射注入真实/mock ProductQuotaConfigService
        ProductQuotaConfigService mockCfgSvc = mock(ProductQuotaConfigService.class);
        var field = UnifiedCreditServiceImpl.class.getDeclaredField("productQuotaConfigService");
        field.setAccessible(true);
        field.set(creditService, mockCfgSvc);

        ProductQuotaConfigDTO cfg = new ProductQuotaConfigDTO();
        cfg.setProductCode("WORKING_CAPITAL");
        cfg.setProductName("流动资金贷款");
        cfg.setMaxSingleRatio(new BigDecimal("0.50"));
        cfg.setAllowPreOccupy(false);
        cfg.setStatus("ACTIVE");
        when(mockCfgSvc.getByCode("WORKING_CAPITAL")).thenReturn(cfg);

        CreditQuota quota = new CreditQuota();
        quota.setQuotaId(100L);
        quota.setCustomerId("CUST-1");
        quota.setQuotaType("WORKING_CAPITAL");
        quota.setTotalQuota(new BigDecimal("1000"));
        quota.setUsedQuota(BigDecimal.ZERO);
        quota.setFrozenQuota(BigDecimal.ZERO);
        quota.setAvailableQuota(new BigDecimal("1000"));
        quota.setQuotaStatus("ACTIVE");
        quota.setEffectiveDate(LocalDateTime.now().minusDays(1));
        quota.setExpireDate(LocalDateTime.now().plusDays(30));
        when(creditQuotaMapper.selectById(100L)).thenReturn(quota);

        // 1) 单笔占用 600 > 1000 * 50% (500) -> 拒绝
        QuotaRequestDTO occReq = new QuotaRequestDTO();
        occReq.setQuotaId(100L);
        occReq.setAmount(new BigDecimal("600"));
        occReq.setReferenceId("TXN-PQ-1");
        QuotaResponseDTO occResp = creditService.occupyQuota(occReq);
        assertFalse(occResp.isSuccess());
        assertTrue(occResp.getMessage().contains("单笔上限比例"));

        // 2) 不允许预占 -> 拒绝
        QuotaRequestDTO preReq = new QuotaRequestDTO();
        preReq.setQuotaId(100L);
        preReq.setAmount(new BigDecimal("200"));
        preReq.setReferenceId("PRE-PQ-1");
        QuotaResponseDTO preResp = creditService.preOccupyQuota(preReq);
        assertFalse(preResp.isSuccess());
        assertTrue(preResp.getMessage().contains("不允许预占"));

        // 3) 单笔占用 400 <= 500 -> 成功
        occReq.setAmount(new BigDecimal("400"));
        QuotaResponseDTO okResp = creditService.occupyQuota(occReq);
        assertTrue(okResp.isSuccess());
    }
}
