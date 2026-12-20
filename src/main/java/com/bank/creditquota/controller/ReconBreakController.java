package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.ReconBatchRequest;
import com.bank.creditquota.dto.ReconBatchResult;
import com.bank.creditquota.entity.ApprovalAction;
import com.bank.creditquota.entity.ReconBreak;
import com.bank.creditquota.service.ReconBreakService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 日终对账差异池控制器（阶段 C-2）。
 */
@RestController
@RequestMapping("/api/v1/recon")
public class ReconBreakController {

    private final ReconBreakService reconBreakService;

    public ReconBreakController(ReconBreakService reconBreakService) {
        this.reconBreakService = reconBreakService;
    }

    @PostMapping("/batches")
    public ApiResponse<ReconBatchResult> processBatch(@RequestBody ReconBatchRequest request) {
        return ApiResponse.ok(reconBreakService.processBatch(request));
    }

    @GetMapping("/breaks")
    public ApiResponse<List<ReconBreak>> listBreaks(
            @RequestParam(required = false) String breakStatus,
            @RequestParam(required = false) Long quotaId) {
        return ApiResponse.ok(reconBreakService.listBreaks(breakStatus, quotaId));
    }

    @PostMapping("/breaks/{breakId}/submit-reconcile")
    public ApiResponse<ApprovalAction> submitReconcile(
            @PathVariable Long breakId,
            @RequestParam(required = false) String reason,
            HttpServletRequest httpRequest) {
        return ApiResponse.ok("已提交人工勾对复核单",
                reconBreakService.submitManualReconcile(breakId, currentUser(httpRequest), reason));
    }

    @PostMapping("/breaks/complete/{actionId}")
    public ApiResponse<ReconBreak> completeReconcile(
            @PathVariable Long actionId,
            @RequestParam(required = false) String remark) {
        return ApiResponse.ok("人工勾对完成，已精确解除 RECON_BREAK 锁",
                reconBreakService.completeApprovedReconcile(actionId, remark));
    }

    private String currentUser(HttpServletRequest request) {
        Object username = request.getAttribute("authUsername");
        return username != null ? String.valueOf(username) : "";
    }
}
