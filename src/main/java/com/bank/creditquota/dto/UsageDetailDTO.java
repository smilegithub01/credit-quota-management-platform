package com.bank.creditquota.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 流水明细视图：流水 + 客户名 + 额度信息，供「业务明细」表格展示。
 * 指标不做加工，金额/状态口径沿用实体字段。
 */
@Data
public class UsageDetailDTO {
    private Long detailId;
    private Long quotaId;
    private String customerId;
    private String customerName;
    private String quotaType;
    private String quotaSubtype;
    private String quotaLevel;
    private String usageId;
    private String transactionType;
    private BigDecimal transactionAmount;
    private BigDecimal beforeBalance;
    private BigDecimal afterBalance;
    private String businessType;
    private String businessSystem;
    private String businessRefNo;
    private String operator;
    private LocalDateTime transactionTime;
    private String remark;
    private String createdBy;
    private LocalDateTime createdTime;
}
