package com.bank.creditquota.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 预检逐层校验结果（品种分项 -> 批复 -> 单一 L4/L3 -> 集团 L2/L1）。
 * 所有金额字段严格遵循五词公式：可用 = max(0, 限额 - 占用 - 冻结占用)，占用 = 名义 - 低风险缓释。
 */
@Data
public class PreflightLayerResultDTO {

    /** 层级代码：PRODUCT / APPROVAL / SINGLE / GROUP */
    private String layerCode;

    /** 层级中文名称：品种分项 / 批复 / 单一 / 集团 */
    private String layerName;

    /** 对应额度节点 ID（若存在） */
    private Long quotaId;

    /** 对应客户编号 */
    private String customerId;

    /** 节点层级标识（如 L4 / L3 / L2 / L1 / PRODUCT / GROUP） */
    private String quotaLevel;

    /** 限额 */
    private BigDecimal limit;

    /** 占用（名义 - 低风险缓释，三层同额口径） */
    private BigDecimal occupied;

    /** 冻结占用 */
    private BigDecimal frozenOccupied;

    /** 可用 = max(0, 限额 - 占用 - 冻结占用) */
    private BigDecimal available;

    /** 本次拟占用敞口金额 */
    private BigDecimal requestedExposure;

    /** 按当前动作试算后剩余可用（可为负，直观反映缺口） */
    private BigDecimal projectedRemaining;

    /** 缺口金额 = max(0, 拟占用 - 可用) */
    private BigDecimal shortfall;

    /** 本层结论：PASS / CONDITIONAL_PASS / BLOCK / WARN / NOT_APPLICABLE / MODEL_GAP */
    private String status;

    /** 循环属性：REVOLVING / NON_REVOLVING；数据缺失严格为 null */
    private String revolvingType;

    /** 是否标记允许同批复串用（默认 false） */
    private boolean interchangeable;

    /** 发生串用调剂时的来源额度 ID（可空） */
    private Long transferFromQuotaId;

    /** 发生串用调剂时的金额（可空） */
    private BigDecimal transferAmount;

    /** 本层说明 / 卡点原因 */
    private String note;
}
