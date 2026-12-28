package com.bank.creditquota.entity;

import lombok.Data;
import java.time.LocalDateTime;

/** 操作日志 */
@Data
public class SysOperationLog {
    private Long logId;
    private String operator;
    private String method;
    private String path;
    private String ip;
    private String source;
    private String changeSummary;
    private Integer statusCode;
    private Long durationMs;
    private LocalDateTime createdTime;
}
