package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.PasswordUtil;
import com.bank.creditquota.dto.PageResult;
import com.bank.creditquota.entity.SysOperationLog;
import com.bank.creditquota.entity.SysParamConfig;
import com.bank.creditquota.entity.SysRole;
import com.bank.creditquota.entity.SysUser;
import com.bank.creditquota.mapper.SysOperationLogMapper;
import com.bank.creditquota.mapper.SysParamConfigMapper;
import com.bank.creditquota.mapper.SysRoleMapper;
import com.bank.creditquota.mapper.SysUserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 系统管理：用户、角色、参数配置、操作日志。
 */
@Service
public class SystemManageService {

    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final SysParamConfigMapper sysParamConfigMapper;
    private final SysOperationLogMapper sysOperationLogMapper;

    public SystemManageService(SysUserMapper sysUserMapper, SysRoleMapper sysRoleMapper,
                               SysParamConfigMapper sysParamConfigMapper,
                               SysOperationLogMapper sysOperationLogMapper) {
        this.sysUserMapper = sysUserMapper;
        this.sysRoleMapper = sysRoleMapper;
        this.sysParamConfigMapper = sysParamConfigMapper;
        this.sysOperationLogMapper = sysOperationLogMapper;
    }

    // ---------- 用户 ----------

    public List<SysUser> listUsers() {
        List<SysUser> users = sysUserMapper.selectAll();
        users.forEach(u -> {
            u.setPasswordHash(null);
            u.setRoles(sysRoleMapper.selectRoleCodesByUserId(u.getUserId()));
        });
        return users;
    }

    public SysUser getUser(Long userId) {
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        user.setPasswordHash(null);
        user.setRoles(sysRoleMapper.selectRoleCodesByUserId(userId));
        return user;
    }

    @Transactional
    public SysUser createUser(SysUser user, List<String> roleCodes) {
        if (user.getUsername() == null || user.getUsername().isBlank()) {
            throw new BusinessException("用户名不能为空");
        }
        if (sysUserMapper.selectByUsername(user.getUsername()) != null) {
            throw new BusinessException("用户名已存在");
        }
        String rawPassword = user.getPasswordHash() != null ? user.getPasswordHash() : "123456";
        user.setPasswordHash(PasswordUtil.hash(rawPassword));
        user.setStatus(user.getStatus() != null ? user.getStatus() : "ACTIVE");
        user.setCreatedTime(LocalDateTime.now());
        sysUserMapper.insert(user);
        assignRoles(user.getUserId(), roleCodes);
        user.setPasswordHash(null);
        user.setRoles(sysRoleMapper.selectRoleCodesByUserId(user.getUserId()));
        return user;
    }

    @Transactional
    public SysUser updateUser(Long userId, SysUser input, List<String> roleCodes) {
        SysUser existing = sysUserMapper.selectById(userId);
        if (existing == null) {
            throw new BusinessException("用户不存在");
        }
        input.setUserId(userId);
        sysUserMapper.updateById(input);
        if (roleCodes != null) {
            assignRoles(userId, roleCodes);
        }
        return getUser(userId);
    }

    @Transactional
    public void deleteUser(Long userId) {
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        if ("admin".equals(user.getUsername())) {
            throw new BusinessException("内置管理员账号禁止删除");
        }
        sysRoleMapper.deleteUserRoles(userId);
        sysUserMapper.deleteById(userId);
    }

    public void resetPassword(Long userId, String newPassword) {
        if (sysUserMapper.selectById(userId) == null) {
            throw new BusinessException("用户不存在");
        }
        String pwd = newPassword != null && newPassword.length() >= 6 ? newPassword : "123456";
        sysUserMapper.updatePassword(userId, PasswordUtil.hash(pwd));
    }

    private void assignRoles(Long userId, List<String> roleCodes) {
        sysRoleMapper.deleteUserRoles(userId);
        if (roleCodes == null) {
            return;
        }
        for (String code : roleCodes) {
            SysRole role = sysRoleMapper.selectByCode(code);
            if (role == null) {
                throw new BusinessException("角色不存在：" + code);
            }
            sysRoleMapper.insertUserRole(userId, role.getRoleId());
        }
    }

    // ---------- 角色 ----------

    public List<SysRole> listRoles() {
        return sysRoleMapper.selectAll();
    }

    public SysRole createRole(SysRole role) {
        if (role.getRoleCode() == null || role.getRoleCode().isBlank()) {
            throw new BusinessException("角色编码不能为空");
        }
        if (sysRoleMapper.selectByCode(role.getRoleCode()) != null) {
            throw new BusinessException("角色编码已存在");
        }
        role.setStatus(role.getStatus() != null ? role.getStatus() : "ACTIVE");
        role.setCreatedTime(LocalDateTime.now());
        sysRoleMapper.insert(role);
        return role;
    }

    public SysRole updateRole(Long roleId, SysRole role) {
        if (sysRoleMapper.selectById(roleId) == null) {
            throw new BusinessException("角色不存在");
        }
        role.setRoleId(roleId);
        sysRoleMapper.updateById(role);
        return sysRoleMapper.selectById(roleId);
    }

    public void deleteRole(Long roleId) {
        SysRole role = sysRoleMapper.selectById(roleId);
        if (role == null) {
            throw new BusinessException("角色不存在");
        }
        if ("ADMIN".equals(role.getRoleCode())) {
            throw new BusinessException("内置管理员角色禁止删除");
        }
        sysRoleMapper.deleteById(roleId);
    }

    // ---------- 参数配置 ----------

    public List<SysParamConfig> listParams() {
        return sysParamConfigMapper.selectAll();
    }

    public SysParamConfig createParam(SysParamConfig param) {
        if (param.getParamCode() == null || param.getParamCode().isBlank()) {
            throw new BusinessException("参数代码不能为空");
        }
        if (sysParamConfigMapper.selectByCode(param.getParamCode()) != null) {
            throw new BusinessException("参数代码已存在");
        }
        if (param.getParamId() == null || param.getParamId().isBlank()) {
            param.setParamId("PARAM_" + UUID.randomUUID().toString().substring(0, 12).toUpperCase());
        }
        param.setStatus(param.getStatus() != null ? param.getStatus() : "ACTIVE");
        param.setCreatedTime(LocalDateTime.now());
        sysParamConfigMapper.insert(param);
        return param;
    }

    public SysParamConfig updateParam(String paramId, SysParamConfig param) {
        if (sysParamConfigMapper.selectById(paramId) == null) {
            throw new BusinessException("参数不存在");
        }
        param.setParamId(paramId);
        param.setUpdatedTime(LocalDateTime.now());
        sysParamConfigMapper.updateById(param);
        return sysParamConfigMapper.selectById(paramId);
    }

    public void deleteParam(String paramId) {
        if (sysParamConfigMapper.selectById(paramId) == null) {
            throw new BusinessException("参数不存在");
        }
        sysParamConfigMapper.deleteById(paramId);
    }

    // ---------- 操作日志 ----------

    public PageResult<SysOperationLog> pageLogs(int pageNum, int pageSize) {
        int page = Math.max(pageNum, 1);
        int size = Math.min(Math.max(pageSize, 1), 200);
        long total = sysOperationLogMapper.countAll();
        List<SysOperationLog> list = sysOperationLogMapper.selectPage((page - 1) * size, size);
        return new PageResult<>(list, total, page, size);
    }

    public void clearLogs() {
        sysOperationLogMapper.deleteAll();
    }
}
