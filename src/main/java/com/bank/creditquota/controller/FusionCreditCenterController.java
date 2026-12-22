package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.entity.ControlRulePolicy;
import com.bank.creditquota.service.ControlRulePolicyService;
import com.bank.creditquota.service.FusionCreditCenterService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 额度管理中心融合 API 控制器（轨道 1）。
 * 统一提供：可新增授信只读试算、四类预警聚合、对账差错中心汇总、强弱控规则管理及运维复核收敛视图。
 */
@RestController
@RequestMapping("/api/v1/fusion")
public class FusionCreditCenterController {

    private final FusionCreditCenterService fusionService;
    private final ControlRulePolicyService policyService;

    public FusionCreditCenterController(FusionCreditCenterService fusionService,
                                        ControlRulePolicyService policyService) {
        this.fusionService = fusionService;
        this.policyService = policyService;
    }

    @GetMapping("/new-credit-trial")
    public ApiResponse<Map<String, Object>> newCreditTrialGet(
            @RequestParam String customerId,
            @RequestParam(required = false) BigDecimal requestedAmount,
            @RequestParam(required = false, defaultValue = "true") boolean includeDemo) {
        return ApiResponse.ok(fusionService.simulateAvailableNewCredit(customerId, requestedAmount, true));
    }

    @PostMapping("/new-credit-trial")
    public ApiResponse<Map<String, Object>> newCreditTrialPost(@RequestBody Map<String, Object> body) {
        String customerId = body != null && body.get("customerId") != null ? String.valueOf(body.get("customerId")) : null;
        BigDecimal requestedAmount = parseBigDecimal(body != null ? body.get("requestedAmount") : null);
        boolean includeDemo = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("includeDemo", "false")));
        return ApiResponse.ok(fusionService.simulateAvailableNewCredit(customerId, requestedAmount, true));
    }

    @GetMapping("/alerts")
    public ApiResponse<Map<String, Object>> listAlerts(
            @RequestParam(required = false, defaultValue = "true") boolean includeDemo,
            @RequestParam(required = false) String category) {
        return ApiResponse.ok(fusionService.aggregateAlerts(true, category));
    }

    @GetMapping("/recon/summary")
    public ApiResponse<Map<String, Object>> reconSummary(
            @RequestParam(required = false) String breakStatus,
            @RequestParam(required = false) Long quotaId) {
        return ApiResponse.ok(fusionService.reconSummary(breakStatus, quotaId));
    }

    @GetMapping("/rules")
    public ApiResponse<List<ControlRulePolicy>> listRules(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String controlLevel) {
        return ApiResponse.ok(policyService.listPolicies(category, controlLevel));
    }

    @PutMapping("/rules/{ruleCode}")
    public ApiResponse<Map<String, Object>> updateRule(
            @PathVariable String ruleCode,
            @RequestBody(required = false) Map<String, Object> body,
            HttpServletRequest httpRequest) {
        String controlLevel = body != null && body.get("controlLevel") != null ? String.valueOf(body.get("controlLevel")) : null;
        BigDecimal thresholdValue = parseBigDecimal(body != null ? body.get("thresholdValue") : null);
        String shareMode = body != null && body.get("shareMode") != null ? String.valueOf(body.get("shareMode")) : null;
        Boolean enabled = body != null && body.get("enabled") != null ? Boolean.valueOf(String.valueOf(body.get("enabled"))) : null;
        String description = body != null && body.get("description") != null ? String.valueOf(body.get("description")) : null;
        String reason = body != null && body.get("reason") != null ? String.valueOf(body.get("reason")) : null;
        return ApiResponse.ok(policyService.updateOrSubmitPolicy(
                ruleCode, controlLevel, thresholdValue, shareMode, enabled, description, reason, currentUser(httpRequest)));
    }

    @GetMapping("/ops-reviews/categories")
    public ApiResponse<Map<String, Object>> opsReviewCategories() {
        return ApiResponse.ok(fusionService.opsReviewCategories());
    }

    private BigDecimal parseBigDecimal(Object raw) {
        if (raw == null || String.valueOf(raw).isBlank()) {
            return null;
        }
        return new BigDecimal(String.valueOf(raw).trim());
    }

    private String currentUser(HttpServletRequest request) {
        Object username = request.getAttribute("authUsername");
        return username != null ? String.valueOf(username) : "";
    }
}
