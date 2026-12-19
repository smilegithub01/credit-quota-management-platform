package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.FxRate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/**
 * 当日固定外汇牌价 Mapper（操作 t_fx_rate）。
 */
@Mapper
public interface FxRateMapper {

    int insert(FxRate record);

    int upsertByCurrencyAndDate(FxRate record);

    FxRate selectByCurrencyAndDate(@Param("currency") String currency,
                                   @Param("rateDate") LocalDate rateDate);

    FxRate selectLatestByCurrency(@Param("currency") String currency);

    List<FxRate> selectByDate(@Param("rateDate") LocalDate rateDate);
}
