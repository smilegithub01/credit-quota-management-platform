package com.bank.creditquota.common;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * JWT 工具测试：签发、校验、过期、篡改。
 */
class JwtUtilTest {

    private static final String SECRET = "unit-test-secret-key-0123456789abcdef";

    @Test
    void generateAndParse_roundTripsSubjectAndRoles() {
        String token = JwtUtil.generate("admin", List.of("ADMIN"), SECRET, 3600);
        Map<String, Object> claims = JwtUtil.parse(token, SECRET);
        assertEquals("admin", claims.get("sub"));
        assertEquals(List.of("ADMIN"), claims.get("roles"));
    }

    @Test
    void parse_expiredToken_throws() {
        String token = JwtUtil.generate("admin", List.of("ADMIN"), SECRET, -10);
        assertThrows(BusinessException.class, () -> JwtUtil.parse(token, SECRET));
    }

    @Test
    void parse_tamperedToken_throws() {
        String token = JwtUtil.generate("admin", List.of("ADMIN"), SECRET, 3600);
        String[] parts = token.split("\\.");
        // 篡改 payload（改一个字符）
        String tamperedPayload = parts[1].substring(0, parts[1].length() - 2) + "xx";
        String tampered = parts[0] + "." + tamperedPayload + "." + parts[2];
        assertThrows(BusinessException.class, () -> JwtUtil.parse(tampered, SECRET));
    }

    @Test
    void parse_wrongSecret_throws() {
        String token = JwtUtil.generate("admin", List.of("ADMIN"), SECRET, 3600);
        assertThrows(BusinessException.class, () -> JwtUtil.parse(token, "another-secret"));
    }

    @Test
    void parse_malformedToken_throws() {
        assertThrows(BusinessException.class, () -> JwtUtil.parse("not-a-jwt", SECRET));
    }
}
