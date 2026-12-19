package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.AiExplainRequestDTO;
import com.bank.creditquota.dto.AiExplainResponseDTO;
import com.bank.creditquota.service.AiExplainService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 只读 AI 解读接口（严格 sideEffect=false，不锁库、不扣减、不写业务表）。
 */
@RestController
@RequestMapping("/api/v1/ai")
public class AiExplainController {

    private final AiExplainService aiExplainService;

    public AiExplainController(AiExplainService aiExplainService) {
        this.aiExplainService = aiExplainService;
    }

    @PostMapping("/explain")
    public ApiResponse<AiExplainResponseDTO> explain(
            @Valid @RequestBody AiExplainRequestDTO request,
            HttpServletRequest httpRequest) {
        Object authUser = httpRequest.getAttribute("authUsername");
        String userId = authUser != null ? authUser.toString() : "anonymous";
        return ApiResponse.ok(aiExplainService.explain(userId, request));
    }
}
