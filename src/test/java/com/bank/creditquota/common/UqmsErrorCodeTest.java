package com.bank.creditquota.common;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class UqmsErrorCodeTest {

    @Test
    void shouldContainAllRequiredErrorCodesWithoutDuplicates() {
        UqmsErrorCode[] values = UqmsErrorCode.values();
        assertEquals(25, values.length, "Expected UQMS-B001~B024 (24) plus UQMS-S003 (1)");

        Set<String> seenCodes = new HashSet<>();
        for (UqmsErrorCode ec : values) {
            assertTrue(seenCodes.add(ec.getCode()), "Duplicate error code: " + ec.getCode());
            assertTrue(ec.getHttpStatus() >= 400 && ec.getHttpStatus() < 600,
                    "Unexpected HTTP status for " + ec.getCode() + ": " + ec.getHttpStatus());
            assertNotNull(ec.getHttpSemantic());
            assertFalse(ec.getHttpSemantic().isBlank(), "Blank HTTP semantic for " + ec.getCode());
            assertNotNull(ec.getMessage());
            assertFalse(ec.getMessage().isBlank(), "Blank message for " + ec.getCode());
        }

        for (int i = 1; i <= 24; i++) {
            String expected = String.format("UQMS-B%03d", i);
            assertTrue(seenCodes.contains(expected), "Missing error code: " + expected);
            Optional<UqmsErrorCode> found = UqmsErrorCode.fromCode(expected);
            assertTrue(found.isPresent(), "fromCode failed for: " + expected);
            assertEquals(expected, found.get().getCode());
        }

        assertTrue(seenCodes.contains("UQMS-S003"), "Missing error code: UQMS-S003");
        assertEquals(UqmsErrorCode.S003, UqmsErrorCode.fromCode("UQMS-S003").orElse(null));
    }

    @Test
    void fromCodeShouldReturnEmptyForUnknownOrBlank() {
        assertTrue(UqmsErrorCode.fromCode(null).isEmpty());
        assertTrue(UqmsErrorCode.fromCode("").isEmpty());
        assertTrue(UqmsErrorCode.fromCode("   ").isEmpty());
        assertTrue(UqmsErrorCode.fromCode("UQMS-X999").isEmpty());
    }
}
