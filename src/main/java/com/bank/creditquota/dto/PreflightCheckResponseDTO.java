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

    /** 预检快照编号（写入 t_precheck_snapshot 后返回，用于导出核对单） */
    private String snapshotNo;

    /** 总体判定：PASS / CONDITIONAL_PASS / WARN / BLOCK */
    private String verdict;

    /** 标准化决策字段（与 verdict 保持一致：PASS / CONDITIONAL_PASS / WARN / BLOCK） */
    private String decision;

    /** 主阻断错误码（如 UQMS-B001 / UQMS-B006 / UQMS-B007 / UQMS-B023 / UQMS-S003） */
    private String errorCode;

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

    /** 敞口统计口径模式：CONFIRMED_ONLY / WITH_EXPECTED */
    private String exposureBasisMode;

    /** 管控模式：PRE_ALLOCATED（预分配）/ SHARED（共享上限） */
    private String allocationMode;

    /** 原币币种 */
    private String origCurrency;

    /** 折算汇率 */
    private BigDecimal fxRate;

    /** 试算金额（原币） */
    private BigDecimal requestAmount;

    /** 折人民币名义金额（元） */
    private BigDecimal cnyNominalAmount;

    /** 已提供保证金/低风险缓释金额（元） */
    private BigDecimal marginAmount;

    /** 信用转换系数 CCF */
    private BigDecimal ccfRate;

    /** 折人民币敞口金额（元） */
    private BigDecimal cnyExposureAmount;

    /** 仅实占口径可用敞口额度（元） */
    private BigDecimal availableExposure;

    /** 有效可用敞口额度（WITH_EXPECTED 模式下含预计释放额，元） */
    private BigDecimal effectiveAvailableExposure;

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

    /** 确定性破局方案（由 RescuePlanSolver 产出） */
    private List<RescuePlanOption> rescuePlans = new ArrayList<>();

    /** 循环属性：REVOLVING / NON_REVOLVING；数据缺失严格为 null */
    private String revolvingType;

    /** 卡点层级（BLOCK 时标明首处不足层级：PRODUCT / APPROVAL / SINGLE / GROUP） */
    private String blockedLayer;

    /** 卡点缺口金额（BLOCK 时返回） */
    private BigDecimal blockedShortfall;

    /** P1-5 逐层校验结果（品种分项 -> 批复 -> 单一 -> 集团） */
    private List<PreflightLayerResultDTO> layerResults = new ArrayList<>();

    /** 未传 quotaId 时按 customerId + 品种返回的候选额度列表 */
    private List<PreflightCandidateDTO> candidates = new ArrayList<>();

    /** 是否产生副作用（对真实额度账本始终为 false，不加锁不改额） */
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
        /** 结论：PASS / CONDITIONAL_PASS / WARN / BLOCK */
        private String status;
        /** 关联标准错误码（如 UQMS-B001 / UQMS-B023 / UQMS-S003，可选） */
        private String errorCode;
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
        private BigDecimal mitigantDeducted;
        private BigDecimal frozenQuota;
        private String revolvingType;
        /** 仅记录本层实际参与校验的新增占用敞口。 */
        private BigDecimal requestedExposure;
        private BigDecimal availableQuota;
        private BigDecimal projectedAvailableQuota;
        /** 是否为当前试算目标节点 */
        private boolean targetNode;
        /** 节点状态：PASS / CONDITIONAL_PASS / WARN / BLOCK */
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
