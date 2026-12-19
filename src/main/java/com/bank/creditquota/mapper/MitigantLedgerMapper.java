package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.MitigantLedger;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.util.List;

/**
 * 低风险缓释品台账 Mapper（严格操作 t_mitigant_ledger，与 t_guarantee_collateral 物理隔离）。
 */
@Mapper
public interface MitigantLedgerMapper {

    int insert(MitigantLedger record);

    int updateById(MitigantLedger record);

    MitigantLedger selectById(@Param("mitigantId") Long mitigantId);

    MitigantLedger selectByMitigantNo(@Param("mitigantNo") String mitigantNo);

    MitigantLedger selectByExternalRefNo(@Param("externalRefNo") String externalRefNo);

    List<MitigantLedger> selectByQuotaId(@Param("quotaId") Long quotaId);

    List<MitigantLedger> selectByCustomerId(@Param("customerId") String customerId);

    List<MitigantLedger> selectByStatus(@Param("mitigantStatus") String mitigantStatus);

    int updateNetAndStatus(@Param("mitigantId") Long mitigantId,
                           @Param("netCnyAmt") BigDecimal netCnyAmt,
                           @Param("availableCnyAmt") BigDecimal availableCnyAmt,
                           @Param("mitigantStatus") String mitigantStatus,
                           @Param("updatedBy") String updatedBy);
}
