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

    /** 可选客户编号，与页面上下文和问题中出现的编号必须一致。 */
    @Size(max = 64)
    private String customerId;

    /** 仅用于定位客户和检索页面规则，业务数值一律由服务端读取。 */
    private Map<String, Object> contextData;
}
