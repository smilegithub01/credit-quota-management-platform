package com.bank.creditquota.service;

import com.bank.creditquota.dto.QuotaRequestDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.QuotaUsageDetail;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 额度操作核心行为测试：
 * 1) checkQuotaDetailed 给出明确失败原因
 * 2) occupyQuota 校验有效期
 * 3) occupyQuota 基于 referenceId 幂等
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class QuotaOperationsTest {

    @Mock private CreditQuotaMapper creditQuotaMapper;
    @Mock private QuotaUsageDetailMapper quotaUsageDetailMapper;
    @Mock private RedissonClient redissonClient;
    @Mock private RLock lock;

    @InjectMocks
    private UnifiedCreditServiceImpl service;

    private CreditQuota activeQuota;

    @BeforeEach
    void setUp() {
        when(redissonClient.getLock(anyString())).thenReturn(lock);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(creditQuotaMapper.updateByIdWithVersion(any(CreditQuota.class))).thenReturn(1);

        activeQuota = new CreditQuota();
        activeQuota.setQuotaId(1L);
        activeQuota.setCustomerId("C1");
        activeQuota.setQuotaType("CREDIT_LINE");
        activeQuota.setTotalQuota(new BigDecimal("1000"));
        activeQuota.setUsedQuota(new BigDecimal("200"));
        activeQuota.setAvailableQuota(new BigDecimal("800"));
        activeQuota.setFrozenQuota(BigDecimal.ZERO);
        activeQuota.setQuotaStatus("ACTIVE");
        activeQuota.setEffectiveDate(LocalDateTime.now().minusDays(10));
        activeQuota.setExpireDate(LocalDateTime.now().plusDays(10));
    }

    private QuotaRequestDTO request(BigDecimal amount) {
        QuotaRequestDTO req = new QuotaRequestDTO();
        req.setCustomerId("C1");
        req.setQuotaType("CREDIT_LINE");
        req.setAmount(amount);
        return req;
    }

    // ---------- checkQuotaDetailed ----------

    @Test
    void checkDetailed_activeAndSufficient_success() {
        when(creditQuotaMapper.selectByCustomerIdAndQuotaType("C1", "CREDIT_LINE")).thenReturn(activeQuota);
        QuotaResponseDTO resp = service.checkQuotaDetailed(request(new BigDecimal("500")));
        assertTrue(resp.isSuccess());
        assertEquals(new BigDecimal("800"), resp.getAvailableAmount());
    }

    @Test
    void checkDetailed_insufficient_failsWithReason() {
        when(creditQuotaMapper.selectByCustomerIdAndQuotaType("C1", "CREDIT_LINE")).thenReturn(activeQuota);
        QuotaResponseDTO resp = service.checkQuotaDetailed(request(new BigDecimal("900")));
        assertFalse(resp.isSuccess());
        assertTrue(resp.getMessage().contains("额度不足"));
    }

    @Test
    void checkDetailed_expired_failsWithReason() {
        activeQuota.setExpireDate(LocalDateTime.now().minusDays(1));
        when(creditQuotaMapper.selectByCustomerIdAndQuotaType("C1", "CREDIT_LINE")).thenReturn(activeQuota);
        QuotaResponseDTO resp = service.checkQuotaDetailed(request(new BigDecimal("100")));
        assertFalse(resp.isSuccess());
        assertTrue(resp.getMessage().contains("过期"));
    }

    @Test
    void checkDetailed_notEffectiveYet_failsWithReason() {
        activeQuota.setEffectiveDate(LocalDateTime.now().plusDays(1));
        when(creditQuotaMapper.selectByCustomerIdAndQuotaType("C1", "CREDIT_LINE")).thenReturn(activeQuota);
        QuotaResponseDTO resp = service.checkQuotaDetailed(request(new BigDecimal("100")));
        assertFalse(resp.isSuccess());
        assertTrue(resp.getMessage().contains("生效"));
    }

    @Test
    void checkDetailed_frozen_failsWithReason() {
        activeQuota.setQuotaStatus("FROZEN");
        when(creditQuotaMapper.selectByCustomerIdAndQuotaType("C1", "CREDIT_LINE")).thenReturn(activeQuota);
        QuotaResponseDTO resp = service.checkQuotaDetailed(request(new BigDecimal("100")));
        assertFalse(resp.isSuccess());
    }

    @Test
    void checkDetailed_quotaNotFound_failsWithReason() {
        when(creditQuotaMapper.selectByCustomerIdAndQuotaType("C1", "CREDIT_LINE")).thenReturn(null);
        QuotaResponseDTO resp = service.checkQuotaDetailed(request(new BigDecimal("100")));
        assertFalse(resp.isSuccess());
        assertTrue(resp.getMessage().contains("不存在"));
    }

    // ---------- occupyQuota 有效期 ----------

    @Test
    void occupy_expiredQuota_rejected() {
        activeQuota.setExpireDate(LocalDateTime.now().minusDays(1));
        when(creditQuotaMapper.selectByCustomerIdAndQuotaType("C1", "CREDIT_LINE")).thenReturn(activeQuota);
        QuotaResponseDTO resp = service.occupyQuota(request(new BigDecimal("100")));
        assertFalse(resp.isSuccess());
        assertTrue(resp.getMessage().contains("过期"));
        verify(creditQuotaMapper, never()).updateById(any());
    }

    @Test
    void occupy_notEffectiveYet_rejected() {
        activeQuota.setEffectiveDate(LocalDateTime.now().plusDays(1));
        when(creditQuotaMapper.selectByCustomerIdAndQuotaType("C1", "CREDIT_LINE")).thenReturn(activeQuota);
        QuotaResponseDTO resp = service.occupyQuota(request(new BigDecimal("100")));
        assertFalse(resp.isSuccess());
        verify(creditQuotaMapper, never()).updateById(any());
    }

    // ---------- occupyQuota 幂等 ----------

    @Test
    void occupy_duplicateReferenceId_returnsFirstResultWithoutDeducting() {
        QuotaRequestDTO req = request(new BigDecimal("100"));
        req.setReferenceId("REF-001");
        QuotaUsageDetail existing = new QuotaUsageDetail();
        existing.setBusinessRefNo("REF-001");
        existing.setTransactionType("OCCUPY");
        when(quotaUsageDetailMapper.selectByBusinessRefNoAndType("REF-001", "OCCUPY")).thenReturn(existing);
        when(creditQuotaMapper.selectByCustomerIdAndQuotaType("C1", "CREDIT_LINE")).thenReturn(activeQuota);

        QuotaResponseDTO resp = service.occupyQuota(req);

        assertTrue(resp.isSuccess());
        assertTrue(resp.getMessage().contains("重复"));
        verify(creditQuotaMapper, never()).updateById(any());
        verify(quotaUsageDetailMapper, never()).insert(any());
    }

    @Test
    void occupy_success_recordsBusinessRefNo() {
        QuotaRequestDTO req = request(new BigDecimal("100"));
        req.setReferenceId("REF-002");
        when(quotaUsageDetailMapper.selectByBusinessRefNoAndType("REF-002", "OCCUPY")).thenReturn(null);
        when(creditQuotaMapper.selectByCustomerIdAndQuotaType("C1", "CREDIT_LINE")).thenReturn(activeQuota);

        QuotaResponseDTO resp = service.occupyQuota(req);

        assertTrue(resp.isSuccess(), resp.getMessage());
        assertEquals(new BigDecimal("700"), resp.getAvailableAmount());
        verify(quotaUsageDetailMapper).insert(argThat(d -> "REF-002".equals(d.getBusinessRefNo())));
    }
}
