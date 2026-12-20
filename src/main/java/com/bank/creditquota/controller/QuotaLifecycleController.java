package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.ApprovalCutoverRequest;
import com.bank.creditquota.dto.ApprovalCutoverResult;
import com.bank.creditquota.dto.ExpiringQuotaItem;
import com.bank.creditquota.dto.ReservationFsmRequest;
import com.bank.creditquota.dto.ReservationRecord;
import com.bank.creditquota.dto.TempLimitRecord;
import com.bank.creditquota.dto.TempLimitRequest;
import com.bank.creditquota.service.ApprovalCutoverService;
import com.bank.creditquota.service.ReservationFsmService;
import com.bank.creditquota.service.TempLimitService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 阶段 B2-2 额度生命周期控制器：
 * 临时额度、批复版本切换、预占完整状态机与提前 30/7 天到期清单。
 */
@RestController
@RequestMapping("/api/v1/quotas")
public class QuotaLifecycleController {

    private final TempLimitService tempLimitService;
    private final ApprovalCutoverService approvalCutoverService;
    private final ReservationFsmService reservationFsmService;

    public QuotaLifecycleController(TempLimitService tempLimitService,
                                    ApprovalCutoverService approvalCutoverService,
                                    ReservationFsmService reservationFsmService) {
        this.tempLimitService = tempLimitService;
        this.approvalCutoverService = approvalCutoverService;
        this.reservationFsmService = reservationFsmService;
    }

    /**
     * 只读提前 30/7 天到期清单接口：GET /api/v1/quotas/expiring?days=30 或 7
     */
    @GetMapping("/expiring")
    public ApiResponse<List<ExpiringQuotaItem>> getExpiringQuotas(
            @RequestParam(name = "days", defaultValue = "30") int days) {
        return ApiResponse.ok(tempLimitService.getExpiringQuotas(days, LocalDate.now()));
    }

    @PostMapping("/temp-limits/submit")
    public ApiResponse<TempLimitRecord> submitTempLimit(@RequestBody TempLimitRequest request,
                                                        HttpServletRequest httpRequest) {
        return ApiResponse.ok("已提交临时额度复核单",
                tempLimitService.submitTempLimitIncrease(request, currentUser(httpRequest)));
    }

    @PostMapping("/temp-limits/activate/{actionId}")
    public ApiResponse<TempLimitRecord> activateTempLimit(@PathVariable Long actionId) {
        return ApiResponse.ok("临时额度已生效", tempLimitService.activateApprovedTempLimit(actionId));
    }

    @PostMapping("/temp-limits/expire-scan")
    public ApiResponse<List<TempLimitRecord>> scanTempLimitExpiry() {
        return ApiResponse.ok(tempLimitService.scanAndExpireTempLimits(LocalDate.now()));
    }

    @GetMapping("/temp-limits/{quotaId}")
    public ApiResponse<TempLimitRecord> getTempLimit(@PathVariable Long quotaId) {
        return ApiResponse.ok(tempLimitService.getLatestRecord(quotaId));
    }

    @PostMapping("/approvals/cutover")
    public ApiResponse<ApprovalCutoverResult> cutoverApproval(@RequestBody ApprovalCutoverRequest request,
                                                              HttpServletRequest httpRequest) {
        if (request.getOperator() == null || request.getOperator().isBlank()) {
            request.setOperator(currentUser(httpRequest));
        }
        return ApiResponse.ok("批复切换已完成", approvalCutoverService.cutover(request));
    }

    @PostMapping("/reservations")
    public ApiResponse<ReservationRecord> reserve(@RequestBody ReservationFsmRequest request) {
        return ApiResponse.ok(reservationFsmService.reserve(request, LocalDate.now()));
    }

    @PostMapping("/reservations/confirm")
    public ApiResponse<ReservationRecord> confirm(@RequestBody ReservationFsmRequest request) {
        return ApiResponse.ok(reservationFsmService.confirm(request, LocalDateTime.now()));
    }

    @PostMapping("/reservations/{reservationNo}/cancel")
    public ApiResponse<ReservationRecord> cancel(@PathVariable String reservationNo,
                                                 @RequestParam(required = false) String reason,
                                                 HttpServletRequest httpRequest) {
        return ApiResponse.ok(reservationFsmService.cancel(reservationNo, currentUser(httpRequest), reason));
    }

    @PostMapping("/reservations/expire-scan")
    public ApiResponse<List<ReservationRecord>> expireReservations() {
        return ApiResponse.ok(reservationFsmService.scanAndExpire(LocalDateTime.now()));
    }

    @GetMapping("/reservations/{reservationNo}")
    public ApiResponse<ReservationRecord> getReservation(@PathVariable String reservationNo) {
        return ApiResponse.ok(reservationFsmService.getByReservationNo(reservationNo));
    }

    private String currentUser(HttpServletRequest request) {
        Object username = request.getAttribute("authUsername");
        return username != null ? String.valueOf(username) : "";
    }
}
