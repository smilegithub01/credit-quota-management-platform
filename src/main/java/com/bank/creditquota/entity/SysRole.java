package com.bank.creditquota.entity;

import lombok.Data;
import java.time.LocalDateTime;

/** 系统角色 */
@Data
public class SysRole {
    private Long roleId;
    private String roleCode;
    private String roleName;
    private String description;
    private String permissions;
    private String status;
    private LocalDateTime createdTime;
}
