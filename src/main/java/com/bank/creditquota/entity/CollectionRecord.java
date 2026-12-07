package com.bank.creditquota.entity;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 催收记录（一次催收动作一条）。
 */
@Data
public class CollectionRecord {
    private Long collectionId;
    private Long overdueId;
    private LocalDateTime collectionTime;
    private String collectionMethod;   // PHONE/VISIT/LETTER/SMS/LEGAL
    private String collector;
    private String contactPerson;
    private String result;             // PROMISE/REFUSED/NO_ANSWER/PARTIAL/FULL
    private LocalDate promiseDate;
    private String note;
    private LocalDateTime createdTime;

    // 查询展示字段（不落库）
    private String customerName;
}
