package com.bank.creditquota.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * 审查意见草稿生成请求（严格只读，不写入审批或业务表）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiDraftReviewRequestDTO {

    /** 模板类型：monitoring（授信定期监测）| warning（预警处置建议）| scenario（额度调整测算） */
    private String templateType;

    /** 可选客户编号（指定后 facts 按客户口径构建） */
    private String customerId;

    /** 可选沙箱测算快照（scenario 模板使用） */
    private Map<String, Object> scenarioSnapshot;

    /** 可选补充分析上下文（如当前抽屉解读结论） */
    private String analysisContext;
}
