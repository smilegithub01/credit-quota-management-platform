package com.bank.creditquota.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 日终对账批次请求 DTO（按 fileDate + batchNo 幂等防重）。
 */
@Data
public class ReconBatchRequest {
    private LocalDate fileDate;
    private String batchNo;
    private LocalDateTime cutoffTime;
    private String operator;
    private List<ReconBatchItem> items;
}
