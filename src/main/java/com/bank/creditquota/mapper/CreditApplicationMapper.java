package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.CreditApplication;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.List;

@Mapper
public interface CreditApplicationMapper {
    int insert(CreditApplication creditApplication);
    
    int updateById(CreditApplication creditApplication);
    
    int deleteById(String applicationId);
    
    CreditApplication selectById(String applicationId);
    
    List<CreditApplication> selectAll();
    
    List<CreditApplication> selectByCustomerId(@Param("customerId") String customerId);
    
    List<CreditApplication> selectByApplicationType(@Param("applicationType") String applicationType);
    
    List<CreditApplication> selectByStatus(@Param("status") String status);

    /** 删除演示用途的授信批复（申请ID带指定前缀） */
    int deleteByApplicationIdPrefix(@Param("prefix") String prefix);

    /** 删除演示用途的授信批复（创建人标记，兜底清理历史残留：前缀曾被旧代码覆盖为 APP<ts><uuid>） */
    int deleteByCreatedBy(@Param("createdBy") String createdBy);
}