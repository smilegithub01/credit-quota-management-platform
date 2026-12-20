package com.bank.creditquota.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 日终对账差异池实体（t_recon_break，阶段 C-2）。
 */
@Data
public class ReconBreak {
    private Long breakId;
    private LocalDate fileDate;
    private String batchNo;
    private String businessRefNo;
    private Long quotaId;
    private String customerId;
    private BigDecimal coreConfirmedAmt;
    private BigDecimal uqmsConfirmedAmt;
    private BigDecimal diffAmt;
    private String breakType;
    private String breakStatus;
    private Long lockId;
    private Long approvalActionId;
    private String resolvedBy;
    private LocalDateTime resolvedTime;
    private String remark;
    private LocalDateTime createdTime;
    private LocalDateTime updatedTime;
}
