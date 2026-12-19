package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.RescuePlanOption;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 纯确定性破局方案反推求解器（无 DB 写入、无外部依赖）。
 * <p>
 * 针对预检 BLOCK 场景（如敞口不足 UQMS-B001 / UQMS-B004、最低保证金比例不足 UQMS-B023），
 * 精确反推出可操作的破局方案（ADD_MARGIN 补足保证金金额、REDUCE_AMOUNT 调减名义金额等）。
 */
@Component
public class RescuePlanSolver {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final String UNIT_CNY = "CNY";

    /**
     * 破局求解输入上下文（纯内存值对象）。
     */
    public record SolverInput(
            BigDecimal nominalCnyAmount,      // 拟办理名义金额（折人民币，元）
            BigDecimal providedMarginCny,     // 已提供保证金/低风险缓释金额（元）
            BigDecimal ccfRate,               // 信用转换系数 CCF（0 < ccf <= 1）
            BigDecimal availableExposureCny,  // 当前可用敞口额度（元）
            BigDecimal minMarginRatio,        // 最低保证金比例（0 <= ratio <= 1）
            BigDecimal maxSingleCapCny,       // 产品单笔上限（可为空）
            BigDecimal ancestorSharedAvailCny // 上级共享可用上限（可为空）
    ) {}

