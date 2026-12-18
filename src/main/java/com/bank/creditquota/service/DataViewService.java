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

    /** 三层数据 + 汇总，一次返回供前端分 Tab 展示 */
    public Map<String, Object> layers() {
        Map<String, Object> result = new LinkedHashMap<>();

        List<CustomerInfo> customers = customerInfoMapper.selectAll();
        Map<String, String> customerNames = new LinkedHashMap<>();
        for (CustomerInfo c : customers) {
            customerNames.put(c.getCustomerId(), c.getCustomerName());
        }

        // ---- 客户维度：客户 + 其额度汇总 + 批复数 ----
        List<Map<String, Object>> customerRows = new ArrayList<>();
        for (CustomerInfo c : customers) {
            List<CreditQuota> quotas = creditQuotaMapper.selectByCustomerId(c.getCustomerId());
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
            row.put("totalQuota", total);
            row.put("usedQuota", used);
            row.put("availableQuota", ReportMetrics.subtract(total, used));
            row.put("frozenQuota", frozen);
            row.put("usageRate", ReportMetrics.usageRate(used, total));
            row.put("overLimit", ReportMetrics.isOverLimit(used, total));
            row.put("applicationCount", creditApplicationMapper.selectByCustomerId(c.getCustomerId()).size());
            customerRows.add(row);
        }
        result.put("customers", customerRows);

        // ---- 批复维度：授信申请 + 客户名 + 审批结果 ----
        List<Map<String, Object>> approvalRows = new ArrayList<>();
        for (CreditApplication a : creditApplicationMapper.selectAll()) {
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
        for (CreditQuota q : creditQuotaMapper.selectAll()) {
            Map<String, Object> row = new LinkedHashMap<>();
            BigDecimal total = q.getTotalQuota() == null ? BigDecimal.ZERO : q.getTotalQuota();
            BigDecimal used = q.getUsedQuota() == null ? BigDecimal.ZERO : q.getUsedQuota();
            row.put("quotaId", q.getQuotaId());
            row.put("customerId", q.getCustomerId());
            row.put("customerName", customerNames.getOrDefault(q.getCustomerId(), q.getCustomerId()));
            row.put("quotaType", q.getQuotaType());
            row.put("quotaSubtype", q.getQuotaSubtype());
            row.put("quotaLevel", q.getQuotaLevel());
            row.put("parentQuotaId", q.getParentQuotaId());
            row.put("totalQuota", total);
            row.put("usedQuota", used);
            row.put("availableQuota", q.getAvailableQuota());
            row.put("frozenQuota", q.getFrozenQuota());
            row.put("quotaStatus", q.getQuotaStatus());
            row.put("usageRate", ReportMetrics.usageRate(used, total));
            row.put("overLimit", ReportMetrics.isOverLimit(used, total));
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
        result.put("summary", summary);

        return result;
    }

    /**
     * 集团维度汇总：集团客户 → 成员客户 → 各自额度/批复，逐层汇总金额与占用率。
     * 没有集团关系的客户也作为"独立客户"单列一组，保证不丢数据。
     */
    public Map<String, Object> groups() {
        List<CustomerInfo> customers = customerInfoMapper.selectAll();
        Map<String, String> customerNames = new LinkedHashMap<>();
        for (CustomerInfo c : customers) {
            customerNames.put(c.getCustomerId(), c.getCustomerName());
        }

        // parentId -> 成员列表
        Map<String, List<GroupRelationship>> childrenByParent = new LinkedHashMap<>();
        for (GroupRelationship g : groupRelationshipMapper.selectAll()) {
            if (!"ACTIVE".equals(g.getStatus())) {
                continue;
            }
            childrenByParent.computeIfAbsent(g.getParentCustomerId(), k -> new ArrayList<>()).add(g);
        }

        // 预付每个客户的额度/批复汇总，避免重复查询
        Map<String, Map<String, Object>> summaryByCustomer = new LinkedHashMap<>();
        for (CustomerInfo c : customers) {
            summaryByCustomer.put(c.getCustomerId(), customerQuotaSummary(c.getCustomerId()));
        }

        List<Map<String, Object>> groups = new ArrayList<>();
        Set<String> coveredChildren = new java.util.HashSet<>();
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
                Map<String, Object> member = new LinkedHashMap<>(summary);
                member.put("customerId", childId);
                member.put("customerName", customerNames.getOrDefault(childId, childId));
                member.put("controlRatio", rel.getControlRatio());
                members.add(member);
                groupTotal = ReportMetrics.add(groupTotal, (BigDecimal) summary.get("totalQuota"));
                groupUsed = ReportMetrics.add(groupUsed, (BigDecimal) summary.get("usedQuota"));
            }
            // 集团自身额度也计入集团汇总
            Map<String, Object> parentSummary = summaryByCustomer.get(parentId);
            if (parentSummary != null) {
                groupTotal = ReportMetrics.add(groupTotal, (BigDecimal) parentSummary.get("totalQuota"));
                groupUsed = ReportMetrics.add(groupUsed, (BigDecimal) parentSummary.get("usedQuota"));
            }
            group.put("memberCount", members.size());
            group.put("members", members);
            group.put("totalQuota", groupTotal);
            group.put("usedQuota", groupUsed);
            group.put("availableQuota", ReportMetrics.subtract(groupTotal, groupUsed));
            group.put("usageRate", ReportMetrics.usageRate(groupUsed, groupTotal));
            group.put("overLimit", ReportMetrics.isOverLimit(groupUsed, groupTotal));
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
            group.put("memberCount", 0);
            group.put("members", Collections.emptyList());
            groups.add(group);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("groups", groups);
        result.put("groupCount", groups.size());
        return result;
    }

    /** 单一客户下钻：客户 → 批复 → 额度(按层级) → 流水 */
    public Map<String, Object> drilldown(String customerId) {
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
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("groupId", g.getParentCustomerId());
            row.put("groupName", customerInfoMapper.selectById(g.getParentCustomerId()) == null
                    ? g.getParentCustomerId() : customerInfoMapper.selectById(g.getParentCustomerId()).getCustomerName());
            row.put("controlRatio", g.getControlRatio());
            parents.add(row);
        }
        result.put("parentGroups", parents);

        // 批复
        List<Map<String, Object>> approvals = new ArrayList<>();
        for (CreditApplication a : creditApplicationMapper.selectByCustomerId(customerId)) {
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
        for (CreditQuota q : creditQuotaMapper.selectByCustomerId(customerId)) {
            Map<String, Object> row = new LinkedHashMap<>();
            BigDecimal total = q.getTotalQuota() == null ? BigDecimal.ZERO : q.getTotalQuota();
            BigDecimal used = q.getUsedQuota() == null ? BigDecimal.ZERO : q.getUsedQuota();
            row.put("quotaId", q.getQuotaId());
            row.put("parentQuotaId", q.getParentQuotaId());
            row.put("quotaType", q.getQuotaType());
            row.put("quotaSubtype", q.getQuotaSubtype());
            row.put("quotaLevel", q.getQuotaLevel());
            row.put("totalQuota", total);
            row.put("usedQuota", used);
            row.put("availableQuota", q.getAvailableQuota());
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
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("detailId", d.getDetailId());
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

    /** 单个客户的额度/批复汇总，供集团维度复用 */
    private Map<String, Object> customerQuotaSummary(String customerId) {
        List<CreditQuota> quotas = creditQuotaMapper.selectByCustomerId(customerId);
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal used = BigDecimal.ZERO;
        for (CreditQuota q : quotas) {
            total = ReportMetrics.add(total, q.getTotalQuota());
            used = ReportMetrics.add(used, q.getUsedQuota());
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("totalQuota", total);
        row.put("usedQuota", used);
        row.put("availableQuota", ReportMetrics.subtract(total, used));
        row.put("usageRate", ReportMetrics.usageRate(used, total));
        row.put("overLimit", ReportMetrics.isOverLimit(used, total));
        row.put("quotaCount", quotas.size());
        row.put("approvalCount", creditApplicationMapper.selectByCustomerId(customerId).size());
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
}
