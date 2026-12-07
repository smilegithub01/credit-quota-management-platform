package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.LoanClassification;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface LoanClassificationMapper {
    int insert(LoanClassification record);

    int updateById(LoanClassification record);

    int deleteById(Long classificationId);

    LoanClassification selectById(Long classificationId);

    List<LoanClassification> selectAll();

    List<LoanClassification> selectByCustomerId(@Param("customerId") String customerId);

    List<LoanClassification> selectPage(@Param("offset") int offset,
                                        @Param("limit") int limit,
                                        @Param("customerId") String customerId,
                                        @Param("fiveLevel") String fiveLevel,
                                        @Param("status") String status,
                                        @Param("keyword") String keyword);

    long countPage(@Param("customerId") String customerId,
                   @Param("fiveLevel") String fiveLevel,
                   @Param("status") String status,
                   @Param("keyword") String keyword);
}
