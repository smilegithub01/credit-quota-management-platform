package com.bank.creditquota.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 核心系统预占/确认/取消标准协议请求 DTO（阶段 C-2）。
 */
@Data
public class CoreReservationProtocolRequest {
    private String requestId;
    private String coreTxnNo;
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
