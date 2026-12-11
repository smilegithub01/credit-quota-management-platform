package com.bank.creditquota.dto;

import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 产品额度配置 DTO：定义各授信产品/额度类型的业务管控规则
 */
@Data
public class ProductQuotaConfigDTO {
    private String productCode;
    private String productName;
    /** 额度大类：COMPREHENSIVE(综合授信) / LOAN(贷款类) / TRADE(贸易融资类) / GUARANTEE(担保承诺类) */
    private String category;
    /** 是否循环额度（释放后可继续复用） */
    private Boolean revolving = Boolean.TRUE;
    /** 适用层级：GROUP / CUSTOMER / PRODUCT */
    private List<String> applicableLevels;
    /** 默认授信期限（月） */
    private Integer defaultTermMonths = 12;
    /** 单笔用信占总额度上限比例（0~1，1.0 表示不限制） */
    private BigDecimal maxSingleRatio = BigDecimal.ONE;
    /** 是否允许额度预占 */
    private Boolean allowPreOccupy = Boolean.TRUE;
    /** 是否强制要求担保/押品 */
    private Boolean guaranteeRequired = Boolean.FALSE;
    /** 状态：ACTIVE / INACTIVE */
    private String status = "ACTIVE";
    private Integer sortOrder = 10;
    private String description;
    private LocalDateTime updatedTime;
}
