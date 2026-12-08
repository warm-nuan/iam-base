package com.iambase.security;

import com.iambase.modules.system.mapper.SysMenuMapper;
import com.iambase.modules.system.mapper.SysRoleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 管理员域权限计算：super_admin 拥有全部权限点，其余角色按菜单绑定求并集 */
@ExtendWith(MockitoExtension.class)
class PermissionServiceTest {

    @Mock
    private SysRoleMapper roleMapper;
    @Mock
    private SysMenuMapper menuMapper;

    private PermissionService service;

    @BeforeEach
    void setUp() {
        service = new PermissionService(roleMapper, menuMapper);
    }

    @Test
    void superAdminGetsWildcardWithoutQueryingMenuBindings() {
        when(roleMapper.selectRoleCodesByUserId(1L)).thenReturn(List.of("super_admin", "ops"));

        assertEquals(Set.of("*"), service.permsOf(1L));
        assertTrue(service.has(1L, "user:delete"));
        assertTrue(service.has(1L, "anything:atAll"));
        verifyNoInteractions(menuMapper);
    }

    @Test
    void regularUserGetsUnionOfGrantedPermissions() {
        when(roleMapper.selectRoleCodesByUserId(2L)).thenReturn(List.of("ops", "auditor"));
        when(menuMapper.selectPermsByUserId(2L)).thenReturn(List.of("user:list", "user:create", "audit:list"));

        assertEquals(Set.of("user:list", "user:create", "audit:list"), service.permsOf(2L));
        assertTrue(service.has(2L, "user:create"));
        assertFalse(service.has(2L, "user:delete"));
    }

    @Test
    void userWithoutRolesHasNoPermissions() {
        when(roleMapper.selectRoleCodesByUserId(3L)).thenReturn(List.of());

        assertEquals(Set.of(), service.permsOf(3L));
        assertFalse(service.has(3L, "user:list"));
    }

    @Test
    void wildcardIsNotImpliedByItsLiteralGrant() {
        // 角色名不是 super_admin 时，即使菜单里配了 "*" 也只是普通权限点，不产生越权语义
        when(roleMapper.selectRoleCodesByUserId(4L)).thenReturn(List.of("ops"));

        assertFalse(service.has(4L, "user:list"));
    }
}
