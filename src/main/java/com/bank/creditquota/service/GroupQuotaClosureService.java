package com.bank.creditquota.service;

import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.GroupRelationship;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.GroupRelationshipMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 集团客户与集团额度闭环小服务（独立拆出，避免膨胀 UnifiedCreditServiceImpl）。
 * 复用 {@link GroupSharedLimitService} 执行成员占用聚合与超限硬拦截。
 */
@Service
public class GroupQuotaClosureService {

    public static final String CUSTOMER_TYPE_GROUP = "GROUP";
    public static final String ROLE_GROUP = "GROUP";
    public static final String ROLE_MEMBER = "MEMBER";
    public static final String ROLE_SINGLE = "SINGLE";

    private final CustomerInfoMapper customerInfoMapper;
    private final GroupRelationshipMapper groupRelationshipMapper;
    private final CreditQuotaMapper creditQuotaMapper;
    private final GroupSharedLimitService groupSharedLimitService;

    @Autowired
    public GroupQuotaClosureService(CustomerInfoMapper customerInfoMapper,
                                    GroupRelationshipMapper groupRelationshipMapper,
                                    CreditQuotaMapper creditQuotaMapper,
                                    GroupSharedLimitService groupSharedLimitService) {
        this.customerInfoMapper = customerInfoMapper;
        this.groupRelationshipMapper = groupRelationshipMapper;
        this.creditQuotaMapper = creditQuotaMapper;
        this.groupSharedLimitService = groupSharedLimitService;
    }

    /** 列出可作为集团母体的客户（customer_type='GROUP' 或已有 ACTIVE 子成员关系） */
    public List<Map<String, Object>> listGroupOptions(boolean includeDemo) {
        Set<String> activeParentIds = new HashSet<>();
        for (GroupRelationship rel : safeList(groupRelationshipMapper.selectAll())) {
            if ("ACTIVE".equalsIgnoreCase(rel.getStatus())) {
                activeParentIds.add(rel.getParentCustomerId());
            }
        }
        List<Map<String, Object>> options = new ArrayList<>();
        for (CustomerInfo c : safeList(customerInfoMapper.selectAll())) {
            if (isPersonalCustomer(c)) {
                continue;
            }
            boolean isGroup = CUSTOMER_TYPE_GROUP.equalsIgnoreCase(c.getCustomerType())
                    || activeParentIds.contains(c.getCustomerId());
            if (!isGroup) {
                continue;
            }
            boolean isDemo = isDemoCustomer(c);
            if (!includeDemo && isDemo) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("customerId", c.getCustomerId());
            item.put("customerName", c.getCustomerName());
            item.put("customerType", c.getCustomerType());
            item.put("customerLevel", c.getCustomerLevel());
            item.put("status", c.getStatus());
            item.put("isDemo", isDemo);
            item.put("dataRealm", isDemo ? "SIM" : "STORY");
            options.add(item);
        }
        return options;
    }

    /** 计算每个客户的集团角色（GROUP / MEMBER / SINGLE）及所属集团信息 */
    public Map<String, Map<String, Object>> buildCustomerRoleMap(boolean includeDemo) {
        List<CustomerInfo> customers = safeList(customerInfoMapper.selectAll());
        Map<String, CustomerInfo> customerById = new LinkedHashMap<>();
        for (CustomerInfo c : customers) {
            customerById.put(c.getCustomerId(), c);
        }

        Set<String> parentIds = new HashSet<>();
        Map<String, GroupRelationship> primaryParentByChild = new LinkedHashMap<>();
        for (GroupRelationship rel : safeList(groupRelationshipMapper.selectAll())) {
            if (!"ACTIVE".equalsIgnoreCase(rel.getStatus())) {
                continue;
            }
            if (!includeDemo && isDemoPrefix(rel.getParentCustomerId())) {
                continue;
            }
            parentIds.add(rel.getParentCustomerId());
            primaryParentByChild.putIfAbsent(rel.getChildCustomerId(), rel);
        }

        Map<String, Map<String, Object>> roles = new LinkedHashMap<>();
        for (CustomerInfo c : customers) {
            String cid = c.getCustomerId();
            Map<String, Object> info = new LinkedHashMap<>();
            boolean isGroup = CUSTOMER_TYPE_GROUP.equalsIgnoreCase(c.getCustomerType()) || parentIds.contains(cid);
            GroupRelationship parentRel = primaryParentByChild.get(cid);
            if (isGroup) {
                info.put("groupRole", ROLE_GROUP);
                info.put("groupRoleLabel", "集团");
                info.put("parentGroupId", null);
                info.put("parentGroupName", null);
            } else if (parentRel != null) {
                CustomerInfo parent = customerById.get(parentRel.getParentCustomerId());
                info.put("groupRole", ROLE_MEMBER);
                info.put("groupRoleLabel", "成员");
                info.put("parentGroupId", parentRel.getParentCustomerId());
                info.put("parentGroupName", parent != null ? parent.getCustomerName() : parentRel.getParentCustomerId());
                info.put("relationshipType", parentRel.getRelationshipType());
                info.put("controlRatio", parentRel.getControlRatio());
            } else {
                info.put("groupRole", ROLE_SINGLE);
                info.put("groupRoleLabel", "独立");
                info.put("parentGroupId", null);
                info.put("parentGroupName", null);
            }
            roles.put(cid, info);
        }
        return roles;
    }

