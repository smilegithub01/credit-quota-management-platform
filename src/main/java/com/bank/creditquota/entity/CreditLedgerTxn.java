package com.bank.creditquota.entity;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 严格只追加不可变额度账本流水实体（t_credit_ledger_txn）。
 * 严禁对该表执行 UPDATE 或 DELETE。
 */
@Data
public class CreditLedgerTxn {
    private Long txnId;                    // 账本流水ID
    private String txnNo;                  // 全局唯一流水号
    private Long quotaId;                  // 额度节点ID
    private Long occupancyId;              // 关联逐笔占用ID
    private String customerId;             // 客户ID
    private String sourceSystem;           // 来源业务系统编码
    private String idempotencyKey;         // 幂等键
    private String businessRefNo;          // 业务参考号
    private String txnType;                // 流水类型
    private String origCurrency;           // 原币币种
    private BigDecimal deltaNominal;       // 名义占用变化量（元，增为正减为负）
    private BigDecimal deltaMitigant;      // 缓释扣减变化量（元，增为正减为负）
    private BigDecimal deltaExposure;      // 敞口占用变化量（元，增为正减为负）
    private BigDecimal oldFxRate;          // 重估前汇率
    private BigDecimal newFxRate;          // 重估后汇率
    private String beforeSnapshotJson;     // 变更前四元账本快照JSON
    private String afterSnapshotJson;      // 变更后四元账本快照JSON
    private Long eventVersion;             // 入站事件版本号
    private String operator;               // 操作人/系统
    private String remark;                 // 备注
    private LocalDateTime createdTime;     // 记账时间（只追加不可修改）
}
