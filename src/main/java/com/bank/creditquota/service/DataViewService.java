package com.bank.creditquota.service;

import com.bank.creditquota.dto.PageResult;
import com.bank.creditquota.dto.UsageDetailDTO;
import com.bank.creditquota.entity.*;
import com.bank.creditquota.mapper.*;
import com.bank.creditquota.report.ReportMetrics;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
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

    /** 三层数据 + 汇总（默认排除 SIM / DEMO_ 演练数据） */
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

        // ---- 客户维度：客户 + 其额度汇总 + 批复数 ----
        List<Map<String, Object>> customerRows = new ArrayList<>();
        for (CustomerInfo c : customers) {
            List<CreditQuota> quotas = filterQuotas(creditQuotaMapper.selectByCustomerId(c.getCustomerId()), includeDemo);
            List<CreditApplication> apps = filterApplications(creditApplicationMapper.selectByCustomerId(c.getCustomerId()), includeDemo);
            BigDecimal total = BigDecimal.ZERO;
            BigDecimal used = BigDecimal.ZERO;
            BigDecimal frozen = BigDecimal.ZERO;
            for (CreditQuota q : quotas) {
                total = ReportMetrics.add(total, q.getTotalQuota());
                used = ReportMetrics.add(used, q.getUsedQuota());
                frozen = ReportMetrics.add(frozen, q.getFrozenQuota());
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("customerId", c.getCustomerId());
            row.put("customerName", c.getCustomerName());
            row.put("customerType", c.getCustomerType());
            row.put("customerLevel", c.getCustomerLevel());
            row.put("industryType", c.getIndustryType());
            row.put("province", c.getProvince());
            row.put("status", c.getStatus());
            row.put("quotaCount", quotas.size());
            QuotaBalanceCalculator.QuotaBalance custBal = QuotaBalanceCalculator.summarize(quotas, java.time.LocalDate.now());
            row.put("totalQuota", custBal.limit());
            row.put("nominalOccupied", custBal.nominalOccupied());
            row.put("mitigantDeducted", custBal.mitigantDeducted());
            row.put("usedQuota", custBal.exposureOccupied());
            row.put("exposureOccupied", custBal.exposureOccupied());
            row.put("availableQuota", custBal.available());
            row.put("frozenQuota", custBal.frozenOccupied());
            row.put("frozenOrExpiredUnavailable", custBal.frozenOrExpiredUnavailable());
            row.put("usageRate", ReportMetrics.usageRate(used, total));
            row.put("overLimit", ReportMetrics.isOverLimit(used, total));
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
        for (CreditQuota q : filterQuotas(creditQuotaMapper.selectAll(), includeDemo)) {
            Map<String, Object> row = new LinkedHashMap<>();
            QuotaBalanceCalculator.QuotaBalance qb = QuotaBalanceCalculator.calculate(q, java.time.LocalDate.now());
            BigDecimal total = qb.limit();
            BigDecimal used = qb.exposureOccupied();
            BigDecimal avail = qb.available();
            row.put("quotaId", q.getQuotaId());
            row.put("customerId", q.getCustomerId());
            row.put("customerName", customerNames.getOrDefault(q.getCustomerId(), q.getCustomerId()));
            row.put("quotaType", q.getQuotaType());
            row.put("quotaSubtype", q.getQuotaSubtype());
            row.put("quotaLevel", q.getQuotaLevel());
            row.put("parentQuotaId", q.getParentQuotaId());
            row.put("dataRealm", resolveDataRealm(q));
            row.put("isDemo", isDemoQuota(q));
            row.put("totalQuota", total);
            row.put("nominalOccupied", qb.nominalOccupied());
            row.put("mitigantDeducted", qb.mitigantDeducted());
            row.put("usedQuota", used);
            row.put("exposureOccupied", used);
            row.put("availableQuota", avail);
            row.put("frozenQuota", qb.frozenOccupied());
            row.put("frozenOrExpiredUnavailable", qb.frozenOrExpiredUnavailable());
            row.put("quotaStatus", q.getQuotaStatus());
            row.put("usageRate", qb.utilizationRate());
            row.put("overLimit", qb.overLimit());
            row.put("effectiveDate", q.getEffectiveDate());
            row.put("expireDate", q.getExpireDate());
            row.put("guaranteeInfo", q.getGuaranteeInfo());
            quotaRows.add(row);
            String level = q.getQuotaLevel() == null ? "OTHER" : q.getQuotaLevel().toUpperCase();
            quotaLevels.computeIfAbsent(level, k -> new ArrayList<>()).add(row);
        }
        result.put("quotas", quotaRows);
        result.put("quotaLevels", quotaLevels);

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

        // ---- 汇总 ----
        BigDecimal totalQuotaSum = BigDecimal.ZERO;
        BigDecimal usedQuotaSum = BigDecimal.ZERO;
        BigDecimal availableQuotaSum = BigDecimal.ZERO;
        BigDecimal frozenQuotaSum = BigDecimal.ZERO;
        for (Map<String, Object> qRow : quotaRows) {
            totalQuotaSum = ReportMetrics.add(totalQuotaSum, (BigDecimal) qRow.get("totalQuota"));
            usedQuotaSum = ReportMetrics.add(usedQuotaSum, (BigDecimal) qRow.get("usedQuota"));
            availableQuotaSum = ReportMetrics.add(availableQuotaSum, (BigDecimal) qRow.get("availableQuota"));
            frozenQuotaSum = ReportMetrics.add(frozenQuotaSum, (BigDecimal) qRow.get("frozenQuota"));
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("customerCount", customerRows.size());
        summary.put("approvalCount", approvalRows.size());
        summary.put("quotaCount", quotaRows.size());
        summary.put("usageDetailCount", quotaUsageDetailMapper.countAll());
        summary.put("groupCount", quotaLevels.getOrDefault("GROUP", Collections.emptyList()).size());
        summary.put("totalQuota", totalQuotaSum);
        summary.put("usedQuota", usedQuotaSum);
        summary.put("availableQuota", availableQuotaSum);
        summary.put("frozenQuota", frozenQuotaSum);
        summary.put("includeDemo", includeDemo);
        result.put("summary", summary);

        return result;
    }

    /** 集团维度汇总（默认排除 SIM / DEMO_ 演练数据） */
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

        // 预计算每个客户的额度/批复汇总，避免重复查询
        Map<String, Map<String, Object>> summaryByCustomer = new LinkedHashMap<>();
        for (CustomerInfo c : customers) {
            summaryByCustomer.put(c.getCustomerId(), customerQuotaSummary(c.getCustomerId(), includeDemo));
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
            BigDecimal groupTotal = BigDecimal.ZERO;
            BigDecimal groupUsed = BigDecimal.ZERO;
            for (GroupRelationship rel : entry.getValue()) {
                String childId = rel.getChildCustomerId();
                coveredChildren.add(childId);
                Map<String, Object> summary = summaryByCustomer.get(childId);
                if (summary == null) {
                    summary = customerQuotaSummary(childId, includeDemo);
                }
                Map<String, Object> member = new LinkedHashMap<>(summary);
                member.put("customerId", childId);
                member.put("customerName", customerNames.getOrDefault(childId, childId));
                member.put("relationshipType", rel.getRelationshipType());
                member.put("controlRatio", rel.getControlRatio());
                member.put("isDemo", isDemoPrefix(childId));
                member.put("dataRealm", isDemoPrefix(childId) ? "SIM" : "STORY");
                member.put("products", customerProductQuotas(childId, includeDemo));
                members.add(member);
                groupTotal = ReportMetrics.add(groupTotal, (BigDecimal) summary.get("totalQuota"));
                groupUsed = ReportMetrics.add(groupUsed, (BigDecimal) summary.get("usedQuota"));
            }
            // 若集团母体存在 GROUP 层级共享限额，以集团限额作为分母核算占用率 = 成员占用合计 / 集团限额
            BigDecimal groupLimitFromNode = BigDecimal.ZERO;
            boolean hasGroupLimitNode = false;
            for (CreditQuota pq : filterQuotas(creditQuotaMapper.selectByCustomerId(parentId), includeDemo)) {
                if ("GROUP".equalsIgnoreCase(pq.getQuotaLevel())) {
                    groupLimitFromNode = ReportMetrics.add(groupLimitFromNode, pq.getTotalQuota());
                    hasGroupLimitNode = true;
                }
            }
            BigDecimal effectiveGroupTotal = hasGroupLimitNode && groupLimitFromNode.compareTo(BigDecimal.ZERO) > 0
                    ? groupLimitFromNode
                    : groupTotal;
            if (!hasGroupLimitNode) {
                Map<String, Object> parentSummary = summaryByCustomer.get(parentId);
                if (parentSummary != null) {
                    effectiveGroupTotal = ReportMetrics.add(effectiveGroupTotal, (BigDecimal) parentSummary.get("totalQuota"));
                    groupUsed = ReportMetrics.add(groupUsed, (BigDecimal) parentSummary.get("usedQuota"));
                }
            }
            boolean isDemoGroup = isDemoPrefix(parentId);
            group.put("isDemo", isDemoGroup);
            group.put("dataRealm", isDemoGroup ? "SIM" : "STORY");
            group.put("memberCount", members.size());
            group.put("members", members);
            group.put("groupLimitQuota", hasGroupLimitNode ? groupLimitFromNode : null);
            group.put("totalQuota", effectiveGroupTotal);
            group.put("usedQuota", groupUsed);
            group.put("availableQuota", ReportMetrics.subtract(effectiveGroupTotal, groupUsed));
            group.put("usageRate", ReportMetrics.usageRate(groupUsed, effectiveGroupTotal));
            group.put("overLimit", ReportMetrics.isOverLimit(groupUsed, effectiveGroupTotal));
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
        result.put("groupCount", groups.size());
        result.put("includeDemo", includeDemo);
        return result;
    }

    /** 单一客户下钻（默认排除 SIM / DEMO_ 演练数据，除非客户本身为演练客户） */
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
        for (CreditQuota q : filterQuotas(creditQuotaMapper.selectByCustomerId(customerId), allowDemo)) {
            Map<String, Object> row = new LinkedHashMap<>();
            BigDecimal total = q.getTotalQuota() == null ? BigDecimal.ZERO : q.getTotalQuota();
            BigDecimal used = q.getUsedQuota() == null ? BigDecimal.ZERO : q.getUsedQuota();
            BigDecimal avail = q.getAvailableQuota() == null ? ReportMetrics.subtract(total, used) : q.getAvailableQuota();
            row.put("quotaId", q.getQuotaId());
            row.put("parentQuotaId", q.getParentQuotaId());
            row.put("quotaType", q.getQuotaType());
            row.put("quotaSubtype", q.getQuotaSubtype());
            row.put("quotaLevel", q.getQuotaLevel());
            row.put("dataRealm", resolveDataRealm(q));
            row.put("isDemo", isDemoQuota(q));
            row.put("totalQuota", total);
            row.put("usedQuota", used);
            row.put("availableQuota", avail);
            row.put("frozenQuota", q.getFrozenQuota());
            row.put("quotaStatus", q.getQuotaStatus());
            row.put("usageRate", ReportMetrics.usageRate(used, total));
            row.put("overLimit", ReportMetrics.isOverLimit(used, total));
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
    private List<Map<String, Object>> customerProductQuotas(String customerId, boolean includeDemo) {
        List<Map<String, Object>> products = new ArrayList<>();
        for (CreditQuota q : filterQuotas(creditQuotaMapper.selectByCustomerId(customerId), includeDemo)) {
            if ("GROUP".equalsIgnoreCase(q.getQuotaLevel())) {
                continue;
            }
            BigDecimal total = q.getTotalQuota() == null ? BigDecimal.ZERO : q.getTotalQuota();
            BigDecimal used = q.getUsedQuota() == null ? BigDecimal.ZERO : q.getUsedQuota();
            BigDecimal avail = q.getAvailableQuota() == null ? ReportMetrics.subtract(total, used) : q.getAvailableQuota();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("quotaId", q.getQuotaId());
            row.put("parentQuotaId", q.getParentQuotaId());
            row.put("quotaLevel", q.getQuotaLevel());
            row.put("quotaType", q.getQuotaType());
            row.put("quotaSubtype", q.getQuotaSubtype());
            row.put("totalQuota", total);
            row.put("usedQuota", used);
            row.put("availableQuota", avail);
            row.put("usageRate", ReportMetrics.usageRate(used, total));
            row.put("overLimit", ReportMetrics.isOverLimit(used, total));
            row.put("quotaStatus", q.getQuotaStatus());
            row.put("dataRealm", resolveDataRealm(q));
            row.put("isDemo", isDemoQuota(q));
            products.add(row);
        }
        return products;
    }

    /** 单个客户的额度/批复汇总，供集团维度复用 */
    private Map<String, Object> customerQuotaSummary(String customerId, boolean includeDemo) {
        List<CreditQuota> quotas = filterQuotas(creditQuotaMapper.selectByCustomerId(customerId), includeDemo);
        List<CreditApplication> apps = filterApplications(creditApplicationMapper.selectByCustomerId(customerId), includeDemo);
        QuotaBalanceCalculator.QuotaBalance b = QuotaBalanceCalculator.summarize(quotas, java.time.LocalDate.now());
        Map<String, Object> row = new LinkedHashMap<>();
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
        row.put("quotaCount", quotas.size());
        row.put("approvalCount", apps.size());
        return row;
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
