package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.ApprovalActionRequest;
import com.bank.creditquota.dto.CpGateCheckResult;
import com.bank.creditquota.entity.ApprovalAction;
import com.bank.creditquota.service.ApprovalActionService;
import com.bank.creditquota.service.CpGateService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.List;

/**
 * 双人复核（Maker-Checker）与 CP 闸门只读校验控制器。
 */
@RestController
@RequestMapping("/api/v1/approval-actions")
public class ApprovalActionController {

    private final ApprovalActionService approvalActionService;
    private final CpGateService cpGateService;

    public ApprovalActionController(ApprovalActionService approvalActionService,
                                    CpGateService cpGateService) {
        this.approvalActionService = approvalActionService;
        this.cpGateService = cpGateService;
    }

    @GetMapping
    public ApiResponse<List<ApprovalAction>> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) Long targetId) {
        return ApiResponse.ok(approvalActionService.list(status, targetType, targetId));
    }

    @GetMapping("/{actionId}")
    public ApiResponse<ApprovalAction> getById(@PathVariable Long actionId) {
        return ApiResponse.ok(approvalActionService.getById(actionId));
    }

    @PostMapping
    public ApiResponse<ApprovalAction> submit(@RequestBody ApprovalActionRequest request,
                                              HttpServletRequest httpRequest) {
        String operator = currentUser(httpRequest);
        return ApiResponse.ok("已提交待复核", approvalActionService.submit(request, operator));
    }

    @PostMapping("/{actionId}/approve")
    public ApiResponse<ApprovalAction> approve(@PathVariable Long actionId,
                                               @RequestBody(required = false) ApprovalActionRequest request,
                                               HttpServletRequest httpRequest) {
        String comment = request != null ? (request.getComment() != null ? request.getComment() : request.getReason()) : null;
        return ApiResponse.ok("复核通过",
                approvalActionService.approve(actionId, currentUser(httpRequest), currentRoles(httpRequest), comment));
    }

    @PostMapping("/{actionId}/reject")
    public ApiResponse<ApprovalAction> reject(@PathVariable Long actionId,
                                              @RequestBody(required = false) ApprovalActionRequest request,
                                              HttpServletRequest httpRequest) {
        String reason = request != null ? (request.getReason() != null ? request.getReason() : request.getComment()) : null;
        return ApiResponse.ok("复核已驳回",
                approvalActionService.reject(actionId, currentUser(httpRequest), currentRoles(httpRequest), reason));
    }

    @PostMapping("/{actionId}/cancel")
    public ApiResponse<ApprovalAction> cancel(@PathVariable Long actionId,
                                              @RequestBody(required = false) ApprovalActionRequest request,
                                              HttpServletRequest httpRequest) {
        String reason = request != null ? (request.getReason() != null ? request.getReason() : request.getComment()) : null;
        return ApiResponse.ok("复核单已撤销",
                approvalActionService.cancel(actionId, currentUser(httpRequest), reason));
    }

    @GetMapping("/cp-gate/check")
    public ApiResponse<CpGateCheckResult> checkCpGate(
            @RequestParam(required = false) Long approvalId,
            @RequestParam(required = false) Long quotaId) {
        return ApiResponse.ok(cpGateService.checkGate(approvalId, quotaId));
    }

    private String currentUser(HttpServletRequest request) {
        Object username = request.getAttribute("authUsername");
        return username != null ? String.valueOf(username) : "";
    }

    @SuppressWarnings("unchecked")
    private List<String> currentRoles(HttpServletRequest request) {
        Object roles = request.getAttribute("authRoles");
        if (roles instanceof List) {
            return (List<String>) roles;
        }
        return Collections.emptyList();
    }
}
