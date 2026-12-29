package com.bank.creditquota.service;

import com.bank.creditquota.controller.UnifiedCreditController;
import com.bank.creditquota.service.impl.UnifiedCreditServiceImpl;
import com.bank.creditquota.dto.ExpiringQuotaItem;
import com.bank.creditquota.dto.PreflightCandidateDTO;
import com.bank.creditquota.dto.PreflightCheckRequestDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import com.bank.creditquota.dto.PreflightLayerResultDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.GroupRelationship;
import com.bank.creditquota.mapper.ApprovalActionMapper;
import com.bank.creditquota.mapper.ApprovalProcessMapper;
import com.bank.creditquota.mapper.CreditApplicationMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.GroupRelationshipMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import com.bank.creditquota.mapper.RiskMonitoringIndexMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Batch 5 PR-1 正确性验收测试：
 * 1. A. 总额单源（工作台 / 台账汇总 / 多维视图严格相等，CUT22 停用行贡献为 0，filterBasis 可复算）；
 * 2. C. 预检单口径（PRODUCT#3 在顶层 / layerResults / hierarchyTrace / candidates 中可用额严格一致，保证金敞口=名义-缓释）；
 * 3. D. 生命周期同过滤（仅计 ACTIVE 且未到期行，与台账过滤口径严格一致）。
 */
class Batch5CorrectnessTest {

    private static final LocalDate TODAY = LocalDate.now();

