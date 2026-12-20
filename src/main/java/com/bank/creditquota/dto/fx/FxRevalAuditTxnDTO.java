package com.bank.creditquota.dto.fx;

import com.bank.creditquota.enums.LedgerTxnType;
import lombok.Data;

import java.math.BigDecimal;

/**
 * FX_REVAL 审计流水 DTO（对应 t_credit_ledger_txn 中的汇率重估流水）。
 */
@Data
public class FxRevalAuditTxnDTO {
    private LedgerTxnType txnType = LedgerTxnType.FX_REVAL;
    private Long quotaId;
    private Long occupancyId;
    private Long mitigantId;
    private String customerId;
    private String origCurrency;
    private BigDecimal oldFxRate;
    private BigDecimal newFxRate;
    private BigDecimal deltaNominal;
    private BigDecimal deltaMitigant;
    private BigDecimal deltaExposure;
    private BigDecimal beforeExposure;
    private BigDecimal afterExposure;
    private String remark;
}
