package com.bank.creditquota.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 贷款五级分类。
 * 行业标准拨备率：正常 1%、关注 2%、次级 25%、可疑 50%、损失 100%。
 */
@Data
public class LoanClassification {
    private Long classificationId;
    private String customerId;
    private Long quotaId;
    private LocalDate classificationDate;
    private String fiveLevel;            // NORMAL/WATCH/SUBSTANDARD/DOUBTFUL/LOSS
    private Integer overdueDays;
    private BigDecimal exposureAmount;   // 风险暴露
    private BigDecimal provisionRate;    // 拨备率（%）
    private BigDecimal provisionAmount;  // 应计提拨备
    private String classifier;
    private String status;               // DRAFT/CONFIRMED
    private String remark;
    private String createdBy;
    private LocalDateTime createdTime;
    private String updatedBy;
    private LocalDateTime updatedTime;

    // 查询展示字段（不落库）
    private String customerName;
}
