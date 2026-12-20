package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.enums.ApprovalVersionStatus;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.spi.ControlRule;
import com.bank.creditquota.spi.ControlRuleResult;
import com.bank.creditquota.spi.ExposureContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 阶段 C · C-3：集团父子共享上限正式启用服务与 {@link ControlRule} SPI 实现。
 * <ul>
 *     <li>读取 {@code t_credit_quota} 父子关系与集团额度节点，严禁个人客户作为集团祖先；</li>
 *     <li>聚合子成员敞口（含 {@code RUNOFF} 旧批复存量，按节点与批复去重，严禁双计）；</li>
 *     <li>通过配置开关 {@code uqms.group-shared-limit.enabled} 控制（默认 {@code true}）。</li>
 * </ul>
 */
@Service
public class GroupSharedLimitService implements ControlRule {

    public static final String RULE_ID = "GROUP_SHARED_LIMIT";
    public static final String STATUS_RUNOFF = "RUNOFF";
    private static final int MAX_HIERARCHY_DEPTH = 10;

    private final CreditQuotaMapper creditQuotaMapper;
    private final CustomerInfoMapper customerInfoMapper;
    private final ApprovalCutoverService approvalCutoverService;

    @Value("${uqms.group-shared-limit.enabled:true}")
    private boolean enabled = true;

    @Autowired
    public GroupSharedLimitService(CreditQuotaMapper creditQuotaMapper,
                                   @Autowired(required = false) CustomerInfoMapper customerInfoMapper,
                                   @Autowired(required = false) ApprovalCutoverService approvalCutoverService) {
        this.creditQuotaMapper = creditQuotaMapper;
        this.customerInfoMapper = customerInfoMapper;
        this.approvalCutoverService = approvalCutoverService;
    }

