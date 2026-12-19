package com.bank.creditquota.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 单条可追溯业务事实（facts 包元素）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiFactDTO {

    /** 唯一事实 ID（如 total_quota / usage_rate / headroom_80） */
    private String id;

    /** 展示名称 */
    private String label;

    /** 格式化展示值（如 ¥1,000,000.00 / 62.50%） */
    private String displayValue;

    /** 原始数值（用于程序比较与前端精确绑定） */
    private BigDecimal rawValue;

    /** 单位（如 元 / % / 户 / 条） */
    private String unit;

    /** 计算口径公式 */
    private String formula;

    /** 数据来源（服务/查询标识） */
    private String source;

    /** 前端下钻路由路径 */
    private String drillPath;
}
