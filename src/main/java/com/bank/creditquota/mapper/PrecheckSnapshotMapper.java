package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.PrecheckSnapshot;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 预检试算快照 Mapper（t_precheck_snapshot）。
 */
@Mapper
public interface PrecheckSnapshotMapper {

    int insert(PrecheckSnapshot snapshot);

    PrecheckSnapshot selectBySnapshotNo(@Param("snapshotNo") String snapshotNo);

    PrecheckSnapshot selectLatestByCustomerId(@Param("customerId") String customerId);

    PrecheckSnapshot selectLatestByQuotaId(@Param("quotaId") Long quotaId);
}
