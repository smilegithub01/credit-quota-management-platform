package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.mapper.CreditApplicationMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.UsageApplicationMapper;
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
import static org.mockito.Mockito.*;

/**
 * 删除接口引用完整性测试：
 * 客户存在额度/申请时禁止删除；额度存在占用/冻结时禁止删除。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DeleteIntegrityTest {

    @Mock private CustomerInfoMapper customerInfoMapper;
    @Mock private CreditQuotaMapper creditQuotaMapper;
    @Mock private CreditApplicationMapper creditApplicationMapper;
    @Mock private UsageApplicationMapper usageApplicationMapper;

    @InjectMocks
    private UnifiedCreditServiceImpl service;

    @Test
    void deleteCustomer_withQuotas_throwsBusinessException() {
        when(customerInfoMapper.selectById("C1")).thenReturn(new CustomerInfo());
        when(creditQuotaMapper.selectByCustomerId("C1")).thenReturn(List.of(new CreditQuota()));
        BusinessException ex = assertThrows(BusinessException.class, () -> service.deleteCustomer("C1"));
        assertTrue(ex.getMessage().contains("额度"));
        verify(customerInfoMapper, never()).deleteById(anyString());
    }

    @Test
    void deleteCustomer_noReferences_deletes() {
        when(customerInfoMapper.selectById("C1")).thenReturn(new CustomerInfo());
        when(creditQuotaMapper.selectByCustomerId("C1")).thenReturn(List.of());
        when(creditApplicationMapper.selectByCustomerId("C1")).thenReturn(List.of());
        when(usageApplicationMapper.selectByCustomerId("C1")).thenReturn(List.of());
        service.deleteCustomer("C1");
        verify(customerInfoMapper).deleteById("C1");
    }

    @Test
    void deleteCustomer_notFound_throws() {
        when(customerInfoMapper.selectById("NOPE")).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.deleteCustomer("NOPE"));
    }

    @Test
    void deleteQuota_withUsedAmount_throws() {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(1L);
        q.setUsedQuota(new BigDecimal("100"));
        q.setFrozenQuota(BigDecimal.ZERO);
        when(creditQuotaMapper.selectById(1L)).thenReturn(q);
        assertThrows(BusinessException.class, () -> service.deleteQuota(1L));
        verify(creditQuotaMapper, never()).deleteById(anyLong());
    }

    @Test
    void deleteQuota_withFrozenAmount_throws() {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(1L);
        q.setUsedQuota(BigDecimal.ZERO);
        q.setFrozenQuota(new BigDecimal("50"));
        when(creditQuotaMapper.selectById(1L)).thenReturn(q);
        assertThrows(BusinessException.class, () -> service.deleteQuota(1L));
    }

    @Test
    void deleteQuota_clean_deletes() {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(1L);
        q.setUsedQuota(BigDecimal.ZERO);
        q.setFrozenQuota(BigDecimal.ZERO);
        when(creditQuotaMapper.selectById(1L)).thenReturn(q);
        service.deleteQuota(1L);
        verify(creditQuotaMapper).deleteById(1L);
    }
}
