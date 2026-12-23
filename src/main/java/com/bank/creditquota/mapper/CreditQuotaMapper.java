package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.CreditQuota;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Mapper
public interface CreditQuotaMapper {
    int insert(CreditQuota creditQuota);
    
    int updateById(CreditQuota creditQuota);

    /**
     * 附带乐观锁 version 条件更新（防分布式锁极端失效时的并发覆盖）。
     * 更新成功时 SQL 层将 version 自增 1；返回 0 表示版本冲突。
     * 注意：available_quota 为 MySQL 生成列，禁止直接 SET。
     */
    int updateByIdWithVersion(CreditQuota creditQuota);
    
    int deleteById(Long quotaId);
    
    CreditQuota selectById(Long quotaId);

    /**
     * 按升序加行级悲观锁（ORDER BY quota_id ASC FOR UPDATE），用于分布式锁超时/异常时的 DB 兜底。
     */
    List<CreditQuota> selectByIdsForUpdate(@Param("quotaIds") List<Long> quotaIds);
    
    List<CreditQuota> selectAll();
    
    List<CreditQuota> selectByCustomerId(@Param("customerId") String customerId);
    
    List<CreditQuota> selectByQuotaType(@Param("quotaType") String quotaType);
    
    List<CreditQuota> selectByStatus(@Param("status") String status);
    
    List<CreditQuota> selectByParentQuotaId(@Param("parentQuotaId") Long parentQuotaId);
    
    CreditQuota selectByCustomerIdAndQuotaType(@Param("customerId") String customerId, 
                                              @Param("quotaType") String quotaType);
    
    int updateAvailableQuota(@Param("quotaId") Long quotaId, 
                            @Param("amount") BigDecimal amount);
    
    int updateUsedQuota(@Param("quotaId") Long quotaId, 
                       @Param("amount") BigDecimal amount);

    /**
     * 只增量调整 used_quota（available_quota 是生成列，由 total - used 自动维护）。
     * 供演示数据重置时回滚使用，delta 可为负数。
     */
    int adjustUsedQuota(@Param("quotaId") Long quotaId,
                        @Param("delta") BigDecimal delta);

    /** 删除演示用途的额度（额度类型带指定前缀） */
    int deleteByQuotaTypePrefix(@Param("prefix") String prefix);

    /** 演示数据重置：回滚冻结额度净变化（delta 可为负） */
    int adjustFrozenQuota(@Param("quotaId") Long quotaId, @Param("delta") BigDecimal delta);

    /** 演示数据重置：回滚总额度净变化（delta 可为负） */
    int adjustTotalQuota(@Param("quotaId") Long quotaId, @Param("delta") BigDecimal delta);
    
    int updateQuotaStatus(@Param("quotaId") Long quotaId, 
                         @Param("status") String status);

    /**
     * V007 临时额度持久化更新（仅更新 temp_limit_amt / temp_expire_date / temp_status）。
     */
    int updateTempLimit(@Param("quotaId") Long quotaId,
                        @Param("tempLimitAmt") BigDecimal tempLimitAmt,
                        @Param("tempExpireDate") LocalDate tempExpireDate,
                        @Param("tempStatus") String tempStatus,
                        @Param("updatedBy") String updatedBy);

    /**
     * 查询已到期但仍处于指定临时额度状态的记录（命中 idx_quota_temp_expire）。
     */
    List<CreditQuota> selectByTempStatusAndExpireBefore(@Param("tempStatus") String tempStatus,
                                                        @Param("beforeDate") LocalDate beforeDate);

    List<CreditQuota> selectPage(@Param("offset") int offset, @Param("limit") int limit,
                                 @Param("customerId") String customerId,
                                 @Param("quotaType") String quotaType,
                                 @Param("quotaStatus") String quotaStatus);

    long countPage(@Param("customerId") String customerId,
                   @Param("quotaType") String quotaType,
                   @Param("quotaStatus") String quotaStatus);
}