    @Test
    @SuppressWarnings("unchecked")
    void totalsAreIdenticalAcrossDashboardLedgerAndDataViews_cut22ContributesZero() {
        CreditQuota groupL1 = quota(10L, null, "GRP01", "GROUP", "CREDIT_LINE",
                "ACTIVE", "1000000000.00", "200000000.00", "0.00", "50000000.00", TODAY.plusDays(90));
        CreditQuota childL3 = quota(11L, 10L, "MEM01", "CUSTOMER", "CREDIT_LINE",
                "ACTIVE", "600000000.00", "150000000.00", "0.00", "10000000.00", TODAY.plusDays(90));
        CreditQuota singleL3 = quota(20L, null, "CUST02", "CUSTOMER", "CREDIT_LINE",
                "ACTIVE", "500000000.00", "100000000.00", "20000000.00", "30000000.00", TODAY.plusDays(90));
        CreditQuota cut22Inactive = quota(22L, null, "CUT22", "CUSTOMER", "CREDIT_LINE",
                "INACTIVE", "550000000.00", "100000000.00", "0.00", "0.00", TODAY.plusDays(90));
        CreditQuota frozenRow = quota(23L, null, "CUST03", "PRODUCT", "TRADE_FINANCE",
                "FROZEN", "100000000.00", "10000000.00", "0.00", "0.00", TODAY.plusDays(90));
        CreditQuota expiredRow = quota(24L, null, "CUST04", "PRODUCT", "TRADE_FINANCE",
                "ACTIVE", "80000000.00", "20000000.00", "0.00", "0.00", TODAY.minusDays(5));

        List<CreditQuota> all = List.of(groupL1, childL3, singleL3, cut22Inactive, frozenRow, expiredRow);

        CustomerInfoMapper customerMapper = mock(CustomerInfoMapper.class);
        CreditQuotaMapper quotaMapper = mock(CreditQuotaMapper.class);
        ApprovalProcessMapper approvalMapper = mock(ApprovalProcessMapper.class);
        RiskWarningMapper warningMapper = mock(RiskWarningMapper.class);
        RiskMonitoringIndexMapper indexMapper = mock(RiskMonitoringIndexMapper.class);
        QuotaUsageDetailMapper usageMapper = mock(QuotaUsageDetailMapper.class);
        CreditApplicationMapper appMapper = mock(CreditApplicationMapper.class);
        GroupRelationshipMapper groupRelMapper = mock(GroupRelationshipMapper.class);
        UnifiedCreditService unifiedCreditService = mock(UnifiedCreditService.class);

        when(quotaMapper.selectAll()).thenReturn(all);
        when(quotaMapper.selectByCustomerId("GRP01")).thenReturn(List.of(groupL1));
        when(quotaMapper.selectByCustomerId("MEM01")).thenReturn(List.of(childL3));
        when(quotaMapper.selectByCustomerId("CUST02")).thenReturn(List.of(singleL3));
        when(quotaMapper.selectByCustomerId("CUT22")).thenReturn(List.of(cut22Inactive));
        when(quotaMapper.selectByCustomerId("CUST03")).thenReturn(List.of(frozenRow));
        when(quotaMapper.selectByCustomerId("CUST04")).thenReturn(List.of(expiredRow));
        when(customerMapper.selectAll()).thenReturn(List.of(
                cust("GRP01", "GROUP"), cust("MEM01", "CORP"), cust("CUST02", "CORP"),
                cust("CUT22", "CORP"), cust("CUST03", "CORP"), cust("CUST04", "CORP")));
        when(approvalMapper.selectAll()).thenReturn(List.of());
        when(warningMapper.selectAll()).thenReturn(List.of());
        when(indexMapper.selectAll()).thenReturn(List.of());
        when(appMapper.selectAll()).thenReturn(List.of());
        when(appMapper.selectByCustomerId(org.mockito.ArgumentMatchers.anyString())).thenReturn(List.of());
        when(usageMapper.countAll()).thenReturn(0L);
        GroupRelationship rel = new GroupRelationship();
        rel.setParentCustomerId("GRP01");
        rel.setChildCustomerId("MEM01");
        rel.setStatus("ACTIVE");
        when(groupRelMapper.selectAll()).thenReturn(List.of(rel));
        when(unifiedCreditService.getAllCreditQuotas()).thenReturn(all);

        DashboardService dashboardService = new DashboardService(
                customerMapper, quotaMapper, approvalMapper, warningMapper, indexMapper, usageMapper);
        Map<String, Object> dash = dashboardService.summary();

        UnifiedCreditController quotaController = new UnifiedCreditController();
        ReflectionTestUtils.setField(quotaController, "unifiedCreditService", unifiedCreditService);
        Map<String, Object> ledger = quotaController.getCreditQuotasSummary().getBody();
        assertNotNull(ledger);

        DataViewService dataViewService = new DataViewService();
        ReflectionTestUtils.setField(dataViewService, "customerInfoMapper", customerMapper);
        ReflectionTestUtils.setField(dataViewService, "creditApplicationMapper", appMapper);
        ReflectionTestUtils.setField(dataViewService, "creditQuotaMapper", quotaMapper);
        ReflectionTestUtils.setField(dataViewService, "groupRelationshipMapper", groupRelMapper);
        ReflectionTestUtils.setField(dataViewService, "quotaUsageDetailMapper", usageMapper);
        Map<String, Object> layers = dataViewService.layers(true);
        Map<String, Object> layersSummary = (Map<String, Object>) layers.get("summary");
        List<Map<String, Object>> customerRows = (List<Map<String, Object>>) layers.get("customers");
        Map<String, Object> cut22 = customerRows.stream().filter(r -> "CUT22".equals(r.get("customerId")))
                .findFirst().orElseThrow();
        assertEquals(new BigDecimal("0.00"), cut22.get("totalQuota"));
        assertEquals(new BigDecimal("0.00"), cut22.get("availableQuota"));

        UnifiedCreditServiceImpl service = new UnifiedCreditServiceImpl();
        ReflectionTestUtils.setField(service, "creditQuotaMapper", quotaMapper);
        var page = service.pageQuotas(1, 10, null, null, null);
        assertEquals(ledger, page.getSummary());
        assertEquals(ledger, page.getPageSummary());
        assertEquals(ledger.get("filterBasis"), page.getFilterBasis());
        assertEquals(List.of(10L, 20L), page.getList().stream().filter(CreditQuota::getIncludedInTotal)
                .map(CreditQuota::getQuotaId).toList());
        assertEquals("INACTIVE", page.getList().get(3).getExclusionReason());
        assertEquals(new BigDecimal("550000000.00"), page.getList().get(3).getTotalQuota());
        assertEquals(new BigDecimal("0.00"), page.getList().get(3).getAvailableQuota());

        // 每页仅有一行时仍然按全账本去重，所有页相加可复算汇总。
        for (String field : List.of("totalQuota", "usedQuota", "frozenQuota", "availableQuota")) {
            BigDecimal sum = BigDecimal.ZERO;
            for (int i = 0; i < all.size(); i++) {
                var one = service.pageQuotas(i + 1, 1, null, null, null);
                BigDecimal amount = (BigDecimal) one.getPageSummary().get(field);
                if (!one.getList().get(0).getIncludedInTotal()) assertEquals(0, amount.signum());
                sum = sum.add(amount);
            }
            assertEquals(ledger.get(field), sum);
        }
        var member = service.pageQuotas(1, 10, "MEM01", null, null);
        assertEquals("CHILD_DUPLICATE", member.getList().get(0).getExclusionReason());
        assertEquals(new BigDecimal("0.00"), member.getPageSummary().get("totalQuota"));
        assertEquals(ledger, member.getSummary());
        Map<String, Object> groupsResp = dataViewService.groups(true);

        // 预期仅计 groupL1 (10亿) + singleL3 (5亿) = 15亿；CUT22(5.5亿)/FROZEN(1亿)/EXPIRED(0.8亿)/childL3(6亿)均贡献为 0
        BigDecimal expectedTotal = new BigDecimal("1500000000.00");
        // exposure: groupL1 2亿 + singleL3 (1亿 - 0.2亿) = 2.8亿
        BigDecimal expectedUsed = new BigDecimal("280000000.00");
        // frozen: groupL1 0.5亿 + singleL3 0.3亿 = 0.8亿
        BigDecimal expectedFrozen = new BigDecimal("80000000.00");
        // available: 15亿 - 2.8亿 - 0.8亿 = 11.4亿
        BigDecimal expectedAvail = new BigDecimal("1140000000.00");

        for (Map<String, Object> m : List.of(dash, ledger, layersSummary, groupsResp, page.getPageSummary())) {
            assertEquals(expectedTotal, m.get("totalQuota"));
            assertEquals(expectedUsed, m.get("usedQuota"));
            assertEquals(expectedFrozen, m.get("frozenQuota"));
            assertEquals(expectedAvail, m.get("availableQuota"));
            assertEquals(new BigDecimal("730000000.00"), m.get("excludedInactiveLimit"));

            Map<String, Object> basis = (Map<String, Object>) m.get("filterBasis");
            assertNotNull(basis);
            int totalRows = (int) basis.get("totalRowCount");
            int included = (int) basis.get("includedRowCount");
            int excluded = (int) basis.get("excludedRowCount");
            assertEquals(6, totalRows);
            assertEquals(2, included);
            assertEquals(4, excluded);
            assertEquals(totalRows, included + excluded);
            Map<String, Integer> byReason = (Map<String, Integer>) basis.get("excludedByReason");
            assertEquals(1, byReason.get(CanonicalTotalService.REASON_INACTIVE));
            assertEquals(1, byReason.get(CanonicalTotalService.REASON_FROZEN));
            assertEquals(1, byReason.get(CanonicalTotalService.REASON_EXPIRED));
            assertEquals(1, byReason.get(CanonicalTotalService.REASON_CHILD_DUPLICATE));
            assertEquals(excluded, byReason.values().stream().mapToInt(Integer::intValue).sum());
        }
    }

