package com.bank.creditquota.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 业务前试算与规则预检（Dry-run / Pre-flight Check）响应结果。
 */
@Data
public class PreflightCheckResponseDTO {

    /** 总体判定：PASS（可通过） / WARN（提示关注） / BLOCK（阻断拦截） */
    private String verdict;

    /** 总体说明 */
    private String summary;

    /** 目标额度ID */
    private Long quotaId;

    /** 客户编号 */
    private String customerId;

    /** 客户名称 */
    private String customerName;

    /** 产品代码 */
    private String productType;

    /** 产品名称 */
    private String productName;

    /** 业务动作 */
    private String actionType;

    /** 管控模式：PRE_ALLOCATED（预分配）/ SHARED（共享上限） */
    private String allocationMode;

    /** 试算金额 */
    private BigDecimal requestAmount;

    /** 经规则测算后的最大可通过金额（若当前动作适用） */
    private BigDecimal maxPassingAmount;

    /** 汇总计数 */
    private int passCount;
    private int warnCount;
    private int blockCount;

    /** 预检时间戳 */
    private LocalDateTime checkedAt;

    /** 逐条规则对账明细 */
    private List<RuleCheckItem> rules = new ArrayList<>();

    /** 三层管控链路追踪（集团 -> 客户 -> 产品） */
    private List<HierarchyTraceNode> hierarchyTrace = new ArrayList<>();

    /** 可执行解决方案建议 */
    private List<ActionSuggestion> suggestions = new ArrayList<>();

    /** 是否产生副作用（始终为 false，用于前端显式标识） */
    private boolean sideEffect = false;

    @Data
    public static class RuleCheckItem {
        /** 规则编码 */
        private String ruleCode;
        /** 规则项名称 */
        private String ruleName;
        /** 当前真实数据 */
        private String currentValue;
        /** 规则阈值 / 来源 */
        private String thresholdAndSource;
        /** 试算后结果 */
        private String projectedValue;
        /** 结论：PASS / WARN / BLOCK */
        private String status;
        /** 简要说明 */
        private String message;
    }

    @Data
    public static class HierarchyTraceNode {
        private Long quotaId;
        private String customerId;
        private String customerName;
        private String quotaLevel;
        private String quotaType;
        private String quotaStatus;
        private String allocationMode;
        private BigDecimal totalQuota;
        private BigDecimal usedQuota;
        private BigDecimal availableQuota;
        private BigDecimal projectedAvailableQuota;
        /** 是否为当前试算目标节点 */
        private boolean targetNode;
        /** 节点状态：PASS / WARN / BLOCK */
        private String status;
        /** 节点说明或卡点原因 */
        private String note;
    }

    @Data
    public static class ActionSuggestion {
        /** 建议类型：FILL_AMOUNT / GROUP_TRANSFER / GUARANTEE / TERM / CONFIG / STATUS */
        private String type;
        /** 建议标题 */
        private String title;
        /** 详细说明 */
        private String detail;
        /** 推荐回填金额（仅 FILL_AMOUNT 等适用） */
        private BigDecimal recommendedAmount;
        /** 关联调剂额度ID（仅 GROUP_TRANSFER 适用） */
        private Long relatedQuotaId;
        /** 关联调剂客户编号（仅 GROUP_TRANSFER 适用） */
        private String relatedCustomerId;
        /** 按钮文案（可选） */
        private String actionLabel;
    }
}
