package com.bank.creditquota.service;

import com.bank.creditquota.dto.PreflightCandidateDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO.HierarchyTraceNode;
import com.bank.creditquota.dto.PreflightLayerResultDTO;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.service.QuotaBalanceCalculator.QuotaBalance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * P1-5 预检逐层校验协作器（纯逻辑、零写副作用）。
 * <ul>
 *   <li>严格按顺序校验：品种分项（含串用标记）→ 批复 → 单一（L4/L3）→ 集团（L2/L1）。</li>
 *   <li>复用 {@link QuotaBalanceCalculator} 五词公式与冻结/到期判定。</li>
 *   <li>未传 quotaId 时构建候选额度列表；缺失 {@code revolvingType} 严格保持 {@code null}。</li>
 * </ul>
 */
public final class PreflightLayerEvaluator {

    public static final String LAYER_PRODUCT = "PRODUCT";
    public static final String LAYER_APPROVAL = "APPROVAL";
    public static final String LAYER_SINGLE = "SINGLE";
    public static final String LAYER_GROUP = "GROUP";

    public static final String STATUS_PASS = "PASS";
    public static final String STATUS_WARN = "WARN";
    public static final String STATUS_BLOCK = "BLOCK";
    public static final String STATUS_NOT_APPLICABLE = "NOT_APPLICABLE";
    public static final String NOTE_NOT_APPLICABLE = "无挂接数据（不适用）";

    private PreflightLayerEvaluator() {
    }

    /**
     * 逐层校验输入上下文。
     */
    public record EvaluationContext(
            CreditQuota productQuota,
            CreditQuota approvalQuota,
            CreditQuota singleQuota,
            CreditQuota groupQuota,
            BigDecimal requestedExposure,
            boolean interchangeable,
            List<CreditQuota> siblingQuotas,
            LocalDate today
    ) {
    }

    /**
     * 逐层校验汇总输出。
     */
    public record EvaluationSummary(
            List<PreflightLayerResultDTO> layers,
            boolean allPassed,
            String blockedLayerCode,
            String blockedLayerName,
            BigDecimal blockedShortfall
    ) {
    }

    public static EvaluationSummary evaluate(EvaluationContext ctx) {
        LocalDate effectiveToday = ctx.today() != null ? ctx.today() : LocalDate.now();
        BigDecimal requested = scale2(nz(ctx.requestedExposure()));

        List<PreflightLayerResultDTO> results = new ArrayList<>();
        if (ctx.productQuota() != null) {
            results.add(evaluateProductLayer(ctx.productQuota(), requested,
                    ctx.interchangeable(), ctx.siblingQuotas(), effectiveToday));
        } else {
            results.add(notApplicableLayer(LAYER_PRODUCT, "品种分项"));
        }
        if (ctx.approvalQuota() != null) {
            results.add(evaluateSingleQuotaLayer(LAYER_APPROVAL, "批复",
                    ctx.approvalQuota(), requested, effectiveToday));
        } else {
            results.add(missingApproval());
        }
        if (ctx.singleQuota() != null) {
            results.add(evaluateSingleQuotaLayer(LAYER_SINGLE, "单一",
                    ctx.singleQuota(), requested, effectiveToday));
        } else {
            results.add(notApplicableLayer(LAYER_SINGLE, "单一"));
        }
        if (ctx.groupQuota() != null) {
            results.add(evaluateSingleQuotaLayer(LAYER_GROUP, "集团",
                    ctx.groupQuota(), requested, effectiveToday));
        } else {
            results.add(notApplicableLayer(LAYER_GROUP, "集团"));
        }

        return summarize(results);
    }

    private static PreflightLayerResultDTO missingApproval() {
        var missing = notApplicableLayer(LAYER_APPROVAL, "批复");
        missing.setStatus("MODEL_GAP");
        missing.setNote("模型缺口：缺少独立批复层占用及冻结余额，未校验批复层。");
        return missing;
    }

    /** 预检已按动作、预计释放及分配方式完成规则校验。分层明细直接投影同一链路。 */
    static EvaluationSummary fromTrace(List<HierarchyTraceNode> trace) {
        List<PreflightLayerResultDTO> results = new ArrayList<>();
        appendLevel(results, trace, "PRODUCT", LAYER_PRODUCT, "品种分项");
        results.add(missingApproval());
        appendLevel(results, trace, "CUSTOMER", LAYER_SINGLE, "单一");
        appendLevel(results, trace, "GROUP", LAYER_GROUP, "集团");
        return summarize(results);
    }

