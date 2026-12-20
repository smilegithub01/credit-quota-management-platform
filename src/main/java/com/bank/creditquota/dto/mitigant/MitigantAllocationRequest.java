package com.bank.creditquota.dto.mitigant;

import com.bank.creditquota.enums.MitigantMode;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 缓释品分摊请求 DTO。
 */
@Data
public class MitigantAllocationRequest {
    private Long mitigantId;
    private Long quotaId;
    private Long occupancyId;
    private BigDecimal requestAmt;
    private MitigantMode poolMode;
    private String operator;
    private String remark;
}
