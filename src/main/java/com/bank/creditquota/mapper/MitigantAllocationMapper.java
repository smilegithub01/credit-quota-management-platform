package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.MitigantAllocation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.util.List;

/**
 * 缓释品分配明细 Mapper（操作 t_mitigant_allocation）。
 */
@Mapper
public interface MitigantAllocationMapper {

    int insert(MitigantAllocation record);

    int updateById(MitigantAllocation record);

    MitigantAllocation selectById(@Param("allocationId") Long allocationId);

    List<MitigantAllocation> selectActiveByMitigantId(@Param("mitigantId") Long mitigantId);

    List<MitigantAllocation> selectActiveByQuotaId(@Param("quotaId") Long quotaId);

    List<MitigantAllocation> selectActiveByOccupancyId(@Param("occupancyId") Long occupancyId);

    BigDecimal sumActiveAllocatedByMitigantId(@Param("mitigantId") Long mitigantId);

    int releaseById(@Param("allocationId") Long allocationId,
                    @Param("releasedCnyAmt") BigDecimal releasedCnyAmt,
                    @Param("updatedBy") String updatedBy);
}
