package com.bank.creditquota.dto.fx;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 汇率重算扫描输入项（代表一笔外币占用及可选缓释快照）。
 */
@Data
public class FxRevalExposureItem {
    private Long occupancyId;
    private Long quotaId;
    private Long approvalId;
    private String customerId;
    private String groupId;
    /** 若该笔占用挂有缓释品，用于收集受影响的 mitigantId 升序集合 */
    private Long mitigantId;
    /** 占用原币币种 */
    private String currency;
    /** 占用原币金额（元） */
    private BigDecimal origAmt;
    /** 当前账面汇率 */
    private BigDecimal oldFxRate;
    /** 信用转换系数 CCF（默认 1.000000） */
    private BigDecimal ccfRate;
    /** 缓释品原币币种（可选，若外币缓释则随汇率同步重估） */
    private String mitigantCurrency;
    /** 缓释品原币净值（可选，不含汇率，即 origFaceAmt * (1 - haircutRate)） */
    private BigDecimal mitigantOrigNetAmt;
    /** 缓释品当前账面汇率（可选） */
    private BigDecimal oldMitigantFxRate;
    /** 缓释品当前折人民币净值（可选，固定人民币缓释时直接传该值） */
    private BigDecimal currentMitigantNetCny;
    /** 目标额度节点当前敞口限额（元，用于判定被动超占） */
    private BigDecimal quotaLimitAmt;
    /** 目标额度节点当前已占敞口（元） */
    private BigDecimal currentQuotaExposureOccupied;
    /** 当前是否已存在 FX_REVAL_BREACH 锁 */
    private boolean hasActiveFxRevalLock;
}
