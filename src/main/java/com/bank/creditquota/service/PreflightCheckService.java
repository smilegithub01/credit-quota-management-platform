package com.bank.creditquota.service;

import com.bank.creditquota.dto.PreflightCheckRequestDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO.ActionSuggestion;
import com.bank.creditquota.dto.PreflightCheckResponseDTO.HierarchyTraceNode;
import com.bank.creditquota.dto.PreflightCheckResponseDTO.RuleCheckItem;
import com.bank.creditquota.dto.ProductQuotaConfigDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.QuotaUsageDetail;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 业务前试算与规则预检引擎（完全只读、无副作用 Dry-run）。
 * 严格遵循：不加分布式锁、不写入任何表、不修改任何真实额度。
 */
@Service
public class PreflightCheckService {

    private static final String STATUS_PASS = "PASS";
    private static final String STATUS_WARN = "WARN";
    private static final String STATUS_BLOCK = "BLOCK";

    @Autowired
    private CreditQuotaMapper creditQuotaMapper;

    @Autowired(required = false)
    private CustomerInfoMapper customerInfoMapper;

    @Autowired(required = false)
    private QuotaUsageDetailMapper quotaUsageDetailMapper;

    @Autowired(required = false)
    private ProductQuotaConfigService productQuotaConfigService;

