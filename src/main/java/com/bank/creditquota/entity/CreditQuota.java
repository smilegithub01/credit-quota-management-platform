package com.bank.creditquota.entity;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 授信额度实体（兼容原有字段，并映射 V001 新增的批复标识、限额比例、三时间轴、四元账本及版本列）。
 */
@Data
public class CreditQuota {
    private Long quotaId;                        // 额度ID
    private String customerId;                   // 客户ID
    private String quotaType;                    // 额度类型
    private String quotaSubtype;                 // 额度子类型
    private BigDecimal totalQuota;               // 总额度
    private BigDecimal usedQuota;                // 已用额度
    private BigDecimal availableQuota;           // 可用额度（MySQL生成列: total_quota - used_quota，禁止直接SET）
    private BigDecimal frozenQuota;              // 冻结额度
    private String currency;                     // 币种
    private String quotaLevel;                   // 额度层级
    private Long parentQuotaId;                  // 父额度ID
    private LocalDateTime effectiveDate;         // 生效日期
    private LocalDateTime expireDate;            // 到期日期
    private String quotaStatus;                  // 额度状态
    private String guaranteeInfo;                // 担保信息
    private String riskControlMeasures;          // 风险控制措施
    private String quotaManager;                 // 额度管理员
    private String createdBy;                    // 创建人
    private LocalDateTime createdTime;           // 创建时间
    private String updatedBy;                    // 更新人
    private LocalDateTime updatedTime;           // 更新时间

    // 1.1 批复 / 节点标识
    private Long approvalId;                     // 授信批复ID
    private String approvalNo;                   // 授信批复编号
    private String nodeCode;                     // 额度节点编码（可空，非空全局唯一）
    private String productCode;                  // 业务产品编码
    private String riskCategory;                 // 风险分类（EXPOSURE/LOW_RISK/MIXED等）
    private String revolvingType;                // 循环类型（REVOLVING/NON_REVOLVING）
    private String mitigantMode;                 // 缓释模式（NONE/PER_CONTRACT/POOL_NETTING等）

    // 1.2 限额比例
    private BigDecimal exposureLimitAmt;         // 敞口限额（元）
    private BigDecimal lowRiskLimitAmt;          // 低风险限额（元）
    private BigDecimal ccfRate;                  // 信用转换系数CCF（0-1）
    private BigDecimal minMarginRatio;           // 最低保证金比例（0-1）
    private String marginCheckScope;             // 保证金校验口径（SINGLE/POOL）

    // 1.3 三时间轴
    private LocalDate singleBizMaxMaturity;      // 单笔业务最晚到期日
    private Integer maxTenorDays;                // 单笔业务最长周期（天）
    private LocalDate quotaCleanUpDate;          // 额度清理截止日

    // 1.4 四元账本列（元，DECIMAL(20,2)）
    private BigDecimal preOccupiedNominal;       // 预占名义金额（元）
    private BigDecimal confirmedNominal;         // 实占名义金额（元）
    private BigDecimal nominalOccupied;          // 名义总占用（元）
    private BigDecimal mitigantDeducted;         // 已扣减缓释金额（元）
    private BigDecimal excessMitigantAmt;        // 超额缓释金额（元）
    private BigDecimal preOccupiedExposure;      // 预占敞口金额（元）
    private BigDecimal confirmedExposure;        // 实占敞口金额（元）
    private BigDecimal exposureOccupied;         // 敞口总占用（元）
    private BigDecimal overLimitAmt;             // 敞口超限金额（元）
    private BigDecimal nominalOverLimitAmt;      // 名义超限金额（元）
    private BigDecimal availableExposure;        // 可用敞口额度（元）
    private BigDecimal cumulativeDrawnNominal;   // 累计提用名义金额（元，NON_REVOLVING还款不恢复）
    private BigDecimal cumulativeDrawnExposure;  // 累计提用敞口金额（元，NON_REVOLVING还款不恢复）
    private BigDecimal poolMitigantNetCny;       // 池缓释净值折人民币（元）

    // 1.4.1 V007 临时额度列
    private BigDecimal tempLimitAmt;             // 临时额度金额（元）
    private LocalDate tempExpireDate;            // 临时额度到期日
    private String tempStatus;                   // 临时额度状态（NONE/ACTIVE/EXPIRED/CANCELLED）

    // 1.5 并发 / 版本
    private Long lastEventVersion;               // 最新入站事件版本号
    private Integer version;                     // 乐观锁版本号

    // Stage A-2: 数据域隔离（STORY / SIM；V003 回填前为空时由 QuotaResolver 按 DEMO_ 前缀兜底推断）
    private String dataRealm;

    // 只读台账标记，保留原始单笔金额供下钻，不写入数据库。
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
    private Boolean includedInTotal;
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
    private String exclusionReason;
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
    private java.util.Map<String, BigDecimal> contribution;
}
