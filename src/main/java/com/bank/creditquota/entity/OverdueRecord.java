package com.bank.creditquota.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 逾期台账及催收进展。
 */
@Data
public class OverdueRecord {
    private Long overdueId;
    private String customerId;
    private Long quotaId;
    private String loanNo;                // 借据号
    private BigDecimal overduePrincipal;  // 逾期本金
    private BigDecimal overdueInterest;   // 逾期利息
    private BigDecimal recoveredAmount;   // 已收回金额
    private String currency;
    private LocalDate overdueStartDate;
    private Integer overdueDays;
    private String collectionStatus;      // PENDING/CONTACTED/PROMISED/LEGAL/RECOVERED
    private String collectionMethod;      // 最近催收方式
    private String collector;
    private LocalDateTime lastCollectionTime;
    private String collectionNote;
    private String status;                // OPEN/CLOSED
    private String createdBy;
    private LocalDateTime createdTime;
    private String updatedBy;
    private LocalDateTime updatedTime;

    // 查询展示字段（不落库）
    private String customerName;
}
