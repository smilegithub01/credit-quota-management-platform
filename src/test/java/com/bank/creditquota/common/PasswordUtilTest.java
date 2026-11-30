package com.bank.creditquota.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 密码哈希工具测试：PBKDF2 加盐哈希与校验。
 */
class PasswordUtilTest {

    @Test
    void hashAndMatches_correctPassword_returnsTrue() {
        String stored = PasswordUtil.hash("admin123");
        assertTrue(PasswordUtil.matches("admin123", stored));
    }

    @Test
    void matches_wrongPassword_returnsFalse() {
        String stored = PasswordUtil.hash("admin123");
        assertFalse(PasswordUtil.matches("wrong-pass", stored));
    }

    @Test
    void hash_samePasswordTwice_producesDifferentSaltedHashes() {
        String h1 = PasswordUtil.hash("admin123");
        String h2 = PasswordUtil.hash("admin123");
        assertNotEquals(h1, h2);
        assertTrue(PasswordUtil.matches("admin123", h1));
        assertTrue(PasswordUtil.matches("admin123", h2));
    }

    @Test
    void matches_malformedStoredValue_returnsFalse() {
        assertFalse(PasswordUtil.matches("admin123", "garbage"));
        assertFalse(PasswordUtil.matches("admin123", null));
    }
}
