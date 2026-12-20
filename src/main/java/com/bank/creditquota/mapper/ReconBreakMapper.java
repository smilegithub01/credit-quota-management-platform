package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.ReconBreak;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/**
 * 日终对账差异池 Mapper（t_recon_break）。
 */
@Mapper
public interface ReconBreakMapper {

    int insert(ReconBreak record);

    ReconBreak selectById(@Param("breakId") Long breakId);

    ReconBreak selectByFileDateBatchAndRef(@Param("fileDate") LocalDate fileDate,
                                           @Param("batchNo") String batchNo,
                                           @Param("businessRefNo") String businessRefNo);

    List<ReconBreak> selectByFileDateAndBatch(@Param("fileDate") LocalDate fileDate,
                                              @Param("batchNo") String batchNo);

    List<ReconBreak> selectList(@Param("breakStatus") String breakStatus,
                                @Param("quotaId") Long quotaId);

    int resolveBreak(@Param("breakId") Long breakId,
                     @Param("approvalActionId") Long approvalActionId,
                     @Param("resolvedBy") String resolvedBy,
                     @Param("remark") String remark);
}
