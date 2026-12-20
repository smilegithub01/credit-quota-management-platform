package com.bank.creditquota.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 业务前试算与规则预检（Dry-run / Pre-flight Check）请求参数。
 * 对齐 PR-5 升级：支持敞口口径模式（CONFIRMED_ONLY / WITH_EXPECTED）、保证金/CCF、外汇折算与三时间轴日期。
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

    /** 原币币种（默认 CNY） */
    private String origCurrency;

    /** 折人民币汇率（默认 1.000000） */
    private BigDecimal fxRate;

    /** 已提供保证金/低风险缓释金额（折人民币，元，默认 0.00） */
    private BigDecimal marginAmount;

    /** 信用转换系数 CCF（可选；为空时取额度节点配置，默认为 1.000000） */
    private BigDecimal ccfRate;

    /** 敞口统计口径模式：CONFIRMED_ONLY（默认） / WITH_EXPECTED（允许计入预计释放产出 CONDITIONAL_PASS） */
    private String exposureBasisMode;

    /** 预计释放/回笼敞口金额（仅 WITH_EXPECTED 模式生效，TC-03） */
    private BigDecimal expectedReleaseAmount;

    /** 业务起息/生效日（可选；为空时默认当日，用于三时间轴最长周期校验） */
    private LocalDate valueDate;

    /** 业务到期日（可选；用于三时间轴单笔最晚到期日/最长周期/清理截止日校验） */
    private LocalDate businessMaturityDate;

    /** 试算操作人（可选，记入 t_precheck_snapshot.created_by） */
    private String operator;

    /** 数据域（STORY / SIM），为空默认 STORY */
    private String realm;
}
