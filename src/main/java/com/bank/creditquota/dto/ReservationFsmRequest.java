package com.bank.creditquota.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 预占完整状态机请求 DTO（含强制幂等键 requestId / coreTxnNo）。
 */
@Data
public class ReservationFsmRequest {
    /** 预占阶段强制幂等键 */
    private String requestId;
    /** 确认阶段强制幂等键（核心交易流水号） */
    private String coreTxnNo;
    /** 预占流水号 */
    private String reservationNo;
    private Long quotaId;
    private Long approvalId;
    private String customerId;
    private String businessSystem;
    private String businessRefNo;
    private String productCode;
    private BigDecimal nominalAmt;
    private BigDecimal exposureAmt;
    private LocalDateTime expireAt;
    private String operator;
    private String reason;
}
