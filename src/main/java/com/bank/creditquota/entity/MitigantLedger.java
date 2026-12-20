package com.bank.creditquota.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 低风险缓释品台账实体（对应表 t_mitigant_ledger）。
 * 与一般押品表 t_guarantee_collateral 物理隔离，仅承载低风险缓释品。
 */
@Data
public class MitigantLedger {
    private Long mitigantId;
    private String mitigantNo;
    private String customerId;
    private Long quotaId;
    private String mitigantType;
    private String poolMode;
    private String origCurrency;
    private BigDecimal origFaceAmt;
    private BigDecimal haircutRate;
    private BigDecimal fxRate;
    private BigDecimal netCnyAmt;
    private BigDecimal allocatedCnyAmt;
    private BigDecimal availableCnyAmt;
    private LocalDate maturityDate;
    private LocalDate valuationDate;
    private String mitigantStatus;
    private String externalRefNo;
    private String remark;
    private Integer version;
    private String createdBy;
    private LocalDateTime createdTime;
    private String updatedBy;
    private LocalDateTime updatedTime;
}
