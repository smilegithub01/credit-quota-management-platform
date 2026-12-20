package com.bank.creditquota.dto;

import com.bank.creditquota.entity.ReconBreak;
import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 日终对账批次处理结果 DTO。
 */
@Data
public class ReconBatchResult {
    private LocalDate fileDate;
    private String batchNo;
    private boolean idempotentReplay;
    private int totalItems;
    private int excludedInFlightCount;
    private int matchedCount;
    private int breakCount;
    private List<ReconBreak> breaks = new ArrayList<>();
    private String message;
}
