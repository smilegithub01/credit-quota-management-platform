package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.PreflightCheckRequestDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import com.bank.creditquota.dto.QuotaRequestDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.RiskMonitoringIndex;
import com.bank.creditquota.enums.DataRealm;
import com.bank.creditquota.enums.QuotaOpMode;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import com.bank.creditquota.service.impl.UnifiedCreditServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 阶段 A · A-2 验收单元测试：QuotaResolver 选额度、SIM 隔离、祖先链校验与 compareOp。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class QuotaResolverTest {

    @Mock
    private CreditQuotaMapper creditQuotaMapper;

    @Mock
    private CustomerInfoMapper customerInfoMapper;

    @Mock
    private QuotaUsageDetailMapper quotaUsageDetailMapper;

    @Mock
    private RedissonClient redissonClient;

    @Mock
    private RLock rLock;

    private QuotaResolver resolverSimDisabled;
    private QuotaResolver resolverSimEnabled;

    @BeforeEach
    void setUp() throws InterruptedException {
        resolverSimDisabled = new QuotaResolver(creditQuotaMapper, customerInfoMapper, false);
        resolverSimEnabled = new QuotaResolver(creditQuotaMapper, customerInfoMapper, true);
        when(redissonClient.getLock(anyString())).thenReturn(rLock);
        when(rLock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(rLock.isHeldByCurrentThread()).thenReturn(true);
    }

    private CreditQuota quota(Long id, String customerId, String level, String type, String productCode,
                              String status, String currency, String realm, Long parentId) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(id);
        q.setCustomerId(customerId);
        q.setQuotaLevel(level);
        q.setQuotaType(type);
        q.setProductCode(productCode);
        q.setQuotaStatus(status);
        q.setCurrency(currency);
        q.setDataRealm(realm);
        q.setParentQuotaId(parentId);
        q.setTotalQuota(new BigDecimal("1000000.00"));
        q.setUsedQuota(BigDecimal.ZERO);
        q.setFrozenQuota(BigDecimal.ZERO);
        q.setAvailableQuota(new BigDecimal("1000000.00"));
        q.setEffectiveDate(LocalDateTime.now().minusDays(10));
        q.setExpireDate(LocalDateTime.now().plusDays(100));
        return q;
    }

    @Test
    @DisplayName("TC-R1: 同客户存在更新 SIM 额度时，STORY 查询必须命中 STORY 额度")
    void tcR1_hitsStoryWhenNewerSimExists() {
        CreditQuota olderStory = quota(101L, "CUST_HD", "PRODUCT", "WORKING_CAPITAL", "WORKING_CAPITAL",
                "ACTIVE", "CNY", "STORY", null);
        olderStory.setUpdatedTime(LocalDateTime.now().minusDays(5));

        CreditQuota newerSim = quota(202L, "CUST_HD", "PRODUCT", "WORKING_CAPITAL", "WORKING_CAPITAL",
                "ACTIVE", "CNY", "SIM", null);
        newerSim.setUpdatedTime(LocalDateTime.now());

        // 模拟 newerSim 排在列表首位
        when(creditQuotaMapper.selectByCustomerId("CUST_HD")).thenReturn(List.of(newerSim, olderStory));

        CreditQuota resolved = resolverSimDisabled.resolve(
                QuotaOpMode.NEW_OCCUPY, DataRealm.STORY, null, "CUST_HD", "WORKING_CAPITAL", "CNY");

        assertNotNull(resolved);
        assertEquals(101L, resolved.getQuotaId());
        assertEquals("STORY", resolved.getDataRealm());
    }

    @Test
    @DisplayName("TC-R1 (V003 回填前兼容): DEMO_ 前缀自动识别为 SIM")
    void tcR1_infersSimFromDemoPrefixWhenDataRealmNull() {
        CreditQuota demoSim = quota(186L, "CUST_HD", "PRODUCT", "DEMO_WORKING_CAPITAL", "WORKING_CAPITAL",
                "ACTIVE", "CNY", null, null);
        CreditQuota story = quota(101L, "CUST_HD", "PRODUCT", "WORKING_CAPITAL", "WORKING_CAPITAL",
                "ACTIVE", "CNY", null, null);
        when(creditQuotaMapper.selectByCustomerId("CUST_HD")).thenReturn(List.of(demoSim, story));

        CreditQuota resolved = resolverSimDisabled.resolve(
                QuotaOpMode.QUERY, DataRealm.STORY, null, "CUST_HD", "WORKING_CAPITAL", "CNY");

        assertEquals(101L, resolved.getQuotaId());
    }

    @Test
    @DisplayName("TC-R2: 产品不匹配时预检与占用同返 UQMS-B002 且不泄漏其他 quotaId，不兜底 GROUP")
    void tcR2_mismatchReturnsB002InBothPreflightAndOccupyWithoutLeak() {
        CreditQuota otherQuota = quota(999L, "CUST_A", "PRODUCT", "BANK_ACCEPTANCE", "BANK_ACCEPTANCE",
                "ACTIVE", "CNY", "STORY", null);
        CreditQuota groupQuota = quota(888L, "CUST_A", "GROUP", "WORKING_CAPITAL", "WORKING_CAPITAL",
                "ACTIVE", "CNY", "STORY", null);
        when(creditQuotaMapper.selectByCustomerId("CUST_A")).thenReturn(List.of(otherQuota, groupQuota));

        // 1. QuotaResolver 直接抛 UQMS-B002，且不包含其他 quotaId
        BusinessException ex = assertThrows(BusinessException.class, () ->
                resolverSimDisabled.resolve(QuotaOpMode.NEW_OCCUPY, DataRealm.STORY,
                        null, "CUST_A", "WORKING_CAPITAL", "CNY"));
        assertTrue(ex.getMessage().contains(UqmsErrorCode.B002.getCode()));
        assertFalse(ex.getMessage().contains("999"));
        assertFalse(ex.getMessage().contains("888"));

        // 2. 预检服务返回 BLOCK + UQMS-B002，且不泄漏其他 quotaId
        PreflightCheckService preflight = new PreflightCheckService();
        ReflectionTestUtils.setField(preflight, "creditQuotaMapper", creditQuotaMapper);
        ReflectionTestUtils.setField(preflight, "customerInfoMapper", customerInfoMapper);
        ReflectionTestUtils.setField(preflight, "quotaUsageDetailMapper", quotaUsageDetailMapper);
        ReflectionTestUtils.setField(preflight, "quotaResolver", resolverSimDisabled);

        PreflightCheckRequestDTO preReq = new PreflightCheckRequestDTO();
        preReq.setCustomerId("CUST_A");
        preReq.setProductType("WORKING_CAPITAL");
        preReq.setActionType("OCCUPY");
        preReq.setAmount(new BigDecimal("10000.00"));
        preReq.setRealm("STORY");

        PreflightCheckResponseDTO preResp = preflight.check(preReq);
        assertEquals(PreflightCheckService.STATUS_BLOCK, preResp.getDecision());
        assertNull(preResp.getQuotaId());
        assertTrue(preResp.getRules().stream().anyMatch(r -> UqmsErrorCode.B002.getCode().equals(r.getErrorCode())));
        assertTrue(preResp.getRules().stream().noneMatch(r -> r.getMessage() != null && r.getMessage().contains("999")));

        // 3. 占用服务返回 success=false + UQMS-B002，且不泄漏其他 quotaId
        UnifiedCreditServiceImpl unified = new UnifiedCreditServiceImpl();
        ReflectionTestUtils.setField(unified, "creditQuotaMapper", creditQuotaMapper);
        ReflectionTestUtils.setField(unified, "customerInfoMapper", customerInfoMapper);
        ReflectionTestUtils.setField(unified, "quotaUsageDetailMapper", quotaUsageDetailMapper);
        ReflectionTestUtils.setField(unified, "redissonClient", redissonClient);
        ReflectionTestUtils.setField(unified, "quotaResolver", resolverSimDisabled);

        QuotaRequestDTO occReq = new QuotaRequestDTO();
        occReq.setCustomerId("CUST_A");
        occReq.setQuotaType("WORKING_CAPITAL");
        occReq.setAmount(new BigDecimal("10000.00"));
        occReq.setRealm("STORY");

        QuotaResponseDTO occResp = unified.occupyQuota(occReq);
        assertFalse(occResp.isSuccess());
        assertTrue(occResp.getMessage().contains(UqmsErrorCode.B002.getCode()));
        assertFalse(occResp.getMessage().contains("999"));
        assertFalse(occResp.getMessage().contains("888"));
    }

    @Test
    @DisplayName("TC-R2: 存在多条同级候选额度时返回 UQMS-B003（额度不明确，请指定 quotaId）")
    void tcR2_multipleCandidatesReturnsB003() {
        CreditQuota q1 = quota(11L, "CUST_M", "PRODUCT", "WORKING_CAPITAL", "WORKING_CAPITAL",
                "ACTIVE", "CNY", "STORY", null);
        CreditQuota q2 = quota(12L, "CUST_M", "PRODUCT", "WORKING_CAPITAL", "WORKING_CAPITAL",
                "ACTIVE", "CNY", "STORY", null);
        when(creditQuotaMapper.selectByCustomerId("CUST_M")).thenReturn(List.of(q1, q2));

        BusinessException ex = assertThrows(BusinessException.class, () ->
                resolverSimDisabled.resolve(QuotaOpMode.NEW_OCCUPY, DataRealm.STORY,
                        null, "CUST_M", "WORKING_CAPITAL", "CNY"));
        assertTrue(ex.getMessage().contains(UqmsErrorCode.B003.getCode()));
        assertTrue(ex.getMessage().contains("quotaId"));
    }

    @Test
    @DisplayName("TC-R3: STORY 子节点父亲为 SIM 时直接报数据错误")
    void tcR3_crossRealmParentThrowsDataError() {
        CreditQuota simParent = quota(1L, "GRP_SIM", "GROUP", "GROUP_CREDIT", null,
                "ACTIVE", "CNY", "SIM", null);
        CreditQuota storyChild = quota(2L, "CUST_S", "PRODUCT", "WORKING_CAPITAL", "WORKING_CAPITAL",
                "ACTIVE", "CNY", "STORY", 1L);
        when(creditQuotaMapper.selectById(1L)).thenReturn(simParent);
        when(creditQuotaMapper.selectByCustomerId("CUST_S")).thenReturn(List.of(storyChild));

        BusinessException ex = assertThrows(BusinessException.class, () ->
                resolverSimDisabled.resolve(QuotaOpMode.NEW_OCCUPY, DataRealm.STORY,
                        null, "CUST_S", "WORKING_CAPITAL", "CNY"));
        assertTrue(ex.getMessage().contains(UqmsErrorCode.B003.getCode()));
        assertTrue(ex.getMessage().contains("跨数据域"));
    }

    @Test
    @DisplayName("TC-R3: 个人客户不可作为集团祖先额度")
    void tcR3_individualCustomerCannotBeGroupAncestor() {
        CreditQuota parentQuota = quota(10L, "IND_001", "GROUP", "GROUP_CREDIT", null,
                "ACTIVE", "CNY", "STORY", null);
        CreditQuota childQuota = quota(20L, "CORP_001", "PRODUCT", "WORKING_CAPITAL", "WORKING_CAPITAL",
                "ACTIVE", "CNY", "STORY", 10L);
        CustomerInfo personal = new CustomerInfo();
        personal.setCustomerId("IND_001");
        personal.setCustomerType("PERSONAL");

        when(creditQuotaMapper.selectById(10L)).thenReturn(parentQuota);
        when(customerInfoMapper.selectById("IND_001")).thenReturn(personal);
        when(creditQuotaMapper.selectByCustomerId("CORP_001")).thenReturn(List.of(childQuota));

        BusinessException ex = assertThrows(BusinessException.class, () ->
                resolverSimDisabled.resolve(QuotaOpMode.QUERY, DataRealm.STORY,
                        null, "CORP_001", "WORKING_CAPITAL", "CNY"));
        assertTrue(ex.getMessage().contains(UqmsErrorCode.B003.getCode()));
        assertTrue(ex.getMessage().contains("个人客户"));
    }

    @Test
    @DisplayName("TC-R3: opMode=RISK_REDUCE / PASSIVE_BOOK / QUERY 可正常命中 FROZEN / EXPIRED，仅 NEW_OCCUPY 限 ACTIVE")
    void tcR3_opModeAllowsFrozenAndExpiredForNonNewOccupy() {
        CreditQuota frozen = quota(31L, "CUST_F", "PRODUCT", "WORKING_CAPITAL", "WORKING_CAPITAL",
                "FROZEN", "CNY", "STORY", null);
        CreditQuota expired = quota(32L, "CUST_E", "PRODUCT", "WORKING_CAPITAL", "WORKING_CAPITAL",
                "EXPIRED", "CNY", "STORY", null);
        when(creditQuotaMapper.selectByCustomerId("CUST_F")).thenReturn(List.of(frozen));
        when(creditQuotaMapper.selectByCustomerId("CUST_E")).thenReturn(List.of(expired));

        // NEW_OCCUPY 不应命中 FROZEN / EXPIRED
        assertThrows(BusinessException.class, () ->
                resolverSimDisabled.resolve(QuotaOpMode.NEW_OCCUPY, DataRealm.STORY,
                        null, "CUST_F", "WORKING_CAPITAL", "CNY"));
        assertThrows(BusinessException.class, () ->
                resolverSimDisabled.resolve(QuotaOpMode.NEW_OCCUPY, DataRealm.STORY,
                        null, "CUST_E", "WORKING_CAPITAL", "CNY"));

        // RISK_REDUCE / PASSIVE_BOOK / QUERY 均可正常命中
        assertEquals(31L, resolverSimDisabled.resolve(
                QuotaOpMode.RISK_REDUCE, DataRealm.STORY, null, "CUST_F", "WORKING_CAPITAL", "CNY").getQuotaId());
        assertEquals(31L, resolverSimDisabled.resolve(
                QuotaOpMode.PASSIVE_BOOK, DataRealm.STORY, null, "CUST_F", "WORKING_CAPITAL", "CNY").getQuotaId());
        assertEquals(32L, resolverSimDisabled.resolve(
                QuotaOpMode.RISK_REDUCE, DataRealm.STORY, null, "CUST_E", "WORKING_CAPITAL", "CNY").getQuotaId());
        assertEquals(32L, resolverSimDisabled.resolve(
                QuotaOpMode.PASSIVE_BOOK, DataRealm.STORY, null, "CUST_E", "WORKING_CAPITAL", "CNY").getQuotaId());
        assertEquals(32L, resolverSimDisabled.resolve(
                QuotaOpMode.QUERY, DataRealm.STORY, null, "CUST_E", "WORKING_CAPITAL", "CNY").getQuotaId());
    }

    @Test
    @DisplayName("SIM 开关: uqms.sim.enabled=false 时拒绝任何 realm=SIM 的写入与预检请求")
    void simSwitchDisabledRejectsSimRequests() {
        BusinessException ex = assertThrows(BusinessException.class, () ->
                resolverSimDisabled.resolve(QuotaOpMode.QUERY, DataRealm.SIM,
                        null, "CUST_SIM", "WORKING_CAPITAL", "CNY"));
        assertEquals(403, ex.getCode());
        assertTrue(ex.getMessage().contains("uqms.sim.enabled=false"));

        // 预检拒绝
        PreflightCheckService preflight = new PreflightCheckService();
        ReflectionTestUtils.setField(preflight, "creditQuotaMapper", creditQuotaMapper);
        ReflectionTestUtils.setField(preflight, "customerInfoMapper", customerInfoMapper);
        ReflectionTestUtils.setField(preflight, "quotaUsageDetailMapper", quotaUsageDetailMapper);
        ReflectionTestUtils.setField(preflight, "quotaResolver", resolverSimDisabled);

        PreflightCheckRequestDTO preReq = new PreflightCheckRequestDTO();
        preReq.setCustomerId("CUST_SIM");
        preReq.setProductType("WORKING_CAPITAL");
        preReq.setActionType("OCCUPY");
        preReq.setAmount(new BigDecimal("10000.00"));
        preReq.setRealm("SIM");

        PreflightCheckResponseDTO preResp = preflight.check(preReq);
        assertEquals(PreflightCheckService.STATUS_BLOCK, preResp.getDecision());
        assertTrue(preResp.getRules().stream().anyMatch(r ->
                r.getMessage() != null && r.getMessage().contains("uqms.sim.enabled=false")));

        // 启用后允许命中 SIM
        CreditQuota simQuota = quota(501L, "CUST_SIM", "PRODUCT", "WORKING_CAPITAL", "WORKING_CAPITAL",
                "ACTIVE", "CNY", "SIM", null);
        when(creditQuotaMapper.selectByCustomerId("CUST_SIM")).thenReturn(List.of(simQuota));
        assertEquals(501L, resolverSimEnabled.resolve(
                QuotaOpMode.NEW_OCCUPY, DataRealm.SIM, null, "CUST_SIM", "WORKING_CAPITAL", "CNY").getQuotaId());
    }

    @Test
    @DisplayName("isExceeded: 支持 compareOp=GT/LT，为空时默认向后兼容 GT")
    void isExceededSupportsGtAndLtCompareOp() {
        UnifiedCreditServiceImpl unified = new UnifiedCreditServiceImpl();

        // 默认 null -> GT
        RiskMonitoringIndex defaultGt = new RiskMonitoringIndex();
        defaultGt.setIndexValue(new BigDecimal("85"));
        defaultGt.setThresholdValue(new BigDecimal("80"));
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(unified, "isExceeded", defaultGt));

        // 显式 GT
        RiskMonitoringIndex explicitGt = new RiskMonitoringIndex();
        explicitGt.setIndexValue(new BigDecimal("75"));
        explicitGt.setThresholdValue(new BigDecimal("80"));
        explicitGt.setCompareOp("GT");
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(unified, "isExceeded", explicitGt));

        // 显式 LT（如流动比率/利息保障倍数低于阈值即超限）
        RiskMonitoringIndex ltTriggered = new RiskMonitoringIndex();
        ltTriggered.setIndexValue(new BigDecimal("1.10"));
        ltTriggered.setThresholdValue(new BigDecimal("1.50"));
        ltTriggered.setCompareOp("LT");
        assertTrue((Boolean) ReflectionTestUtils.invokeMethod(unified, "isExceeded", ltTriggered));

        RiskMonitoringIndex ltSafe = new RiskMonitoringIndex();
        ltSafe.setIndexValue(new BigDecimal("2.00"));
        ltSafe.setThresholdValue(new BigDecimal("1.50"));
        ltSafe.setCompareOp("LT");
        assertFalse((Boolean) ReflectionTestUtils.invokeMethod(unified, "isExceeded", ltSafe));
    }

    @Test
    @DisplayName("带 quotaId 校验: 不存在报 UQMS-B002，客户不一致报 UQMS-B001")
    void quotaIdStrictValidation() {
        when(creditQuotaMapper.selectById(404L)).thenReturn(null);
        BusinessException notFound = assertThrows(BusinessException.class, () ->
                resolverSimDisabled.resolve(QuotaOpMode.QUERY, DataRealm.STORY,
                        404L, "CUST_1", null, null));
        assertTrue(notFound.getMessage().contains(UqmsErrorCode.B002.getCode()));

        CreditQuota existing = quota(55L, "CUST_OWNER", "PRODUCT", "WORKING_CAPITAL", "WORKING_CAPITAL",
                "ACTIVE", "CNY", "STORY", null);
        when(creditQuotaMapper.selectById(55L)).thenReturn(existing);
        BusinessException mismatch = assertThrows(BusinessException.class, () ->
                resolverSimDisabled.resolve(QuotaOpMode.QUERY, DataRealm.STORY,
                        55L, "CUST_OTHER", null, null));
        assertTrue(mismatch.getMessage().contains(UqmsErrorCode.B001.getCode()));
    }
}
