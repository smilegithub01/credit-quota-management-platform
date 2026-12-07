package com.bank.creditquota.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 押品/担保物台账。
 * 行业口径：可担保额度 = 评估价值 × 抵押率；担保覆盖率 = 担保债权 / 评估价值。
 */
@Data
public class GuaranteeCollateral {
    private Long collateralId;
    private String collateralNo;          // 押品编号
    private String customerId;            // 客户ID
    private Long quotaId;                 // 关联额度（可空）
    private String collateralType;        // 押品类型
    private String collateralName;        // 押品名称
    private String ownershipNo;           // 权证/单证编号
    private String ownerName;             // 所有权人
    private String currency;              // 币种
    private BigDecimal appraisedValue;    // 评估价值
    private BigDecimal mortgageRate;      // 抵押率（%）
    private BigDecimal guaranteedAmount;  // 担保债权本金
    private LocalDate valuationDate;      // 评估基准日
    private String appraiser;             // 评估机构
    private String registerStatus;        // 登记状态 UNREGISTERED/REGISTERED/RELEASED
    private LocalDate registerDate;       // 登记日期
    private LocalDate insuranceExpireDate;// 保险到期日
    private LocalDate revaluationDueDate; // 下次重估日
    private String status;                // VALID/EXPIRED/RELEASED
    private String remark;
    private String createdBy;
    private LocalDateTime createdTime;
    private String updatedBy;
    private LocalDateTime updatedTime;

    // 查询展示字段（不落库）
    private String customerName;
    private BigDecimal availableGuaranteeAmount;
    private BigDecimal coverageRate;
}
