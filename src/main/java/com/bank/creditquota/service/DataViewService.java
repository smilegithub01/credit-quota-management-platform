package com.bank.creditquota.service;

import com.bank.creditquota.dto.PageResult;
import com.bank.creditquota.dto.UsageDetailDTO;
import com.bank.creditquota.entity.*;
import com.bank.creditquota.mapper.*;
import com.bank.creditquota.report.ReportMetrics;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.stream.Collectors;
import java.util.*;

/**
 * 分层数据视图：把客户、批复、限额（六级）三层数据整理成可分别查看的结构。
 * 只做查询与口径统一，不产生业务副作用。
 */
@Service
public class DataViewService {

    @Autowired
    private CustomerInfoMapper customerInfoMapper;

    @Autowired
    private CreditApplicationMapper creditApplicationMapper;

    @Autowired
    private CreditQuotaMapper creditQuotaMapper;

    @Autowired
    private GroupRelationshipMapper groupRelationshipMapper;

    @Autowired
    private QuotaUsageDetailMapper quotaUsageDetailMapper;

    /** 三层数据 + 汇总（统一账本） */
    public Map<String, Object> layers() {
        return layers(false);
    }

    /** 三层数据 + 汇总，一次返回供前端分 Tab 展示 */
    public Map<String, Object> layers(boolean includeDemo) {
        includeDemo = true; // Batch 2: 单一套账，取消双口径隔离
        Map<String, Object> result = new LinkedHashMap<>();

        List<CustomerInfo> rawCustomers = customerInfoMapper.selectAll();
        List<CustomerInfo> customers = new ArrayList<>();
        Map<String, String> customerNames = new LinkedHashMap<>();
        for (CustomerInfo c : rawCustomers) {
            if (!includeDemo && isDemoCustomer(c)) {
                continue;
            }
            customers.add(c);
            customerNames.put(c.getCustomerId(), c.getCustomerName());
        }

        // ---- 客户角色映射（集团 / 成员 / 独立） ----
        Set<String> activeGroupParents = new HashSet<>();
        Map<String, GroupRelationship> primaryParentByChild = new LinkedHashMap<>();
        for (GroupRelationship gr : groupRelationshipMapper.selectAll()) {
            if (!"ACTIVE".equals(gr.getStatus())) {
                continue;
            }
            if (!includeDemo && isDemoRelationship(gr)) {
                continue;
            }
            activeGroupParents.add(gr.getParentCustomerId());
            primaryParentByChild.putIfAbsent(gr.getChildCustomerId(), gr);
        }

        LocalDate today = LocalDate.now();
        List<CreditQuota> ledger = filterQuotas(creditQuotaMapper.selectAll(), includeDemo);
        var scope = CanonicalTotalService.scope(ledger, today);
        var canonical = scope.summarize(ledger);
        Map<String, List<CreditQuota>> byCustomer = ledger.stream()
                .collect(Collectors.groupingBy(CreditQuota::getCustomerId));

        // ---- 客户维度：客户 + 其额度汇总 + 批复数 ----
        List<Map<String, Object>> customerRows = new ArrayList<>();
        for (CustomerInfo c : customers) {
            List<CreditQuota> quotas = byCustomer.getOrDefault(c.getCustomerId(), List.of());
            List<CreditApplication> apps = filterApplications(creditApplicationMapper.selectByCustomerId(c.getCustomerId()), includeDemo);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("customerId", c.getCustomerId());
            row.put("customerName", c.getCustomerName());
            row.put("customerType", c.getCustomerType());
            row.put("customerLevel", c.getCustomerLevel());
            row.put("industryType", c.getIndustryType());
            row.put("province", c.getProvince());
            row.put("status", c.getStatus());
            var contribution = scope.summarize(quotas);
            row.put("quotaCount", contribution.includedRowCount());
            putBalance(row, contribution.balance());
            row.put("applicationCount", apps.size());
            boolean isGroupCust = "GROUP".equalsIgnoreCase(c.getCustomerType()) || activeGroupParents.contains(c.getCustomerId());
            GroupRelationship pRel = primaryParentByChild.get(c.getCustomerId());
            if (isGroupCust) {
                row.put("groupRole", "GROUP");
                row.put("parentGroupId", null);
                row.put("parentGroupName", null);
            } else if (pRel != null) {
                row.put("groupRole", "MEMBER");
                row.put("parentGroupId", pRel.getParentCustomerId());
                row.put("parentGroupName", customerNames.getOrDefault(pRel.getParentCustomerId(), pRel.getParentCustomerId()));
            } else {
                row.put("groupRole", "SINGLE");
                row.put("parentGroupId", null);
                row.put("parentGroupName", null);
            }
            customerRows.add(row);
        }
        result.put("customers", customerRows);
        // 客户主档缺失时，明确列出该桶，不能从额度账本中静默丢弃。
        var customerBuckets = ledger.stream().collect(Collectors.partitioningBy(
                q -> customerNames.containsKey(q.getCustomerId())));
        result.put("customerSummary", scope.summarize(customerBuckets.get(true)).toSummaryMap());
        result.put("missingCustomerSummary", scope.summarize(customerBuckets.get(false)).toSummaryMap());

        // ---- 批复维度：授信申请 + 客户名 + 审批结果 ----
        List<Map<String, Object>> approvalRows = new ArrayList<>();
        for (CreditApplication a : filterApplications(creditApplicationMapper.selectAll(), includeDemo)) {
            if (!includeDemo && isDemoPrefix(a.getCustomerId())) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("applicationId", a.getApplicationId());
            row.put("customerId", a.getCustomerId());
            row.put("customerName", customerNames.getOrDefault(a.getCustomerId(), a.getCustomerId()));
            row.put("applicationType", a.getApplicationType());
            row.put("applicationAmount", a.getApplicationAmount());
            row.put("applicationDate", a.getApplicationDate());
            row.put("termMonths", a.getTermMonths());
            row.put("guaranteeMethod", a.getGuaranteeMethod());
            row.put("status", a.getStatus());
            row.put("approveResult", a.getApproveResult());
            row.put("approveDate", a.getApproveDate());
            row.put("approveAdvice", a.getApproveAdvice());
            approvalRows.add(row);
        }
        result.put("approvals", approvalRows);

        // ---- 限额维度：按层级分组，保留 parentQuotaId 以体现父子链路 ----
        Map<String, List<Map<String, Object>>> quotaLevels = new LinkedHashMap<>();
        quotaLevels.put("GROUP", new ArrayList<>());
        quotaLevels.put("CUSTOMER", new ArrayList<>());
        quotaLevels.put("PRODUCT", new ArrayList<>());
        List<Map<String, Object>> quotaRows = new ArrayList<>();
        Map<String, List<CreditQuota>> byLevel = new LinkedHashMap<>();
        for (CreditQuota q : ledger) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("quotaId", q.getQuotaId());
            row.put("customerId", q.getCustomerId());
            row.put("customerName", customerNames.getOrDefault(q.getCustomerId(), q.getCustomerId()));
            row.put("quotaType", q.getQuotaType());
            row.put("quotaSubtype", q.getQuotaSubtype());
            row.put("quotaLevel", q.getQuotaLevel());
            row.put("parentQuotaId", q.getParentQuotaId());
            row.put("dataRealm", resolveDataRealm(q));
            row.put("isDemo", isDemoQuota(q));
            putDetail(row, q, scope);
            row.put("effectiveDate", q.getEffectiveDate());
            row.put("expireDate", q.getExpireDate());
            row.put("guaranteeInfo", q.getGuaranteeInfo());
            quotaRows.add(row);
            String level = q.getQuotaLevel() == null ? "OTHER" : q.getQuotaLevel().toUpperCase();
            quotaLevels.computeIfAbsent(level, k -> new ArrayList<>()).add(row);
            byLevel.computeIfAbsent(level, k -> new ArrayList<>()).add(q);
        }
        result.put("quotas", quotaRows);
        result.put("quotaLevels", quotaLevels);
        Map<String, Object> levelSummaries = new LinkedHashMap<>();
        byLevel.forEach((level, rows) -> levelSummaries.put(level, scope.summarize(rows).toSummaryMap()));
        result.put("levelSummaries", levelSummaries);

