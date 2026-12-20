package com.bank.creditquota.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 提前 30/7 天到期清单项 DTO（只读）。
 */
@Data
public class ExpiringQuotaItem {
    private Long quotaId;
    private String customerId;
    private Long approvalId;
    private String quotaType;
    private String quotaStatus;
    private LocalDate expireDate;
    private long daysToExpire;
    private String windowBucket;
    private BigDecimal totalQuota;
    private BigDecimal usedQuota;
    private BigDecimal availableQuota;
    private boolean hasTempLimit;
}