    public PreflightCheckResponseDTO check(PreflightCheckRequestDTO request) {
        PreflightCheckResponseDTO resp = new PreflightCheckResponseDTO();
        resp.setCheckedAt(LocalDateTime.now());
        resp.setSideEffect(false);

        String action = normalizeAction(request.getActionType());
        boolean isPreOccupy = "PRE_OCCUPY".equals(action) || Boolean.TRUE.equals(request.getPreOccupy());
        BigDecimal amount = safe(request.getAmount());

        resp.setActionType(action);
        resp.setRequestAmount(amount);
        resp.setCustomerId(request.getCustomerId());
        resp.setProductType(request.getProductType());

        // 1. 定位目标额度（只读查询）
        CreditQuota target = resolveTargetQuota(request);
        if (target == null) {
            addRule(resp, "QUOTA_EXIST", "目标额度定位", "未找到匹配记录", "额度台账 (t_credit_quota)",
                    "无法试算", STATUS_BLOCK, "未找到该客户/产品对应的授信额度记录");
            addSuggestion(resp, "STATUS", "先建立或核对授信额度",
                    "请检查客户编号、额度ID与产品类型是否匹配，或在“额度管理”中先行创建对应授信额度。",
                    null, null, null, null);
            finalizeVerdict(resp);
            return resp;
        }

        resp.setQuotaId(target.getQuotaId());
        resp.setCustomerId(target.getCustomerId());
        resp.setCustomerName(resolveCustomerName(target.getCustomerId()));
        resp.setProductType(target.getQuotaType());
        boolean preAllocated = isPreAllocatedQuota(target);
        resp.setAllocationMode(preAllocated ? "PRE_ALLOCATED" : "SHARED");

        ProductQuotaConfigDTO productCfg = resolveProductConfig(target.getQuotaType());
        resp.setProductName(productCfg != null ? productCfg.getProductName() : target.getQuotaType());

        BigDecimal total = safe(target.getTotalQuota());
        BigDecimal used = safe(target.getUsedQuota());
        BigDecimal frozen = safe(target.getFrozenQuota());
        BigDecimal available = target.getAvailableQuota() != null
                ? target.getAvailableQuota()
                : total.subtract(used).subtract(frozen);

        // 2. 额度状态校验
        boolean statusOk = "ACTIVE".equals(target.getQuotaStatus());
        addRule(resp, "QUOTA_STATUS", "额度激活状态",
                target.getQuotaStatus(),
                "须为 ACTIVE（额度台账）",
                statusOk ? "保持 ACTIVE" : "阻断：状态不可用",
                statusOk ? STATUS_PASS : STATUS_BLOCK,
                statusOk ? "目标额度处于正常启用状态" : "当前额度状态为 " + target.getQuotaStatus() + "，不可执行当前动作");
        if (!statusOk) {
            addSuggestion(resp, "STATUS", "核查并恢复额度状态",
                    "当前额度处于 " + target.getQuotaStatus() + " 状态，请确认解冻/启用审批后再发起业务。",
                    null, null, null, null);
        }

        // 3. 有效期校验
        String validityErr = checkValidity(target);
        addRule(resp, "QUOTA_VALIDITY", "额度有效期",
                formatDateRange(target),
                "当前时间需在生效~到期日内",
                validityErr == null ? "有效期内" : validityErr,
                validityErr == null ? STATUS_PASS : STATUS_BLOCK,
                validityErr == null ? "额度在有效期内" : validityErr);

        // 4. 产品配置规则校验
        BigDecimal maxSingleCap = null;
        if (productCfg != null) {
            boolean prodActive = !"INACTIVE".equalsIgnoreCase(productCfg.getStatus());
            addRule(resp, "PRODUCT_STATUS", "产品配置状态",
                    productCfg.getProductName() + " (" + productCfg.getStatus() + ")",
                    "须为 ACTIVE（产品额度配置中心）",
                    prodActive ? "允许办理" : "阻断：产品已停用",
                    prodActive ? STATUS_PASS : STATUS_BLOCK,
                    prodActive ? "产品规则配置已启用" : "产品配置已停用，禁止新增占用或预占");
            if (!prodActive && isOccupyLike(action)) {
                addSuggestion(resp, "CONFIG", "启用产品配置或切换产品",
                        "产品 [" + productCfg.getProductName() + "] 当前已停用，请在“产品额度配置”中启用或更换其他授信产品。",
                        null, null, null, null);
            }

            if (isPreOccupy) {
                boolean allowPre = !Boolean.FALSE.equals(productCfg.getAllowPreOccupy());
                addRule(resp, "PRODUCT_PRE_OCCUPY", "产品预占开关",
                        allowPre ? "允许预占" : "禁止预占",
                        "allowPreOccupy=true（产品额度配置）",
                        allowPre ? "允许发起预占" : "阻断：禁止预占",
                        allowPre ? STATUS_PASS : STATUS_BLOCK,
                        allowPre ? "当前产品支持额度预占" : "该产品配置为不允许预占，请改用正式占用或调整产品配置");
                if (!allowPre) {
                    addSuggestion(resp, "CONFIG", "切换为正式占用或放开预占开关",
                            "产品 [" + productCfg.getProductName() + "] 不允许预占，请改选 OCCUPY 正式占用或联系管理员调整产品规则。",
                            null, null, null, null);
                }
            }

            if (isOccupyLike(action) && productCfg.getMaxSingleRatio() != null && total.compareTo(BigDecimal.ZERO) > 0) {
                maxSingleCap = total.multiply(productCfg.getMaxSingleRatio()).setScale(2, RoundingMode.DOWN);
                String pct = productCfg.getMaxSingleRatio().multiply(new BigDecimal("100"))
                        .stripTrailingZeros().toPlainString();
                boolean ratioOk = amount.compareTo(maxSingleCap) <= 0;
                BigDecimal actualRatioPct = amount.multiply(new BigDecimal("100"))
                        .divide(total, 2, RoundingMode.HALF_UP);
                addRule(resp, "PRODUCT_SINGLE_RATIO", "单笔占用比例上限",
                        "¥" + fmt(amount) + "（占比 " + actualRatioPct + "%）",
                        "≤ " + pct + "%（¥" + fmt(maxSingleCap) + "，产品配置）",
                        ratioOk ? "合规（余 ¥" + fmt(maxSingleCap.subtract(amount)) + "）"
                                : "超出 ¥" + fmt(amount.subtract(maxSingleCap)),
                        ratioOk ? STATUS_PASS : STATUS_BLOCK,
                        ratioOk ? "单笔金额在产品上限比例内"
                                : "单笔超过产品 [" + productCfg.getProductName() + "] 上限比例 " + pct + "%");
            }

            // 担保要求（软提示 WARN）
            if (isOccupyLike(action) && Boolean.TRUE.equals(productCfg.getGuaranteeRequired())) {
                String gMode = request.getGuaranteeMode() != null ? request.getGuaranteeMode().trim().toUpperCase() : "";
                boolean creditOnly = gMode.isEmpty() || "CREDIT".equals(gMode);
                addRule(resp, "PRODUCT_GUARANTEE", "担保方式要求",
                        gMode.isEmpty() ? "未指定" : gMode,
                        "需落实抵质押/保证（产品配置）",
                        creditOnly ? "需补充担保信息" : "已满足担保方式",
                        creditOnly ? STATUS_WARN : STATUS_PASS,
                        creditOnly ? "该产品默认要求落实担保措施，当前为信用/未指定，建议核实押品或审批特批"
                                : "已指定担保方式：" + gMode);
                if (creditOnly) {
                    addSuggestion(resp, "GUARANTEE", "补充担保或抵质押物",
                            "产品 [" + productCfg.getProductName() + "] 要求担保措施，请在发起前关联有效押品或改为保证/抵质押方式。",
                            null, null, null, null);
                }
            }

            // 期限要求（软提示 WARN）
            if (isOccupyLike(action) && request.getTermMonths() != null && productCfg.getDefaultTermMonths() != null) {
                boolean termOk = request.getTermMonths() <= productCfg.getDefaultTermMonths();
                addRule(resp, "PRODUCT_TERM", "业务期限检查",
                        request.getTermMonths() + " 个月",
                        "建议 ≤ " + productCfg.getDefaultTermMonths() + " 个月（产品配置）",
                        termOk ? "标准期限内" : "超出标准期限 " + (request.getTermMonths() - productCfg.getDefaultTermMonths()) + " 个月",
                        termOk ? STATUS_PASS : STATUS_WARN,
                        termOk ? "业务期限符合产品标准" : "业务期限超过产品默认期限，可能需要升级审批");
                if (!termOk) {
                    addSuggestion(resp, "TERM", "缩短期限或走超期限审批",
                            "建议将业务期限调整至 " + productCfg.getDefaultTermMonths() + " 个月以内，或在审批单中补充超期限说明。",
                            null, null, null, null);
                }
            }
        }

        // 5. 核心余额/动作校验
        BigDecimal projectedTargetAvail = available;
        BigDecimal minAncestorSharedAvail = null;
        if (isOccupyLike(action) || "FREEZE".equals(action)) {
            boolean balOk = available.compareTo(amount) >= 0;
            projectedTargetAvail = available.subtract(amount);
            addRule(resp, "SELF_BALANCE",
                    "FREEZE".equals(action) ? "可冻结余额检查" : "自身可用额度",
                    "¥" + fmt(available) + "（总额 ¥" + fmt(total) + "）",
                    "≥ ¥" + fmt(amount) + "（额度台账）",
                    "剩余 ¥" + fmt(projectedTargetAvail),
                    balOk ? STATUS_PASS : STATUS_BLOCK,
                    balOk ? "自身可用额度充足" : "可用额度不足，缺口 ¥" + fmt(amount.subtract(available)));
        } else if ("RELEASE".equals(action)) {
            boolean relOk = used.compareTo(amount) >= 0;
            projectedTargetAvail = available.add(amount);
            addRule(resp, "SELF_USED", "可释放已用额度",
                    "已用 ¥" + fmt(used),
                    "≥ ¥" + fmt(amount) + "（释放上限）",
                    "释放后可用 ¥" + fmt(projectedTargetAvail),
                    relOk ? STATUS_PASS : STATUS_BLOCK,
                    relOk ? "已用额度充足，可正常释放" : "释放金额大于当前已用额度，超出 ¥" + fmt(amount.subtract(used)));
        } else if ("ADJUST".equals(action)) {
            BigDecimal minRequired = used.add(frozen);
            boolean adjOk = amount.compareTo(minRequired) >= 0;
            projectedTargetAvail = amount.subtract(minRequired);
            addRule(resp, "ADJUST_FLOOR", "调整后额度下限",
                    "已用+冻结 ¥" + fmt(minRequired),
                    "目标总额 ≥ ¥" + fmt(minRequired),
                    "调整后可用 ¥" + fmt(projectedTargetAvail),
                    adjOk ? STATUS_PASS : STATUS_BLOCK,
                    adjOk ? "目标总额度可覆盖已用与冻结余额" : "调整后总额度低于已用与冻结之和");
        }

        // 6. 多层管控祖先链追踪与共享上限校验
        List<CreditQuota> ancestors = collectAncestors(target);
        Long blockingAncestorId = null;
        BigDecimal ancestorDeficit = BigDecimal.ZERO;

        List<HierarchyTraceNode> trace = new ArrayList<>();
        // 用数组保存每个祖先在从下往上视角下是否需要共享级联扣减
        boolean[] ancestorCascades = new boolean[ancestors.size()];
        boolean curCascade = !preAllocated;
        for (int i = 0; i < ancestors.size(); i++) {
            ancestorCascades[i] = curCascade;
            if (isPreAllocatedQuota(ancestors.get(i))) {
                curCascade = false;
            }
        }

        // 按从顶层（GROUP）到底层（PRODUCT）顺序生成追踪节点与规则行
        for (int idx = ancestors.size() - 1; idx >= 0; idx--) {
            CreditQuota anc = ancestors.get(idx);
            boolean checkAncCap = ancestorCascades[idx] && isOccupyLike(action);
            BigDecimal ancAvail = safe(anc.getAvailableQuota());
            BigDecimal ancProj = checkAncCap ? ancAvail.subtract(amount) : ancAvail;
            String ancStatus = STATUS_PASS;
            String ancNote = checkAncCap ? "共享上限校验通过" : "预分配模式（不重复扣减上级余额）";

            if (!"ACTIVE".equals(anc.getQuotaStatus())) {
                ancStatus = STATUS_BLOCK;
                ancNote = "上级额度状态为 " + anc.getQuotaStatus() + "，阻断下级操作";
                addRule(resp, "ANCESTOR_STATUS_" + anc.getQuotaId(),
                        "上级额度 #" + anc.getQuotaId() + " 状态",
                        anc.getQuotaStatus(),
                        "须为 ACTIVE（多层管控链）",
                        "阻断下级业务", STATUS_BLOCK, ancNote);
            } else {
                String ancValErr = checkValidity(anc);
                if (ancValErr != null) {
                    ancStatus = STATUS_BLOCK;
                    ancNote = "上级额度" + ancValErr;
                    addRule(resp, "ANCESTOR_VALIDITY_" + anc.getQuotaId(),
                            "上级额度 #" + anc.getQuotaId() + " 有效期",
                            formatDateRange(anc),
                            "需在有效期内（多层管控链）",
                            ancNote, STATUS_BLOCK, ancNote);
                } else if (checkAncCap) {
                    if (minAncestorSharedAvail == null || ancAvail.compareTo(minAncestorSharedAvail) < 0) {
                        minAncestorSharedAvail = ancAvail;
                    }
                    boolean ancOk = ancAvail.compareTo(amount) >= 0;
                    if (!ancOk) {
                        ancStatus = STATUS_BLOCK;
                        BigDecimal deficit = amount.subtract(ancAvail);
                        ancNote = "共享上限不足，缺口 ¥" + fmt(deficit);
                        if (blockingAncestorId == null || deficit.compareTo(ancestorDeficit) > 0) {
                            blockingAncestorId = anc.getQuotaId();
                            ancestorDeficit = deficit;
                        }
                    }
                    addRule(resp, "ANCESTOR_CAP_" + anc.getQuotaId(),
                            "上级(" + levelLabel(anc.getQuotaLevel()) + ") #" + anc.getQuotaId() + " 共享上限",
                            "可用 ¥" + fmt(ancAvail),
                            "≥ ¥" + fmt(amount) + "（共享上限联动）",
                            "扣减后 ¥" + fmt(ancProj),
                            ancOk ? STATUS_PASS : STATUS_BLOCK,
                            ancOk ? "上级共享上限余额充足" : ancNote);
                }
            }

            HierarchyTraceNode node = new HierarchyTraceNode();
            node.setQuotaId(anc.getQuotaId());
            node.setCustomerId(anc.getCustomerId());
            node.setCustomerName(resolveCustomerName(anc.getCustomerId()));
            node.setQuotaLevel(anc.getQuotaLevel());
            node.setQuotaType(anc.getQuotaType());
            node.setQuotaStatus(anc.getQuotaStatus());
            node.setAllocationMode(isPreAllocatedQuota(anc) ? "PRE_ALLOCATED" : "SHARED");
            node.setTotalQuota(safe(anc.getTotalQuota()));
            node.setUsedQuota(safe(anc.getUsedQuota()));
            node.setAvailableQuota(ancAvail);
            node.setProjectedAvailableQuota(ancProj);
            node.setTargetNode(false);
            node.setStatus(ancStatus);
            node.setNote(ancNote);
            trace.add(node);
        }

        // 目标节点放入链路末尾
        HierarchyTraceNode targetNode = new HierarchyTraceNode();
        targetNode.setQuotaId(target.getQuotaId());
        targetNode.setCustomerId(target.getCustomerId());
        targetNode.setCustomerName(resp.getCustomerName());
        targetNode.setQuotaLevel(target.getQuotaLevel());
        targetNode.setQuotaType(target.getQuotaType());
        targetNode.setQuotaStatus(target.getQuotaStatus());
        targetNode.setAllocationMode(resp.getAllocationMode());
        targetNode.setTotalQuota(total);
        targetNode.setUsedQuota(used);
        targetNode.setAvailableQuota(available);
        targetNode.setProjectedAvailableQuota(projectedTargetAvail);
        targetNode.setTargetNode(true);
        boolean targetBlocked = resp.getRules().stream()
                .anyMatch(r -> STATUS_BLOCK.equals(r.getStatus())
                        && !r.getRuleCode().startsWith("ANCESTOR_"));
        boolean targetWarned = resp.getRules().stream()
                .anyMatch(r -> STATUS_WARN.equals(r.getStatus()));
        targetNode.setStatus(targetBlocked ? STATUS_BLOCK : (targetWarned ? STATUS_WARN : STATUS_PASS));
        targetNode.setNote(targetBlocked ? "本级存在阻断规则" : (targetWarned ? "本级有关注提示" : "本级试算通过"));
        trace.add(targetNode);
        resp.setHierarchyTrace(trace);

        // 7. 计算最大可通过金额与可执行建议（一键回填 / 同组调剂）
        if (isOccupyLike(action)) {
            BigDecimal maxPass = available.max(BigDecimal.ZERO);
            if (maxSingleCap != null && maxSingleCap.compareTo(maxPass) < 0) {
                maxPass = maxSingleCap.max(BigDecimal.ZERO);
            }
            if (minAncestorSharedAvail != null && minAncestorSharedAvail.compareTo(maxPass) < 0) {
                maxPass = minAncestorSharedAvail.max(BigDecimal.ZERO);
            }
            resp.setMaxPassingAmount(maxPass);

            if (amount.compareTo(maxPass) > 0 && maxPass.compareTo(BigDecimal.ZERO) > 0) {
                addSuggestion(resp, "FILL_AMOUNT",
                        "调减至最大可通过金额 ¥" + fmt(maxPass),
                        "综合自身可用余额、产品单笔比例上限与上级共享上限，本笔最高可通过 ¥" + fmt(maxPass)
                                + "。可一键回填并重新试算确认。",
                        maxPass, null, null, "一键回填 ¥" + fmt(maxPass));
            }

            // 同父级兄弟额度盈余调剂建议
            BigDecimal needed = amount.subtract(available);
            if (needed.compareTo(BigDecimal.ZERO) > 0 && target.getParentQuotaId() != null) {
                findSiblingDonor(target, needed).ifPresent(donor -> addSuggestion(resp, "GROUP_TRANSFER",
                        "可从同级额度 #" + donor.getQuotaId() + " 调剂 ¥" + fmt(needed),
                        "当前缺口 ¥" + fmt(needed) + "，同父节点下客户 " + donor.getCustomerId()
                                + " 额度 #" + donor.getQuotaId() + " 可用 ¥" + fmt(safe(donor.getAvailableQuota()))
                                + "，可考虑通过集团内额度调剂解决。",
                        null, donor.getQuotaId(), donor.getCustomerId(), null));
            } else if (blockingAncestorId != null && ancestorDeficit.compareTo(BigDecimal.ZERO) > 0) {
                addSuggestion(resp, "GROUP_TRANSFER",
                        "申请上调上级额度 #" + blockingAncestorId + " 至少 ¥" + fmt(ancestorDeficit),
                        "本级余额满足但受上级共享上限阻断，缺口 ¥" + fmt(ancestorDeficit)
                                + "，建议发起上级额度调增或减少同组其他成员占用。",
                        null, blockingAncestorId, null, null);
            }
        } else if ("RELEASE".equals(action)) {
            resp.setMaxPassingAmount(used.max(BigDecimal.ZERO));
            if (amount.compareTo(used) > 0 && used.compareTo(BigDecimal.ZERO) > 0) {
                addSuggestion(resp, "FILL_AMOUNT",
                        "调减至当前最大可释放金额 ¥" + fmt(used),
                        "当前已用余额为 ¥" + fmt(used) + "，可一键回填后重新试算。",
                        used, null, null, "一键回填 ¥" + fmt(used));
            }
        }

        finalizeVerdict(resp);
        return resp;
    }

