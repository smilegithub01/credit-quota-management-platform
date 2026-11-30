package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.JwtUtil;
import com.bank.creditquota.common.PasswordUtil;
import com.bank.creditquota.entity.SysUser;
import com.bank.creditquota.mapper.SysRoleMapper;
import com.bank.creditquota.mapper.SysUserMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 认证服务：登录签发 JWT、修改密码、查询当前用户。
 */
@Service
public class AuthService {

    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;

    @Value("${app.auth.secret:cqmp-dev-secret-change-me-0123456789abcdef}")
    private String secret;

    @Value("${app.auth.ttl-seconds:28800}")
    private long ttlSeconds;

    public AuthService(SysUserMapper sysUserMapper, SysRoleMapper sysRoleMapper) {
        this.sysUserMapper = sysUserMapper;
        this.sysRoleMapper = sysRoleMapper;
    }

    public Map<String, Object> login(String username, String password) {
        if (username == null || password == null) {
            throw new BusinessException(401, "用户名或密码不能为空");
        }
        SysUser user = sysUserMapper.selectByUsername(username);
        if (user == null || !PasswordUtil.matches(password, user.getPasswordHash())) {
            throw new BusinessException(401, "用户名或密码错误");
        }
        if (!"ACTIVE".equals(user.getStatus())) {
            throw new BusinessException(403, "账号已停用");
        }
        List<String> roles = sysRoleMapper.selectRoleCodesByUserId(user.getUserId());
        String token = JwtUtil.generate(user.getUsername(), roles, secret, ttlSeconds);
        sysUserMapper.updateLastLogin(user.getUserId(), LocalDateTime.now());

        Map<String, Object> result = new HashMap<>();
        result.put("token", token);
        result.put("user", userInfo(user, roles));
        return result;
    }

    public Map<String, Object> currentUser(String username) {
        SysUser user = sysUserMapper.selectByUsername(username);
        if (user == null) {
            throw new BusinessException(401, "用户不存在");
        }
        return userInfo(user, sysRoleMapper.selectRoleCodesByUserId(user.getUserId()));
    }

    public void changePassword(String username, String oldPassword, String newPassword) {
        SysUser user = sysUserMapper.selectByUsername(username);
        if (user == null) {
            throw new BusinessException(401, "用户不存在");
        }
        if (!PasswordUtil.matches(oldPassword, user.getPasswordHash())) {
            throw new BusinessException("原密码错误");
        }
        if (newPassword == null || newPassword.length() < 6) {
            throw new BusinessException("新密码长度至少 6 位");
        }
        sysUserMapper.updatePassword(user.getUserId(), PasswordUtil.hash(newPassword));
    }

    public String getSecret() {
        return secret;
    }

    private Map<String, Object> userInfo(SysUser user, List<String> roles) {
        Map<String, Object> info = new HashMap<>();
        info.put("userId", user.getUserId());
        info.put("username", user.getUsername());
        info.put("realName", user.getRealName());
        info.put("roles", roles);
        return info;
    }
}
