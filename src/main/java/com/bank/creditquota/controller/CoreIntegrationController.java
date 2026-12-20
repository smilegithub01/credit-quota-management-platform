package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.CoreReservationProtocolRequest;
import com.bank.creditquota.dto.ReservationRecord;
import com.bank.creditquota.service.CoreReservationAdapter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 核心预占/确认标准协议控制器（阶段 C-2）。
 */
@RestController
@RequestMapping("/api/v1/core")
public class CoreIntegrationController {

    private final CoreReservationAdapter adapter;

    public CoreIntegrationController(CoreReservationAdapter adapter) {
        this.adapter = adapter;
    }

    @PostMapping("/reservations")
    public ApiResponse<ReservationRecord> reserve(@RequestBody CoreReservationProtocolRequest request) {
        return ApiResponse.ok(adapter.reserve(request));
    }

    @PostMapping("/reservations/confirm")
    public ApiResponse<ReservationRecord> confirm(@RequestBody CoreReservationProtocolRequest request) {
        return ApiResponse.ok(adapter.confirm(request));
    }

    @PostMapping("/reservations/partial-confirm")
    public ApiResponse<ReservationRecord> partialConfirm(@RequestBody CoreReservationProtocolRequest request) {
        return ApiResponse.ok(adapter.partialConfirm(request));
    }

    @PostMapping("/reservations/cancel")
    public ApiResponse<ReservationRecord> cancel(@RequestBody CoreReservationProtocolRequest request) {
        return ApiResponse.ok(adapter.cancel(request));
    }

    @PostMapping("/reservations/late-confirm")
    public ApiResponse<ReservationRecord> lateConfirm(@RequestBody CoreReservationProtocolRequest request) {
        return ApiResponse.ok(adapter.lateConfirm(request));
    }

    @GetMapping("/reservations/{reservationNo}")
    public ApiResponse<ReservationRecord> getReservation(@PathVariable String reservationNo) {
        return ApiResponse.ok(adapter.getReservation(reservationNo));
    }

    @GetMapping("/direct-occupy/allowed")
    public ApiResponse<Boolean> isDirectOccupyAllowed(
            @RequestParam(name = "sim", defaultValue = "false") boolean isSimChannel) {
        return ApiResponse.ok(adapter.checkDirectOccupyAllowed(isSimChannel));
    }
}
