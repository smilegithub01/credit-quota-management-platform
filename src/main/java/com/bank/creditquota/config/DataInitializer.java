package com.bank.creditquota.config;

import com.bank.creditquota.common.PasswordUtil;
import com.bank.creditquota.entity.SysRole;
import com.bank.creditquota.entity.SysUser;
import com.bank.creditquota.mapper.SysRoleMapper;
import com.bank.creditquota.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 启动初始化：确保基础角色存在，并仅在显式配置强口令环境变量时初始化管理员账号。
 * 通过环境变量 {@code UQMS_ADMIN_INIT_PASSWORD} 注入初始密码，严禁在代码中硬编码默认口令或明文打印密码。
 */
@Component
public class DataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    static final String ENV_ADMIN_INIT_PASSWORD = "UQMS_ADMIN_INIT_PASSWORD";

    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final String adminInitPassword;

    @Autowired
    public DataInitializer(
            SysUserMapper sysUserMapper,
            SysRoleMapper sysRoleMapper,
            @Value("${uqms.admin.init-password:${UQMS_ADMIN_INIT_PASSWORD:}}") String adminInitPassword) {
        this.sysUserMapper = sysUserMapper;
        this.sysRoleMapper = sysRoleMapper;
        this.adminInitPassword = adminInitPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            String[][] roles = {
                {"ADMIN", "系统管理员"},
                {"OPERATOR", "经办员"},
                {"APPROVER", "审批员"},
                {"RISK", "风控员"},
                {"VIEWER", "只读用户"}
            };
            for (String[] def : roles) {
                if (sysRoleMapper.selectByCode(def[0]) == null) {
                    SysRole role = new SysRole();
                    role.setRoleCode(def[0]);
                    role.setRoleName(def[1]);
                    role.setStatus("ACTIVE");
                    role.setCreatedTime(LocalDateTime.now());
                    sysRoleMapper.insert(role);
                }
            }
            if (sysUserMapper.selectByUsername("admin") == null) {
                String password = adminInitPassword == null ? "" : adminInitPassword.trim();
                if (password.isEmpty()) {
                    log.warn("未配置环境变量 {} 且库内不存在 admin 管理员账号，已跳过自动创建；请配置强口令环境变量或在数据库中手工初始化管理员账号",
                            ENV_ADMIN_INIT_PASSWORD);
                    return;
                }
                SysUser admin = new SysUser();
                admin.setUsername("admin");
                admin.setPasswordHash(PasswordUtil.hash(password));
                admin.setRealName("系统管理员");
                admin.setStatus("ACTIVE");
                admin.setCreatedTime(LocalDateTime.now());
                sysUserMapper.insert(admin);
                SysRole adminRole = sysRoleMapper.selectByCode("ADMIN");
                sysRoleMapper.insertUserRole(admin.getUserId(), adminRole.getRoleId());
                log.info("已通过环境变量 {} 初始化管理员账号 admin（出于安全要求，口令不予打印）",
                        ENV_ADMIN_INIT_PASSWORD);
            }
        } catch (Exception e) {
            log.warn("系统用户/角色初始化跳过（表可能尚未创建）: {}", e.getMessage());
        }
    }
}
