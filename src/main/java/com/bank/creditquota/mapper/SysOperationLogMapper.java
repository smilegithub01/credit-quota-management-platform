package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.SysOperationLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.List;

@Mapper
public interface SysOperationLogMapper {
    int insert(SysOperationLog record);
    List<SysOperationLog> selectPage(@Param("offset") int offset, @Param("limit") int limit);
    long countAll();
    int deleteAll();
}
