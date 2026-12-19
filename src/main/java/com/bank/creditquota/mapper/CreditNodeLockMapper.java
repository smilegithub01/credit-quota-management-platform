package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.CreditNodeLock;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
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
}
