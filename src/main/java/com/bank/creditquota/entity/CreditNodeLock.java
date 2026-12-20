package com.bank.creditquota.entity;

import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 额度节点锁实体（t_credit_node_lock）。
 */
@Data
public class CreditNodeLock {
    private Long lockId;                   // 节点锁ID
    private Long quotaId;                  // 额度节点ID
    private String lockSource;             // 锁源（LockSource枚举名）
    private String lockScope;              // 锁定范围(NEW_OCCUPY/PRE_TO_CONFIRM/ALL_OUTFLOW/ALL)
    private String lockStatus;             // 状态(ACTIVE/RELEASED)
    private String sourceRefNo;            // 触发源业务/事件参考号
    private String lockReason;             // 锁定原因
    private LocalDate cureDeadline;        // 宽限期截止日（T+5 工作日等，V004）
    private String lockedBy;               // 加锁人/系统
    private LocalDateTime lockedTime;      // 加锁时间
    private String unlockedBy;             // 解锁人/系统
    private LocalDateTime unlockedTime;    // 解锁时间
    private String unlockReason;           // 解锁原因
    private LocalDateTime createdTime;     // 创建时间
    private LocalDateTime updatedTime;     // 更新时间
}
