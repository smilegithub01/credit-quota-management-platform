package com.bank.creditquota.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 入站集成消息幂等日志实体（映射 t_integration_message_log）。
 * 唯一键：(source_system, event_id)；并记录 sync_version 用于防乱序判定。
 */
@Data
public class IntegrationMessageLog {
    private Long msgId;
    private String sourceSystem;
    private String eventId;
    private String eventType;
    private Long syncVersion;
    private String businessRefNo;
    private String requestDigest;
    private String payloadJson;
    private String processStatus;
    private String errorMessage;
    private String responseJson;
    private LocalDateTime receivedTime;
    private LocalDateTime processedTime;
}