    @Test
    void preflightUsesSingleCanonicalAvailableExposureForProduct3AndMarginFormula() {
        // PRODUCT#3: limit=30M, nominal=8M, mitigant=0, frozen=1M -> canonical available = 21M
        // 故意写入过期/脏列 availableQuota=22M、availableExposure=14M，验证全部输出统一归一到 21M
        CreditQuota product3 = quota(3L, null, "CUST0001", "PRODUCT", "TRADE_FINANCE",
                "ACTIVE", "30000000.00", "8000000.00", "0.00", "1000000.00", TODAY.plusDays(60));
        product3.setAvailableQuota(new BigDecimal("22000000.00"));
        product3.setAvailableExposure(new BigDecimal("14000000.00"));
        product3.setExposureLimitAmt(new BigDecimal("30000000.00"));
        product3.setDataRealm("STORY");

        CreditQuotaMapper quotaMapper = mock(CreditQuotaMapper.class);
        when(quotaMapper.selectById(3L)).thenReturn(product3);
        when(quotaMapper.selectByCustomerId("CUST0001")).thenReturn(List.of(product3));

        PreflightCheckService service = new PreflightCheckService();
        ReflectionTestUtils.setField(service, "creditQuotaMapper", quotaMapper);
        ReflectionTestUtils.setField(service, "quotaResolver",
                new QuotaResolver(quotaMapper, mock(CustomerInfoMapper.class), false));

        PreflightCheckRequestDTO req = new PreflightCheckRequestDTO();
        req.setQuotaId(3L);
        req.setCustomerId("CUST0001");
        req.setProductType("TRADE_FINANCE");
        req.setActionType("OCCUPY");
        req.setAmount(new BigDecimal("30000000.00"));
        req.setMarginAmount(new BigDecimal("1000000.00"));
        req.setRealm("STORY");

        PreflightCheckResponseDTO resp = service.check(req);

        // 保证金敞口严格 = 名义 30M - 低风险缓释 1M = 29M
        assertEquals(new BigDecimal("29000000.00"), resp.getCnyExposureAmount());

        // PRODUCT#3 三处可用额严格统一为 21,000,000.00
        BigDecimal canonicalAvail = new BigDecimal("21000000.00");
        assertEquals(canonicalAvail, resp.getAvailableExposure());
        assertEquals(canonicalAvail, resp.getEffectiveAvailableExposure());

        PreflightLayerResultDTO productLayer = resp.getLayerResults().stream()
                .filter(l -> PreflightLayerEvaluator.LAYER_PRODUCT.equals(l.getLayerCode()))
                .findFirst()
                .orElseThrow();
        assertEquals(canonicalAvail, productLayer.getAvailable());

        PreflightCheckResponseDTO.HierarchyTraceNode targetNode = resp.getHierarchyTrace().stream()
                .filter(PreflightCheckResponseDTO.HierarchyTraceNode::isTargetNode)
                .findFirst()
                .orElseThrow();
        assertEquals(canonicalAvail, targetNode.getAvailableQuota());
        assertEquals(new BigDecimal("29000000.00"), targetNode.getRequestedExposure());
        assertEquals(new BigDecimal("0.00"), targetNode.getMitigantDeducted());

        List<PreflightCandidateDTO> candidates = PreflightLayerEvaluator.buildCandidates(
                List.of(product3), "TRADE_FINANCE", TODAY);
        assertEquals(1, candidates.size());
        assertEquals(canonicalAvail, candidates.get(0).getAvailable());
    }

