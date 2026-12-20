package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.CreditOccupancy;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 逐笔授信占用台账 Mapper（t_credit_occupancy）。
 */
@Mapper
public interface CreditOccupancyMapper {
    int insert(CreditOccupancy occupancy);

    int updateByIdWithVersion(CreditOccupancy occupancy);

    CreditOccupancy selectById(Long occupancyId);

    CreditOccupancy selectByOccupancyNo(@Param("occupancyNo") String occupancyNo);

    CreditOccupancy selectByBusinessSystemAndRefNo(@Param("businessSystem") String businessSystem,
                                                   @Param("businessRefNo") String businessRefNo);

    List<CreditOccupancy> selectByQuotaIdAndStatus(@Param("quotaId") Long quotaId,
                                                   @Param("occupancyStatus") String occupancyStatus);

    List<CreditOccupancy> selectExpiredPreOccupies(@Param("deadline") LocalDateTime deadline);
}
