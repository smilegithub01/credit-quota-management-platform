package com.bank.creditquota.dto;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 额度层级树节点 DTO（支持 GROUP -> CUSTOMER -> PRODUCT 多层结构展示）
 */
@Data
public class QuotaHierarchyNodeDTO {
    private Long quotaId;
    private String customerId;
    private String customerName;
    private String quotaType;
    private String quotaSubtype;
    private String quotaLevel;
    private Long parentQuotaId;
    private String allocationMode; // SHARED_CEILING 或 PRE_ALLOCATED
    private BigDecimal totalQuota;
    private BigDecimal usedQuota;
    private BigDecimal availableQuota;
    private BigDecimal frozenQuota;
    private String currency;
    private String quotaStatus;
    private LocalDateTime effectiveDate;
    private LocalDateTime expireDate;
    private List<QuotaHierarchyNodeDTO> children = new ArrayList<>();
}