    @Test
    void lifecycleExpiringListUsesSameActiveFilterAsLedger() {
        CreditQuota activeIn10 = quota(1L, null, "C1", "PRODUCT", "WORKING_CAPITAL",
                "ACTIVE", "30000000.00", "8000000.00", "0.00", "1000000.00", TODAY.plusDays(10));
        CreditQuota frozenIn5 = quota(2L, null, "C2", "PRODUCT", "WORKING_CAPITAL",
                "FROZEN", "10000000.00", "0.00", "0.00", "0.00", TODAY.plusDays(5));
        CreditQuota inactiveIn5 = quota(3L, null, "C3", "PRODUCT", "WORKING_CAPITAL",
                "INACTIVE", "10000000.00", "0.00", "0.00", "0.00", TODAY.plusDays(5));
        CreditQuota disabledIn5 = quota(4L, null, "C4", "PRODUCT", "WORKING_CAPITAL",
                "DISABLED", "10000000.00", "0.00", "0.00", "0.00", TODAY.plusDays(5));
        CreditQuota closedIn5 = quota(5L, null, "C5", "PRODUCT", "WORKING_CAPITAL",
                "CLOSED", "10000000.00", "0.00", "0.00", "0.00", TODAY.plusDays(5));
        CreditQuota expiredPast = quota(6L, null, "C6", "PRODUCT", "WORKING_CAPITAL",
                "ACTIVE", "10000000.00", "0.00", "0.00", "0.00", TODAY.minusDays(1));

        CreditQuota child = quota(7L, 1L, "C1", "PRODUCT", "WORKING_CAPITAL",
                "ACTIVE", "10000000", "0", "0", "0", TODAY.plusDays(5));
        CreditQuotaMapper quotaMapper = mock(CreditQuotaMapper.class);
        when(quotaMapper.selectAll()).thenReturn(List.of(
                activeIn10, frozenIn5, inactiveIn5, disabledIn5, closedIn5, expiredPast, child));

        TempLimitService tempLimitService = new TempLimitService(
                quotaMapper, mock(ApprovalActionMapper.class), mock(CreditNodeLockMapper.class));
        List<ExpiringQuotaItem> items = tempLimitService.getExpiringQuotas(30, TODAY);

        assertEquals(1, items.size());
        assertEquals(1L, items.get(0).getQuotaId());
        assertEquals(new BigDecimal("21000000.00"), items.get(0).getAvailableQuota());
    }

