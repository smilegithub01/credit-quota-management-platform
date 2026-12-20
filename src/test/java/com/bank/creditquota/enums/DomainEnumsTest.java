package com.bank.creditquota.enums;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class DomainEnumsTest {

    @Test
    void lockSourceShouldMatchExpectedValues() {
        Set<String> names = enumNames(LockSource.values());
        assertEquals(Set.of(
                "EWS_HARD",
                "MANUAL_RISK",
                "COLLATERAL_BREACH",
                "FX_REVAL_BREACH",
                "JUDICIAL",
                "APPROVAL_CANCEL",
                "LIMIT_REDUCTION_LOCK"
        ), names);
        for (LockSource v : LockSource.values()) {
            assertFalse(v.getLabel().isBlank());
        }
    }

    @Test
    void ledgerTxnTypeShouldMatchExpectedValues() {
        Set<String> names = enumNames(LedgerTxnType.values());
        assertEquals(Set.of(
                "PRE_OCCUPY",
                "CONFIRM",
                "DIRECT_CONFIRM",
                "RELEASE",
                "EXPIRE_RELEASE",
                "REPAY",
                "MARGIN_SETTLE",
                "PAD_CONVERSION",
                "INTEREST_CAPITALIZATION",
                "JUDICIAL_DEDUCTION",
                "LOCK",
                "UNLOCK",
                "LIMIT_REDUCE",
                "RENEWAL_MIGRATE",
                "FX_REVAL"
        ), names);
        for (LedgerTxnType v : LedgerTxnType.values()) {
            assertFalse(v.getLabel().isBlank());
        }
    }

    @Test
    void policyAndDimensionEnumsShouldMatchExpectedValues() {
        assertEquals(Set.of("REVOLVING", "NON_REVOLVING"), enumNames(RevolvingType.values()));
        assertEquals(Set.of("PER_CONTRACT", "POOL_NETTING"), enumNames(MitigantMode.values()));
        assertEquals(Set.of("APPROVAL", "CUSTOMER", "GROUP"), enumNames(FxRevalDimension.values()));
        assertEquals(Set.of("CONFIRMED_ONLY", "WITH_EXPECTED"), enumNames(ExposureBasisMode.values()));
        assertEquals(Set.of("EXPOSURE", "LOW_RISK", "MIXED"), enumNames(RiskCategory.values()));

        Arrays.stream(RevolvingType.values()).forEach(v -> assertFalse(v.getLabel().isBlank()));
        Arrays.stream(MitigantMode.values()).forEach(v -> assertFalse(v.getLabel().isBlank()));
        Arrays.stream(FxRevalDimension.values()).forEach(v -> assertFalse(v.getLabel().isBlank()));
        Arrays.stream(ExposureBasisMode.values()).forEach(v -> assertFalse(v.getLabel().isBlank()));
        Arrays.stream(RiskCategory.values()).forEach(v -> assertFalse(v.getLabel().isBlank()));
    }

    private static <E extends Enum<E>> Set<String> enumNames(E[] values) {
        return Arrays.stream(values).map(Enum::name).collect(Collectors.toSet());
    }
}
