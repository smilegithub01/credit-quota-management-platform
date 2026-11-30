package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.SysRole;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.util.List;

@Mapper
public interface SysRoleMapper {
    int insert(SysRole record);
    int updateById(SysRole record);
    int deleteById(@Param("roleId") Long roleId);
    SysRole selectById(@Param("roleId") Long roleId);
    SysRole selectByCode(@Param("roleCode") String roleCode);
    List<SysRole> selectAll();
    List<String> selectRoleCodesByUserId(@Param("userId") Long userId);
    int insertUserRole(@Param("userId") Long userId, @Param("roleId") Long roleId);
    int deleteUserRoles(@Param("userId") Long userId);
}
