package com.bank.creditquota.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 统一 AI 来源元数据。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SourceMetaDTO {

    /** 来源模式：llm | rule | cache | fallback */
    private String mode;

    /** 服务提供方标识（如 uqms-rule-engine / openai-compatible） */
    private String provider;

    /** 模型名称（纯规则或缓存场景可为空） */
    private String model;

    /** 规则引擎版本 */
    private String ruleVersion;

    /** 快照时间戳（ISO-8601） */
    private String snapshotAt;

    /** 本次处理耗时（毫秒） */
    private Long latencyMs;

    /** 降级原因码（仅降级/回退场景有值） */
    private String degradeReason;
}