    private static void appendLevel(List<PreflightLayerResultDTO> results, List<HierarchyTraceNode> trace,
                                    String level, String code, String name) {
        int before = results.size();
        for (int i = trace.size() - 1; i >= 0; i--) {
            HierarchyTraceNode node = trace.get(i);
            if (!level.equalsIgnoreCase(node.getQuotaLevel())) continue;
            var row = new PreflightLayerResultDTO();
            row.setLayerCode(code);
            row.setLayerName(name);
            row.setQuotaId(node.getQuotaId());
            row.setCustomerId(node.getCustomerId());
            row.setQuotaLevel(level);
            row.setRevolvingType(normalizeRevolvingType(node.getRevolvingType()));
            row.setLimit(node.getTotalQuota());
            row.setOccupied(node.getUsedQuota());
            row.setFrozenOccupied(node.getFrozenQuota());
            row.setAvailable(node.getAvailableQuota());
            row.setRequestedExposure(node.getRequestedExposure());
            BigDecimal remaining = scale2(node.getProjectedAvailableQuota());
            row.setProjectedRemaining(remaining);
            if (remaining.signum() < 0) row.setShortfall(remaining.negate());
            row.setStatus(node.getStatus());
            row.setNote(node.getNote());
            results.add(row);
        }
        if (before == results.size()) results.add(notApplicableLayer(code, name));
    }

    private static EvaluationSummary summarize(List<PreflightLayerResultDTO> results) {
        String blockedCode = null;
        String blockedName = null;
        BigDecimal blockedGap = null;
        for (PreflightLayerResultDTO r : results) {
            if (STATUS_BLOCK.equals(r.getStatus())) {
                blockedCode = r.getLayerCode();
                blockedName = r.getLayerName();
                blockedGap = r.getShortfall();
                break;
            }
        }
        return new EvaluationSummary(results, blockedCode == null, blockedCode, blockedName, blockedGap);
    }

