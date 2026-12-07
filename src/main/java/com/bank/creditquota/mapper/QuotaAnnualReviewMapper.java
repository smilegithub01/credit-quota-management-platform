package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.QuotaAnnualReview;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface QuotaAnnualReviewMapper {
    int insert(QuotaAnnualReview record);

    int updateById(QuotaAnnualReview record);

    int deleteById(Long reviewId);

    QuotaAnnualReview selectById(Long reviewId);

    List<QuotaAnnualReview> selectAll();

    List<QuotaAnnualReview> selectByCustomerId(@Param("customerId") String customerId);

    List<QuotaAnnualReview> selectPage(@Param("offset") int offset,
                                       @Param("limit") int limit,
                                       @Param("customerId") String customerId,
                                       @Param("status") String status,
                                       @Param("reviewYear") Integer reviewYear,
                                       @Param("keyword") String keyword);

    long countPage(@Param("customerId") String customerId,
                   @Param("status") String status,
                   @Param("reviewYear") Integer reviewYear,
                   @Param("keyword") String keyword);

    int countByQuotaAndYear(@Param("quotaId") Long quotaId,
                            @Param("reviewYear") Integer reviewYear);
}
