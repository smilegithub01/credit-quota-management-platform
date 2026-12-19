package com.bank.creditquota.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 入站 HMAC 验签配置（全部从环境变量读取，严禁在代码中硬编码真实密钥）。
 * 未配置对应 sourceSystem 密钥时，过滤器一律 Fail-Closed 返回 401。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.inbound.hmac")
public class HmacInboundProperties {

    /** 是否启用入站 HMAC 验签（默认开启） */
    private boolean enabled = true;

    /** 允许的时间戳最大偏差（秒），默认 300 秒（±5 分钟防重放） */
    private long maxSkewSeconds = 300L;

    /**
     * 按 sourceSystem 配置独立 HMAC 密钥（key = X-Source-System，value = secret）。
     * 示例（通过环境变量注入）：
     * app.inbound.hmac.clients.CORE_BANK=${INBOUND_HMAC_SECRET_CORE_BANK:}
     */
    private Map<String, String> clients = new LinkedHashMap<>();

    /**
     * 获取指定来源系统的密钥；未配置或为空白时返回 null（触发 Fail-Closed）。
     */
    public String getSecretForClient(String sourceSystem) {
        if (sourceSystem == null || sourceSystem.isBlank() || clients == null) {
            return null;
        }
        String secret = clients.get(sourceSystem.trim());
        if (secret == null || secret.isBlank()) {
            return null;
        }
        return secret.trim();
    }
}
