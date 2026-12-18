package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.PreflightCheckRequestDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import com.bank.creditquota.service.PreflightCheckService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 业务前试算与规则预检接口（完全只读、无副作用 Dry-run）。
 */
@RestController
@RequestMapping("/api/v1/quotas")
public class PreflightCheckController {

    private final PreflightCheckService preflightCheckService;

    public PreflightCheckController(PreflightCheckService preflightCheckService) {
        this.preflightCheckService = preflightCheckService;
    }

    @PostMapping("/preflight-check")
    public ApiResponse<PreflightCheckResponseDTO> preflightCheck(
            @Valid @RequestBody PreflightCheckRequestDTO request) {
        return ApiResponse.ok(preflightCheckService.check(request));
    }
}