    @Test
    @SuppressWarnings("unchecked")
    void product3UsesLedgerBalanceInTreeDrilldownGroupMemberAndProduct() {
        CreditQuota q = quota(3L, null, "C1", "PRODUCT", "TRADE_FINANCE", "ACTIVE",
                "30000000", "9000000", "1000000", "1000000", TODAY);
        q.setUsedQuota(new BigDecimal("9000000"));
        q.setAvailableQuota(new BigDecimal("22000000"));
        q.setAvailableExposure(new BigDecimal("14000000"));
        var mapper = mock(CreditQuotaMapper.class);
        when(mapper.selectAll()).thenReturn(List.of(q));
        when(mapper.selectById(3L)).thenReturn(q);
        when(mapper.selectByCustomerId("C1")).thenReturn(List.of(q));
        var customers = mock(CustomerInfoMapper.class);
        when(customers.selectAll()).thenReturn(List.of(cust("C1", "CORP"), cust("G1", "GROUP")));
        var relations = mock(GroupRelationshipMapper.class);
        var rel = new GroupRelationship();
        rel.setParentCustomerId("G1");
        rel.setChildCustomerId("C1");
        rel.setStatus("ACTIVE");
        when(relations.selectAll()).thenReturn(List.of(rel));
        var views = new DataViewService();
        ReflectionTestUtils.setField(views, "creditQuotaMapper", mapper);
        ReflectionTestUtils.setField(views, "customerInfoMapper", customers);
        ReflectionTestUtils.setField(views, "groupRelationshipMapper", relations);
        ReflectionTestUtils.setField(views, "creditApplicationMapper", mock(CreditApplicationMapper.class));
        ReflectionTestUtils.setField(views, "quotaUsageDetailMapper", mock(QuotaUsageDetailMapper.class));

        var service = new UnifiedCreditServiceImpl();
        ReflectionTestUtils.setField(service, "creditQuotaMapper", mapper);
        var hierarchy = service.getQuotaHierarchy(3L);
        var controller = new UnifiedCreditController();
        ReflectionTestUtils.setField(controller, "unifiedCreditService", service);
        BigDecimal expected = new BigDecimal("21000000.00");
        assertEquals(expected, controller.getCreditQuota(3L).getBody().getAvailableQuota());
        assertEquals(expected, hierarchy.getTree().getAvailableQuota());
        assertEquals(expected, hierarchy.getCurrentQuota().getAvailableQuota());
        assertEquals(expected, service.getCustomerQuotaHierarchy("C1").get(0).getAvailableQuota());
        var group = ((List<Map<String, Object>>) views.groups().get("groups")).get(0);
        var member = ((List<Map<String, Object>>) group.get("members")).get(0);
        var product = ((List<Map<String, Object>>) member.get("products")).get(0);
        var layer = ((List<Map<String, Object>>) views.layers().get("quotas")).get(0);
        var detail = ((List<Map<String, Object>>) views.drilldown("C1").get("quotaTree")).get(0);
        for (var row : List.of(group, member, product, layer, detail)) {
            assertEquals(expected, row.get("availableQuota"));
            assertEquals(new BigDecimal("8000000.00"), row.get("usedQuota"));
            assertEquals(new BigDecimal("1000000.00"), row.get("frozenQuota"));
        }
        assertEquals(new BigDecimal("22000000"), q.getAvailableQuota());
    }

    private static final List<String> AMOUNTS = List.of("totalQuota", "usedQuota", "frozenQuota", "availableQuota");

    private static void assertReconciles(Map<String, Object> summary, List<? extends Map<String, ?>> buckets) {
        for (String key : AMOUNTS) {
            assertEquals(summary.get(key), buckets.stream().map(b -> (BigDecimal) b.get(key))
                    .reduce(BigDecimal.ZERO, BigDecimal::add), key);
        }
    }

