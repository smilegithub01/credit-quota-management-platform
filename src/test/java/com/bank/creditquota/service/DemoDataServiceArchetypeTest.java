package com.bank.creditquota.service;

import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * 验证 DemoDataService.status() 原地补齐 5 类典型户映射，且不改写额度余额/总额口径。
 */
@ExtendWith(MockitoExtension.class)
class DemoDataServiceArchetypeTest {

    @Mock
    private CreditQuotaMapper creditQuotaMapper;

    @Mock
    private CustomerInfoMapper customerInfoMapper;

    @Mock
    private QuotaUsageDetailMapper quotaUsageDetailMapper;

    @InjectMocks
    private DemoDataService demoDataService;

    @Test
    @SuppressWarnings("unchecked")
    void statusMapsFiveTypicalArchetypesWithoutMutatingBalances() {
        CreditQuota normal = buildQuota(1L, "CUST0002", "CREDIT_LINE", "综合授信",
                "120000000.00", "45000000.00", "0.00", "ACTIVE", "REVOLVING", "EXPOSURE", "信用");
        CreditQuota nonRevolving = buildQuota(2L, "CUST0004", "FIXED_ASSET_LOAN", "固定资产贷款",
                "80000000.00", "20000000.00", "0.00", "ACTIVE", "NON_REVOLVING", "EXPOSURE", "财政预算");
        CreditQuota mitigant = buildQuota(3L, "CUST0005", "GUARANTEE_QUOTA", "担保额度",
                "60000000.00", "18000000.00", "0.00", "ACTIVE", "REVOLVING", "LOW_RISK", "保证金");
        CreditQuota overLimit = buildQuota(4L, "CUST0001", "FIXED_ASSET_LOAN", "固定资产贷款",
                "40000000.00", "40000000.00", "0.00", "FROZEN", "NON_REVOLVING", "EXPOSURE", "在建工程");
        CreditQuota multiLock = buildQuota(5L, "CUST0003", "WORKING_CAPITAL", "流动资金",
                "50000000.00", "30000000.00", "3000000.00", "ACTIVE", "REVOLVING", "EXPOSURE", "房产抵押");

        when(quotaUsageDetailMapper.countByCreatedBy("DEMO")).thenReturn(0L);
        when(quotaUsageDetailMapper.selectSummaryByBusinessSystem()).thenReturn(List.of());
        when(quotaUsageDetailMapper.countByTransactionType()).thenReturn(List.of());
        when(creditQuotaMapper.selectAll()).thenReturn(List.of(normal, nonRevolving, mitigant, overLimit, multiLock));
        when(customerInfoMapper.selectAll()).thenReturn(List.of(
                buildCustomer("CUST0001", "华东建设"),
                buildCustomer("CUST0002", "恒远科技"),
                buildCustomer("CUST0003", "中原能源"),
                buildCustomer("CUST0004", "杭州市民政局"),
                buildCustomer("CUST0005", "汇通租赁")
        ));

        Map<String, Object> status = demoDataService.status();
        List<Map<String, Object>> quotas = (List<Map<String, Object>>) status.get("quotas");
        List<Map<String, Object>> archetypes = (List<Map<String, Object>>) status.get("archetypes");

        assertEquals(5, quotas.size());
        assertEquals(5, archetypes.size());

        assertEquals("正常循环户", quotas.get(0).get("archetypeTag"));
        assertEquals("非循环项目贷户", quotas.get(1).get("archetypeTag"));
        assertEquals("低风险缓释抵扣户", quotas.get(2).get("archetypeTag"));
        assertEquals("减额超占锁死户", quotas.get(3).get("archetypeTag"));
        assertEquals("多源冻结锁桶户", quotas.get(4).get("archetypeTag"));

        // 校验总额 / 已用完全未发生漂移
        BigDecimal totalSum = quotas.stream()
                .map(q -> (BigDecimal) q.get("totalQuota"))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal usedSum = quotas.stream()
                .map(q -> (BigDecimal) q.get("usedQuota"))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(new BigDecimal("350000000.00"), totalSum);
        assertEquals(new BigDecimal("153000000.00"), usedSum);

        // 5 类典型户摘要均各命中 1 笔
        for (Map<String, Object> entry : archetypes) {
            assertEquals(1, entry.get("matchedCount"));
        }
    }

    private static CreditQuota buildQuota(Long id, String customerId, String type, String subtype,
                                          String total, String used, String frozen,
                                          String status, String revolvingType, String riskCategory,
                                          String guaranteeInfo) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(id);
        q.setCustomerId(customerId);
        q.setQuotaType(type);
        q.setQuotaSubtype(subtype);
        q.setTotalQuota(new BigDecimal(total));
        q.setUsedQuota(new BigDecimal(used));
        q.setFrozenQuota(new BigDecimal(frozen));
        q.setAvailableQuota(new BigDecimal(total).subtract(new BigDecimal(used)));
        q.setQuotaStatus(status);
        q.setRevolvingType(revolvingType);
        q.setRiskCategory(riskCategory);
        q.setGuaranteeInfo(guaranteeInfo);
        return q;
    }

    private static CustomerInfo buildCustomer(String id, String name) {
        CustomerInfo c = new CustomerInfo();
        c.setCustomerId(id);
        c.setCustomerName(name);
        return c;
    }
}
