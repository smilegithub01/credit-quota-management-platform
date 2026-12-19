package com.bank.creditquota.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 入站接口 HMAC-SHA256 验签过滤器。
 * 仅拦截 /api/v1/inbound/** 路径，与 JWT 登录态认证（AuthFilter）路由隔离。
 *
 * 签名原文规范：
 * sourceSystem + "\n" + timestamp + "\n" + eventId + "\n" + method + "\n" + requestURI + "\n" + sha256Hex(rawBody)
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class HmacInboundAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(HmacInboundAuthFilter.class);

    public static final String INBOUND_PATH_PREFIX = "/api/v1/inbound";
    public static final String HEADER_SOURCE_SYSTEM = "X-Source-System";
    public static final String HEADER_TIMESTAMP = "X-Timestamp";
    public static final String HEADER_EVENT_ID = "X-Event-Id";
    public static final String HEADER_SIGNATURE = "X-Signature";

    public static final String ATTR_SOURCE_SYSTEM = "inboundSourceSystem";
    public static final String ATTR_EVENT_ID = "inboundEventId";
    public static final String ATTR_TIMESTAMP = "inboundTimestamp";

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int HMAC_SHA256_BYTES = 32;
    private static final HexFormat HEX_FORMAT = HexFormat.of();

    private final HmacInboundProperties properties;
    private final Clock clock;

    @Autowired
    public HmacInboundAuthFilter(HmacInboundProperties properties) {
        this(properties, Clock.systemUTC());
    }

    HmacInboundAuthFilter(HmacInboundProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path == null || !(path.equals(INBOUND_PATH_PREFIX) || path.startsWith(INBOUND_PATH_PREFIX + "/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!properties.isEnabled()) {
            chain.doFilter(request, response);
            return;
        }

        String sourceSystem = trimToNull(request.getHeader(HEADER_SOURCE_SYSTEM));
        if (sourceSystem == null) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "缺少必需的请求头：" + HEADER_SOURCE_SYSTEM);
            return;
        }
        String timestampRaw = trimToNull(request.getHeader(HEADER_TIMESTAMP));
        if (timestampRaw == null) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "缺少必需的请求头：" + HEADER_TIMESTAMP);
            return;
        }
        String eventId = trimToNull(request.getHeader(HEADER_EVENT_ID));
        if (eventId == null) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "缺少必需的请求头：" + HEADER_EVENT_ID);
            return;
        }
        String signatureRaw = trimToNull(request.getHeader(HEADER_SIGNATURE));
        if (signatureRaw == null) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "缺少必需的请求头：" + HEADER_SIGNATURE);
            return;
        }

        long timestamp;
        try {
            timestamp = Long.parseLong(timestampRaw);
        } catch (NumberFormatException e) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "请求头 " + HEADER_TIMESTAMP + " 格式非法，需为 Unix 秒");
            return;
        }

        long nowSeconds = clock.instant().getEpochSecond();
        long maxSkew = Math.max(0L, properties.getMaxSkewSeconds());
        if (Math.abs(nowSeconds - timestamp) > maxSkew) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "请求时间戳超出允许偏差范围，已拒绝重放请求");
            return;
        }

        // Fail-Closed：未配置对应 sourceSystem 密钥一律拒绝
        String secret = properties.getSecretForClient(sourceSystem);
        if (secret == null) {
            log.warn("Inbound HMAC rejected: unconfigured sourceSystem={}, eventId={}", sourceSystem, eventId);
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "来源系统未授权或未配置验签密钥");
            return;
        }

        byte[] providedSignature = decodeSignature(signatureRaw);
        if (providedSignature == null) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "签名格式非法，仅支持 HMAC-SHA256 Hex 或 Base64");
            return;
        }

        CachedBodyHttpServletRequest cachedRequest = new CachedBodyHttpServletRequest(request);
        String bodySha256Hex = sha256Hex(cachedRequest.getCachedBody());
        String canonical = buildCanonicalString(
                sourceSystem,
                timestampRaw,
                eventId,
                cachedRequest.getMethod(),
                cachedRequest.getRequestURI(),
                bodySha256Hex
        );

        byte[] expectedSignature;
        try {
            expectedSignature = hmacSha256(secret, canonical);
        } catch (GeneralSecurityException e) {
            log.error("Inbound HMAC computation failed for sourceSystem={}, eventId={}", sourceSystem, eventId, e);
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "入站签名校验失败");
            return;
        }

        // 常量时间比对，防止时序攻击
        if (!MessageDigest.isEqual(expectedSignature, providedSignature)) {
            log.warn("Inbound HMAC signature mismatch: sourceSystem={}, eventId={}, uri={}",
                    sourceSystem, eventId, cachedRequest.getRequestURI());
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, "入站签名校验失败");
            return;
        }

        cachedRequest.setAttribute(ATTR_SOURCE_SYSTEM, sourceSystem);
        cachedRequest.setAttribute(ATTR_EVENT_ID, eventId);
        cachedRequest.setAttribute(ATTR_TIMESTAMP, timestamp);
        chain.doFilter(cachedRequest, response);
    }

    static String buildCanonicalString(String sourceSystem,
                                       String timestamp,
                                       String eventId,
                                       String method,
                                       String requestUri,
                                       String bodySha256Hex) {
        return sourceSystem + "\n"
                + timestamp + "\n"
                + eventId + "\n"
                + method + "\n"
                + requestUri + "\n"
                + bodySha256Hex;
    }

    static String sha256Hex(byte[] rawBody) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(rawBody == null ? new byte[0] : rawBody);
            return HEX_FORMAT.formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    static byte[] hmacSha256(String secret, String canonical) throws GeneralSecurityException {
        Mac mac = Mac.getInstance(HMAC_ALGORITHM);
        SecretKeySpec keySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
        mac.init(keySpec);
        return mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8));
    }

    private byte[] decodeSignature(String signature) {
        if (signature.length() == HMAC_SHA256_BYTES * 2 && isHex(signature)) {
            return HEX_FORMAT.parseHex(signature);
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(signature);
            return decoded.length == HMAC_SHA256_BYTES ? decoded : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean valid = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F');
            if (!valid) {
                return false;
            }
        }
        return true;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private void reject(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        String escaped = message.replace("\\", "\\\\").replace("\"", "\\\"");
        response.getWriter().write("{\"code\":" + status + ",\"message\":\"" + escaped + "\",\"data\":null}");
    }
}