    private java.util.Optional<CreditQuota> findSiblingDonor(CreditQuota target, BigDecimal needed) {
        List<CreditQuota> siblings = creditQuotaMapper.selectByParentQuotaId(target.getParentQuotaId());
        if (siblings == null || siblings.isEmpty()) {
            return java.util.Optional.empty();
        }
        return siblings.stream()
                .filter(s -> !s.getQuotaId().equals(target.getQuotaId()))
                .filter(s -> "ACTIVE".equals(s.getQuotaStatus()))
                .filter(s -> safe(s.getAvailableQuota()).compareTo(needed) >= 0)
                .sorted((a, b) -> safe(b.getAvailableQuota()).compareTo(safe(a.getAvailableQuota())))
                .findFirst();
    }

    private CreditQuota resolveTargetQuota(PreflightCheckRequestDTO request) {
        if (request.getQuotaId() != null) {
            CreditQuota byId = creditQuotaMapper.selectById(request.getQuotaId());
            if (byId != null) {
                return byId;
            }
        }
        if (request.getCustomerId() != null && !request.getCustomerId().isBlank()) {
            if (request.getProductType() != null && !request.getProductType().isBlank()) {
                CreditQuota match = creditQuotaMapper.selectByCustomerIdAndQuotaType(
                        request.getCustomerId().trim(), request.getProductType().trim());
                if (match != null) {
                    return match;
                }
            }
            List<CreditQuota> list = creditQuotaMapper.selectByCustomerId(request.getCustomerId().trim());
            if (list != null && !list.isEmpty()) {
                return list.get(0);
            }
        }
        return null;
    }

