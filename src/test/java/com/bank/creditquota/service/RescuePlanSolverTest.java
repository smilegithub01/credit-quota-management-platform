package com.bank.creditquota.service;

import com.bank.creditquota.dto.RescuePlanOption;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RescuePlanSolverTest {

    private final RescuePlanSolver solver = new RescuePlanSolver();

    @Test
    void tc02a_exposureShortfall_returnsAddMarginFiveMillion() {
        // 名义金额 5,000万，已缴保证金 1,000万，CCF=1.0 -> 拟占敞口 4,000万
        // 可用敞口 3,500万 -> 缺口 500万 -> 需补足保证金 5,000,000.00 (500万)
        List<RescuePlanOption> plans = solver.solve(new RescuePlanSolver.SolverInput(
                new BigDecimal("50000000.00"),
                new BigDecimal("10000000.00"),
                new BigDecimal("1.000000"),
                new BigDecimal("35000000.00"),
                BigDecimal.ZERO,
                null,
                null
        ));

        assertFalse(plans.isEmpty());
        RescuePlanOption addMargin = plans.stream()
                .filter(p -> "ADD_MARGIN".equals(p.getPlanType()) && "UQMS-B001".equals(p.getErrorCode()))
                .findFirst()
                .orElseThrow();
        assertEquals(0, new BigDecimal("5000000.00").compareTo(addMargin.getRequiredAmount()));
        assertTrue(addMargin.isRecommended());

        RescuePlanOption reduce = plans.stream()
                .filter(p -> "REDUCE_AMOUNT".equals(p.getPlanType()))
                .findFirst()
                .orElseThrow();
        assertEquals(0, new BigDecimal("45000000.00").compareTo(reduce.getRequiredAmount()));
    }

    @Test
    void tc02b_minMarginRatioBreach_returnsAddMarginTenMillion() {
        // 名义金额 5,000万，最低保证金比例 30% -> 最低需缴 1,500万
        // 当前已缴 500万 -> 差额 1,000万 -> 需补足保证金 10,000,000.00 (1,000万)
        // 可用敞口 6,000万 充足 -> 仅触发 UQMS-B023
        List<RescuePlanOption> plans = solver.solve(new RescuePlanSolver.SolverInput(
                new BigDecimal("50000000.00"),
                new BigDecimal("5000000.00"),
                new BigDecimal("1.000000"),
                new BigDecimal("60000000.00"),
                new BigDecimal("0.300000"),
                null,
                null
        ));

        assertFalse(plans.isEmpty());
        RescuePlanOption addMargin = plans.stream()
                .filter(p -> "ADD_MARGIN".equals(p.getPlanType()) && "UQMS-B023".equals(p.getErrorCode()))
                .findFirst()
                .orElseThrow();
        assertEquals(0, new BigDecimal("10000000.00").compareTo(addMargin.getRequiredAmount()));
        assertTrue(addMargin.isRecommended());
    }

    @Test
    void tc02a_and_tc02b_combined_returnsMaxMarginDeficit() {
        List<RescuePlanOption> plans = solver.solve(new RescuePlanSolver.SolverInput(
                new BigDecimal("50000000.00"),
                new BigDecimal("5000000.00"),
                new BigDecimal("1.000000"),
                new BigDecimal("40000000.00"), // 拟占 4,500万 -> 缺口 500万 (TC-02a)
                new BigDecimal("0.300000"),    // 最低需 1,500万 -> 差额 1,000万 (TC-02b)
                null,
                null
        ));

        assertTrue(plans.stream().anyMatch(p -> "ADD_MARGIN".equals(p.getPlanType())
                && "UQMS-B001".equals(p.getErrorCode())
                && new BigDecimal("5000000.00").compareTo(p.getRequiredAmount()) == 0));
        assertTrue(plans.stream().anyMatch(p -> "ADD_MARGIN".equals(p.getPlanType())
                && "UQMS-B023".equals(p.getErrorCode())
                && new BigDecimal("10000000.00").compareTo(p.getRequiredAmount()) == 0));
    }

    @Test
    void noDeficit_returnsEmptyList() {
        List<RescuePlanOption> plans = solver.solve(new RescuePlanSolver.SolverInput(
                new BigDecimal("10000000.00"),
                new BigDecimal("2000000.00"),
                new BigDecimal("1.000000"),
                new BigDecimal("20000000.00"),
                new BigDecimal("0.200000"),
                null,
                null
        ));
        assertTrue(plans.isEmpty());
    }
}
