package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.PostLoanInspection;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface PostLoanInspectionMapper {
    int insert(PostLoanInspection record);

    int updateById(PostLoanInspection record);

    int deleteById(Long inspectionId);

    PostLoanInspection selectById(Long inspectionId);

    List<PostLoanInspection> selectAll();

    List<PostLoanInspection> selectByCustomerId(@Param("customerId") String customerId);

    List<PostLoanInspection> selectPage(@Param("offset") int offset,
                                        @Param("limit") int limit,
                                        @Param("customerId") String customerId,
                                        @Param("status") String status,
                                        @Param("inspectionType") String inspectionType,
                                        @Param("keyword") String keyword);

    long countPage(@Param("customerId") String customerId,
                   @Param("status") String status,
                   @Param("inspectionType") String inspectionType,
                   @Param("keyword") String keyword);
}
