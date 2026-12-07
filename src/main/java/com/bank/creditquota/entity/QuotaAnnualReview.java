package com.bank.creditquota.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 额度年审：年度重检客户授信额度。
 * 结论 MAINTAIN/INCREASE/DECREASE/EXIT，审批通过后可按核定额度调整额度总量。
 */
@Data
public class QuotaAnnualReview {
    private Long reviewId;
    private String reviewNo;
    private String customerId;
    private Long quotaId;
    private Integer reviewYear;
    private BigDecimal currentTotalQuota;
    private BigDecimal proposedQuota;
    private BigDecimal approvedQuota;
    private String reviewConclusion;    // MAINTAIN/INCREASE/DECREASE/EXIT
    private String basis;               // 年审依据
    private String status;              // DRAFT/SUBMITTED/APPROVED/REJECTED
    private String reviewer;
    private LocalDate reviewDate;
    private String approveOpinion;
    private String createdBy;
    private LocalDateTime createdTime;
    private String updatedBy;
    private LocalDateTime updatedTime;

    // 查询展示字段（不落库）
    private String customerName;
}
