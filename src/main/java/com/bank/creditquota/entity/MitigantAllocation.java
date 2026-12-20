package com.bank.creditquota.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 缓释品分配明细实体（对应表 t_mitigant_allocation）。
 */
@Data
public class MitigantAllocation {
    private Long allocationId;
    private Long mitigantId;
    private Long quotaId;
    private Long occupancyId;
    private BigDecimal allocatedCnyAmt;
    private BigDecimal releasedCnyAmt;
    private String allocationStatus;
    private LocalDateTime effectiveTime;
    private LocalDateTime releasedTime;
    private String remark;
    private String createdBy;
    private LocalDateTime createdTime;
    private String updatedBy;
    private LocalDateTime updatedTime;
}
