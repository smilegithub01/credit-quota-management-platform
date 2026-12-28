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

    @Test
    void iso8601Timestamps_shouldNotCauseFalsePositives_whileWrongUnitRemainsBlocked() {
        List<AiFactDTO> facts = List.of(
                AiFactDTO.builder().id("total_quota").rawValue(new BigDecimal("2554600000.00")).displayValue("¥2,554,600,000.00").unit("元").build()
        );
        String cleanText = "快照时间 2026-12-22T14:05:53.123456Z 与 2026-12-22T14:05:53Z，授信总额 ¥2,554,600,000.00。";
        VerificationResult cleanRes = verifier.verify(cleanText, facts);
        assertTrue(cleanRes.invalidRefs().isEmpty());
        assertTrue(cleanRes.unverifiedNumbers().isEmpty(),
                "ISO-8601 timestamps should not be flagged: " + cleanRes.unverifiedNumbers());

        String wrongText = "快照时间 2026-12-22T14:05:53.123456Z，授信总额 2.55 亿元。";
        VerificationResult wrongRes = verifier.verify(wrongText, facts);
        assertFalse(wrongRes.unverifiedNumbers().isEmpty(), "Wrong rounded unit conversion must stay blocked");
        assertTrue(wrongRes.unverifiedNumbers().stream().anyMatch(s -> s.contains("2.55")),
                "Expected 2.55 to be blocked, got: " + wrongRes.unverifiedNumbers());
        assertTrue(wrongRes.unverifiedNumbers().stream().noneMatch(s -> s.contains("2026") || s.contains("123456")),
                "Timestamp fragments must not appear in blocked list: " + wrongRes.unverifiedNumbers());
    }

    @Test
    void standaloneVerifierAlsoRequiresMatchingFieldAndUnit() {
        for (String claim : List.of("已用 ¥1,000,000.00", "已用 100万", "使用率 60%", "预警 3 户", "已用 3 元")) {
            assertFalse(verifier.verify(claim, sampleFacts()).unverifiedNumbers().isEmpty(), claim);
        }
    }
}
