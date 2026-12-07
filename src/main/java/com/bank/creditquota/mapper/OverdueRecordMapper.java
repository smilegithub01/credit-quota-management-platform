package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.OverdueRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface OverdueRecordMapper {
    int insert(OverdueRecord record);

    int updateById(OverdueRecord record);

    int deleteById(Long overdueId);

    OverdueRecord selectById(Long overdueId);

    List<OverdueRecord> selectAll();

    List<OverdueRecord> selectByCustomerId(@Param("customerId") String customerId);

    List<OverdueRecord> selectPage(@Param("offset") int offset,
                                   @Param("limit") int limit,
                                   @Param("customerId") String customerId,
                                   @Param("collectionStatus") String collectionStatus,
                                   @Param("status") String status,
                                   @Param("keyword") String keyword);

    long countPage(@Param("customerId") String customerId,
                   @Param("collectionStatus") String collectionStatus,
                   @Param("status") String status,
                   @Param("keyword") String keyword);
}
