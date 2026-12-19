package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.AiExplainRequestDTO;
import com.bank.creditquota.dto.AiExplainResponseDTO;
import com.bank.creditquota.dto.AiInsightsResponseDTO;
import com.bank.creditquota.service.AiExplainService;
import com.bank.creditquota.service.AiInsightService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 只读 AI 接口（严格 sideEffect=false，不锁库、不扣减、不写业务表）。
 */
@RestController
@RequestMapping("/api/v1/ai")
public class AiExplainController {

    private final AiExplainService aiExplainService;
    private final AiInsightService aiInsightService;

    public AiExplainController(AiExplainService aiExplainService, AiInsightService aiInsightService) {
        this.aiExplainService = aiExplainService;
        this.aiInsightService = aiInsightService;
    }

    @PostMapping("/explain")
    public ApiResponse<AiExplainResponseDTO> explain(
            @Valid @RequestBody AiExplainRequestDTO request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        httpResponse.setHeader("X-AI-Side-Effect", "false");
        Object authUser = httpRequest.getAttribute("authUsername");
        String userId = authUser != null ? authUser.toString() : "anonymous";
        return ApiResponse.ok(aiExplainService.explain(userId, request));
    }

    @GetMapping("/insights")
    public ApiResponse<AiInsightsResponseDTO> insights(
            @RequestParam(required = false) String page,
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String filterHash,
            @RequestParam(defaultValue = "false") boolean refresh,
            HttpServletResponse httpResponse) {
        httpResponse.setHeader("X-AI-Side-Effect", "false");
        return ApiResponse.ok(aiInsightService.getInsights(page, customerId, filterHash, refresh));
    }
}