    private List<CreditQuota> collectAncestors(CreditQuota quota) {
        List<CreditQuota> ancestors = new ArrayList<>();
        if (quota == null || quota.getParentQuotaId() == null) {
            return ancestors;
        }
        Set<Long> visited = new HashSet<>();
        if (quota.getQuotaId() != null) {
            visited.add(quota.getQuotaId());
        }
        Long parentId = quota.getParentQuotaId();
        while (parentId != null && visited.add(parentId)) {
            CreditQuota parent = creditQuotaMapper.selectById(parentId);
            if (parent == null) {
                break;
            }
            ancestors.add(parent);
            parentId = parent.getParentQuotaId();
        }
        return ancestors;
    }

    private boolean isPreAllocatedQuota(CreditQuota quota) {
        if (quota == null || quota.getQuotaId() == null || quotaUsageDetailMapper == null) {
            return false;
        }
        List<QuotaUsageDetail> details = quotaUsageDetailMapper.selectByQuotaId(quota.getQuotaId());
        if (details == null || details.isEmpty()) {
            return false;
        }
        return details.stream().anyMatch(d -> "GROUP_QUOTA_DISTRIBUTE".equals(d.getBusinessType()));
    }

    private ProductQuotaConfigDTO resolveProductConfig(String productType) {
        if (productQuotaConfigService == null || productType == null || productType.isBlank()) {
            return null;
        }
        return productQuotaConfigService.getByCode(productType);
    }

