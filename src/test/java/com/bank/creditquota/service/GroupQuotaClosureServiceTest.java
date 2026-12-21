package com.bank.creditquota.service;

import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.GroupRelationship;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.GroupRelationshipMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

class GroupQuotaClosureServiceTest {

    private CustomerInfoMapper customerInfoMapper;
    private GroupRelationshipMapper groupRelationshipMapper;
    private CreditQuotaMapper creditQuotaMapper;
    private GroupSharedLimitService groupSharedLimitService;
    private GroupQuotaClosureService service;

    @BeforeEach
    void setUp() {
        customerInfoMapper = Mockito.mock(CustomerInfoMapper.class);
        groupRelationshipMapper = Mockito.mock(GroupRelationshipMapper.class);
        creditQuotaMapper = Mockito.mock(CreditQuotaMapper.class);
        groupSharedLimitService = new GroupSharedLimitService(creditQuotaMapper, customerInfoMapper, null, true);
        service = new GroupQuotaClosureService(
                customerInfoMapper, groupRelationshipMapper, creditQuotaMapper, groupSharedLimitService);
    }

    @Test
    void individualCustomerCannotBeGroupParentOnAttach() {
        CustomerInfo child = new CustomerInfo();
        child.setCustomerId("CUST_ENT_1");
        child.setCustomerName("测试企业甲");
        child.setCustomerType("ENTERPRISE");

        CustomerInfo person = new CustomerInfo();
        person.setCustomerId("CUST_PER_1");
        person.setCustomerName("张三");
        person.setCustomerType("INDIVIDUAL");

        when(customerInfoMapper.selectById("CUST_ENT_1")).thenReturn(child);
        when(customerInfoMapper.selectById("CUST_PER_1")).thenReturn(person);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.attachOrDetachMember("CUST_ENT_1", "CUST_PER_1", "CONTROL", 100.0));
        assertTrue(ex.getMessage().contains("个人客户"));
    }

    @Test
    void individualCustomerBlockedForGroupLevelQuota() {
        CustomerInfo person = new CustomerInfo();
        person.setCustomerId("CUST_PER_1");
        person.setCustomerName("张三");
        person.setCustomerType("INDIVIDUAL");
        when(customerInfoMapper.selectById("CUST_PER_1")).thenReturn(person);

        Map<String, Object> res = service.validateGroupQuota("CUST_PER_1", "GROUP", null, BigDecimal.ZERO);
        assertEquals(false, res.get("allowed"));
        assertTrue(String.valueOf(res.get("message")).contains("个人客户"));
    }

    @Test
    void memberExposureExceedingGroupLimitIsHardBlocked() {
        CustomerInfo grp = new CustomerInfo();
        grp.setCustomerId("DEMO_GRP_HDCG");
        grp.setCustomerName("华东建设集团（演练）");
        grp.setCustomerType("GROUP");
        when(customerInfoMapper.selectById("DEMO_GRP_HDCG")).thenReturn(grp);

        CreditQuota root = new CreditQuota();
        root.setQuotaId(100L);
        root.setCustomerId("DEMO_GRP_HDCG");
        root.setQuotaLevel("GROUP");
        root.setTotalQuota(new BigDecimal("500000000.00"));
        root.setExposureLimitAmt(new BigDecimal("500000000.00"));
        root.setUsedQuota(BigDecimal.ZERO);

        CreditQuota m1 = new CreditQuota();
        m1.setQuotaId(101L);
        m1.setParentQuotaId(100L);
        m1.setCustomerId("DEMO_HDCG_SUB1");
        m1.setQuotaLevel("CUSTOMER");
        m1.setUsedQuota(new BigDecimal("300000000.00"));

        CreditQuota m2 = new CreditQuota();
        m2.setQuotaId(102L);
        m2.setParentQuotaId(100L);
        m2.setCustomerId("DEMO_HDCG_SUB2");
        m2.setQuotaLevel("CUSTOMER");
        m2.setUsedQuota(new BigDecimal("180000000.00"));

        when(creditQuotaMapper.selectById(100L)).thenReturn(root);
        when(creditQuotaMapper.selectByParentQuotaId(100L)).thenReturn(List.of(m1, m2));
        when(creditQuotaMapper.selectByParentQuotaId(101L)).thenReturn(List.of());
        when(creditQuotaMapper.selectByParentQuotaId(102L)).thenReturn(List.of());

        Map<String, Object> blocked = service.validateGroupQuota("DEMO_HDCG_SUB2", "CUSTOMER", 100L, new BigDecimal("50000000.00"));
        assertEquals(false, blocked.get("allowed"));
        assertTrue(String.valueOf(blocked.get("message")).contains("集团总限额超限拦截"));

        Map<String, Object> allowed = service.validateGroupQuota("DEMO_HDCG_SUB2", "CUSTOMER", 100L, new BigDecimal("10000000.00"));
        assertEquals(true, allowed.get("allowed"));
    }

    @Test
    void buildCustomerRoleMapDistinguishesGroupMemberSingle() {
        CustomerInfo grp = new CustomerInfo();
        grp.setCustomerId("DEMO_GRP_HDCG");
        grp.setCustomerName("华东建设集团（演练）");
        grp.setCustomerType("GROUP");

        CustomerInfo mem = new CustomerInfo();
        mem.setCustomerId("DEMO_HDCG_SUB1");
        mem.setCustomerName("华东建工一局");
        mem.setCustomerType("ENTERPRISE");

        CustomerInfo single = new CustomerInfo();
        single.setCustomerId("CUST_SINGLE");
        single.setCustomerName("独立客户");
        single.setCustomerType("ENTERPRISE");

        GroupRelationship rel = new GroupRelationship();
        rel.setParentCustomerId("DEMO_GRP_HDCG");
        rel.setChildCustomerId("DEMO_HDCG_SUB1");
        rel.setRelationshipType("CONTROL");
        rel.setControlRatio(100.0);
        rel.setStatus("ACTIVE");

        when(customerInfoMapper.selectAll()).thenReturn(List.of(grp, mem, single));
        when(groupRelationshipMapper.selectAll()).thenReturn(List.of(rel));

        Map<String, Map<String, Object>> roles = service.buildCustomerRoleMap(true);
        assertEquals("GROUP", roles.get("DEMO_GRP_HDCG").get("groupRole"));
        assertEquals("MEMBER", roles.get("DEMO_HDCG_SUB1").get("groupRole"));
        assertEquals("DEMO_GRP_HDCG", roles.get("DEMO_HDCG_SUB1").get("parentGroupId"));
        assertEquals("SINGLE", roles.get("CUST_SINGLE").get("groupRole"));
    }
}
