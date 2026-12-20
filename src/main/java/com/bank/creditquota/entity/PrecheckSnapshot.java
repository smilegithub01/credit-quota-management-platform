package com.bank.creditquota.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 预检试算快照实体（严格对齐 PR-1A t_precheck_snapshot 表）。
 */
@Data
public class PrecheckSnapshot {
    private Long snapshotId;            // 快照ID
    private String snapshotNo;          // 快照编号（唯一）
    private String customerId;          // 客户ID
    private Long quotaId;               // 目标额度节点ID
    private String productCode;         // 业务产品编码
    private String origCurrency;        // 原币币种
    private BigDecimal origAmt;         // 试算原币金额（元）
    private BigDecimal fxRate;          // 试算汇率
    private BigDecimal cnyNominalAmt;   // 试算折人民币名义金额（元）
    private BigDecimal cnyExposureAmt;  // 试算折人民币敞口金额（元）
    private String checkDecision;       // 预检结论（PASS/CONDITIONAL_PASS/WARN/BLOCK/REJECT）
    private String requestJson;         // 预检入参快照（JSON TEXT）
    private String resultJson;          // 预检结果与规则命中快照（JSON TEXT）
    private LocalDateTime expiresAt;    // 快照过期时间
    private String createdBy;           // 试算人
    private LocalDateTime createdTime;  // 创建时间
}
