package com.bank.creditquota.dto.mitigant;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 缓释品分摊结果 DTO。
 */
@Data
public class MitigantAllocationResult {
    private Long allocationId;
    private Long mitigantId;
    private Long quotaId;
    private Long occupancyId;
    private BigDecimal allocatedCnyAmt;
    private BigDecimal totalAllocatedCnyAmt;
    private BigDecimal remainingAvailableAmt;
    private String status;
}
