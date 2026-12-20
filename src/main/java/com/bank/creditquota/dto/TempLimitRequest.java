package com.bank.creditquota.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 临时额度申请/增额请求 DTO。
 */
@Data
public class TempLimitRequest {
    private Long quotaId;
    private BigDecimal tempLimitAmt;
    private LocalDate effectiveDate;
    private LocalDate expireDate;
    private String reason;
    private String requestedBy;
}
