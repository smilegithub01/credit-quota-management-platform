package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.GuaranteeCollateral;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface GuaranteeCollateralMapper {
    int insert(GuaranteeCollateral record);

    int updateById(GuaranteeCollateral record);

    int deleteById(Long collateralId);

    GuaranteeCollateral selectById(Long collateralId);

    List<GuaranteeCollateral> selectAll();

    List<GuaranteeCollateral> selectByCustomerId(@Param("customerId") String customerId);

    List<GuaranteeCollateral> selectPage(@Param("offset") int offset,
                                         @Param("limit") int limit,
                                         @Param("customerId") String customerId,
                                         @Param("collateralType") String collateralType,
                                         @Param("status") String status,
                                         @Param("keyword") String keyword);

    long countPage(@Param("customerId") String customerId,
                   @Param("collateralType") String collateralType,
                   @Param("status") String status,
                   @Param("keyword") String keyword);
}
