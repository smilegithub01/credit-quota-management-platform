package com.bank.creditquota.common;

import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 轻量 JWT 工具（HS256，compact 序列化），无第三方依赖。
 * 结构：base64url(header).base64url(payload).base64url(HMAC-SHA256 签名)
 */
public final class JwtUtil {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private JwtUtil() {
    }

    /**
     * 签发 token。
     *
     * @param subject    用户名
     * @param roles      角色编码列表
     * @param secret     签名密钥
     * @param ttlSeconds 有效期（秒）
     */
    public static String generate(String subject, List<String> roles, String secret, long ttlSeconds) {
        try {
            long now = System.currentTimeMillis() / 1000;
            Map<String, Object> header = Map.of("alg", "HS256", "typ", "JWT");
            Map<String, Object> payload = new HashMap<>();
            payload.put("sub", subject);
            payload.put("roles", roles);
            payload.put("iat", now);
            payload.put("exp", now + ttlSeconds);

            String h = ENCODER.encodeToString(MAPPER.writeValueAsBytes(header));
            String p = ENCODER.encodeToString(MAPPER.writeValueAsBytes(payload));
            String signingInput = h + "." + p;
            String sig = ENCODER.encodeToString(hmac(signingInput, secret));
            return signingInput + "." + sig;
        } catch (Exception e) {
            throw new BusinessException("令牌签发失败");
        }
    }

    /**
     * 校验并解析 token，失败抛出 BusinessException。
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parse(String token, String secret) {
        if (token == null || token.isBlank()) {
            throw new BusinessException(401, "未提供令牌");
        }
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new BusinessException(401, "令牌格式非法");
        }
        try {
            byte[] expected = hmac(parts[0] + "." + parts[1], secret);
            byte[] actual = DECODER.decode(parts[2]);
            if (!MessageDigest.isEqual(expected, actual)) {
                throw new BusinessException(401, "令牌签名无效");
            }
            Map<String, Object> claims = MAPPER.readValue(DECODER.decode(parts[1]), Map.class);
            Object exp = claims.get("exp");
            long expSeconds = exp instanceof Number ? ((Number) exp).longValue() : 0L;
            if (expSeconds < System.currentTimeMillis() / 1000) {
                throw new BusinessException(401, "令牌已过期");
            }
            return claims;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(401, "令牌解析失败");
        }
    }

    private static byte[] hmac(String data, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }
}
