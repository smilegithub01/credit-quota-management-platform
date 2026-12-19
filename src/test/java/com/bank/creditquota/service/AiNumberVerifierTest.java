package com.bank.creditquota.service;

import com.bank.creditquota.dto.AiFactDTO;
import com.bank.creditquota.service.AiNumberVerifier.VerificationResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AiNumberVerifierTest {

    private final AiNumberVerifier verifier = new AiNumberVerifier();

    private List<AiFactDTO> sampleFacts() {
        return List.of(
                AiFactDTO.builder().id("total_quota").rawValue(new BigDecimal("1000000.00")).displayValue("¥1,000,000.00").unit("元").build(),
                AiFactDTO.builder().id("used_quota").rawValue(new BigDecimal("625400.00")).displayValue("¥625,400.00").unit("元").build(),
                AiFactDTO.builder().id("usage_rate").rawValue(new BigDecimal("62.54")).displayValue("62.54%").unit("%").build(),
                AiFactDTO.builder().id("warning_count").rawValue(new BigDecimal("3")).displayValue("3 条").unit("条").build()
        );
    }

    @Test
    void placeholderRefs_shouldCountValidAndFlagInvalid() {
        String text = "授信总额 {{fact:total_quota}}，已用 {{fact:used_quota}}，未知指标 {{fact:not_exists}}。";
        VerificationResult res = verifier.verify(text, sampleFacts());

        assertEquals(2, res.verifiedRefs());
        assertEquals(List.of("not_exists"), res.invalidRefs());
        assertTrue(res.unverifiedNumbers().isEmpty());
    }

    @Test
    void bareNumbersMatchingFacts_shouldPassIncludingRoundingAndWan() {
        String text = "当前授信总额 ¥1,000,000.00（即 100万），已用 62.54万，使用率 62.5%，存量预警 3 条。";
        VerificationResult res = verifier.verify(text, sampleFacts());

        assertTrue(res.invalidRefs().isEmpty());
        assertTrue(res.unverifiedNumbers().isEmpty(), "Should have no unverified numbers, got: " + res.unverifiedNumbers());
        assertTrue(res.verifiedRefs() >= 4);
    }

    @Test
    void fabricatedNumbers_shouldBeListedInUnverifiedNumbers() {
        String text = "预计可释放额度 ¥888,888.00，实际风险占比 91.5%。";
        VerificationResult res = verifier.verify(text, sampleFacts());

        assertFalse(res.unverifiedNumbers().isEmpty());
        assertTrue(res.unverifiedNumbers().stream().anyMatch(s -> s.contains("888,888")));
        assertTrue(res.unverifiedNumbers().stream().anyMatch(s -> s.contains("91.5")));
    }

    @Test
    void whitelistTokens_shouldNotCauseFalsePositives() {
        String text = "截至 2026年12月19日 14:32：\n"
                + "1. 第 1 条：距 60% 关注线和 80% 预警线阈值（另含 30% 单笔上限）均已纳入监控。\n"
                + "2. 第 2 条：参考期限为 12 个月，版本 v1.0。\n"
                + "3. 授信总额 {{fact:total_quota}}。";
        VerificationResult res = verifier.verify(text, sampleFacts());

        assertTrue(res.invalidRefs().isEmpty());
        assertTrue(res.unverifiedNumbers().isEmpty(), "Whitelisted tokens should not be flagged: " + res.unverifiedNumbers());
        assertEquals(1, res.verifiedRefs());
    }
}
