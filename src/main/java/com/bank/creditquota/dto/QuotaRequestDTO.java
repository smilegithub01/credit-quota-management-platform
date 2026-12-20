package com.bank.creditquota.dto;

import lombok.Data;
import java.math.BigDecimal;

@Data
public class QuotaRequestDTO {
    private Long quotaId;  // 添加quotaId字段
    private String customerId;
    private String quotaType;  // 修改为String类型以匹配新的数据库结构
    private Long quotaTypeId;  // 保留兼容性
    private BigDecimal amount;
    private String referenceId;
    private String remarks;
    private String quotaLevel; // 额度层级
    private String currency;   // 币种
    /** 来源业务系统编码，如 LOAN_SYS；报表按此维度统计占用来源 */
    private String businessSystem;
    /** 业务类型，如 LOAN / ACCEPTANCE / GUARANTEE */
    private String businessType;
    /** 调用方标识，写入流水 created_by；演示数据固定传 DEMO 便于整批回滚 */
    private String createdBy;
    /** 数据域（STORY / SIM），为空默认 STORY */
    private String realm;
}