    public GroupSharedLimitService(CreditQuotaMapper creditQuotaMapper,
                                   CustomerInfoMapper customerInfoMapper,
                                   ApprovalCutoverService approvalCutoverService,
                                   boolean enabled) {
        this(creditQuotaMapper, customerInfoMapper, approvalCutoverService);
        this.enabled = enabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public String ruleId() {
        return RULE_ID;
    }

    @Override
    public int order() {
        return 20;
    }

    @Override
    public ControlRuleResult evaluate(ExposureContext context) {
        if (!enabled) {
            return ControlRuleResult.pass("集团共享上限开关已关闭");
        }
        if (context == null || context.getQuotaId() == null) {
            return ControlRuleResult.pass("未指定目标 quotaId，跳过集团共享上限校验");
        }
        BigDecimal requested = context.getTag("exposureAmt", BigDecimal.class);
        if (requested == null) {
            requested = context.getCnyNominalAmt() != null ? context.getCnyNominalAmt() : BigDecimal.ZERO;
        }
        GroupSharedLimitCheckResult result = checkGroupSharedLimit(context.getQuotaId(), requested);
        if (!result.allowed()) {
            return ControlRuleResult.block(result.errorCode(), result.message());
        }
        return ControlRuleResult.pass(result.message());
    }

    /**
     * 校验目标额度在集团父子共享上限下的预检/占用余量。
     */
    public GroupSharedLimitCheckResult checkGroupSharedLimit(Long quotaId, BigDecimal requestedExposureAmt) {
        BigDecimal requested = requestedExposureAmt != null && requestedExposureAmt.compareTo(BigDecimal.ZERO) > 0
                ? requestedExposureAmt
                : BigDecimal.ZERO;
        if (!enabled) {
            return GroupSharedLimitCheckResult.pass(null, null, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, requested, BigDecimal.ZERO, BigDecimal.ZERO, "集团共享上限开关已关闭");
        }
        if (quotaId == null) {
            return GroupSharedLimitCheckResult.block(null, null, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, requested, BigDecimal.ZERO, BigDecimal.ZERO,
                    UqmsErrorCode.B001, UqmsErrorCode.B001.getCode() + ": quotaId 不能为空");
        }

        CreditQuota target = creditQuotaMapper.selectById(quotaId);
        if (target == null) {
            return GroupSharedLimitCheckResult.block(null, null, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, requested, BigDecimal.ZERO, BigDecimal.ZERO,
                    UqmsErrorCode.B002, UqmsErrorCode.B002.getCode() + ": 额度节点不存在 quotaId=" + quotaId);
        }

        // 无父节点且非 GROUP 层级时，不触发跨成员共享上限校验
        if (target.getParentQuotaId() == null && !"GROUP".equalsIgnoreCase(target.getQuotaLevel())) {
            BigDecimal selfLimit = effectiveLimit(target);
            BigDecimal selfOcc = effectiveExposure(target);
            BigDecimal projected = selfOcc.add(requested);
            BigDecimal headroom = selfLimit.subtract(selfOcc).max(BigDecimal.ZERO);
            return GroupSharedLimitCheckResult.pass(target.getQuotaId(), target.getCustomerId(),
                    selfLimit, selfOcc, BigDecimal.ZERO, requested, projected, headroom,
                    "独立客户额度节点，无需集团父子共享上限聚合");
        }

        // 1. 沿 parent_quota_id 上溯集团根节点，并严禁个人客户作集团祖先
        CreditQuota current = target;
        Set<Long> visitedAncestors = new HashSet<>();
        visitedAncestors.add(current.getQuotaId());
        int depth = 0;
        while (current.getParentQuotaId() != null) {
            if (++depth > MAX_HIERARCHY_DEPTH) {
                return GroupSharedLimitCheckResult.block(current.getQuotaId(), current.getCustomerId(),
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, requested, BigDecimal.ZERO, BigDecimal.ZERO,
                        UqmsErrorCode.B023, UqmsErrorCode.B023.getCode() + ": 集团额度祖先链层级异常");
            }
            Long parentId = current.getParentQuotaId();
            if (!visitedAncestors.add(parentId)) {
                return GroupSharedLimitCheckResult.block(current.getQuotaId(), current.getCustomerId(),
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, requested, BigDecimal.ZERO, BigDecimal.ZERO,
                        UqmsErrorCode.B023, UqmsErrorCode.B023.getCode() + ": 集团额度祖先链存在环路");
            }
            CreditQuota parent = creditQuotaMapper.selectById(parentId);
            if (parent == null) {
                return GroupSharedLimitCheckResult.block(parentId, null,
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, requested, BigDecimal.ZERO, BigDecimal.ZERO,
                        UqmsErrorCode.B002, UqmsErrorCode.B002.getCode() + ": 上级集团额度节点不存在 parentQuotaId=" + parentId);
            }
            if (isPersonalCustomer(parent.getCustomerId())) {
                return GroupSharedLimitCheckResult.block(parent.getQuotaId(), parent.getCustomerId(),
                        effectiveLimit(parent), BigDecimal.ZERO, BigDecimal.ZERO, requested, BigDecimal.ZERO, BigDecimal.ZERO,
                        UqmsErrorCode.B003, UqmsErrorCode.B003.getCode()
                                + ": 严禁个人客户作为集团祖先节点 customerId=" + parent.getCustomerId());
            }
            current = parent;
        }
        CreditQuota groupRoot = current;

        // 2. BFS 聚合集团根节点下所有子成员敞口（按 quotaId 去重，RUNOFF 存量节点仅计入一次，严禁双计）
        List<CreditQuota> directChildren = safeList(creditQuotaMapper.selectByParentQuotaId(groupRoot.getQuotaId()));
        if (!directChildren.isEmpty() && isPersonalCustomer(groupRoot.getCustomerId())) {
            return GroupSharedLimitCheckResult.block(groupRoot.getQuotaId(), groupRoot.getCustomerId(),
                    effectiveLimit(groupRoot), BigDecimal.ZERO, BigDecimal.ZERO, requested, BigDecimal.ZERO, BigDecimal.ZERO,
                    UqmsErrorCode.B003, UqmsErrorCode.B003.getCode()
                            + ": 严禁个人客户作为集团祖先节点 customerId=" + groupRoot.getCustomerId());
        }

        Map<Long, CreditQuota> descendants = new LinkedHashMap<>();
        Deque<CreditQuota> queue = new ArrayDeque<>(directChildren);
        int bfsGuard = 0;
        while (!queue.isEmpty() && bfsGuard++ < 500) {
            CreditQuota node = queue.poll();
            if (node == null || node.getQuotaId() == null) {
                continue;
            }
            if (groupRoot.getQuotaId().equals(node.getQuotaId())) {
                continue;
            }
            if (descendants.putIfAbsent(node.getQuotaId(), node) == null) {
                List<CreditQuota> sub = safeList(creditQuotaMapper.selectByParentQuotaId(node.getQuotaId()));
                for (CreditQuota s : sub) {
                    if (s != null && s.getQuotaId() != null && !descendants.containsKey(s.getQuotaId())) {
                        queue.add(s);
                    }
                }
            }
        }

        BigDecimal memberExposure = BigDecimal.ZERO;
        BigDecimal runoffExposure = BigDecimal.ZERO;
        Set<Long> approvalsWithRunoffNodes = new HashSet<>();
        Set<Long> activeApprovalsInTree = new HashSet<>();
        if (groupRoot.getApprovalId() != null) {
            activeApprovalsInTree.add(groupRoot.getApprovalId());
        }

        for (CreditQuota node : descendants.values()) {
            BigDecimal occ = effectiveExposure(node);
            boolean isRunoff = isRunoffQuota(node);
            memberExposure = memberExposure.add(occ);
            if (isRunoff) {
                runoffExposure = runoffExposure.add(occ);
                if (node.getApprovalId() != null) {
                    approvalsWithRunoffNodes.add(node.getApprovalId());
                }
            } else if (node.getApprovalId() != null) {
                activeApprovalsInTree.add(node.getApprovalId());
            }
        }

        // 若 ApprovalCutoverService 记录了额外未挂在子成员树的 RUNOFF 存量敞口，补计一次且严禁与已计入树中的 RUNOFF 双计
        if (approvalCutoverService != null && approvalsWithRunoffNodes.isEmpty()) {
            for (Long approvalId : activeApprovalsInTree) {
                BigDecimal extraRunoff = approvalCutoverService.getRunoffExposureForSharedCeiling(approvalId);
                if (extraRunoff != null && extraRunoff.compareTo(BigDecimal.ZERO) > 0) {
                    runoffExposure = runoffExposure.add(extraRunoff);
                    memberExposure = memberExposure.add(extraRunoff);
                }
            }
        }

        // 若集团根自身存在直接占用且未包含子成员时，取两者较大值避免重复累加父子敞口
        BigDecimal rootOwn = effectiveExposure(groupRoot);
        BigDecimal totalOccupied = descendants.isEmpty() ? rootOwn.add(runoffExposure) : memberExposure;
        BigDecimal groupLimit = effectiveLimit(groupRoot);
        BigDecimal availableHeadroom = groupLimit.subtract(totalOccupied).max(BigDecimal.ZERO);
        BigDecimal projected = totalOccupied.add(requested);

        if (projected.compareTo(groupLimit) > 0) {
            return GroupSharedLimitCheckResult.block(groupRoot.getQuotaId(), groupRoot.getCustomerId(),
                    groupLimit, totalOccupied, runoffExposure, requested, projected, availableHeadroom,
                    UqmsErrorCode.B005,
                    UqmsErrorCode.B005.getCode() + ": 集团共享上限不足，集团限额=" + groupLimit.toPlainString()
                            + "，已占聚合敞口=" + totalOccupied.toPlainString()
                            + "（含RUNOFF存量=" + runoffExposure.toPlainString() + "）"
                            + "，本次申请=" + requested.toPlainString()
                            + "，预计敞口=" + projected.toPlainString());
        }

        return GroupSharedLimitCheckResult.pass(groupRoot.getQuotaId(), groupRoot.getCustomerId(),
                groupLimit, totalOccupied, runoffExposure, requested, projected, availableHeadroom,
                "集团共享上限校验通过，剩余可用=" + groupLimit.subtract(projected).toPlainString());
    }

    private boolean isRunoffQuota(CreditQuota node) {
        if (node == null) {
            return false;
        }
        if (STATUS_RUNOFF.equalsIgnoreCase(node.getQuotaStatus())) {
            return true;
        }
        if (approvalCutoverService != null && node.getApprovalId() != null) {
            return approvalCutoverService.getVersionStatus(node.getApprovalId()) == ApprovalVersionStatus.RUNOFF;
        }
        return false;
    }

    private boolean isPersonalCustomer(String customerId) {
        if (customerId == null || customerId.isBlank() || customerInfoMapper == null) {
            return false;
        }
        CustomerInfo info = customerInfoMapper.selectById(customerId);
        if (info == null || info.getCustomerType() == null) {
            return false;
        }
        String type = info.getCustomerType().trim().toUpperCase();
        return "PERSONAL".equals(type)
                || "INDIVIDUAL".equals(type)
                || "RETAIL".equals(type)
                || type.contains("个人")
                || type.contains("自然人");
    }

    private BigDecimal effectiveLimit(CreditQuota quota) {
        if (quota == null) {
            return BigDecimal.ZERO;
        }
        return LedgerSupport.effectiveExposureLimit(quota);
    }

    private BigDecimal effectiveExposure(CreditQuota quota) {
        if (quota == null) {
            return BigDecimal.ZERO;
        }
        if (quota.getExposureOccupied() != null) {
            return quota.getExposureOccupied().max(BigDecimal.ZERO);
        }
        return LedgerSupport.nz(quota.getUsedQuota()).max(BigDecimal.ZERO);
    }

    private List<CreditQuota> safeList(List<CreditQuota> list) {
        return list == null ? Collections.emptyList() : list;
    }

    /** 集团共享上限校验结果 */
    public record GroupSharedLimitCheckResult(
            boolean allowed,
            Long groupQuotaId,
            String groupCustomerId,
            BigDecimal groupLimitAmt,
            BigDecimal aggregatedMemberExposure,
            BigDecimal runoffExposure,
            BigDecimal requestedExposure,
            BigDecimal projectedExposure,
            BigDecimal availableHeadroom,
            UqmsErrorCode errorCode,
            String message
    ) {
        public static GroupSharedLimitCheckResult pass(Long groupQuotaId, String groupCustomerId,
                                                       BigDecimal groupLimitAmt, BigDecimal aggregatedMemberExposure,
                                                       BigDecimal runoffExposure, BigDecimal requestedExposure,
                                                       BigDecimal projectedExposure, BigDecimal availableHeadroom,
                                                       String message) {
            return new GroupSharedLimitCheckResult(true, groupQuotaId, groupCustomerId, groupLimitAmt,
                    aggregatedMemberExposure, runoffExposure, requestedExposure, projectedExposure,
                    availableHeadroom, null, message);
        }

        public static GroupSharedLimitCheckResult block(Long groupQuotaId, String groupCustomerId,
                                                        BigDecimal groupLimitAmt, BigDecimal aggregatedMemberExposure,
                                                        BigDecimal runoffExposure, BigDecimal requestedExposure,
                                                        BigDecimal projectedExposure, BigDecimal availableHeadroom,
                                                        UqmsErrorCode errorCode, String message) {
            return new GroupSharedLimitCheckResult(false, groupQuotaId, groupCustomerId, groupLimitAmt,
                    aggregatedMemberExposure, runoffExposure, requestedExposure, projectedExposure,
                    availableHeadroom, errorCode, message);
        }
    }
}
