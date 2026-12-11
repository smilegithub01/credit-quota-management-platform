package com.bank.creditquota.dto;

import com.bank.creditquota.entity.CreditQuota;
import lombok.Data;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 集团成员额度汇总 DTO
 */
@Data
public class GroupMemberQuotaDTO {
    private String customerId;
    private String customerName;
    private String relationshipType;
    private Double controlRatio;
    private String relationshipStatus;
    private BigDecimal totalQuota = BigDecimal.ZERO;
    private BigDecimal usedQuota = BigDecimal.ZERO;
    private BigDecimal availableQuota = BigDecimal.ZERO;
    private BigDecimal frozenQuota = BigDecimal.ZERO;
    private int quotaCount;
    private List<CreditQuota> quotas = new ArrayList<>();
}
