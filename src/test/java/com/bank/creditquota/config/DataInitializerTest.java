package com.bank.creditquota.config;

import com.bank.creditquota.common.PasswordUtil;
import com.bank.creditquota.entity.SysRole;
import com.bank.creditquota.entity.SysUser;
import com.bank.creditquota.mapper.SysRoleMapper;
import com.bank.creditquota.mapper.SysUserMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.DefaultApplicationArguments;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class DataInitializerTest {

    @Test
    void dataInitializerSource_containsNoHardcodedAdmin123Literal() throws IOException {
        Path sourcePath = Path.of("src/main/java/com/bank/creditquota/config/DataInitializer.java");
        assertTrue(Files.exists(sourcePath), "DataInitializer.java must exist");
        String content = Files.readString(sourcePath, StandardCharsets.UTF_8);
        assertFalse(content.contains("admin123"), "DataInitializer.java must not contain hardcoded admin123 literal");
    }

    @Test
    void run_whenEnvPasswordMissingAndNoAdmin_skipsAutoCreation() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysRoleMapper roleMapper = mock(SysRoleMapper.class);
        when(roleMapper.selectByCode(any())).thenReturn(new SysRole());
        when(userMapper.selectByUsername("admin")).thenReturn(null);

        DataInitializer initializer = new DataInitializer(userMapper, roleMapper, "");
        initializer.run(new DefaultApplicationArguments());

        verify(userMapper, never()).insert(any(SysUser.class));
        verify(roleMapper, never()).insertUserRole(any(), any());
    }

    @Test
    void run_whenEnvPasswordProvidedAndNoAdmin_createsAdminWithHashedPassword() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysRoleMapper roleMapper = mock(SysRoleMapper.class);
        SysRole adminRole = new SysRole();
        adminRole.setRoleId(1L);
        adminRole.setRoleCode("ADMIN");
        when(roleMapper.selectByCode(any())).thenReturn(adminRole);
        when(userMapper.selectByUsername("admin")).thenReturn(null);
        doAnswer(inv -> {
            SysUser u = inv.getArgument(0);
            u.setUserId(100L);
            return 1;
        }).when(userMapper).insert(any(SysUser.class));

        String strongPassword = "S3cure!Init#Pass-2026";
        DataInitializer initializer = new DataInitializer(userMapper, roleMapper, strongPassword);
        initializer.run(new DefaultApplicationArguments());

        ArgumentCaptor<SysUser> captor = ArgumentCaptor.forClass(SysUser.class);
        verify(userMapper).insert(captor.capture());
        SysUser created = captor.getValue();
        assertEquals("admin", created.getUsername());
        assertNotEquals(strongPassword, created.getPasswordHash(), "password must be hashed");
        assertTrue(PasswordUtil.matches(strongPassword, created.getPasswordHash()));
        verify(roleMapper).insertUserRole(eq(100L), eq(1L));
    }

    @Test
    void run_whenAdminAlreadyExists_doesNotOverwrite() {
        SysUserMapper userMapper = mock(SysUserMapper.class);
        SysRoleMapper roleMapper = mock(SysRoleMapper.class);
        when(roleMapper.selectByCode(any())).thenReturn(new SysRole());
        SysUser existing = new SysUser();
        existing.setUserId(1L);
        existing.setUsername("admin");
        when(userMapper.selectByUsername("admin")).thenReturn(existing);

        DataInitializer initializer = new DataInitializer(userMapper, roleMapper, "AnotherStrongPass!99");
        initializer.run(new DefaultApplicationArguments());

        verify(userMapper, never()).insert(any(SysUser.class));
    }
}
