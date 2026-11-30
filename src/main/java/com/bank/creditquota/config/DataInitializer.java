package com.bank.creditquota.config;

import com.bank.creditquota.common.PasswordUtil;
import com.bank.creditquota.entity.SysRole;
import com.bank.creditquota.entity.SysUser;
import com.bank.creditquota.mapper.SysRoleMapper;
import com.bank.creditquota.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 启动初始化：确保基础角色与管理员账号存在。
 * 默认管理员 admin / admin123，首次登录后请立即修改密码。
 */
@Component
public class DataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;

    public DataInitializer(SysUserMapper sysUserMapper, SysRoleMapper sysRoleMapper) {
        this.sysUserMapper = sysUserMapper;
        this.sysRoleMapper = sysRoleMapper;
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
                SysUser admin = new SysUser();
                admin.setUsername("admin");
                admin.setPasswordHash(PasswordUtil.hash("admin123"));
                admin.setRealName("系统管理员");
                admin.setStatus("ACTIVE");
                admin.setCreatedTime(LocalDateTime.now());
                sysUserMapper.insert(admin);
                SysRole adminRole = sysRoleMapper.selectByCode("ADMIN");
                sysRoleMapper.insertUserRole(admin.getUserId(), adminRole.getRoleId());
                log.warn("已初始化管理员账号 admin/admin123，请尽快修改密码");
            }
        } catch (Exception e) {
            log.warn("系统用户/角色初始化跳过（表可能尚未创建）: {}", e.getMessage());
        }
    }
}
