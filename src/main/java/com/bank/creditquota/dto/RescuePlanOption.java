package com.bank.creditquota.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 确定性破局方案选项（由 RescuePlanSolver 纯算法产出，无副作用）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RescuePlanOption {

    /** 破局方案类型：ADD_MARGIN / REDUCE_AMOUNT / RELEASE_EXPECTED / GROUP_TRANSFER */
    private String planType;

    /** 关联阻断错误码（如 UQMS-B001 / UQMS-B023） */
    private String errorCode;

    /** 方案标题 */
    private String title;

    /** 方案详细说明 */
    private String description;

    /** 精确需补足/调整金额（元） */
    private BigDecimal requiredAmount;

    /** 币种/单位（默认 CNY） */
    private String unit;

    /** 确定性计算公式说明 */
    private String formula;

    /** 是否为首选推荐方案 */
    private boolean recommended;
}