    @Test
    void filteredPagesCloseOnOneReadAndKeepCut22OriginalBalanceSeparate() {
        var parent = quota(1L, null, "A", "CUSTOMER", "LINE", "ACTIVE", "105", "35", "5", "4", TODAY);
        var child = quota(2L, 1L, "B", "PRODUCT", "LINE", "ACTIVE", "90", "10", "1", "0", TODAY);
        var cut = quota(22L, null, "CUT22", "CUSTOMER", "LINE", "INACTIVE", "500", "99", "0", "9", TODAY);
        var other = quota(187L, null, "B", "PRODUCT", "LINE", "ACTIVE", "20", "10", "1", "3", TODAY);
        var mapper = mock(CreditQuotaMapper.class);
        when(mapper.selectAll()).thenReturn(List.of(other, cut, child, parent));
        var service = new UnifiedCreditServiceImpl();
        ReflectionTestUtils.setField(service, "creditQuotaMapper", mapper);
        var page = service.pageQuotas(1, 1, "B", "LINE", "ACTIVE");
        org.mockito.Mockito.verify(mapper).selectAll();
        org.mockito.Mockito.verifyNoMoreInteractions(mapper);
        assertEquals(2, page.getTotal());
        assertEquals("CHILD_DUPLICATE", page.getList().get(0).getExclusionReason());
        assertEquals(new BigDecimal("0.00"), page.getPageSummary().get("totalQuota"));
        assertEquals(new BigDecimal("8.00"), page.getOtherPagesSummary().get("availableQuota"));
        assertEquals(new BigDecimal("71.00"), page.getOutsideFilterSummary().get("availableQuota"));
        assertReconciles(page.getSummary(), List.of(page.getPageSummary(), page.getOtherPagesSummary(), page.getOutsideFilterSummary()));
        var empty = service.pageQuotas(Integer.MAX_VALUE, 200, null, null, null);
        assertTrue(empty.getList().isEmpty());
        assertEquals(empty.getSummary(), empty.getOtherPagesSummary());
        var inactive = service.pageQuotas(1, 1, "CUT22", null, "INACTIVE");
        assertEquals(new BigDecimal("500"), inactive.getList().get(0).getTotalQuota());
        for (String key : AMOUNTS) {
            assertEquals(new BigDecimal("0.00"), inactive.getList().get(0).getContribution().get(key));
            assertEquals(new BigDecimal("0.00"), inactive.getPageSummary().get(key));
        }
        var all = service.pageQuotas(1, 10, null, null, null);
        assertReconciles(all.getSummary(), all.getList().stream().map(CreditQuota::getContribution).toList());
        when(mapper.selectById(1L)).thenReturn(parent);
        when(mapper.selectByParentQuotaId(1L)).thenReturn(List.of(child));
        assertEquals(new BigDecimal("0.00"), service.getQuotaHierarchy(1L).getTotalChildQuota());
    }