        // ---- 集团关系（用于限额分层里的集团→成员链路） ----
        List<Map<String, Object>> relations = new ArrayList<>();
        for (GroupRelationship g : groupRelationshipMapper.selectAll()) {
            if (!includeDemo && isDemoRelationship(g)) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("parentCustomerId", g.getParentCustomerId());
            row.put("parentCustomerName", customerNames.getOrDefault(g.getParentCustomerId(), g.getParentCustomerId()));
            row.put("childCustomerId", g.getChildCustomerId());
            row.put("childCustomerName", customerNames.getOrDefault(g.getChildCustomerId(), g.getChildCustomerId()));
            row.put("relationshipType", g.getRelationshipType());
            row.put("controlRatio", g.getControlRatio());
            row.put("status", g.getStatus());
            relations.add(row);
        }
        result.put("groupRelations", relations);

        // ---- 汇总（与工作台、台账汇总单源同过滤） ----
        Map<String, Object> summary = new LinkedHashMap<>(canonical.toSummaryMap());
        summary.put("customerCount", customerRows.size());
        summary.put("approvalCount", approvalRows.size());
        summary.put("quotaCount", canonical.includedRowCount());
        summary.put("usageDetailCount", quotaUsageDetailMapper.countAll());
        summary.put("groupCount", quotaLevels.getOrDefault("GROUP", Collections.emptyList()).size());
        summary.put("includeDemo", includeDemo);
        result.put("summary", summary);

