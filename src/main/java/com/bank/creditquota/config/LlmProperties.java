package com.bank.creditquota.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 只读 LLM 解读配置（全部从环境变量读取，严禁在代码中硬编码真实密钥）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.llm")
public class LlmProperties {

    /** OpenAI 兼容接口 Base URL */
    private String baseUrl = "https://integrate.api.nvidia.com/v1";

    /** 模型名称 */
    private String model = "qwen/qwen4-35b-a3b";

    /** API Key（默认空；为空时直接走确定性规则模板兜底） */
    private String apiKey = "";

    /** 每位用户每日最大 LLM 调用次数 */
    private int dailyLimitPerUser = 30;

    /** 请求超时上限（秒） */
    private int timeoutSeconds = 15;

    /** 单次最大输出 Token 数 */
    private int maxTokens = 600;

    /** 安全截断字符上限 */
    private int maxOutputChars = 1800;

    /** 审查意见草稿独立最大输出 Token 数（避免共用普通问答 600 token 上限导致 5 段截断） */
    private int draftMaxTokens = 1200;

    /** 审查意见草稿独立字符上限 */
    private int draftMaxOutputChars = 3200;
}
