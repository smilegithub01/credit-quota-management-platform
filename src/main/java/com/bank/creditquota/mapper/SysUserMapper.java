package com.bank.creditquota.mapper;

import com.bank.creditquota.entity.SysUser;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface SysUserMapper {
    int insert(SysUser record);
    int updateById(SysUser record);
    int deleteById(@Param("userId") Long userId);
    SysUser selectById(@Param("userId") Long userId);
    SysUser selectByUsername(@Param("username") String username);
    List<SysUser> selectAll();
    int updateLastLogin(@Param("userId") Long userId, @Param("lastLoginTime") LocalDateTime lastLoginTime);
    int updatePassword(@Param("userId") Long userId, @Param("passwordHash") String passwordHash);
}
