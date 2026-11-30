package com.bank.creditquota.entity;

import lombok.Data;
import java.time.LocalDateTime;
import java.util.List;

/** 系统用户 */
@Data
public class SysUser {
    private Long userId;
    private String username;
    private String passwordHash;
    private String realName;
    private String email;
    private String phone;
    private String status;
    private LocalDateTime lastLoginTime;
    private LocalDateTime createdTime;
    private LocalDateTime updatedTime;
    /** 非数据库字段：角色编码列表 */
    private List<String> roles;
}
