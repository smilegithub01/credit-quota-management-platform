package com.bank.creditquota.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 当日固定外汇牌价实体（对应表 t_fx_rate）。
 */
@Data
public class FxRate {
    private Long rateId;
    private String currency;
    private String targetCurrency;
    private LocalDate rateDate;
    private BigDecimal fxRate;
    private String rateSource;
    private String createdBy;
    private LocalDateTime createdTime;
    private String updatedBy;
    private LocalDateTime updatedTime;
}
