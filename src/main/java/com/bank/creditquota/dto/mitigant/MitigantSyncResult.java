package com.bank.creditquota.dto.mitigant;

import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.enums.MitigantMode;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 低风险缓释品同步结果 DTO。
 */
@Data
public class MitigantSyncResult {
    /** SYNCED / PENDING_MATCH / BREACH_DETECTED */
    private String status;
    private Long mitigantId;
    private String mitigantNo;
    private Long quotaId;
    private String mitigantType;
    private MitigantMode poolMode;
    private String origCurrency;
    private BigDecimal origFaceAmt;
    private BigDecimal fxRate;
    private BigDecimal haircutRate;
    /** 折人民币净值（元） = orig_face_amt × fx_rate × (1 - haircut_rate) 或覆盖值 */
    private BigDecimal netCnyAmt;
    /** 实际可抵扣金额（元，封顶于目标敞口） */
    private BigDecimal appliedDeductAmt;
    /** 溢出金额（元，超额部分不产生负敞口） */
    private BigDecimal overflowAmt;
    /** 当前累计已分配净额（元） */
    private BigDecimal allocatedCnyAmt;
    /** 当前可分配余额（元） */
    private BigDecimal availableCnyAmt;
    /** 净额低于已分配净额时的缺口金额（元） */
    private BigDecimal breachShortfallAmt;
    /** 触发待熔断时返回的锁源（COLLATERAL_BREACH） */
    private LockSource lockSource;
    private String message;
}
