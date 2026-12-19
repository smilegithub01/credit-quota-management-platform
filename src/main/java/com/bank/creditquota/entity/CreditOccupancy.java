package com.bank.creditquota.entity;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 逐笔授信占用台账实体（t_credit_occupancy）。
 */
@Data
public class CreditOccupancy {
    private Long occupancyId;                  // 占用记录ID
    private String occupancyNo;                // 占用流水号
    private Long quotaId;                      // 额度节点ID
    private Long approvalId;                   // 授信批复ID
    private String customerId;                 // 客户ID
    private String businessSystem;             // 来源业务系统编码
    private String businessRefNo;              // 业务参考号
    private String productCode;                // 业务产品编码
    private String occupancyStatus;            // 占用状态(PRE_OCCUPIED/CONFIRMED/PARTIAL_RELEASED/RELEASED/EXPIRED/CANCELLED)
    private String revolvingType;              // 循环类型(REVOLVING/NON_REVOLVING)
    private String origCurrency;               // 原币币种
    private BigDecimal origAmt;                // 原币金额（元）
    private BigDecimal fxRate;                 // 折人民币汇率
    private BigDecimal cnyNominalAmt;          // 折人民币名义金额（元）
    private BigDecimal mitigantDeductedAmt;    // 已扣减缓释金额（元）
    private BigDecimal ccfRate;                // 适用CCF(0-1)
    private BigDecimal exposureAmt;            // 敞口占用金额（元）
    private BigDecimal releasedNominalAmt;     // 累计已释放名义金额（元）
    private BigDecimal releasedExposureAmt;    // 累计已释放敞口金额（元）
    private LocalDate valueDate;               // 起息/生效日
    private LocalDate maturityDate;            // 业务到期日
    private LocalDateTime preOccupyExpireAt;   // 预占超时失效时间
    private Long renewalFromId;                // 借新还旧/展期来源占用ID
    private Long renewalToId;                  // 借新还旧/展期去向占用ID
    private String countryCode;                // 国别代码
    private String industryCode;               // 行业代码
    private Boolean relatedParty;              // 是否关联方交易
    private String dimensionTagsJson;          // 扩展维度标签JSON
    private Long lastEventVersion;             // 最新入站事件版本号
    private Integer version;                   // 乐观锁版本号
    private String createdBy;                  // 创建人
    private LocalDateTime createdTime;         // 创建时间
    private String updatedBy;                  // 更新人
    private LocalDateTime updatedTime;         // 更新时间
}