    @Test
    @SuppressWarnings("unchecked")
    void layersAndGroupsReconcileMissingProfilesAndOverlappingMemberships() {
        var mapper = mock(CreditQuotaMapper.class);
        var one = quota(1L, null, "G1", "GROUP", "LINE", "ACTIVE", "100", "10", "2", "1", TODAY);
        var child = quota(2L, 1L, "A", "CUSTOMER", "LINE", "ACTIVE", "15", "1", "0", "0", TODAY);
        var shared = quota(3L, null, "A", "PRODUCT", "WC", "ACTIVE", "40", "20", "5", "0", TODAY);
        var orphan = quota(4L, null, "X", "OTHER", "WC", "ACTIVE", "70", "9", "1", "1", TODAY);
        var single = quota(5L, null, "S", "CUSTOMER", "WC", "ACTIVE", "30", "2", "1", "1", TODAY);
        when(mapper.selectAll()).thenReturn(List.of(one, child, shared, orphan, single));
        var customers = mock(CustomerInfoMapper.class);
        when(customers.selectAll()).thenReturn(List.of(cust("A", "CORP"), cust("G1", "GROUP"),
                cust("G2", "GROUP"), cust("S", "CORP")));
        var relations = mock(GroupRelationshipMapper.class);
        when(relations.selectAll()).thenReturn(List.of("G1", "G1", "G2").stream().map(id -> {
            var rel = new GroupRelationship();
            rel.setParentCustomerId(id);
            rel.setChildCustomerId("A");
            rel.setStatus("ACTIVE");
            return rel;
        }).toList());
        var views = new DataViewService();
        ReflectionTestUtils.setField(views, "creditQuotaMapper", mapper);
        ReflectionTestUtils.setField(views, "customerInfoMapper", customers);
        ReflectionTestUtils.setField(views, "groupRelationshipMapper", relations);
        ReflectionTestUtils.setField(views, "creditApplicationMapper", mock(CreditApplicationMapper.class));
        ReflectionTestUtils.setField(views, "quotaUsageDetailMapper", mock(QuotaUsageDetailMapper.class));
        var layers = views.layers();
        var summary = (Map<String, Object>) layers.get("summary");
        var levels = (Map<String, Map<String, Object>>) layers.get("levelSummaries");
        assertReconciles(summary, List.copyOf(levels.values()));
        var customerSummary = (Map<String, Object>) layers.get("customerSummary");
        assertReconciles(customerSummary, (List<Map<String, Object>>) layers.get("customers"));
        assertReconciles(summary, List.of(customerSummary, (Map<String, Object>) layers.get("missingCustomerSummary")));
        var groups = views.groups();
        var cross = (Map<String, Object>) groups.get("multiGroupSummary");
        var missing = (Map<String, Object>) groups.get("unlinkedSummary");
        assertEquals(new BigDecimal("40.00"), cross.get("totalQuota"));
        assertEquals(new BigDecimal("70.00"), missing.get("totalQuota"));
        var rows = new java.util.ArrayList<>((List<Map<String, Object>>) groups.get("groups"));
        for (var row : rows) {
            if (!"GROUP".equals(row.get("groupType"))) continue;
            var members = new java.util.ArrayList<>((List<Map<String, Object>>) row.get("members"));
            assertEquals(1, members.size());
            assertEquals("多集团关联，单列对账", members.get(0).get("contributionNote"));
            members.add((Map<String, Object>) row.get("parentSummary"));
            assertReconciles(row, members);
        }
        rows.add(cross);
        rows.add(missing);
        assertReconciles(summary, rows);
        assertReconciles(summary, List.of(cross, missing, (Map<String, Object>) groups.get("groupSummary"),
                (Map<String, Object>) groups.get("singleSummary")));
        assertEquals(new BigDecimal("40.00"), ((Map<?, ?>) views.drilldown("A").get("quotaSummary")).get("totalQuota"));
    }