        return result;
    }

    /** 集团维度汇总（统一账本） */
    public Map<String, Object> groups() {
        return groups(false);
    }

    /**
     * 集团维度汇总：集团客户 → 成员客户 → 各自额度/批复，逐层汇总金额与占用率。
     * 没有集团关系的客户也作为"独立客户"单列一组，保证不丢数据。
     */
    public Map<String, Object> groups(boolean includeDemo) {
        includeDemo = true; // Batch 2: 单一套账，取消双口径隔离
        List<CustomerInfo> rawCustomers = customerInfoMapper.selectAll();
        List<CustomerInfo> customers = new ArrayList<>();
        Map<String, String> customerNames = new LinkedHashMap<>();
        for (CustomerInfo c : rawCustomers) {
            if (!includeDemo && isDemoCustomer(c)) {
                continue;
            }
            customers.add(c);
            customerNames.put(c.getCustomerId(), c.getCustomerName());
        }

        // parentId -> 成员列表（同时把 customer_type='GROUP' 的客户即使暂无成员也识别为集团）
        Map<String, List<GroupRelationship>> childrenByParent = new LinkedHashMap<>();
        for (CustomerInfo c : customers) {
            if ("GROUP".equalsIgnoreCase(c.getCustomerType())) {
                childrenByParent.computeIfAbsent(c.getCustomerId(), k -> new ArrayList<>());
            }
        }
        for (GroupRelationship g : groupRelationshipMapper.selectAll()) {
            if (!"ACTIVE".equals(g.getStatus())) {
                continue;
            }
            if (!includeDemo && isDemoRelationship(g)) {
                continue;
            }
            childrenByParent.computeIfAbsent(g.getParentCustomerId(), k -> new ArrayList<>()).add(g);
        }

        LocalDate today = LocalDate.now();
        List<CreditQuota> ledger = filterQuotas(creditQuotaMapper.selectAll(), includeDemo);
        var scope = CanonicalTotalService.scope(ledger, today);
        var canonical = scope.summarize(ledger);
        Map<String, List<CreditQuota>> byCustomer = ledger.stream()
                .collect(Collectors.groupingBy(CreditQuota::getCustomerId));

        // 预计算每个客户的额度/批复汇总，避免重复查询
        Map<String, Map<String, Object>> summaryByCustomer = new LinkedHashMap<>();
        for (CustomerInfo c : customers) {
            summaryByCustomer.put(c.getCustomerId(), customerQuotaSummary(c.getCustomerId(), byCustomer, scope, includeDemo));
        }

        // 同一成员挂多个集团时保留所有下钻关系，把贡献单列，不任意选归属。
        Map<String, Set<String>> parentsByChild = new HashMap<>();
        childrenByParent.forEach((parent, relations) -> {
            for (var rel : relations) {
                if (!parent.equals(rel.getChildCustomerId())) {
                    parentsByChild.computeIfAbsent(rel.getChildCustomerId(), k -> new HashSet<>()).add(parent);
                }
            }
        });
        List<CreditQuota> grouped = new ArrayList<>();
        List<CreditQuota> singles = new ArrayList<>();
        List<CreditQuota> shared = new ArrayList<>();
        List<CreditQuota> unlinked = new ArrayList<>();
        for (var q : ledger) {
            String id = q.getCustomerId();
            int parents = parentsByChild.getOrDefault(id, Set.of()).size();
            if (childrenByParent.containsKey(id) || parents == 1) grouped.add(q);
            else if (parents > 1) shared.add(q);
            else if (customerNames.containsKey(id)) singles.add(q);
            else unlinked.add(q);
        }

        List<Map<String, Object>> groups = new ArrayList<>();
        Set<String> coveredChildren = new HashSet<>();
        for (Map.Entry<String, List<GroupRelationship>> entry : childrenByParent.entrySet()) {
            String parentId = entry.getKey();
            Map<String, Object> group = new LinkedHashMap<>();
            group.put("groupId", parentId);
            group.put("groupName", customerNames.getOrDefault(parentId, parentId));
            group.put("groupType", "GROUP");

            List<Map<String, Object>> members = new ArrayList<>();
            List<CreditQuota> parentRows = byCustomer.getOrDefault(parentId, List.of());
            List<CreditQuota> groupRows = new ArrayList<>(parentRows);
            Set<String> memberIds = new HashSet<>();
            for (GroupRelationship rel : entry.getValue()) {
                String childId = rel.getChildCustomerId();
                if (parentId.equals(childId) || !memberIds.add(childId)) continue;
                coveredChildren.add(childId);
                Map<String, Object> summary = summaryByCustomer.get(childId);
                if (summary == null) {
                    summary = customerQuotaSummary(childId, byCustomer, scope, includeDemo);
                }
                Map<String, Object> member = new LinkedHashMap<>(summary);
                member.put("customerId", childId);
                member.put("customerName", customerNames.getOrDefault(childId, childId));
                member.put("relationshipType", rel.getRelationshipType());
                member.put("controlRatio", rel.getControlRatio());
                member.put("isDemo", isDemoPrefix(childId));
                member.put("dataRealm", isDemoPrefix(childId) ? "SIM" : "STORY");
                List<CreditQuota> childRows = byCustomer.getOrDefault(childId, List.of());
                member.put("products", customerProductQuotas(childRows, scope));
                if (childrenByParent.containsKey(childId)) {
                    member.put("contributionNote", "计入自身集团");
                } else if (parentsByChild.get(childId).size() > 1) {
                    member.put("contributionNote", "多集团关联，单列对账");
                } else {
                    groupRows.addAll(childRows);
                }
                if (member.containsKey("contributionNote")) {
                    putBalance(member, QuotaBalanceCalculator.QuotaBalance.empty());
                    member.put("quotaCount", 0);
                }
                members.add(member);
            }
            var groupNodes = scope.summarize(parentRows.stream()
                    .filter(q -> "GROUP".equalsIgnoreCase(q.getQuotaLevel())).toList());
            boolean isDemoGroup = isDemoPrefix(parentId);
            group.put("isDemo", isDemoGroup);
            group.put("dataRealm", isDemoGroup ? "SIM" : "STORY");
            group.put("memberCount", members.size());
            group.put("members", members);
            group.put("parentSummary", scope.summarize(parentRows).toSummaryMap());
            group.put("groupLimitQuota", groupNodes.includedRowCount() == 0 ? null : groupNodes.balance().limit());
            putBalance(group, scope.summarize(groupRows).balance());
            groups.add(group);
        }

        // 未被任何集团覆盖的客户 → 独立客户组
        for (CustomerInfo c : customers) {
            if (coveredChildren.contains(c.getCustomerId()) || childrenByParent.containsKey(c.getCustomerId())) {
                continue;
            }
            Map<String, Object> summary = summaryByCustomer.get(c.getCustomerId());
            Map<String, Object> group = new LinkedHashMap<>(summary);
            group.put("groupId", c.getCustomerId());
            group.put("groupName", c.getCustomerName());
            group.put("groupType", "SINGLE");
            group.put("isDemo", isDemoCustomer(c));
            group.put("dataRealm", isDemoCustomer(c) ? "SIM" : "STORY");
            group.put("memberCount", 0);
            group.put("members", Collections.emptyList());
            groups.add(group);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("groups", groups);
        result.put("groupSummary", scope.summarize(grouped).toSummaryMap());
        result.put("singleSummary", scope.summarize(singles).toSummaryMap());
        result.put("multiGroupSummary", scope.summarize(shared).toSummaryMap());
        result.put("unlinkedSummary", scope.summarize(unlinked).toSummaryMap());
        result.put("groupCount", groups.size());
        result.put("coveredCustomers", customers.size());
        result.put("includeDemo", includeDemo);
        result.putAll(canonical.toSummaryMap());
        return result;
    }

    /** 单一客户下钻（统一账本） */
    public Map<String, Object> drilldown(String customerId) {
        return drilldown(customerId, false);
    }

    /** 单一客户下钻：客户 → 批复 → 额度(按层级) → 流水 */
    public Map<String, Object> drilldown(String customerId, boolean includeDemo) {
        includeDemo = true; // Batch 2: 单一套账，取消双口径隔离
        boolean allowDemo = includeDemo || isDemoPrefix(customerId);
        Map<String, Object> result = new LinkedHashMap<>();
        CustomerInfo customer = customerInfoMapper.selectById(customerId);
        result.put("customerId", customerId);
        result.put("customerName", customer == null ? customerId : customer.getCustomerName());
        if (customer != null) {
            result.put("customerType", customer.getCustomerType());
            result.put("customerLevel", customer.getCustomerLevel());
            result.put("industryType", customer.getIndustryType());
        }

        // 所属集团（可能没有）
        List<Map<String, Object>> parents = new ArrayList<>();
        for (GroupRelationship g : groupRelationshipMapper.selectByChildCustomerId(customerId)) {
            if (!allowDemo && isDemoRelationship(g)) {
                continue;
            }
            CustomerInfo parentInfo = customerInfoMapper.selectById(g.getParentCustomerId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("groupId", g.getParentCustomerId());
            row.put("groupName", parentInfo == null ? g.getParentCustomerId() : parentInfo.getCustomerName());
            row.put("relationshipType", g.getRelationshipType());
            row.put("controlRatio", g.getControlRatio());
            parents.add(row);
        }
        result.put("parentGroups", parents);

        // 批复
        List<Map<String, Object>> approvals = new ArrayList<>();
        for (CreditApplication a : filterApplications(creditApplicationMapper.selectByCustomerId(customerId), allowDemo)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("applicationId", a.getApplicationId());
            row.put("applicationType", a.getApplicationType());
            row.put("applicationAmount", a.getApplicationAmount());
            row.put("approveResult", a.getApproveResult());
            row.put("approveDate", a.getApproveDate());
            row.put("status", a.getStatus());
            approvals.add(row);
        }
        result.put("approvals", approvals);

        // 额度：按 parent_quota_id 组织成层级树（子额度挂在父额度下）
        List<Map<String, Object>> quotaTree = new ArrayList<>();
        Map<Long, Map<String, Object>> quotaById = new LinkedHashMap<>();
        List<CreditQuota> ledger = filterQuotas(creditQuotaMapper.selectAll(), allowDemo);
        var scope = CanonicalTotalService.scope(ledger, LocalDate.now());
        List<CreditQuota> customerQuotas = ledger.stream()
                .filter(q -> Objects.equals(customerId, q.getCustomerId())).toList();
        result.put("quotaSummary", scope.summarize(customerQuotas).toSummaryMap());
        for (CreditQuota q : customerQuotas) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("quotaId", q.getQuotaId());
            row.put("parentQuotaId", q.getParentQuotaId());
            row.put("quotaType", q.getQuotaType());
            row.put("quotaSubtype", q.getQuotaSubtype());
            row.put("quotaLevel", q.getQuotaLevel());
            row.put("dataRealm", resolveDataRealm(q));
            row.put("isDemo", isDemoQuota(q));
            putDetail(row, q, scope);
            row.put("children", new ArrayList<Map<String, Object>>());
            quotaById.put(q.getQuotaId(), row);
        }
        for (Map<String, Object> row : quotaById.values()) {
            Object parentId = row.get("parentQuotaId");
            Map<String, Object> parent = parentId == null ? null : quotaById.get(((Number) parentId).longValue());
            if (parent != null) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> children = (List<Map<String, Object>>) parent.get("children");
                children.add(row);
            } else {
                quotaTree.add(row);
            }
        }
        result.put("quotaTree", quotaTree);

        // 流水
        List<Map<String, Object>> usages = new ArrayList<>();
        for (QuotaUsageDetail d : quotaUsageDetailMapper.selectByCustomerId(customerId)) {
            if (!allowDemo && isDemoUsage(d)) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("detailId", d.getDetailId());
            row.put("quotaId", d.getQuotaId());
            row.put("transactionType", d.getTransactionType());
            row.put("transactionAmount", d.getTransactionAmount());
            row.put("businessRefNo", d.getBusinessRefNo());
            row.put("businessSystem", d.getBusinessSystem());
            row.put("transactionTime", d.getTransactionTime());
            row.put("remark", d.getRemark());
            usages.add(row);
        }
        result.put("usages", usages);
        return result;
    }

    /** 单个客户的产品层级额度明细（集团 → 成员 → 产品 三层下钻） */
    private List<Map<String, Object>> customerProductQuotas(List<CreditQuota> quotas, CanonicalTotalService.Scope scope) {
        List<Map<String, Object>> products = new ArrayList<>();
        for (CreditQuota q : quotas) {
            if ("GROUP".equalsIgnoreCase(q.getQuotaLevel())) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("quotaId", q.getQuotaId());
            row.put("parentQuotaId", q.getParentQuotaId());
            row.put("quotaLevel", q.getQuotaLevel());
            row.put("quotaType", q.getQuotaType());
            row.put("quotaSubtype", q.getQuotaSubtype());
            putDetail(row, q, scope);
            row.put("dataRealm", resolveDataRealm(q));
            row.put("isDemo", isDemoQuota(q));
            products.add(row);
        }
        return products;
    }

    /** 单个客户的额度/批复汇总，供集团维度复用（仅计 ACTIVE 未过期，停用行如 CUT22 贡献为 0） */
    private Map<String, Object> customerQuotaSummary(String customerId, Map<String, List<CreditQuota>> byCustomer,
                                                     CanonicalTotalService.Scope scope, boolean includeDemo) {
        var contribution = scope.summarize(byCustomer.getOrDefault(customerId, List.of()));
        Map<String, Object> row = new LinkedHashMap<>();
        putBalance(row, contribution.balance());
        row.put("quotaCount", contribution.includedRowCount());
        row.put("approvalCount", filterApplications(creditApplicationMapper.selectByCustomerId(customerId), includeDemo).size());
        return row;
    }

    private static void putDetail(Map<String, Object> row, CreditQuota q, CanonicalTotalService.Scope scope) {
        putBalance(row, QuotaBalanceCalculator.calculate(q, scope.date()));
        String reason = scope.exclusionReason(q);
        row.put("quotaStatus", q.getQuotaStatus());
        row.put("includedInTotal", reason == null);
        row.put("contribution", scope.contribution(q));
        row.put("exclusionReason", reason);
    }

    private static void putBalance(Map<String, Object> row, QuotaBalanceCalculator.QuotaBalance b) {
        row.put("totalQuota", b.limit());
        row.put("nominalOccupied", b.nominalOccupied());
        row.put("mitigantDeducted", b.mitigantDeducted());
        row.put("usedQuota", b.exposureOccupied());
        row.put("exposureOccupied", b.exposureOccupied());
        row.put("frozenQuota", b.frozenOccupied());
        row.put("availableQuota", b.available());
        row.put("frozenOrExpiredUnavailable", b.frozenOrExpiredUnavailable());
        row.put("usageRate", b.utilizationRate());
        row.put("overLimit", b.overLimit());
    }

    /** 业务明细：分页 + 多维筛选 */
    public PageResult<UsageDetailDTO> usageDetails(Long quotaId, String customerId,
                                                   String transactionType, String businessSystem,
                                                   String keyword, Integer pageNum, Integer pageSize) {
        int pNum = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int pSize = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 200);
        int offset = (pNum - 1) * pSize;
        List<UsageDetailDTO> list = quotaUsageDetailMapper.selectUsageDetailPage(
                quotaId, customerId, transactionType, businessSystem, keyword, offset, pSize);
        long total = quotaUsageDetailMapper.countUsageDetailPage(
                quotaId, customerId, transactionType, businessSystem, keyword);
        return new PageResult<>(list, total, pNum, pSize);
    }

    private List<CreditQuota> filterQuotas(List<CreditQuota> list, boolean includeDemo) {
        if (list == null) {
            return Collections.emptyList();
        }
        if (includeDemo) {
            return list;
        }
        List<CreditQuota> filtered = new ArrayList<>();
        for (CreditQuota q : list) {
            if (!isDemoQuota(q)) {
                filtered.add(q);
            }
        }
        return filtered;
    }

    private List<CreditApplication> filterApplications(List<CreditApplication> list, boolean includeDemo) {
        if (list == null) {
            return Collections.emptyList();
        }
        if (includeDemo) {
            return list;
        }
        List<CreditApplication> filtered = new ArrayList<>();
        for (CreditApplication a : list) {
            if (!isDemoApplication(a)) {
                filtered.add(a);
            }
        }
        return filtered;
    }

    private boolean isDemoQuota(CreditQuota q) {
        if (q == null) {
            return false;
        }
        if ("SIM".equalsIgnoreCase(q.getDataRealm())) {
            return true;
        }
        return isDemoPrefix(q.getQuotaType())
                || isDemoPrefix(q.getQuotaSubtype())
                || isDemoPrefix(q.getCustomerId());
    }

    private String resolveDataRealm(CreditQuota q) {
        if (q != null && q.getDataRealm() != null && !q.getDataRealm().isEmpty()) {
            return q.getDataRealm().toUpperCase(Locale.ROOT);
        }
        return isDemoQuota(q) ? "SIM" : "STORY";
    }

    private boolean isDemoCustomer(CustomerInfo c) {
        return c != null && (isDemoPrefix(c.getCustomerId()) || isDemoPrefix(c.getCustomerName()));
    }

    private boolean isDemoApplication(CreditApplication a) {
        return a != null && (ReportMetrics.DEMO_CREATED_BY.equalsIgnoreCase(a.getCreatedBy())
                || isDemoPrefix(a.getApplicationId())
                || isDemoPrefix(a.getCustomerId()));
    }

    private boolean isDemoRelationship(GroupRelationship g) {
        return g != null && (ReportMetrics.DEMO_CREATED_BY.equalsIgnoreCase(g.getCreatedBy())
                || isDemoPrefix(g.getParentCustomerId())
                || isDemoPrefix(g.getChildCustomerId()));
    }

    private boolean isDemoUsage(QuotaUsageDetail d) {
        return d != null && (ReportMetrics.DEMO_CREATED_BY.equalsIgnoreCase(d.getCreatedBy())
                || isDemoPrefix(d.getBusinessRefNo())
                || isDemoPrefix(d.getBusinessSystem())
                || isDemoPrefix(d.getCustomerId()));
    }

    private boolean isDemoPrefix(String value) {
        if (value == null) {
            return false;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        return upper.startsWith("DEMO_") || upper.startsWith("SIM_") || upper.startsWith("DEMOAPP_");
    }
}
