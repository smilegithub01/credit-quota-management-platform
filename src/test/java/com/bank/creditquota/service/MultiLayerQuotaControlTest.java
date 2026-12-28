package com.bank.creditquota.service;

import com.bank.creditquota.dto.GroupMemberQuotaDTO;
import com.bank.creditquota.dto.QuotaHierarchyDTO;
import com.bank.creditquota.dto.QuotaRequestDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.GroupRelationship;
import com.bank.creditquota.entity.QuotaUsageDetail;
import com.bank.creditquota.entity.SysParamConfig;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.GroupRelationshipMapper;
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
 * 多层额度管控体系核心测试：
 * 1) 共享上限三层架构 (GROUP -> CUSTOMER -> PRODUCT) 校验、级联占用/释放/预占/取消预占
 * 2) 上级冻结/停用/过期阻断下级操作，停用级联传播
 * 3) 集团额度分配：成员关系校验、单户比例上限校验、预分配模式不重复扣减父额度
 * 4) 父子额度调整边界校验 & 额度层级树与集团成员额度汇总查询
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MultiLayerQuotaControlTest {

    @Mock private CreditQuotaMapper creditQuotaMapper;
    @Mock private QuotaUsageDetailMapper quotaUsageDetailMapper;
    @Mock private GroupRelationshipMapper groupRelationshipMapper;
    @Mock private CustomerInfoMapper customerInfoMapper;
    @Mock private SysParamConfigMapper sysParamConfigMapper;
    @Mock private RedissonClient redissonClient;
    @Mock private RLock lock;

    @InjectMocks
    private UnifiedCreditServiceImpl service;

    @BeforeEach
    void setUp() {
        when(redissonClient.getLock(anyString())).thenReturn(lock);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(creditQuotaMapper.updateByIdWithVersion(any(CreditQuota.class))).thenReturn(1);
    }

    private CreditQuota buildQuota(Long id, String customerId, String type, String level, Long parentId,
                                   BigDecimal total, BigDecimal used, BigDecimal frozen, String status) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(id);
        q.setCustomerId(customerId);
        q.setQuotaType(type);
        q.setQuotaLevel(level);
        q.setParentQuotaId(parentId);
        q.setTotalQuota(total);
        q.setUsedQuota(used);
        q.setFrozenQuota(frozen);
        q.setAvailableQuota(total.subtract(used).subtract(frozen));
        q.setQuotaStatus(status);
        q.setCurrency("CNY");
        q.setEffectiveDate(LocalDateTime.now().minusDays(10));
        q.setExpireDate(LocalDateTime.now().plusDays(90));
        return q;
    }

    @Test
    void sharedCeilingThreeLayerOccupyAndReleaseShouldCascade() {
        CreditQuota group = buildQuota(1L, "GRP-1", "COMPREHENSIVE", "GROUP", null,
            new BigDecimal("1000"), BigDecimal.ZERO, BigDecimal.ZERO, "ACTIVE");
        CreditQuota customer = buildQuota(2L, "CUST-1", "COMPREHENSIVE", "CUSTOMER", 1L,
            new BigDecimal("600"), BigDecimal.ZERO, BigDecimal.ZERO, "ACTIVE");
        CreditQuota product = buildQuota(3L, "CUST-1", "WORKING_CAPITAL", "PRODUCT", 2L,
            new BigDecimal("400"), BigDecimal.ZERO, BigDecimal.ZERO, "ACTIVE");

        when(creditQuotaMapper.selectById(1L)).thenReturn(group);
        when(creditQuotaMapper.selectById(2L)).thenReturn(customer);
        when(creditQuotaMapper.selectById(3L)).thenReturn(product);
        when(quotaUsageDetailMapper.selectByQuotaId(anyLong())).thenReturn(Collections.emptyList());

        QuotaRequestDTO req = new QuotaRequestDTO();
        req.setQuotaId(3L);
        req.setAmount(new BigDecimal("150"));
        req.setReferenceId("TXN-ML-001");

        QuotaResponseDTO occupyResp = service.occupyQuota(req);
        assertTrue(occupyResp.isSuccess());
        assertEquals(new BigDecimal("150"), product.getUsedQuota());
        assertEquals(new BigDecimal("250"), product.getAvailableQuota());
        assertEquals(new BigDecimal("150"), customer.getUsedQuota());
        assertEquals(new BigDecimal("450"), customer.getAvailableQuota());
        assertEquals(new BigDecimal("150"), group.getUsedQuota());
        assertEquals(new BigDecimal("850"), group.getAvailableQuota());
        verify(quotaUsageDetailMapper, times(3)).insert(any(QuotaUsageDetail.class));

        // 释放 50，应同步级联恢复 3 层额度
        QuotaRequestDTO relReq = new QuotaRequestDTO();
        relReq.setQuotaId(3L);
        relReq.setAmount(new BigDecimal("50"));
        relReq.setReferenceId("TXN-ML-REL-001");

        QuotaResponseDTO relResp = service.releaseQuota(relReq);
        assertTrue(relResp.isSuccess());
        assertEquals(new BigDecimal("100"), product.getUsedQuota());
        assertEquals(new BigDecimal("100"), customer.getUsedQuota());
        assertEquals(new BigDecimal("100"), group.getUsedQuota());
        assertEquals(new BigDecimal("900"), group.getAvailableQuota());
    }

    @Test
    void sharedCeilingPreOccupyAndCancelShouldCascade() {
        CreditQuota group = buildQuota(1L, "GRP-1", "COMPREHENSIVE", "GROUP", null,
            new BigDecimal("1000"), BigDecimal.ZERO, BigDecimal.ZERO, "ACTIVE");
        CreditQuota child = buildQuota(2L, "CUST-1", "LOAN", "CUSTOMER", 1L,
            new BigDecimal("500"), BigDecimal.ZERO, BigDecimal.ZERO, "ACTIVE");

        when(creditQuotaMapper.selectById(1L)).thenReturn(group);
        when(creditQuotaMapper.selectById(2L)).thenReturn(child);
        when(quotaUsageDetailMapper.selectByQuotaId(anyLong())).thenReturn(Collections.emptyList());

        QuotaRequestDTO preReq = new QuotaRequestDTO();
        preReq.setQuotaId(2L);
        preReq.setAmount(new BigDecimal("200"));
        preReq.setReferenceId("PRE-ML-001");

        QuotaResponseDTO preResp = service.preOccupyQuota(preReq);
        assertTrue(preResp.isSuccess());
        assertEquals(new BigDecimal("200"), child.getFrozenQuota());
        assertEquals(new BigDecimal("300"), child.getAvailableQuota());
        assertEquals(new BigDecimal("200"), group.getFrozenQuota());
        assertEquals(new BigDecimal("800"), group.getAvailableQuota());

        QuotaResponseDTO cancelResp = service.cancelPreOccupiedQuota(preReq);
        assertTrue(cancelResp.isSuccess());
        assertEquals(BigDecimal.ZERO, child.getFrozenQuota());
        assertEquals(new BigDecimal("500"), child.getAvailableQuota());
        assertEquals(BigDecimal.ZERO, group.getFrozenQuota());
        assertEquals(new BigDecimal("1000"), group.getAvailableQuota());
    }

    @Test
    void inactiveOrInsufficientParentShouldBlockChildCheckAndOccupy() {
        CreditQuota inactiveGroup = buildQuota(1L, "GRP-1", "COMPREHENSIVE", "GROUP", null,
            new BigDecimal("1000"), BigDecimal.ZERO, BigDecimal.ZERO, "INACTIVE");
        CreditQuota child = buildQuota(2L, "CUST-1", "LOAN", "CUSTOMER", 1L,
            new BigDecimal("500"), BigDecimal.ZERO, BigDecimal.ZERO, "ACTIVE");

        when(creditQuotaMapper.selectById(1L)).thenReturn(inactiveGroup);
        when(creditQuotaMapper.selectById(2L)).thenReturn(child);
        when(quotaUsageDetailMapper.selectByQuotaId(anyLong())).thenReturn(Collections.emptyList());

        QuotaRequestDTO req = new QuotaRequestDTO();
        req.setQuotaId(2L);
        req.setAmount(new BigDecimal("100"));
        req.setReferenceId("TXN-BLOCK-1");

        assertFalse(service.checkQuota(req));
        QuotaResponseDTO detailResp = service.checkQuotaDetailed(req);
        assertFalse(detailResp.isSuccess());
        assertTrue(detailResp.getMessage().contains("上级额度"));

        QuotaResponseDTO occResp = service.occupyQuota(req);
        assertFalse(occResp.isSuccess());
        assertTrue(occResp.getMessage().contains("上级额度"));
        verify(creditQuotaMapper, never()).updateById(any());

        // 若父额度激活但可用不足（如剩余 50 < 子请求 100），同样阻断
        inactiveGroup.setQuotaStatus("ACTIVE");
        inactiveGroup.setAvailableQuota(new BigDecimal("50"));
        QuotaResponseDTO insuffResp = service.occupyQuota(req);
        assertFalse(insuffResp.isSuccess());
        assertTrue(insuffResp.getMessage().contains("可用额度不足"));
    }

    @Test
    void disableQuotaShouldCascadeToActiveChildren() {
        CreditQuota parent = buildQuota(1L, "GRP-1", "COMPREHENSIVE", "GROUP", null,
            new BigDecimal("1000"), BigDecimal.ZERO, BigDecimal.ZERO, "ACTIVE");
        CreditQuota child1 = buildQuota(2L, "CUST-1", "LOAN", "CUSTOMER", 1L,
            new BigDecimal("400"), BigDecimal.ZERO, BigDecimal.ZERO, "ACTIVE");
        CreditQuota grandChild = buildQuota(3L, "CUST-1", "ACCEPTANCE", "PRODUCT", 2L,
            new BigDecimal("200"), BigDecimal.ZERO, BigDecimal.ZERO, "ACTIVE");

        when(creditQuotaMapper.selectById(1L)).thenReturn(parent);
        when(creditQuotaMapper.selectByParentQuotaId(1L)).thenReturn(List.of(child1));
        when(creditQuotaMapper.selectByParentQuotaId(2L)).thenReturn(List.of(grandChild));
        when(creditQuotaMapper.selectByParentQuotaId(3L)).thenReturn(Collections.emptyList());

        QuotaRequestDTO req = new QuotaRequestDTO();
        req.setQuotaId(1L);
        req.setReferenceId("ADMIN-DISABLE-1");

        QuotaResponseDTO resp = service.disableQuota(req);
        assertTrue(resp.isSuccess());
        assertEquals("INACTIVE", parent.getQuotaStatus());
        assertEquals("INACTIVE", child1.getQuotaStatus());
        assertEquals("INACTIVE", grandChild.getQuotaStatus());
        verify(creditQuotaMapper, times(1)).updateByIdWithVersion(any(CreditQuota.class));
        verify(creditQuotaMapper, times(2)).updateById(any(CreditQuota.class));
    }

    @Test
    void distributeGroupQuotaShouldValidateRelationshipAndRatioLimit() {
        CreditQuota group = buildQuota(10L, "GRP-1", "COMPREHENSIVE", "GROUP", null,
            new BigDecimal("1000"), BigDecimal.ZERO, BigDecimal.ZERO, "ACTIVE");
        when(creditQuotaMapper.selectById(10L)).thenReturn(group);

        GroupRelationship rel = new GroupRelationship();
        rel.setParentCustomerId("GRP-1");
        rel.setChildCustomerId("SUB-1");
        rel.setStatus("ACTIVE");
        when(groupRelationshipMapper.selectByParentCustomerId("GRP-1")).thenReturn(List.of(rel));

        SysParamConfig ratioConfig = new SysParamConfig();
        ratioConfig.setParamCode("GROUP_QUOTA_RATIO_LIMIT");
        ratioConfig.setParamValue("0.8");
        ratioConfig.setStatus("ACTIVE");
        when(sysParamConfigMapper.selectByCode("GROUP_QUOTA_RATIO_LIMIT")).thenReturn(ratioConfig);
        when(creditQuotaMapper.selectByParentQuotaId(10L)).thenReturn(Collections.emptyList());

        // 1) 非成员客户应被拒绝
        QuotaRequestDTO nonMemberReq = new QuotaRequestDTO();
        nonMemberReq.setQuotaId(10L);
        nonMemberReq.setReferenceId("OUTSIDER-1");
        nonMemberReq.setAmount(new BigDecimal("100"));
        QuotaResponseDTO nonMemberResp = service.distributeGroupQuota(nonMemberReq);
        assertFalse(nonMemberResp.isSuccess());
        assertTrue(nonMemberResp.getMessage().contains("有效成员"));

        // 2) 超过单户 80% 比例上限应被拒绝 (900 > 800)
        QuotaRequestDTO overRatioReq = new QuotaRequestDTO();
        overRatioReq.setQuotaId(10L);
        overRatioReq.setReferenceId("SUB-1");
        overRatioReq.setAmount(new BigDecimal("900"));
        QuotaResponseDTO overRatioResp = service.distributeGroupQuota(overRatioReq);
        assertFalse(overRatioResp.isSuccess());
        assertTrue(overRatioResp.getMessage().contains("最高比例限制"));

        // 3) 合法成员且在比例内应分配成功
        QuotaRequestDTO validReq = new QuotaRequestDTO();
        validReq.setQuotaId(10L);
        validReq.setReferenceId("SUB-1");
        validReq.setAmount(new BigDecimal("500"));
        QuotaResponseDTO validResp = service.distributeGroupQuota(validReq);
        assertTrue(validResp.isSuccess());
        assertEquals(new BigDecimal("500"), group.getUsedQuota());
        assertEquals(new BigDecimal("500"), group.getAvailableQuota());
    }

    @Test
    void preAllocatedSubQuotaOccupyShouldNotDoubleDeductParent() {
        CreditQuota group = buildQuota(10L, "GRP-1", "COMPREHENSIVE", "GROUP", null,
            new BigDecimal("1000"), new BigDecimal("500"), BigDecimal.ZERO, "ACTIVE");
        CreditQuota sub = buildQuota(11L, "SUB-1", "COMPREHENSIVE", "PRODUCT", 10L,
            new BigDecimal("500"), BigDecimal.ZERO, BigDecimal.ZERO, "ACTIVE");

        QuotaUsageDetail distDetail = new QuotaUsageDetail();
        distDetail.setQuotaId(11L);
        distDetail.setBusinessType("GROUP_QUOTA_DISTRIBUTE");

        when(creditQuotaMapper.selectById(10L)).thenReturn(group);
        when(creditQuotaMapper.selectById(11L)).thenReturn(sub);
        when(quotaUsageDetailMapper.selectByQuotaId(11L)).thenReturn(List.of(distDetail));

        QuotaRequestDTO req = new QuotaRequestDTO();
        req.setQuotaId(11L);
        req.setAmount(new BigDecimal("200"));
        req.setReferenceId("TXN-SUB-1");

        QuotaResponseDTO resp = service.occupyQuota(req);
        assertTrue(resp.isSuccess());
        assertEquals(new BigDecimal("200"), sub.getUsedQuota());
        assertEquals(new BigDecimal("300"), sub.getAvailableQuota());
        // 父额度已用保持 500，不被重复扣减
        assertEquals(new BigDecimal("500"), group.getUsedQuota());
        assertEquals(new BigDecimal("500"), group.getAvailableQuota());
    }

    @Test
    void adjustQuotaShouldEnforceParentAndUsedBounds() {
        CreditQuota parent = buildQuota(1L, "GRP-1", "COMPREHENSIVE", "GROUP", null,
            new BigDecimal("1000"), BigDecimal.ZERO, BigDecimal.ZERO, "ACTIVE");
        CreditQuota sharedChild = buildQuota(2L, "CUST-1", "LOAN", "CUSTOMER", 1L,
            new BigDecimal("600"), new BigDecimal("200"), new BigDecimal("100"), "ACTIVE");

        when(creditQuotaMapper.selectById(1L)).thenReturn(parent);
        when(creditQuotaMapper.selectById(2L)).thenReturn(sharedChild);
        when(quotaUsageDetailMapper.selectByQuotaId(2L)).thenReturn(Collections.emptyList());

        // 1) 调增超过父额度总额度 (600 + 500 = 1100 > 1000) -> 拒绝
        QuotaRequestDTO overParent = new QuotaRequestDTO();
        overParent.setQuotaId(2L);
        overParent.setAmount(new BigDecimal("500"));
        QuotaResponseDTO r1 = service.adjustQuota(overParent);
        assertFalse(r1.isSuccess());
        assertTrue(r1.getMessage().contains("父额度总额度"));

        // 2) 调减低于已用+冻结 (600 - 350 = 250 < 200+100=300) -> 拒绝
        QuotaRequestDTO belowUsed = new QuotaRequestDTO();
        belowUsed.setQuotaId(2L);
        belowUsed.setAmount(new BigDecimal("-350"));
        QuotaResponseDTO r2 = service.adjustQuota(belowUsed);
        assertFalse(r2.isSuccess());
        assertTrue(r2.getMessage().contains("已用与冻结额度之和"));
    }

    @Test
    void hierarchyAndGroupMemberQueriesShouldReturnStructuredData() {
        CreditQuota group = buildQuota(1L, "GRP-1", "COMPREHENSIVE", "GROUP", null,
            new BigDecimal("1000"), new BigDecimal("200"), BigDecimal.ZERO, "ACTIVE");
        CreditQuota child = buildQuota(2L, "SUB-1", "LOAN", "CUSTOMER", 1L,
            new BigDecimal("400"), new BigDecimal("100"), BigDecimal.ZERO, "ACTIVE");

        CustomerInfo grpInfo = new CustomerInfo();
        grpInfo.setCustomerId("GRP-1");
        grpInfo.setCustomerName("测试集团");
        CustomerInfo subInfo = new CustomerInfo();
        subInfo.setCustomerId("SUB-1");
        subInfo.setCustomerName("测试子公司");

        when(creditQuotaMapper.selectById(1L)).thenReturn(group);
        when(creditQuotaMapper.selectById(2L)).thenReturn(child);
        when(creditQuotaMapper.selectByParentQuotaId(1L)).thenReturn(List.of(child));
        when(creditQuotaMapper.selectByParentQuotaId(2L)).thenReturn(Collections.emptyList());
        when(quotaUsageDetailMapper.selectByQuotaId(anyLong())).thenReturn(Collections.emptyList());
        when(customerInfoMapper.selectById("GRP-1")).thenReturn(grpInfo);
        when(customerInfoMapper.selectById("SUB-1")).thenReturn(subInfo);

        QuotaHierarchyDTO hierarchy = service.getQuotaHierarchy(2L);
        assertNotNull(hierarchy);
        assertEquals(1, hierarchy.getAncestors().size());
        assertEquals(1L, hierarchy.getAncestors().get(0).getQuotaId());
        assertEquals("SHARED_CEILING", hierarchy.getAllocationMode());
        assertEquals(1, hierarchy.getTree().getChildren().size());
        assertEquals("测试子公司", hierarchy.getTree().getChildren().get(0).getCustomerName());

        GroupRelationship rel = new GroupRelationship();
        rel.setParentCustomerId("GRP-1");
        rel.setChildCustomerId("SUB-1");
        rel.setRelationshipType("CONTROL");
        rel.setControlRatio(80.0);
        rel.setStatus("ACTIVE");
        when(groupRelationshipMapper.selectByParentCustomerId("GRP-1")).thenReturn(List.of(rel));
        // 仅成员行在账本中时，父级缺失，成员可独立计入。
        when(creditQuotaMapper.selectAll()).thenReturn(List.of(child));

        QuotaResponseDTO memberResp = service.getGroupMemberQuotas("GRP-1");
        assertTrue(memberResp.isSuccess());
        assertEquals(new BigDecimal("400.00"), memberResp.getTotalAmount());
        @SuppressWarnings("unchecked")
        List<GroupMemberQuotaDTO> members = (List<GroupMemberQuotaDTO>) memberResp.getData();
        assertEquals(1, members.size());
        assertEquals("测试子公司", members.get(0).getCustomerName());
        assertEquals(new BigDecimal("300.00"), members.get(0).getAvailableQuota());

        // 父级存在时仍保留单笔余额，但客户、成员贡献及集团总额都不能重复计入。
        when(creditQuotaMapper.selectAll()).thenReturn(List.of(group, child));
        assertEquals(new BigDecimal("0.00"), service.getTotalQuotaInfo("SUB-1").getTotalAmount());
        assertEquals(new BigDecimal("1000.00"), service.getGroupTotalQuotaInfo("GRP-1").getTotalAmount());
        var withParent = service.getGroupMemberQuotas("GRP-1");
        assertEquals(new BigDecimal("0.00"), withParent.getTotalAmount());
        var detail = ((GroupMemberQuotaDTO) ((List<?>) withParent.getData()).get(0)).getQuotas().get(0);
        assertEquals("CHILD_DUPLICATE", detail.getExclusionReason());
        assertEquals(new BigDecimal("300.00"), detail.getAvailableQuota());
    }
}