    /** 同一夹具走真实台账、工作台、多维与预检服务。仅为回归读数，不能替代合并后采集。 */
    @Test
    @SuppressWarnings("unchecked")
    void closeoutSnapshotUsesSameLedgerFor187AndCut22() {
        var product = quota(187L, null, "CUST0001", "PRODUCT", "WORKING_CAPITAL",
                "ACTIVE", "50000000", "30000000", "1000000", "0", TODAY.plusDays(30));
        product.setAvailableExposure(new BigDecimal("18000000"));
        var cut = quota(22L, null, "CUT22", "CUSTOMER", "CREDIT_LINE",
                "INACTIVE", "110", "15", "0", "10", TODAY);
        var mapper = mock(CreditQuotaMapper.class);
        when(mapper.selectAll()).thenReturn(List.of(product, cut));
        when(mapper.selectById(187L)).thenReturn(product);
        var customers = mock(CustomerInfoMapper.class);
        when(customers.selectAll()).thenReturn(List.of(cust("CUST0001", "CORP"), cust("CUT22", "CORP")));
        var usage = mock(QuotaUsageDetailMapper.class);
        var dashboard = new DashboardService(customers, mapper, mock(ApprovalProcessMapper.class),
                mock(RiskWarningMapper.class), mock(RiskMonitoringIndexMapper.class), usage).summary();
        var service = new UnifiedCreditServiceImpl();
        ReflectionTestUtils.setField(service, "creditQuotaMapper", mapper);
        var page = service.pageQuotas(1, 100, null, null, null);
        var views = new DataViewService();
        ReflectionTestUtils.setField(views, "creditQuotaMapper", mapper);
        ReflectionTestUtils.setField(views, "customerInfoMapper", customers);
        ReflectionTestUtils.setField(views, "groupRelationshipMapper", mock(GroupRelationshipMapper.class));
        ReflectionTestUtils.setField(views, "creditApplicationMapper", mock(CreditApplicationMapper.class));
        ReflectionTestUtils.setField(views, "quotaUsageDetailMapper", usage);
        var layers = views.layers();
        var details = (List<Map<String, Object>>) layers.get("quotas");
        var byId = details.stream().filter(row -> Long.valueOf(187).equals(row.get("quotaId"))).findFirst().orElseThrow();
        var preflight = new PreflightCheckService();
        ReflectionTestUtils.setField(preflight, "creditQuotaMapper", mapper);
        ReflectionTestUtils.setField(preflight, "quotaResolver", new QuotaResolver(mapper, customers, false));
        var req = new PreflightCheckRequestDTO();
        req.setQuotaId(187L);
        req.setCustomerId("CUST0001");
        req.setProductType("流贷");
        req.setActionType("OCCUPY");
        req.setAmount(new BigDecimal("700000"));
        var result = preflight.check(req);
        assertEquals(187L, result.getQuotaId());
        var layer = result.getLayerResults().stream().filter(l -> Long.valueOf(187).equals(l.getQuotaId())).findFirst().orElseThrow();
        var trace = result.getHierarchyTrace().stream().filter(n -> n.isTargetNode() && n.getQuotaId() == 187L).findFirst().orElseThrow();
        var ledgerRow = page.getList().stream().filter(q -> q.getQuotaId() == 187L).findFirst().orElseThrow();
        var available = new BigDecimal("21000000.00");
        for (var reading : List.of(ledgerRow.getAvailableQuota(), byId.get("availableQuota"), result.getAvailableExposure(),
                layer.getAvailable(), trace.getAvailableQuota())) {
            assertEquals(available, reading);
        }
        var cutRow = page.getList().stream().filter(q -> "CUT22".equals(q.getCustomerId())).findFirst().orElseThrow();
        for (String field : AMOUNTS) {
            assertEquals(new BigDecimal("0.00"), cutRow.getContribution().get(field));
            assertEquals(dashboard.get(field), page.getSummary().get(field));
            assertEquals(dashboard.get(field), page.getPageSummary().get(field));
            assertEquals(dashboard.get(field), ((Map<?, ?>) layers.get("summary")).get(field));
        }
        assertReconciles(page.getSummary(), details.stream()
                .map(row -> (Map<String, BigDecimal>) row.get("contribution")).toList());
        assertEquals(dashboard.get("filterBasis"), page.getFilterBasis());
        System.out.println("Local fixture page=1 size=100 unfiltered | CUT22 " + cutRow.getContribution()
                + " | #187 " + ledgerRow.getContribution() + " | available (layers, preflight, layer, trace) "
                + List.of(byId.get("availableQuota"), result.getAvailableExposure(), layer.getAvailable(), trace.getAvailableQuota()));
    }

    private CreditQuota quota(Long id, Long parentId, String cid, String level, String type,
                              String status, String limit, String nominal, String mitigant,
                              String frozen, LocalDate expireDate) {
        CreditQuota q = new CreditQuota();
        q.setQuotaId(id);
        q.setParentQuotaId(parentId);
        q.setCustomerId(cid);
        q.setQuotaLevel(level);
        q.setQuotaType(type);
        q.setQuotaStatus(status);
        q.setTotalQuota(new BigDecimal(limit));
        q.setNominalOccupied(new BigDecimal(nominal));
        q.setMitigantDeducted(new BigDecimal(mitigant));
        q.setUsedQuota(new BigDecimal(nominal).subtract(new BigDecimal(mitigant)));
        q.setFrozenQuota(new BigDecimal(frozen));
        q.setExpireDate(expireDate.atStartOfDay());
        return q;
    }

    private CustomerInfo cust(String id, String type) {
        CustomerInfo c = new CustomerInfo();
        c.setCustomerId(id);
        c.setCustomerName(id);
        c.setCustomerType(type);
        c.setStatus("ACTIVE");
        return c;
    }
}
