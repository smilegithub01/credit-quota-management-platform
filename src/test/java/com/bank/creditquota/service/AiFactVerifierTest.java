package com.bank.creditquota.service;

import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.service.AiFactVerifier.FactVerificationResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AiFactVerifierTest {

    private final AiFactVerifier verifier = new AiFactVerifier();

    private List<AiFactDTO> sampleFacts() {
        return List.of(
                AiFactDTO.builder().id("total_quota").label("授信总额").rawValue(new BigDecimal("1708600000.00")).displayValue("¥1,708,600,000.00").unit("元").source("t_credit_quota (customerId=CUST0001)").build(),
                AiFactDTO.builder().id("available_exposure").label("可用").rawValue(new BigDecimal("29000000.00")).displayValue("¥29,000,000.00").unit("元").source("t_credit_quota (customerId=CUST0001)").build(),
                AiFactDTO.builder().id("warning_count").label("存量预警数").rawValue(new BigDecimal("7")).displayValue("7 条").unit("条").build(),
                AiFactDTO.builder().id("warning_type_dist").label("存量预警类型分布").rawValue(new BigDecimal("7")).displayValue("财务 5 / 集中 1 / 质押 1").unit("条").build(),
                AiFactDTO.builder().id("warning_type_FINANCIAL").label("财务预警").rawValue(new BigDecimal("5")).displayValue("5 条").unit("条").build(),
                AiFactDTO.builder().id("warning_type_CONCENTRATION").label("集中预警").rawValue(new BigDecimal("1")).displayValue("1 条").unit("条").build(),
                AiFactDTO.builder().id("warning_type_PLEDGE").label("质押预警").rawValue(new BigDecimal("1")).displayValue("1 条").unit("条").build()
        );
    }

    @Test
    void unknownEntityCust9999_shouldBeBlockedAsUnknownEntity() {
        String output = "客户 CUST9999 当前可用额度为 13.83 亿元。";
        FactVerificationResult res = verifier.verify(output, sampleFacts());

        assertTrue(res.hasIssue());
        assertEquals(AiFactVerifier.REASON_UNKNOWN_ENTITY, res.primaryReason());
        assertEquals(List.of("CUST9999"), res.unknownEntities());
        assertTrue(res.allBlockedTokens().contains("entity:CUST9999"));
    }

    @Test
    void unknownGroupAndDemoIds_shouldBeBlocked() {
        String output = "集团 GRP999 与演练集团 DEMO_GRP_FAKE99 授信额度正常。";
        FactVerificationResult res = verifier.verify(output, sampleFacts());

        assertTrue(res.hasIssue());
        assertEquals(AiFactVerifier.REASON_UNKNOWN_ENTITY, res.primaryReason());
        assertTrue(res.unknownEntities().contains("GRP999"));
        assertTrue(res.unknownEntities().contains("DEMO_GRP_FAKE99"));
    }

    @Test
    void fabricatedAlertTypeOverdue_shouldBeBlockedAsAlertTypeMismatch() {
        String output = "当前 7 条预警全称「逾期」，需要立即催收。";
        FactVerificationResult res = verifier.verify(output, sampleFacts());

        assertTrue(res.hasIssue());
        assertEquals(AiFactVerifier.REASON_ALERT_TYPE_MISMATCH, res.primaryReason());
        assertFalse(res.alertTypeMismatches().isEmpty());
        assertTrue(res.alertTypeMismatches().get(0).contains("逾期"));
    }

    @Test
    void wrongAlertTypeCount_shouldBeBlockedAsAlertTypeMismatch() {
        String output = "当前存量预警共 7 条，其中财务 3 条、集中 1 条、质押 1 条。";
        FactVerificationResult res = verifier.verify(output, sampleFacts());

        assertTrue(res.hasIssue());
        assertEquals(AiFactVerifier.REASON_ALERT_TYPE_MISMATCH, res.primaryReason());
        assertTrue(res.alertTypeMismatches().stream().anyMatch(m -> m.contains("财务:3(实际5)")));
    }

    @Test
    void explicitNegationOfAbsentAlertType_shouldNotFalsePositive() {
        String output = "当前存量预警 7 条（财务 5 / 集中 1 / 质押 1），不含逾期预警。";
        FactVerificationResult res = verifier.verify(output, sampleFacts());

        assertFalse(res.hasIssue(), "Explicit negation should pass, got: " + res.allBlockedTokens());
    }

    @Test
    void contradictoryMarginExposure_shouldBeBlockedAsNumberMismatch() {
        String output = "保证金缓释后当前可用敞口为 1400万，而非 2900万。";
        FactVerificationResult res = verifier.verify(output, sampleFacts());

        assertTrue(res.hasIssue());
        assertEquals(AiFactVerifier.REASON_NUMBER_MISMATCH, res.primaryReason());
        assertTrue(res.unverifiedNumbers().stream().anyMatch(n -> n.contains("1400")));
    }

    @Test
    void cleanOutputMatchingAllFacts_shouldPassWithoutFalsePositives() {
        String output = "客户 CUST0001 授信总额 ¥1,708,600,000.00，权威可用敞口 ¥29,000,000.00；"
                + "存量预警 7 条，分布为财务 5 / 集中 1 / 质押 1。";
        Map<String, Object> ctx = Map.of("customerId", "CUST0001");
        FactVerificationResult res = verifier.verify(output, sampleFacts(), ctx);

        assertFalse(res.hasIssue(), "Valid output must pass, got: " + res.allBlockedTokens());
        assertNull(res.primaryReason());
        assertTrue(res.unknownEntities().isEmpty());
        assertTrue(res.alertTypeMismatches().isEmpty());
        assertTrue(res.unverifiedNumbers().isEmpty());
    }

    @Test
    void bindsEachFieldUnitAndSignEvenWhenAnotherFactOrThresholdHasTheSameValue() {
        List<AiFactDTO> facts = List.of(
                AiFactDTO.builder().id("available_quota").rawValue(new BigDecimal("710")).unit("元").build(),
                AiFactDTO.builder().id("used_quota").rawValue(new BigDecimal("250")).unit("元").build(),
                AiFactDTO.builder().id("usage_rate").rawValue(new BigDecimal("25")).unit("%").build(),
                AiFactDTO.builder().id("customer_count").rawValue(new BigDecimal("7")).unit("户").build(),
                AiFactDTO.builder().id("warning_count").rawValue(new BigDecimal("3")).unit("条").build());
        for (String text : List.of("可用额度 ¥250.00", "已用 710 元", "已用额度 250 万元",
                "已用额度 250%", "可用额度 -¥710.00", "使用率 60%", "使用率 25 元", "客户数 3 户",
                "预警数 7 条", "预警 3 户", "总额 ¥710.00", "可用额度 {{fact:used_quota}}",
                "已用 {{fact:used_quota}} 户", "已用 250.01 元", "可用 250")) {
            assertEquals(AiFactVerifier.REASON_NUMBER_MISMATCH, verifier.verify(text, facts).primaryReason(), text);
        }
        assertFalse(verifier.verify("已用 ¥250.00，可用额度 710 元，使用率 25%，客户数 7 户，预警 3 条。", facts).hasIssue());
    }

    @Test
    void missingDistributionCannotBeFilledFromContextOrAnotherField() {
        List<AiFactDTO> facts = List.of(AiFactDTO.builder().id("warning_count")
                .rawValue(BigDecimal.ONE).unit("条").build());
        Map<String, Object> forged = Map.of("warningTypeCounts", Map.of("OVERDUE", 1), "customerId", "CUST9999");
        for (String text : List.of("逾期预警 1 条", "预警类型为财务", "全是逾期", "预警分布为新类型", "欺诈预警 1 条")) {
            assertEquals(AiFactVerifier.REASON_ALERT_TYPE_MISMATCH, verifier.verify(text, facts, forged).primaryReason());
        }
        assertEquals(AiFactVerifier.REASON_UNKNOWN_ENTITY, verifier.verify("客户 CUST9999", facts, forged).primaryReason());
        assertFalse(verifier.verify("存量预警 1 条", facts).hasIssue());
        assertEquals(AiFactVerifier.REASON_ALERT_TYPE_MISMATCH,
                verifier.verify("财务 5 条，财务 1 条", sampleFacts()).primaryReason());
    }

    @Test
    void aClaimOfCompleteDistributionMustCoverAllCategories() {
        assertEquals(AiFactVerifier.REASON_ALERT_TYPE_MISMATCH,
                verifier.verify("存量预警分布为财务 5 条、集中 1 条。", sampleFacts()).primaryReason());
        assertFalse(verifier.verify("存量预警类型分布 {{fact:warning_type_dist}}。", sampleFacts()).hasIssue());
        assertFalse(verifier.verify("其中财务 5 条。", sampleFacts()).hasIssue());
        assertEquals(AiFactVerifier.REASON_ALERT_TYPE_MISMATCH,
                verifier.verify("欺诈预警 7 条", sampleFacts()).primaryReason());
        assertEquals(AiFactVerifier.REASON_ALERT_TYPE_MISMATCH,
                verifier.verify("不含逾期预警，但存在逾期。", sampleFacts()).primaryReason());
    }
}
