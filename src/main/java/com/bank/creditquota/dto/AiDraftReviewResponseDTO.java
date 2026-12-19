package com.bank.creditquota.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 审查意见草稿生成响应（严格 sideEffect=false，仅作复核参考）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiDraftReviewResponseDTO {

    /** 模板类型：monitoring | warning | scenario */
    private String templateType;

    /** 完整 5 段审查意见草稿文本 */
    private String draftText;

    /** 结构化 5 段章节列表 */
    private List<DraftSectionDTO> sections;

    /** 本次引用的真实事实包 */
    private List<AiFactDTO> facts;

    /** 统一来源元数据（llm | fallback） */
    private SourceMetaDTO sourceMeta;

    /** 顶部水印提示语 */
    private String watermark;

    /** 严格无副作用标识 */
    private boolean sideEffect;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DraftSectionDTO {
        private String title;
        private String content;
    }
}
