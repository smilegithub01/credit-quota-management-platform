package com.bank.creditquota.entity;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 贷后检查记录。
 * 检查类型：首次检查/常规检查/专项检查；检查方式：现场/非现场。
 */
@Data
public class PostLoanInspection {
    private Long inspectionId;
    private String inspectionNo;        // 检查编号
    private String customerId;
    private Long quotaId;
    private String inspectionType;      // FIRST/REGULAR/SPECIAL
    private String inspectionMethod;    // ONSITE/OFFSITE
    private LocalDate plannedDate;      // 计划检查日
    private LocalDate actualDate;       // 实际检查日
    private String inspector;           // 检查人
    private String status;              // PLANNED/COMPLETED
    private String conclusion;          // NORMAL/ATTENTION/RISK
    private String riskSignals;         // 风险信号
    private String rectification;       // 整改要求
    private LocalDate nextInspectionDate;
    private String remark;
    private String createdBy;
    private LocalDateTime createdTime;
    private String updatedBy;
    private LocalDateTime updatedTime;

    // 查询展示字段（不落库）
    private String customerName;
    private Boolean overdue;            // 计划日期已过但未完成
}
