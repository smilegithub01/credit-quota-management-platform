package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.CreditNodeLock;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDate;
import java.util.List;

/**
 * 额度节点锁桶 Mapper（t_credit_node_lock）。
 */
@Mapper
public interface CreditNodeLockMapper {
    int insert(CreditNodeLock nodeLock);

    CreditNodeLock selectById(Long lockId);

    List<CreditNodeLock> selectActiveByQuotaId(@Param("quotaId") Long quotaId);

    List<CreditNodeLock> selectActiveByQuotaIdSourceAndRef(@Param("quotaId") Long quotaId,
                                                           @Param("lockSource") String lockSource,
                                                           @Param("sourceRefNo") String sourceRefNo);

    int releaseLock(@Param("lockId") Long lockId,
                    @Param("unlockedBy") String unlockedBy,
                    @Param("unlockReason") String unlockReason);

    int countActiveByQuotaId(@Param("quotaId") Long quotaId);

    /** 查询已超过宽限期（cure_deadline < asOfDate）且仍处于 ACTIVE 状态的锁记录 */
    List<CreditNodeLock> selectExpiredActiveLocks(@Param("asOfDate") LocalDate asOfDate);

    /** 升级锁范围（如 NEW_OCCUPY -> ALL_OUTFLOW 硬锁阻断续作） */
    int escalateLockScope(@Param("lockId") Long lockId,
                          @Param("newScope") String newScope,
                          @Param("reason") String reason);
}
