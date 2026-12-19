package com.bank.creditquota.dto.mitigant;

import com.bank.creditquota.enums.MitigantMode;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 低风险缓释品同步入参 DTO。
 */
@Data
public class MitigantSyncRequest {
    /** 外部押品/保证金账户参考号 */
    private String externalRefNo;
    /** 缓释品编号（可选，为空时自动生成或按 externalRefNo 匹配） */
    private String mitigantNo;
    /** 客户ID */
    private String customerId;
    /** 绑定额度节点ID（为空表示缓释先到，进入 PENDING_MATCH 暂挂状态） */
    private Long quotaId;
    /** 关联逐笔占用ID（可选） */
    private Long occupancyId;
    /** 缓释类型（仅允许低风险白名单） */
    private String mitigantType;
    /** 挂载模式（PER_CONTRACT / POOL_NETTING） */
    private MitigantMode poolMode;
    /** 原币币种（默认 CNY） */
    private String origCurrency;
    /** 原币面值（元） */
    private BigDecimal origFaceAmt;
    /** 折算汇率（CNY 默认为 1.000000） */
    private BigDecimal fxRate;
    /** 折扣率 haircut（0~1，默认 0） */
    private BigDecimal haircutRate;
    /** 净额全量覆盖值（元）；非空时直接覆盖 net_cny_amt（失效/查封场景可传 0） */
    private BigDecimal overrideNetCnyAmt;
    /** 目标抵扣敞口上限（元，用于封顶抵扣计算溢出金额） */
    private BigDecimal targetExposureAmt;
    /** 估值日期 */
    private LocalDate valuationDate;
    /** 到期日 */
    private LocalDate maturityDate;
    /** 操作人/来源系统 */
    private String operator;
    /** 备注 */
    private String remark;
}
