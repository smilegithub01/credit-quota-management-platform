package com.bank.creditquota.dto;

import com.bank.creditquota.enums.ReservationStatus;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 预占状态机记录 DTO。
 */
@Data
public class ReservationRecord {
    private String reservationNo;
    private String requestId;
    private String coreTxnNo;
    private Long quotaId;
    private Long approvalId;
    private String customerId;
    private String businessSystem;
    private String businessRefNo;
    private String productCode;
    private ReservationStatus status;
    private BigDecimal reservedNominalAmt;
    private BigDecimal reservedExposureAmt;
    private BigDecimal confirmedNominalAmt;
    private BigDecimal confirmedExposureAmt;
    private BigDecimal releasedNominalAmt;
    private BigDecimal releasedExposureAmt;
    private BigDecimal overLimitAmt;
    private String alertCode;
    private String alertMessage;
    private LocalDateTime expireAt;
    private LocalDateTime createdTime;
    private LocalDateTime updatedTime;
    private boolean idempotentReplay;
}