    private String resolveCustomerName(String customerId) {
        if (customerInfoMapper == null || customerId == null) {
            return customerId;
        }
        CustomerInfo info = customerInfoMapper.selectById(customerId);
        return info != null && info.getCustomerName() != null ? info.getCustomerName() : customerId;
    }

    private String checkValidity(CreditQuota quota) {
        LocalDateTime now = LocalDateTime.now();
        if (quota.getEffectiveDate() != null && now.isBefore(quota.getEffectiveDate())) {
            return "尚未到达生效日期";
        }
        if (quota.getExpireDate() != null && now.isAfter(quota.getExpireDate())) {
            return "已超过到期日期";
        }
        return null;
    }

    private void addRule(PreflightCheckResponseDTO resp, String code, String name, String current,
                         String threshold, String projected, String status, String message) {
        RuleCheckItem item = new RuleCheckItem();
        item.setRuleCode(code);
        item.setRuleName(name);
        item.setCurrentValue(current);
        item.setThresholdAndSource(threshold);
        item.setProjectedValue(projected);
        item.setStatus(status);
        item.setMessage(message);
        resp.getRules().add(item);
    }

    private void addSuggestion(PreflightCheckResponseDTO resp, String type, String title, String detail,
                               BigDecimal recommendedAmount, Long relatedQuotaId, String relatedCustomerId,
                               String actionLabel) {
        ActionSuggestion s = new ActionSuggestion();
        s.setType(type);
        s.setTitle(title);
        s.setDetail(detail);
        s.setRecommendedAmount(recommendedAmount);
        s.setRelatedQuotaId(relatedQuotaId);
        s.setRelatedCustomerId(relatedCustomerId);
        s.setActionLabel(actionLabel);
        resp.getSuggestions().add(s);
    }