    private static PreflightLayerResultDTO evaluateProductLayer(CreditQuota quota,
                                                                BigDecimal requested,
                                                                boolean interchangeable,
                                                                List<CreditQuota> siblings,
                                                                LocalDate today) {
        PreflightLayerResultDTO dto = evaluateSingleQuotaLayer(
                LAYER_PRODUCT, "品种分项", quota, requested, today);
        dto.setInterchangeable(interchangeable);

        if (STATUS_BLOCK.equals(dto.getStatus())
                && dto.getShortfall().compareTo(BigDecimal.ZERO) > 0
                && !QuotaBalanceCalculator.isFrozenOrExpired(quota, today)
                && interchangeable
                && siblings != null) {
            BigDecimal needed = dto.getShortfall();
            for (CreditQuota sib : siblings) {
                if (sib == null || (quota.getQuotaId() != null && quota.getQuotaId().equals(sib.getQuotaId()))) {
                    continue;
                }
                QuotaBalance sibBal = QuotaBalanceCalculator.calculate(sib, today);
                if (sibBal.available().compareTo(needed) >= 0) {
                    dto.setStatus(STATUS_PASS);
                    dto.setTransferFromQuotaId(sib.getQuotaId());
                    dto.setTransferAmount(scale2(needed));
                    dto.setShortfall(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                    dto.setProjectedRemaining(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                    dto.setNote("品种分项余额不足，已按批复可串用规则从同批复分项 quotaId="
                            + sib.getQuotaId() + " 调剂 ¥" + scale2(needed).toPlainString());
                    return dto;
                }
            }
            dto.setNote("品种分项不足且可串用同批复其他分项余额亦不足，缺口 ¥" + dto.getShortfall().toPlainString());
        } else if (STATUS_BLOCK.equals(dto.getStatus())
                && dto.getShortfall().compareTo(BigDecimal.ZERO) > 0
                && !QuotaBalanceCalculator.isFrozenOrExpired(quota, today)
                && !interchangeable) {
            dto.setNote("品种分项余额不足且默认不可串用，缺口 ¥" + dto.getShortfall().toPlainString());
        }
        return dto;
    }

    private static PreflightLayerResultDTO evaluateSingleQuotaLayer(String layerCode,
                                                                    String layerName,
                                                                    CreditQuota quota,
                                                                    BigDecimal requested,
                                                                    LocalDate today) {
        QuotaBalance bal = QuotaBalanceCalculator.calculate(quota, today);
        PreflightLayerResultDTO dto = new PreflightLayerResultDTO();
        dto.setLayerCode(layerCode);
        dto.setLayerName(layerName);
        dto.setQuotaId(quota.getQuotaId());
        dto.setCustomerId(quota.getCustomerId());
        dto.setQuotaLevel(quota.getQuotaLevel());
        dto.setLimit(scale2(bal.limit()));
        dto.setOccupied(scale2(bal.exposureOccupied()));
        dto.setFrozenOccupied(scale2(bal.frozenOccupied()));
        dto.setAvailable(scale2(bal.available()));
        dto.setRequestedExposure(scale2(requested));
        dto.setRevolvingType(normalizeRevolvingType(quota.getRevolvingType()));

        BigDecimal remaining = scale2(bal.available().subtract(requested));
        dto.setProjectedRemaining(remaining);

        boolean frozenOrExpired = QuotaBalanceCalculator.isFrozenOrExpired(quota, today);
        if (frozenOrExpired) {
            dto.setShortfall(scale2(requested));
            dto.setStatus(STATUS_BLOCK);
            dto.setNote(layerName + "额度已冻结或到期（可用计为 0），不可新增占用");
        } else if (remaining.compareTo(BigDecimal.ZERO) < 0) {
            BigDecimal gap = scale2(requested.subtract(bal.available()));
            dto.setShortfall(gap);
            dto.setStatus(STATUS_BLOCK);
            dto.setNote(layerName + "可用额度不足，缺口 ¥" + gap.toPlainString());
        } else {
            dto.setShortfall(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            dto.setStatus(STATUS_PASS);
            dto.setNote(layerName + "校验通过，拟占用后剩余 ¥" + remaining.toPlainString());
        }
        return dto;
    }

    public static List<PreflightCandidateDTO> buildCandidates(List<CreditQuota> quotas,
                                                              String productType,
                                                              LocalDate today) {
        if (quotas == null || quotas.isEmpty()) {
            return Collections.emptyList();
        }
        LocalDate effectiveToday = today != null ? today : LocalDate.now();
        String normProduct = QuotaResolver.normalizeProductType(productType);
        List<PreflightCandidateDTO> out = new ArrayList<>();
        for (CreditQuota q : quotas) {
            if (q == null) {
                continue;
            }
            if (normProduct != null && !normProduct.isBlank() && !QuotaResolver.matchesProduct(q, normProduct)) {
                continue;
            }
            QuotaBalance bal = QuotaBalanceCalculator.calculate(q, effectiveToday);
            PreflightCandidateDTO c = new PreflightCandidateDTO();
            c.setQuotaId(q.getQuotaId());
            c.setCustomerId(q.getCustomerId());
            c.setProductType(QuotaResolver.productForDisplay(q, normProduct));
            c.setQuotaLevel(q.getQuotaLevel());
            c.setLimit(scale2(bal.limit()));
            c.setAvailable(scale2(bal.available()));
            c.setQuotaStatus(q.getQuotaStatus());
            c.setRevolvingType(normalizeRevolvingType(q.getRevolvingType()));
            out.add(c);
        }
        out.sort(CANDIDATE_ORDER);
        return out;
    }

    private static final Comparator<PreflightCandidateDTO> CANDIDATE_ORDER = Comparator
            .comparingInt((PreflightCandidateDTO c) -> isDemoProductType(c.getProductType()) ? 1 : 0)
            .thenComparingInt(c -> isActiveWithPositiveAvailable(c) ? 0 : 1)
            .thenComparing(PreflightCandidateDTO::getQuotaId, Comparator.nullsLast(Comparator.naturalOrder()));

    private static boolean isDemoProductType(String productType) {
        return productType != null && productType.trim().toUpperCase().startsWith("DEMO_");
    }

    private static boolean isActiveWithPositiveAvailable(PreflightCandidateDTO c) {
        return "ACTIVE".equalsIgnoreCase(c.getQuotaStatus())
                && c.getAvailable() != null
                && c.getAvailable().compareTo(BigDecimal.ZERO) > 0;
    }

    private static PreflightLayerResultDTO notApplicableLayer(String layerCode, String layerName) {
        PreflightLayerResultDTO dto = new PreflightLayerResultDTO();
        dto.setLayerCode(layerCode);
        dto.setLayerName(layerName);
        dto.setStatus(STATUS_NOT_APPLICABLE);
        dto.setNote(NOTE_NOT_APPLICABLE);
        // 金额字段（limit/occupied/frozenOccupied/available/requestedExposure/projectedRemaining/shortfall）严格保持 null
        return dto;
    }

    private static String normalizeRevolvingType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null; // 缺失返回 null，绝不编造
        }
        return raw.trim().toUpperCase();
    }

    private static BigDecimal nz(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }

    private static BigDecimal scale2(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