    /** 绑定、变更或解除成员客户的所属集团（parentCustomerId 为空表示独立客户） */
    public Map<String, Object> attachOrDetachMember(String childCustomerId,
                                                    String parentCustomerId,
                                                    String relationshipType,
                                                    Double controlRatio) {
        if (childCustomerId == null || childCustomerId.isBlank()) {
            throw new IllegalArgumentException("成员客户编号不能为空");
        }
        CustomerInfo child = customerInfoMapper.selectById(childCustomerId.trim());
        if (child == null) {
            throw new IllegalArgumentException("成员客户不存在：" + childCustomerId);
        }

        List<GroupRelationship> existing = safeList(groupRelationshipMapper.selectByChildCustomerId(childCustomerId.trim()));
        String normalizedParent = (parentCustomerId == null || parentCustomerId.isBlank())
                ? null : parentCustomerId.trim();

        if (normalizedParent == null) {
            for (GroupRelationship rel : existing) {
                if ("ACTIVE".equalsIgnoreCase(rel.getStatus())) {
                    rel.setStatus("INACTIVE");
                    rel.setUpdatedTime(LocalDateTime.now());
                    groupRelationshipMapper.updateById(rel);
                }
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("childCustomerId", childCustomerId.trim());
            out.put("parentGroupId", null);
            out.put("groupRole", ROLE_SINGLE);
            out.put("message", "已设为独立客户");
            return out;
        }

        if (normalizedParent.equals(childCustomerId.trim())) {
            throw new IllegalArgumentException("客户不能将自己设为所属集团母体");
        }
        if (CUSTOMER_TYPE_GROUP.equalsIgnoreCase(child.getCustomerType())) {
            throw new IllegalArgumentException("集团客户不能挂靠为其他集团的成员客户");
        }

        CustomerInfo parent = customerInfoMapper.selectById(normalizedParent);
        if (parent == null) {
            throw new IllegalArgumentException("所选集团母体不存在：" + normalizedParent);
        }
        if (isPersonalCustomer(parent)) {
            throw new IllegalArgumentException("严禁将个人客户作为集团母体：" + parent.getCustomerName() + "（" + normalizedParent + "）");
        }

        String relType = (relationshipType == null || relationshipType.isBlank())
                ? "CONTROL" : relationshipType.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("CONTROL", "INFLUENCE", "AFFILIATE").contains(relType)) {
            relType = "CONTROL";
        }
        double ratio = controlRatio != null ? controlRatio : 100.0;

        GroupRelationship reused = null;
        for (GroupRelationship rel : existing) {
            if (normalizedParent.equals(rel.getParentCustomerId())) {
                reused = rel;
            } else if ("ACTIVE".equalsIgnoreCase(rel.getStatus())) {
                rel.setStatus("INACTIVE");
                rel.setUpdatedTime(LocalDateTime.now());
                groupRelationshipMapper.updateById(rel);
            }
        }

        if (reused != null) {
            reused.setRelationshipType(relType);
            reused.setControlRatio(ratio);
            reused.setStatus("ACTIVE");
            reused.setUpdatedTime(LocalDateTime.now());
            groupRelationshipMapper.updateById(reused);
        } else {
            GroupRelationship created = new GroupRelationship();
            created.setParentCustomerId(normalizedParent);
            created.setChildCustomerId(childCustomerId.trim());
            created.setRelationshipType(relType);
            created.setControlRatio(ratio);
            created.setRelationshipDesc("通过客户管理界面维护集团挂靠");
            created.setEffectiveDate(LocalDateTime.now());
            created.setStatus("ACTIVE");
            created.setCreatedBy("SYSTEM");
            created.setCreatedTime(LocalDateTime.now());
            groupRelationshipMapper.insert(created);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("childCustomerId", childCustomerId.trim());
        out.put("parentGroupId", normalizedParent);
        out.put("parentGroupName", parent.getCustomerName());
        out.put("groupRole", ROLE_MEMBER);
        out.put("message", "已挂靠至集团：" + parent.getCustomerName());
        return out;
    }

    /** 校验新建或调整集团/成员额度：禁止个人母体 + 复用 GroupSharedLimitService 校验成员占用合计不超集团限额 */
    public Map<String, Object> validateGroupQuota(String customerId,
                                                  String quotaLevel,
                                                  Long parentQuotaId,
                                                  BigDecimal requestedUsedAmt) {
        Map<String, Object> result = new LinkedHashMap<>();
        BigDecimal requested = requestedUsedAmt != null ? requestedUsedAmt : BigDecimal.ZERO;

        if ("GROUP".equalsIgnoreCase(quotaLevel)) {
            if (customerId == null || customerId.isBlank()) {
                return blocked("创建集团层级额度必须选择集团客户");
            }
            CustomerInfo target = customerInfoMapper.selectById(customerId.trim());
            if (target == null) {
                return blocked("所选集团客户不存在：" + customerId);
            }
            if (isPersonalCustomer(target)) {
                return blocked("严禁个人客户作为集团额度母体：" + target.getCustomerName() + "（" + customerId + "）");
            }
            result.put("allowed", true);
            result.put("message", "集团额度母体校验通过");
            return result;
        }

        if (parentQuotaId != null) {
            CreditQuota parentQuota = creditQuotaMapper.selectById(parentQuotaId);
            if (parentQuota == null) {
                return blocked("上级集团额度节点不存在：parentQuotaId=" + parentQuotaId);
            }
            CustomerInfo parentCust = customerInfoMapper.selectById(parentQuota.getCustomerId());
            if (isPersonalCustomer(parentCust)) {
                return blocked("严禁个人客户作为集团额度母体：" + parentQuota.getCustomerId());
            }
            GroupSharedLimitService.GroupSharedLimitCheckResult check =
                    groupSharedLimitService.checkGroupSharedLimit(parentQuotaId, requested);
            result.put("allowed", check.allowed());
            result.put("groupQuotaId", check.groupQuotaId());
            result.put("groupCustomerId", check.groupCustomerId());
            result.put("groupLimitAmt", check.groupLimitAmt());
            result.put("aggregatedMemberExposure", check.aggregatedMemberExposure());
            result.put("projectedExposure", check.projectedExposure());
            result.put("availableHeadroom", check.availableHeadroom());
            result.put("message", check.allowed()
                    ? check.message()
                    : "集团总限额超限拦截：成员占用合计超过集团限额，" + check.message());
            return result;
        }

        result.put("allowed", true);
        result.put("message", "非集团共享层级额度，校验通过");
        return result;
    }

    private Map<String, Object> blocked(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("allowed", false);
        m.put("message", message);
        return m;
    }

    private boolean isPersonalCustomer(CustomerInfo info) {
        if (info == null || info.getCustomerType() == null) {
            return false;
        }
        String type = info.getCustomerType().trim().toUpperCase(Locale.ROOT);
        return "PERSONAL".equals(type) || "INDIVIDUAL".equals(type) || "RETAIL".equals(type);
    }

    private boolean isDemoCustomer(CustomerInfo c) {
        return c != null && (isDemoPrefix(c.getCustomerId()) || isDemoPrefix(c.getCustomerName()));
    }

    private boolean isDemoPrefix(String value) {
        if (value == null) {
            return false;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        return upper.startsWith("DEMO_") || upper.startsWith("SIM_") || upper.startsWith("DEMOAPP_");
    }

    private <T> List<T> safeList(List<T> list) {
        return list == null ? Collections.emptyList() : list;
    }
}
