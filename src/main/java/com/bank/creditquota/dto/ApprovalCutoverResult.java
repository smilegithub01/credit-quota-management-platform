package com.bank.creditquota.dto;

import com.bank.creditquota.enums.ApprovalVersionStatus;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 批复版本切换结果 DTO。
 */
@Data
public class ApprovalCutoverResult {
    private Long oldApprovalId;
    private Long newApprovalId;
    private ApprovalVersionStatus oldVersionStatus;
    private int migratedOccupancyCount;
    private BigDecimal migratedNominalAmt;
    private BigDecimal migratedExposureAmt;
    private int runoffOccupancyCount;
    private BigDecimal runoffNominalAmt;
    private BigDecimal runoffExposureAmt;
    private int inFlightReservedCount;
    private List<String> migratedBusinessRefs = new ArrayList<>();
    private List<String> runoffBusinessRefs = new ArrayList<>();
    private List<String> inFlightReservationRefs = new ArrayList<>();
    private boolean doubleCountDetected;
    private String message;
    private LocalDateTime cutoverTime;
}
