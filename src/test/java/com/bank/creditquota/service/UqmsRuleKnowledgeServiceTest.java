package com.bank.creditquota.service;

import com.bank.creditquota.entity.ControlRulePolicy;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UqmsRuleKnowledgeServiceTest {

    @Test
    @SuppressWarnings("unchecked")
    void shouldHitCoreBusinessRulesAndErrorCodes() {
        UqmsRuleKnowledgeService service = new UqmsRuleKnowledgeService(null);

        Map<String, Object> collateral = service.searchRules("一般押品可以抵扣授信敞口吗？", "/preflight");
        assertEquals(false, collateral.get("sideEffect"));
        assertEquals(UqmsRuleKnowledgeService.SOURCE_STATIC_BASELINE, collateral.get("policySource"));
        List<Map<String, Object>> collateralRules = (List<Map<String, Object>>) collateral.get("matchedRules");
        assertTrue(collateralRules.stream().anyMatch(r -> "LEDGER_EXPOSURE_FORMULA".equals(r.get("code"))));

        String ctxRevolving = service.buildRuleContext("NON_REVOLVING 非循环额度 REPAY 还款会不会恢复？", "/lifecycle");
        assertTrue(ctxRevolving.contains("NON_REVOLVING"));
        assertTrue(ctxRevolving.contains("RELEASE"));
        assertTrue(ctxRevolving.contains("UQMS-B012"));

        String ctxGroup = service.buildRuleContext("集团额度共享上限和 RUNOFF 怎么算？", "/query");
        assertTrue(ctxGroup.contains("GROUP_SHARED_LIMIT"));
        assertTrue(ctxGroup.contains("INDIVIDUAL"));
        assertTrue(ctxGroup.contains("RUNOFF"));

        String ctxCp = service.buildRuleContext("CP_HARD_BLOCK 批复级和额度级什么区别？", "/preflight");
        assertTrue(ctxCp.contains("CP_HARD_BLOCK"));
        assertTrue(ctxCp.contains("quota_id IS NULL"));

        String ctxRealm = service.buildRuleContext("STORY 和 SIM 演练数据怎么隔离？", "/alerts");
        assertTrue(ctxRealm.contains("STORY"));
        assertTrue(ctxRealm.contains("SIM"));

        Map<String, Object> errLookup = service.searchRules("UQMS-S003 是什么错误？", "/preflight");
        List<Map<String, Object>> errRules = (List<Map<String, Object>>) errLookup.get("matchedRules");
        assertTrue(errRules.stream().anyMatch(r -> "UQMS-S003".equals(r.get("code"))));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldOverlayLivePolicyThresholdsAndFallbackOnDbError() {
        ControlRulePolicyService policyService = mock(ControlRulePolicyService.class);
        ControlRulePolicy warnRule = new ControlRulePolicy();
        warnRule.setRuleCode("USAGE_RATE_WARN");
        warnRule.setControlLevel("SOFT_WARN");
        warnRule.setThresholdValue(new BigDecimal("85"));
        warnRule.setThresholdUnit("%");
        warnRule.setEnabled(true);

        ControlRulePolicy shareRule = new ControlRulePolicy();
        shareRule.setRuleCode("SHARE_MODE_ADJUST");
        shareRule.setControlLevel("HARD_BLOCK");
        shareRule.setShareMode("EXCLUSIVE");
        shareRule.setEnabled(true);

        when(policyService.listPolicies(isNull(), isNull())).thenReturn(List.of(warnRule, shareRule));
        UqmsRuleKnowledgeService liveService = new UqmsRuleKnowledgeService(policyService);

        Map<String, Object> res = liveService.searchRules("集团共享与预警阈值", "/rules");
        assertEquals(UqmsRuleKnowledgeService.SOURCE_LIVE_POLICY, res.get("policySource"));
        assertEquals(2, res.get("livePolicyCount"));
        String ctx = liveService.buildRuleContext("集团共享与预警阈值", "/rules");
        assertTrue(ctx.contains("USAGE_RATE_WARN=SOFT_WARN"));
        assertTrue(ctx.contains("85%"));
        assertTrue(ctx.contains("SHARE_MODE_ADJUST=HARD_BLOCK"));
        assertTrue(ctx.contains("EXCLUSIVE"));

        // Simulate DB error -> smooth fallback to static baseline
        when(policyService.listPolicies(isNull(), isNull())).thenThrow(new RuntimeException("Table V011 missing"));
        Map<String, Object> fallbackRes = liveService.searchRules("一般押品", "/preflight");
        assertEquals(UqmsRuleKnowledgeService.SOURCE_STATIC_BASELINE, fallbackRes.get("policySource"));
        assertEquals(0, fallbackRes.get("livePolicyCount"));
        assertFalse(liveService.buildRuleFallbackAnswer("一般押品", "/preflight").isBlank());
    }

    @Test
    void shouldEnforceMaxPromptContextLength() {
        UqmsRuleKnowledgeService service = new UqmsRuleKnowledgeService(null);
        String ctx = service.buildRuleContext(
                "敞口 非循环 集团 共享 锁桶 汇率重估 司法冻结 CP_HARD_BLOCK Maker Checker STORY SIM UQMS-B005 UQMS-B017",
                "/preflight"
        );
        assertTrue(ctx.length() <= UqmsRuleKnowledgeService.MAX_RULE_CONTEXT_CHARS,
                "Rule context must stay compact: length=" + ctx.length());
        assertTrue(service.isRuleQuestion("为什么一般押品不能抵扣？"));
        assertTrue(service.isRuleQuestion("遇到 UQMS-B012 怎么处理？"));
        assertFalse(service.isRuleQuestion("你好"));
    }
}
