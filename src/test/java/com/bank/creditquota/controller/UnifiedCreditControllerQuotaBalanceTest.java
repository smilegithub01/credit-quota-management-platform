package com.bank.creditquota.controller;

import com.bank.creditquota.dto.PageResult;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.service.UnifiedCreditService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.when;

/**
 * 验证 GET /api/v1/quotas 与详情接口在输出层统一走 QuotaBalanceCalculator 五词公式，
 * 修复数据库原始 available_quota 列未扣减 frozen_quota 导致的显示不平。
 */
@ExtendWith(MockitoExtension.class)
class UnifiedCreditControllerQuotaBalanceTest {

    @Mock
    private UnifiedCreditService unifiedCreditService;

    @InjectMocks
    private UnifiedCreditController controller;

    private CreditQuota rawQuota(Long id, String cid, String limit, String used,
                                 String frozen, String rawAvailable, String status) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(id);
        q.setCustomerId(cid);
        q.setTotalQuota(new BigDecimal(limit));
        q.setUsedQuota(new BigDecimal(used));
        q.setFrozenQuota(new BigDecimal(frozen));
        q.setAvailableQuota(new BigDecimal(rawAvailable)); // 模拟 DB 原始未扣冻结列
        q.setAvailableExposure(new BigDecimal(rawAvailable)); // 模拟 DB 原始陈旧 available_exposure 列
        q.setQuotaStatus(status);
        q.setExpireDate(LocalDate.now().plusDays(90).atStartOfDay());
        return q;
    }

    @Test
    @SuppressWarnings("unchecked")
    void pageQuotas_recomputesAvailableForFrozenRows_quota3AndQuota6() {
        CreditQuota q3 = rawQuota(3L, "CUST0002", "30000000.00", "8000000.00", "1000000.00", "22000000.00", "ACTIVE");
        CreditQuota q6 = rawQuota(6L, "CUST0005", "60000000.00", "22270000.00", "3000000.00", "37730000.00", "ACTIVE");

        when(unifiedCreditService.pageQuotas(1, 15, null, null, null))
                .thenReturn(new PageResult<>(List.of(q3, q6), 2L, 1, 15));

        ResponseEntity<Object> resp = controller.getAllCreditQuotas(1, 15, null, null, null);
        PageResult<CreditQuota> body = (PageResult<CreditQuota>) resp.getBody();
        assertNotNull(body);
        assertEquals(2, body.getList().size());

        CreditQuota r3 = body.getList().get(0);
        assertEquals(0, r3.getAvailableQuota().compareTo(new BigDecimal("21000000.00")));
        assertEquals(0, r3.getAvailableExposure().compareTo(new BigDecimal("21000000.00")));
        assertEquals(0, r3.getTotalQuota().compareTo(
                r3.getExposureOccupied().add(r3.getFrozenQuota()).add(r3.getAvailableQuota())));

        CreditQuota r6 = body.getList().get(1);
        assertEquals(0, r6.getAvailableQuota().compareTo(new BigDecimal("34730000.00")));
        assertEquals(0, r6.getAvailableExposure().compareTo(new BigDecimal("34730000.00")));
        assertEquals(0, r6.getTotalQuota().compareTo(
                r6.getExposureOccupied().add(r6.getFrozenQuota()).add(r6.getAvailableQuota())));
    }

    @Test
    void getQuotaDetail_recomputesMarginMitigationAndFrozenStatus() {
        // 保证金缓释行：限额 50M，名义 30M，缓释 1M，冻结 0 -> 敞口占用 29M，可用 21M
        CreditQuota marginRow = rawQuota(9L, "CUST0009", "50000000.00", "30000000.00", "0.00", "20000000.00", "ACTIVE");
        marginRow.setNominalOccupied(new BigDecimal("30000000.00"));
        marginRow.setMitigantDeducted(new BigDecimal("1000000.00"));
        when(unifiedCreditService.getCreditQuotaById(9L)).thenReturn(marginRow);

        CreditQuota detail = controller.getCreditQuota(9L).getBody();
        assertNotNull(detail);
        assertEquals(0, detail.getExposureOccupied().compareTo(new BigDecimal("29000000.00")));
        assertEquals(0, detail.getAvailableQuota().compareTo(new BigDecimal("21000000.00")));
        assertEquals(0, detail.getAvailableExposure().compareTo(new BigDecimal("21000000.00")));

        // 冻结状态额度：可用强制为 0
        CreditQuota frozenRow = rawQuota(10L, "CUST0010", "10000000.00", "2000000.00", "0.00", "8000000.00", "FROZEN");
        when(unifiedCreditService.getCreditQuotaById(10L)).thenReturn(frozenRow);

        CreditQuota frozenDetail = controller.getCreditQuota(10L).getBody();
        assertNotNull(frozenDetail);
        assertEquals(0, frozenDetail.getAvailableQuota().compareTo(BigDecimal.ZERO));
        assertEquals(0, frozenDetail.getAvailableExposure().compareTo(BigDecimal.ZERO));
    }

    @Test
    @SuppressWarnings("unchecked")
    void listAllQuotas_recomputesAvailable() {
        CreditQuota q3 = rawQuota(3L, "CUST0002", "30000000.00", "8000000.00", "1000000.00", "22000000.00", "ACTIVE");
        when(unifiedCreditService.getAllCreditQuotas()).thenReturn(List.of(q3));

        ResponseEntity<Object> resp = controller.getAllCreditQuotas(null, null, null, null, null);
        List<CreditQuota> list = (List<CreditQuota>) resp.getBody();
        assertNotNull(list);
        assertEquals(0, list.get(0).getAvailableQuota().compareTo(new BigDecimal("21000000.00")));
        assertEquals(0, list.get(0).getAvailableExposure().compareTo(new BigDecimal("21000000.00")));
    }
}
