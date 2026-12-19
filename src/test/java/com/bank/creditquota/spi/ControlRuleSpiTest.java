package com.bank.creditquota.spi;

import com.bank.creditquota.common.UqmsErrorCode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ControlRuleSpiTest {

    @Test
    void controlRuleDefaultContractShouldBeSafeNoOp() {
        ControlRule rule = new ControlRule() {
            @Override
            public String ruleId() {
                return "TEST_LIGHT_RULE";
            }

            @Override
            public ControlRuleResult evaluate(ExposureContext context) {
                return ControlRuleResult.pass();
            }
        };

        ExposureContext ctx = new ExposureContext().setQuotaId(1L);
        assertEquals("TEST_LIGHT_RULE", rule.ruleId());
        assertEquals(100, rule.order());
        assertDoesNotThrow(() -> rule.reserve(ctx));
        assertDoesNotThrow(() -> rule.release(ctx));

        ControlRuleResult result = rule.evaluate(ctx);
        assertEquals(ControlRuleResult.Decision.PASS, result.getDecision());
        assertTrue(result.isAllowed());
        assertFalse(result.isBlocked());
        assertNull(result.getErrorCode());
    }

    @Test
    void controlRuleResultFactoriesShouldCoverAllDecisions() {
        ControlRuleResult pass = ControlRuleResult.pass("ok");
        assertEquals(ControlRuleResult.Decision.PASS, pass.getDecision());
        assertEquals("ok", pass.getMessage());
        assertTrue(pass.isAllowed());

        ControlRuleResult conditional = ControlRuleResult.conditionalPass("需补押品");
        assertEquals(ControlRuleResult.Decision.CONDITIONAL_PASS, conditional.getDecision());
        assertTrue(conditional.isAllowed());

        ControlRuleResult warn = ControlRuleResult.warn(UqmsErrorCode.B019, "接近集中度阈值");
        assertEquals(ControlRuleResult.Decision.WARN, warn.getDecision());
        assertEquals(UqmsErrorCode.B019, warn.getErrorCode());
        assertTrue(warn.isAllowed());

        ControlRuleResult block = ControlRuleResult.block(UqmsErrorCode.B004);
        assertEquals(ControlRuleResult.Decision.BLOCK, block.getDecision());
        assertEquals(UqmsErrorCode.B004, block.getErrorCode());
        assertEquals(UqmsErrorCode.B004.getMessage(), block.getMessage());
        assertTrue(block.isBlocked());
        assertFalse(block.isAllowed());
    }

    @Test
    void exposureContextShouldSupportCoreDimensionsAndTagsSafely() {
        ExposureContext ctx = new ExposureContext()
                .setQuotaId(1001L)
                .setCustomerId("CUST-01")
                .setGroupId("GRP-01")
                .setApprovalId("APR-01")
                .setOrigCurrency("USD")
                .setOrigAmt(new BigDecimal("100000.00"))
                .setFxRate(new BigDecimal("7.25"))
                .setCnyNominalAmt(new BigDecimal("725000.00"))
                .setCountryCode("US")
                .setIndustryCode("C39")
                .setRelatedParty(Boolean.TRUE)
                .putTag("ewsLevel", "YELLOW")
                .putTag("mitigantRatio", new BigDecimal("0.60"))
                .putTag(null, "ignored");

        assertEquals(1001L, ctx.getQuotaId());
        assertEquals("CUST-01", ctx.getCustomerId());
        assertEquals("GRP-01", ctx.getGroupId());
        assertEquals("APR-01", ctx.getApprovalId());
        assertEquals("USD", ctx.getOrigCurrency());
        assertEquals(new BigDecimal("100000.00"), ctx.getOrigAmt());
        assertEquals(new BigDecimal("7.25"), ctx.getFxRate());
        assertEquals(new BigDecimal("725000.00"), ctx.getCnyNominalAmt());
        assertEquals("US", ctx.getCountryCode());
        assertEquals("C39", ctx.getIndustryCode());
        assertTrue(ctx.getRelatedParty());

        assertEquals("YELLOW", ctx.getTag("ewsLevel"));
        assertEquals("YELLOW", ctx.getTag("ewsLevel", String.class));
        assertNull(ctx.getTag("ewsLevel", Integer.class));
        assertEquals(new BigDecimal("0.60"), ctx.getTag("mitigantRatio", BigDecimal.class));
        assertNull(ctx.getTag(null));
        assertEquals(2, ctx.getDimensionTags().size());

        assertThrows(UnsupportedOperationException.class,
                () -> ctx.getDimensionTags().put("x", "y"));

        assertEquals("YELLOW", ctx.removeTag("ewsLevel"));
        assertNull(ctx.getTag("ewsLevel"));

        Map<String, Object> incoming = new HashMap<>();
        incoming.put("channel", "CORPORATE_ONLINE");
        incoming.put(null, "skip-me");
        ctx.setDimensionTags(incoming);
        incoming.put("mutated", true);
        assertEquals(1, ctx.getDimensionTags().size());
        assertEquals("CORPORATE_ONLINE", ctx.getTag("channel", String.class));
    }
}
