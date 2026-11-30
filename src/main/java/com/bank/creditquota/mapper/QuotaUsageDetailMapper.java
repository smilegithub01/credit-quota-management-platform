package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.QuotaUsageDetail;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public interface QuotaUsageDetailMapper {
    int insert(QuotaUsageDetail record);
    int updateById(QuotaUsageDetail record);
    int deleteById(Long detailId);
    QuotaUsageDetail selectById(Long detailId);
    List<QuotaUsageDetail> selectAll();
    List<QuotaUsageDetail> selectByQuotaId(@Param("quotaId") Long quotaId);
    List<QuotaUsageDetail> selectByCustomerId(@Param("customerId") String customerId);
    List<QuotaUsageDetail> selectByUsageId(@Param("usageId") String usageId);
    List<QuotaUsageDetail> selectByTransactionType(@Param("transactionType") String transactionType);

    QuotaUsageDetail selectByBusinessRefNoAndType(@Param("businessRefNo") String businessRefNo,
                                                  @Param("transactionType") String transactionType);

    /** 演示数据：回填交易时间，让流水落在历史时间线上（供趋势类报表演示） */
    int updateTransactionTime(@Param("detailId") Long detailId,
                              @Param("transactionTime") LocalDateTime transactionTime);

    long countByCreatedBy(@Param("createdBy") String createdBy);

    /** 演示数据净占用（占用 - 释放），按额度分组 */
    List<Map<String, Object>> selectNetOccupiedByQuota(@Param("createdBy") String createdBy);

    /** 按来源业务系统汇总流水笔数与占用金额 */
    List<Map<String, Object>> selectSummaryByBusinessSystem();

    int deleteByCreatedBy(@Param("createdBy") String createdBy);
}