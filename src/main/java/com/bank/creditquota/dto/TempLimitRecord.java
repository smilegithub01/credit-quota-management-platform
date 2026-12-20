package com.bank.creditquota.dto;

import com.bank.creditquota.enums.TempLimitStatus;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 临时额度生命周期记录 DTO。
 */
@Data
public class TempLimitRecord {
    private String tempLimitId;
    private Long quotaId;
    private String customerId;
    private BigDecimal baseLimitAmt;
    private BigDecimal tempLimitAmt;
    private BigDecimal effectiveLimitAmt;
    private LocalDate effectiveDate;
    private LocalDate expireDate;
    private TempLimitStatus tempStatus;
    private Long approvalActionId;
    private String requestedBy;
    private String confirmedBy;
    private String reason;
    private boolean lockAddedOnExpiry;
    private BigDecimal overBaseAmt;
    private LocalDateTime updatedTime;
}
