package com.bank.creditquota.entity;

import lombok.Data;
import java.time.LocalDateTime;

/** 系统参数配置（对应 t_sys_param_config） */
@Data
public class SysParamConfig {
    private String paramId;
    private String paramGroup;
    private String paramCode;
    private String paramName;
    private String paramValue;
    private String paramDesc;
    private String dataType;
    private String status;
    private Integer sortOrder;
    private String createdBy;
    private LocalDateTime createdTime;
    private String updatedBy;
    private LocalDateTime updatedTime;
}
