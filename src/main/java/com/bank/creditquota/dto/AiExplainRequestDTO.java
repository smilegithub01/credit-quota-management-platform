package com.bank.creditquota.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.Map;

/**
 * 只读 LLM 解读请求体。
 */
@Data
public class AiExplainRequestDTO {

    /** 用户提问内容 */
    @NotBlank(message = "问题不能为空")
    @Size(max = 500, message = "问题长度不能超过 500 字符")
    private String question;

    /** 意图分类（可选）：preflight / summary / rules / general */
    private String intent;

    /** 当前角色视角（可选）：handler / approver / risk / admin */
    private String roleView;

    /** 前端透传的结构化业务上下文（只读快照，仅用于接地解读） */
    private Map<String, Object> contextData;
}
