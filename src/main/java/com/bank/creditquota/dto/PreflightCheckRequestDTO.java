package com.bank.creditquota.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 业务前试算与规则预检（Dry-run / Pre-flight Check）请求参数。
 * 纯只读试算，不加锁、不落库、不改变任何额度状态。
 */
@Data
public class PreflightCheckRequestDTO {

    /** 客户编号（与 quotaId 至少提供一项） */
    private String customerId;

    /** 指定额度ID（可选；为空时按 customerId + productType/quotaType 自动匹配） */
    private Long quotaId;

    /** 产品类型/产品代码（如 CREDIT_LINE / WORKING_CAPITAL） */
    private String productType;

    /** 业务动作：OCCUPY / PRE_OCCUPY / RELEASE / FREEZE / ADJUST */
    @NotNull(message = "业务动作不能为空")
    private String actionType;

    /** 试算金额（调整时表示目标总额度或变更后总额度） */
    @NotNull(message = "试算金额不能为空")
    @DecimalMin(value = "0.01", message = "试算金额必须大于 0")
    private BigDecimal amount;

    /** 业务期限（月，可选） */
    private Integer termMonths;

    /** 是否预占模式（可选，未传时以 actionType == PRE_OCCUPY 为准） */
    private Boolean preOccupy;

    /** 担保方式（可选：COLLATERAL 抵质押 / GUARANTEE 保证 / PLEDGE 质押 / CREDIT 信用） */
    private String guaranteeMode;
}