    /**
     * 针对给定敞口/保证金约束反推可操作破局方案。
     *
     * @param input 纯内存约束输入
     * @return 按优先级排序的破局方案列表（为空表示无敞口或保证金阻断）
     */
    public List<RescuePlanOption> solve(SolverInput input) {
        List<RescuePlanOption> plans = new ArrayList<>();
        if (input == null) {
            return plans;
        }

        BigDecimal nominal = nz(input.nominalCnyAmount()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal margin = nz(input.providedMarginCny()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal ccf = normalizeCcf(input.ccfRate());
        BigDecimal availExp = nz(input.availableExposureCny()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal minRatio = nz(input.minMarginRatio());

        BigDecimal netRiskBase = nominal.subtract(margin).max(BigDecimal.ZERO);
        BigDecimal requiredExposure = netRiskBase.multiply(ccf).setScale(2, RoundingMode.HALF_UP);
        BigDecimal exposureDeficit = requiredExposure.subtract(availExp).max(BigDecimal.ZERO);

        BigDecimal marginNeededForExposure = ZERO;
        if (exposureDeficit.compareTo(BigDecimal.ZERO) > 0) {
            // ΔM_exposure = ceil_2((requiredExposure - availableExposure) / ccf)
            marginNeededForExposure = exposureDeficit.divide(ccf, 2, RoundingMode.CEILING);
        }

        BigDecimal requiredMinMargin = ZERO;
        BigDecimal marginNeededForRatio = ZERO;
        if (minRatio.compareTo(BigDecimal.ZERO) > 0 && nominal.compareTo(BigDecimal.ZERO) > 0) {
            requiredMinMargin = nominal.multiply(minRatio).setScale(2, RoundingMode.CEILING);
            if (margin.compareTo(requiredMinMargin) < 0) {
                marginNeededForRatio = requiredMinMargin.subtract(margin).setScale(2, RoundingMode.CEILING);
            }
        }

        boolean exposureBlocked = exposureDeficit.compareTo(BigDecimal.ZERO) > 0;
        boolean marginRatioBlocked = marginNeededForRatio.compareTo(BigDecimal.ZERO) > 0;

        if (!exposureBlocked && !marginRatioBlocked) {
            return plans;
        }

        // 1. TC-02a：敞口不足（UQMS-B001）-> 补足保证金金额
        if (exposureBlocked) {
            String formula = "补足保证金 = (拟占敞口 ¥" + fmt(requiredExposure)
                    + " - 可用敞口 ¥" + fmt(availExp)
                    + ") / CCF(" + ccf.stripTrailingZeros().toPlainString() + ") = ¥"
                    + fmt(marginNeededForExposure);
            plans.add(RescuePlanOption.builder()
                    .planType("ADD_MARGIN")
                    .errorCode(UqmsErrorCode.B001.getCode())
                    .title("补足保证金 ¥" + fmt(marginNeededForExposure) + " 以覆盖敞口缺口")
                    .description("当前拟占敞口 ¥" + fmt(requiredExposure)
                            + " 超出可用敞口 ¥" + fmt(availExp)
                            + "，缺口 ¥" + fmt(exposureDeficit)
                            + "。追加保证金/低风险缓释后即可满足敞口校验。")
                    .requiredAmount(marginNeededForExposure)
                    .unit(UNIT_CNY)
                    .formula(formula)
                    .recommended(marginNeededForExposure.compareTo(marginNeededForRatio) >= 0)
                    .build());
        }

        // 2. TC-02b：最低保证金比例不足（UQMS-B023）-> 补足保证金金额
        if (marginRatioBlocked) {
            String pct = minRatio.multiply(HUNDRED).stripTrailingZeros().toPlainString();
            String formula = "补足保证金 = 名义金额 ¥" + fmt(nominal)
                    + " × 最低保证金比例(" + pct + "%) - 已缴保证金 ¥" + fmt(margin)
                    + " = ¥" + fmt(marginNeededForRatio);
            plans.add(RescuePlanOption.builder()
                    .planType("ADD_MARGIN")
                    .errorCode(UqmsErrorCode.B023.getCode())
                    .title("补足保证金 ¥" + fmt(marginNeededForRatio) + " 以满足最低保证金比例 " + pct + "%")
                    .description("按最低保证金比例 " + pct + "% 要求，最低需缴存保证金 ¥" + fmt(requiredMinMargin)
                            + "，当前已缴 ¥" + fmt(margin)
                            + "，差额 ¥" + fmt(marginNeededForRatio) + "。")
                    .requiredAmount(marginNeededForRatio)
                    .unit(UNIT_CNY)
                    .formula(formula)
                    .recommended(!exposureBlocked || marginNeededForRatio.compareTo(marginNeededForExposure) > 0)
                    .build());
        }

        // 3. 若同时命中两类阻断且金额不同，追加一条合并兜底 ADD_MARGIN 方案
        if (exposureBlocked && marginRatioBlocked) {
            BigDecimal combined = marginNeededForExposure.max(marginNeededForRatio);
            plans.add(RescuePlanOption.builder()
                    .planType("ADD_MARGIN")
                    .errorCode(UqmsErrorCode.B023.getCode())
                    .title("一次性补足保证金 ¥" + fmt(combined) + "（同时解除敞口与保证金比例阻断）")
                    .description("取敞口缺口需补 ¥" + fmt(marginNeededForExposure)
                            + " 与最低保证金比例需补 ¥" + fmt(marginNeededForRatio) + " 的最大值。")
                    .requiredAmount(combined)
                    .unit(UNIT_CNY)
                    .formula("max(¥" + fmt(marginNeededForExposure) + ", ¥" + fmt(marginNeededForRatio) + ") = ¥" + fmt(combined))
                    .recommended(true)
                    .build());
        }

        // 4. 辅助破局方案：REDUCE_AMOUNT（调减拟办理名义金额至最大可通过值）
        BigDecimal maxNominalByExposure = margin.add(availExp.divide(ccf, 2, RoundingMode.DOWN));
        BigDecimal maxNominal = maxNominalByExposure;
        if (minRatio.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal maxNominalByMargin = margin.divide(minRatio, 2, RoundingMode.DOWN);
            if (maxNominalByMargin.compareTo(maxNominal) < 0) {
                maxNominal = maxNominalByMargin;
            }
        }
        if (input.maxSingleCapCny() != null && input.maxSingleCapCny().compareTo(maxNominal) < 0) {
            maxNominal = input.maxSingleCapCny().setScale(2, RoundingMode.DOWN);
        }
        if (input.ancestorSharedAvailCny() != null && input.ancestorSharedAvailCny().compareTo(maxNominal) < 0) {
            maxNominal = input.ancestorSharedAvailCny().setScale(2, RoundingMode.DOWN);
        }
        maxNominal = maxNominal.max(ZERO);
        if (maxNominal.compareTo(nominal) < 0) {
            String primaryCode = marginRatioBlocked ? UqmsErrorCode.B023.getCode() : UqmsErrorCode.B001.getCode();
            plans.add(RescuePlanOption.builder()
                    .planType("REDUCE_AMOUNT")
                    .errorCode(primaryCode)
                    .title("调减拟办理金额至 ¥" + fmt(maxNominal))
                    .description("在维持当前保证金 ¥" + fmt(margin)
                            + " 不变的前提下，将本笔名义金额调减至 ¥" + fmt(maxNominal) + " 以内即可通过校验。")
                    .requiredAmount(maxNominal)
                    .unit(UNIT_CNY)
                    .formula("min(敞口反推上限, 保证金反推上限, 单笔/上级上限) = ¥" + fmt(maxNominal))
                    .recommended(false)
                    .build());
        }

        return plans;
    }

    private BigDecimal normalizeCcf(BigDecimal raw) {
        if (raw == null || raw.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ONE.setScale(6, RoundingMode.HALF_UP);
        }
        return raw;
    }

    private BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private String fmt(BigDecimal v) {
        return nz(v).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
