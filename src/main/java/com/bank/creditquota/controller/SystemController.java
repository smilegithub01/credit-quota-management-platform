package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.PageResult;
import com.bank.creditquota.entity.SysOperationLog;
import com.bank.creditquota.entity.SysParamConfig;
import com.bank.creditquota.entity.SysRole;
import com.bank.creditquota.entity.SysUser;
import com.bank.creditquota.service.SystemManageService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 系统管理接口：/api/v1/system/*（仅 ADMIN，由 AuthFilter 控制）
 */
@RestController
@RequestMapping("/api/v1/system")
public class SystemController {

    private final SystemManageService systemManageService;

    public SystemController(SystemManageService systemManageService) {
        this.systemManageService = systemManageService;
    }

    // ---------- 用户 ----------

    @GetMapping("/users")
    public ApiResponse<List<SysUser>> listUsers() {
        return ApiResponse.ok(systemManageService.listUsers());
    }

    @GetMapping("/users/{userId}")
    public ApiResponse<SysUser> getUser(@PathVariable Long userId) {
        return ApiResponse.ok(systemManageService.getUser(userId));
    }

    @PostMapping("/users")
    public ApiResponse<SysUser> createUser(@RequestBody Map<String, Object> body) {
        SysUser user = new SysUser();
        user.setUsername((String) body.get("username"));
        user.setPasswordHash((String) body.get("password"));
        user.setRealName((String) body.get("realName"));
        user.setEmail((String) body.get("email"));
        user.setPhone((String) body.get("phone"));
        user.setStatus((String) body.get("status"));
        @SuppressWarnings("unchecked")
        List<String> roles = (List<String>) body.get("roles");
        return ApiResponse.ok(systemManageService.createUser(user, roles));
    }

    @PutMapping("/users/{userId}")
    public ApiResponse<SysUser> updateUser(@PathVariable Long userId, @RequestBody Map<String, Object> body) {
        SysUser user = new SysUser();
        user.setRealName((String) body.get("realName"));
        user.setEmail((String) body.get("email"));
        user.setPhone((String) body.get("phone"));
        user.setStatus((String) body.get("status"));
        @SuppressWarnings("unchecked")
        List<String> roles = (List<String>) body.get("roles");
        return ApiResponse.ok(systemManageService.updateUser(userId, user, roles));
    }

    @DeleteMapping("/users/{userId}")
    public ApiResponse<Void> deleteUser(@PathVariable Long userId) {
        systemManageService.deleteUser(userId);
        return ApiResponse.ok(null);
    }

    @PutMapping("/users/{userId}/password")
    public ApiResponse<Void> resetPassword(@PathVariable Long userId, @RequestBody Map<String, String> body) {
        systemManageService.resetPassword(userId, body.get("newPassword"));
        return ApiResponse.ok(null);
    }

    // ---------- 角色 ----------

    @GetMapping("/roles")
    public ApiResponse<List<SysRole>> listRoles() {
        return ApiResponse.ok(systemManageService.listRoles());
    }

    @PostMapping("/roles")
    public ApiResponse<SysRole> createRole(@RequestBody SysRole role) {
        return ApiResponse.ok(systemManageService.createRole(role));
    }

    @PutMapping("/roles/{roleId}")
    public ApiResponse<SysRole> updateRole(@PathVariable Long roleId, @RequestBody SysRole role) {
        return ApiResponse.ok(systemManageService.updateRole(roleId, role));
    }

    @DeleteMapping("/roles/{roleId}")
    public ApiResponse<Void> deleteRole(@PathVariable Long roleId) {
        systemManageService.deleteRole(roleId);
        return ApiResponse.ok(null);
    }

    // ---------- 参数配置 ----------

    @GetMapping("/config")
    public ApiResponse<List<SysParamConfig>> listParams() {
        return ApiResponse.ok(systemManageService.listParams());
    }

    @PostMapping("/config")
    public ApiResponse<SysParamConfig> createParam(@RequestBody SysParamConfig param) {
        return ApiResponse.ok(systemManageService.createParam(param));
    }

    @PutMapping("/config/{paramId}")
    public ApiResponse<SysParamConfig> updateParam(@PathVariable String paramId, @RequestBody SysParamConfig param) {
        return ApiResponse.ok(systemManageService.updateParam(paramId, param));
    }

    @DeleteMapping("/config/{paramId}")
    public ApiResponse<Void> deleteParam(@PathVariable String paramId) {
        systemManageService.deleteParam(paramId);
        return ApiResponse.ok(null);
    }

    // ---------- 操作日志 ----------

    @GetMapping("/logs")
    public ApiResponse<PageResult<SysOperationLog>> pageLogs(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(systemManageService.pageLogs(page, size));
    }

    @DeleteMapping("/logs/clear")
    public ApiResponse<Void> clearLogs() {
        systemManageService.clearLogs();
        return ApiResponse.ok(null);
    }
}
