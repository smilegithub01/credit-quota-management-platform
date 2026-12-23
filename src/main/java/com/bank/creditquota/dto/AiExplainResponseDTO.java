package com.bank.creditquota.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 只读 LLM 解读响应体（不包含任何密钥或敏感字段）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiExplainResponseDTO {

    /** 解读文本 */
    private String explanation;

    /** 来源标记："llm" 或 "template" */
    private String source;

    /** 走模板兜底时的原因码（仅 source="template" 时有值） */
    private String fallbackReason;

    /** 显式降级原因码（与 fallbackReason 对齐，便于前端展示事实校验降级原因） */
    private String reason;

    /** 事实校验降级角标（如触发硬闸门时返回 "事实校验降级"） */
    private String badge;

    /** 固定 false：严格只读，不锁库、不扣减、不写业务表 */
    private boolean sideEffect;

    /** 是否因超长而执行了安全截断 */
    private boolean truncated;

    /** 实际调用的模型名（仅 source="llm" 时返回） */
    private String model;

    /** 当前用户当日剩余 LLM 调用次数 */
    private Integer remainingDailyQuota;

    /** 预留字段：建议动作（如 FILL_AMOUNT / OPEN_PREFLIGHT / OPEN_RISK_WARNING） */
    private String suggestedAction;

    /** 预留字段：结构化意图槽位 */
    private Map<String, Object> intentSlots;

    /** Token 用量元数据（仅 source="llm" 时返回） */
    private TokenUsageDTO usage;

    /** 耗时（毫秒） */
    private Long latencyMs;

    /** 事实核验被拦截的 token 列表（UNKNOWN_ENTITY / ALERT_TYPE_MISMATCH / NUMBER_MISMATCH 降级时填充，最多 10 条） */
    private List<String> unverifiedNumbers;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TokenUsageDTO {
        private Integer promptTokens;
        private Integer completionTokens;
        private Integer totalTokens;
    }
}
