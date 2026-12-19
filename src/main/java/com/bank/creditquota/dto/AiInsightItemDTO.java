package com.bank.creditquota.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 单条确定性规则洞察条目，summary 通过 {{fact:id}} 绑定事实包中的数值。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiInsightItemDTO {

    /** 洞察条目 ID */
    private String id;

    /** 风险严重度：CRITICAL | WARN | INFO */
    private String severity;

    /** 简短标题 */
    private String title;

    /** 绑定 {{fact:id}} 占位符的摘要文案 */
    private String summary;

    /** 推荐追问词 */
    private String suggestedPrompt;

    /** 可执行导航或追问动作 */
    private List<ActionDTO> actions;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ActionDTO {
        private String label;
        private String type;
        private String target;
    }
}
