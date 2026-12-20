package com.bank.creditquota.dto;

import lombok.Data;

import java.util.Map;

/**
 * 批复版本切换请求 DTO。
 */
@Data
public class ApprovalCutoverRequest {
    private Long oldApprovalId;
    private Long newApprovalId;
    /** 旧额度节点ID -> 新额度节点ID 的显式迁移映射；未映射节点按 RUNOFF 保留计入共享上限 */
    private Map<Long, Long> quotaIdMapping;
    /** 未映射存量是否保留 RUNOFF 状态（默认 true） */
    private Boolean keepRunoff;
    private String operator;
    private String reason;
}
