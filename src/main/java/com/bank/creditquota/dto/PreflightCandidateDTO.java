package com.bank.creditquota.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 未传 quotaId 时按 customerId + 品种返回的候选额度项（供前端下拉选择）。
 */
@Data
public class PreflightCandidateDTO {

    private Long quotaId;
    private String customerId;
    private String productType;
    private String quotaLevel;
    private BigDecimal limit;
    private BigDecimal available;
    private String quotaStatus;
    /** 循环属性：REVOLVING / NON_REVOLVING；数据缺失严格返回 null */
    private String revolvingType;
}