    private void finalizeVerdict(PreflightCheckResponseDTO resp) {
        int pass = 0, warn = 0, block = 0;
        for (RuleCheckItem item : resp.getRules()) {
            if (STATUS_BLOCK.equals(item.getStatus())) block++;
            else if (STATUS_WARN.equals(item.getStatus())) warn++;
            else pass++;
        }
        resp.setPassCount(pass);
        resp.setWarnCount(warn);
        resp.setBlockCount(block);
        if (block > 0) {
            resp.setVerdict(STATUS_BLOCK);
            resp.setSummary("预检阻断：共发现 " + block + " 项硬性阻断、" + warn + " 项关注提示，当前条件无法直接提交正式交易。");
        } else if (warn > 0) {
            resp.setVerdict(STATUS_WARN);
            resp.setSummary("预检提示：硬性规则全部通过，但有 " + warn + " 项软性风控提示需在审批前关注。");
        } else {
            resp.setVerdict(STATUS_PASS);
            resp.setSummary("预检通过：全部 " + pass + " 项额度余额、产品规则与多层管控校验均已满足。");
        }
    }

    private boolean isOccupyLike(String action) {
        return "OCCUPY".equals(action) || "PRE_OCCUPY".equals(action);
    }

    private String normalizeAction(String raw) {
        if (raw == null || raw.isBlank()) {
            return "OCCUPY";
        }
        return raw.trim().toUpperCase();
    }

    private String levelLabel(String level) {
        if ("GROUP".equalsIgnoreCase(level)) return "集团";
        if ("CUSTOMER".equalsIgnoreCase(level)) return "客户";
        if ("PRODUCT".equalsIgnoreCase(level)) return "产品";
        return level == null ? "额度" : level;
    }

    private String formatDateRange(CreditQuota quota) {
        String eff = quota.getEffectiveDate() != null ? quota.getEffectiveDate().toLocalDate().toString() : "不限";
        String exp = quota.getExpireDate() != null ? quota.getExpireDate().toLocalDate().toString() : "长期";
        return eff + " ~ " + exp;
    }

    private BigDecimal safe(BigDecimal val) {
        return val == null ? BigDecimal.ZERO : val;
    }

    private String fmt(BigDecimal val) {
        return safe(val).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
