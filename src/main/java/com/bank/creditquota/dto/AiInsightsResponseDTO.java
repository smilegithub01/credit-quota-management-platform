package com.bank.creditquota.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * GET /api/v1/ai/insights 响应体。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiInsightsResponseDTO {

    /** 按风险等级排序的规则洞察列表 */
    private List<AiInsightItemDTO> items;

    /** 事实包（严格对齐库表实时计算） */
    private List<AiFactDTO> facts;

    /** 统一来源元数据 */
    private SourceMetaDTO sourceMeta;

    /** 固定 false：严格只读，无写入副作用 */
    private boolean sideEffect;
}
