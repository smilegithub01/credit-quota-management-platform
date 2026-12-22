package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.service.DashboardService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 仪表盘统计接口：/api/v1/dashboard/*
 */
@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/summary")
    public ApiResponse<Map<String, Object>> summary() {
        return ApiResponse.ok(dashboardService.summary());
    }

    @GetMapping("/meta")
    public ApiResponse<Map<String, Object>> meta() {
        return ApiResponse.ok(dashboardService.metadata());
    }

    @GetMapping("/quota-trend")
    public ApiResponse<List<Map<String, Object>>> quotaTrend() {
        return ApiResponse.ok(dashboardService.quotaTrend());
    }

    @GetMapping("/risk-distribution")
    public ApiResponse<Map<String, Long>> riskDistribution() {
        return ApiResponse.ok(dashboardService.riskDistribution());
    }

    @GetMapping("/customer-types")
    public ApiResponse<Map<String, Long>> customerTypes() {
        return ApiResponse.ok(dashboardService.customerTypes());
    }
}
