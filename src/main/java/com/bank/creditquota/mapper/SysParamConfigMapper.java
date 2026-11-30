package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.SysParamConfig;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.List;

@Mapper
public interface SysParamConfigMapper {
    int insert(SysParamConfig record);
    int updateById(SysParamConfig record);
    int deleteById(@Param("paramId") String paramId);
    SysParamConfig selectById(@Param("paramId") String paramId);
    SysParamConfig selectByCode(@Param("paramCode") String paramCode);
    List<SysParamConfig> selectAll();
}
