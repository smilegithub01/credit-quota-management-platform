package com.bank.creditquota.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 日终对账文件明细项 DTO。
 */
@Data
public class ReconBatchItem {
    private String businessRefNo;
    private Long quotaId;
    private String customerId;
    private BigDecimal coreConfirmedAmt;
    /** 截止时点后的在途预占标记：为 true 时显式排除，不报差异 */
    private boolean preOccupiedInFlight;
    private String remark;
}
