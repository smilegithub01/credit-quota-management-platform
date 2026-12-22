package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.AiDraftReviewRequestDTO;
import com.bank.creditquota.dto.AiDraftReviewResponseDTO;
import com.bank.creditquota.dto.AiExplainRequestDTO;
import com.bank.creditquota.dto.AiExplainResponseDTO;
import com.bank.creditquota.dto.AiInsightsResponseDTO;
import com.bank.creditquota.service.AiChatStreamService;
import com.bank.creditquota.service.AiDraftReviewService;
import com.bank.creditquota.service.AiExplainService;
import com.bank.creditquota.service.AiInsightService;
import com.bank.creditquota.service.UqmsRuleKnowledgeService;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 只读 AI 接口（严格 sideEffect=false，不锁库、不扣减、不写业务表）。
 */
@RestController
@RequestMapping("/api/v1/ai")
public class AiExplainController {

    private final AiExplainService aiExplainService;
    private final AiInsightService aiInsightService;
    private final AiChatStreamService aiChatStreamService;
    private final AiDraftReviewService aiDraftReviewService;
    private final UqmsRuleKnowledgeService ruleKnowledgeService;

    public AiExplainController(AiExplainService aiExplainService,
                               AiInsightService aiInsightService,
                               AiChatStreamService aiChatStreamService,
                               AiDraftReviewService aiDraftReviewService,
                               UqmsRuleKnowledgeService ruleKnowledgeService) {
        this.aiExplainService = aiExplainService;
        this.aiInsightService = aiInsightService;
        this.aiChatStreamService = aiChatStreamService;
        this.aiDraftReviewService = aiDraftReviewService;
        this.ruleKnowledgeService = ruleKnowledgeService;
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

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(
            @Valid @RequestBody AiExplainRequestDTO request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        httpResponse.setHeader("Content-Type", "text/event-stream; charset=utf-8");
        httpResponse.setHeader("Cache-Control", "no-cache");
        httpResponse.setHeader("X-Accel-Buffering", "no");
        httpResponse.setHeader("X-AI-Side-Effect", "false");
        Object authUser = httpRequest.getAttribute("authUsername");
        String userId = authUser != null ? authUser.toString() : "anonymous";
        return aiChatStreamService.startStream(userId, request);
    }

    @GetMapping("/rules/knowledge")
    public ApiResponse<Map<String, Object>> rulesKnowledge(
            @RequestParam(value = "q", required = false) String query,
            @RequestParam(value = "route", required = false) String route,
            HttpServletResponse httpResponse) {
        httpResponse.setHeader("X-AI-Side-Effect", "false");
        return ApiResponse.ok(ruleKnowledgeService.searchRules(query, route));
    }

    @PostMapping("/draft-review")
    public ApiResponse<AiDraftReviewResponseDTO> draftReview(
            @RequestBody(required = false) AiDraftReviewRequestDTO request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        httpResponse.setHeader("X-AI-Side-Effect", "false");
        Object authUser = httpRequest.getAttribute("authUsername");
        String userId = authUser != null ? authUser.toString() : "anonymous";
        return ApiResponse.ok(aiDraftReviewService.generateDraft(userId, request));
    }
}
