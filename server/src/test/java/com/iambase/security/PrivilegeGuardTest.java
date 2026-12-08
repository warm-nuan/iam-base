package com.iambase.security;

import com.iambase.common.BizException;
import com.iambase.modules.system.entity.SysRole;
import com.iambase.modules.system.entity.SysRoleMenu;
import com.iambase.modules.system.entity.SysUserRole;
import com.iambase.modules.system.mapper.SysMenuMapper;
import com.iambase.modules.system.mapper.SysRoleMapper;
import com.iambase.modules.system.mapper.SysRoleMenuMapper;
import com.iambase.modules.system.mapper.SysUserRoleMapper;
import com.iambase.testutil.TestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 授权守卫：super_admin 不可外派 / 不可摘除；非超管只能授出、也只能操作
 * 「不超过自己授权范围」的角色 / 菜单 / 权限标识 / 账号。
 * Mapper 用两张内存表（用户→角色、角色→菜单）模拟。
 */
@ExtendWith(MockitoExtension.class)
class PrivilegeGuardTest {

    private static final long SUPER_ROLE_ID = 1L;
    private static final long BUILTIN_ADMIN = 1L;

    @Mock
    private SysRoleMapper roleMapper;
    @Mock
    private SysRoleMenuMapper roleMenuMapper;
    @Mock
    private SysUserRoleMapper userRoleMapper;
    @Mock
    private SysMenuMapper menuMapper;

    private final Map<Long, Set<Long>> userRoles = new HashMap<>();
    private final Map<Long, Set<Long>> roleMenus = new HashMap<>();

    private PrivilegeGuard guard;

    @BeforeEach
    void setUp() {
        guard = new PrivilegeGuard(roleMapper, roleMenuMapper, userRoleMapper, menuMapper);

        SysRole superRole = new SysRole();
        superRole.setId(SUPER_ROLE_ID);
        superRole.setCode(Builtin.SUPER_ROLE);
        lenient().when(roleMapper.selectOne(any())).thenReturn(superRole);
        lenient().when(roleMapper.selectRoleCodesByUserId(anyLong())).thenAnswer(invocation ->
                userRoles.getOrDefault(invocation.getArgument(0), Set.of()).stream()
                        .map(roleId -> roleId == SUPER_ROLE_ID ? Builtin.SUPER_ROLE : "role_" + roleId).toList());
        lenient().when(userRoleMapper.selectList(any())).thenAnswer(invocation -> {
            Long userId = (Long) TestSupport.params(invocation.getArgument(0)).iterator().next();
            return userRoles.getOrDefault(userId, Set.of()).stream().map(roleId -> new SysUserRole(userId, roleId)).toList();
        });
        lenient().when(roleMenuMapper.selectList(any())).thenAnswer(invocation ->
                TestSupport.params(invocation.getArgument(0)).stream()
                        .flatMap(roleId -> roleMenus.getOrDefault(roleId, Set.of()).stream())
                        .map(menuId -> new SysRoleMenu(0L, menuId)).toList());
    }

    private static String keyOf(org.junit.jupiter.api.function.Executable call) {
        return assertThrows(BizException.class, call).getMsgKey();
    }

    // ────────────────────────── super_admin 角色 ──────────────────────────

    @Test
    void superAdminRoleCannotBeGivenToAnyOtherAccountEvenByASuperAdmin() {
        userRoles.put(9L, Set.of(SUPER_ROLE_ID)); // 操作者是超管也不行

        assertEquals("role.superNotAssignable",
                keyOf(() -> guard.checkUserRoles(5L, List.of(SUPER_ROLE_ID), 9L)));
    }

    @Test
    void superAdminRoleCannotBeRemovedFromTheBuiltinAdmin() {
        userRoles.put(BUILTIN_ADMIN, Set.of(SUPER_ROLE_ID));

        assertEquals("role.superNotRemovable",
                keyOf(() -> guard.checkUserRoles(BUILTIN_ADMIN, List.of(5L), BUILTIN_ADMIN)));
        assertEquals("role.superNotRemovable",
                keyOf(() -> guard.checkUserRoles(BUILTIN_ADMIN, null, BUILTIN_ADMIN)));

        assertDoesNotThrow(() -> guard.checkUserRoles(BUILTIN_ADMIN, List.of(SUPER_ROLE_ID, 5L), BUILTIN_ADMIN));
    }

    @Test
    void missingBuiltinRoleRowDoesNotBlockOrdinaryAssignment() {
        when(roleMapper.selectOne(any())).thenReturn(null); // 角色行不存在：没有可外派的 super_admin

        assertDoesNotThrow(() -> guard.checkUserRoles(5L, List.of(5L), 9L));
    }

    @Test
    void builtinConstantsMatchTheSeedData() {
        assertEquals(1L, Builtin.ADMIN_ID);
        assertEquals("super_admin", Builtin.SUPER_ROLE);
        assertEquals(Builtin.ADMIN_ID, com.iambase.modules.system.service.SysUserService.BUILTIN_ADMIN_ID);
        assertTrue(PrivilegeGuard.isBuiltinAdmin(1L));
        assertFalse(PrivilegeGuard.isBuiltinAdmin(2L));
        assertFalse(PrivilegeGuard.isBuiltinAdmin(null));
    }

    // ────────────────────────── 超管操作者 ──────────────────────────

    @Test
    void superAdminOperatorIsNotBoundByTheirOwnScope() {
        userRoles.put(9L, Set.of(SUPER_ROLE_ID));
        userRoles.put(3L, Set.of(7L)); // 目标账号的权限比操作者「多」

        assertDoesNotThrow(() -> guard.checkUserRoles(3L, List.of(5L, 6L), 9L));
        assertDoesNotThrow(() -> guard.checkRoleMenus(List.of(100L, 200L), 9L));
        assertDoesNotThrow(() -> guard.checkMenuPerms("anything:atAll", 9L));
        assertDoesNotThrow(() -> guard.checkTargetUser(3L, 9L));
        assertTrue(guard.isSuper(9L));
        // 超管不做范围比对：不查自己的角色 / 菜单绑定
        verify(userRoleMapper, never()).selectList(any());
    }

    @Test
    void isSuperIsDecidedByTheRoleCode() {
        userRoles.put(9L, Set.of(SUPER_ROLE_ID));
        userRoles.put(8L, Set.of(5L));

        assertTrue(guard.isSuper(9L));
        assertFalse(guard.isSuper(8L));
        assertFalse(guard.isSuper(77L), "没有任何角色的用户");
        assertFalse(guard.isSuper(null));
    }

    // ────────────────────────── 分配角色 ──────────────────────────

    @Test
    void nonSuperCanOnlyHandOutRolesWithinTheirOwnScope() {
        userRoles.put(9L, Set.of(5L));           // 操作者：只持有角色 5（菜单 2、3）
        roleMenus.put(5L, Set.of(2L, 3L));
        roleMenus.put(6L, Set.of(2L, 3L, 4L));   // 角色 6 多一个菜单 4

        assertDoesNotThrow(() -> guard.checkUserRoles(7L, List.of(5L), 9L));
        assertEquals("role.grantExceedsOwn", keyOf(() -> guard.checkUserRoles(7L, List.of(6L), 9L)));
        assertEquals("role.grantExceedsOwn", keyOf(() -> guard.checkUserRoles(7L, List.of(5L, 6L), 9L)));
    }

    @Test
    void selfEscalationThroughRoleAssignmentIsBlocked() {
        // 只持 user:update 的人把「更大的角色」分给自己：目标是自己也一样被拦
        userRoles.put(9L, Set.of(5L));
        roleMenus.put(5L, Set.of(2L));
        roleMenus.put(6L, Set.of(2L, 99L));

        assertEquals("role.grantExceedsOwn", keyOf(() -> guard.checkUserRoles(9L, List.of(6L), 9L)));
    }

    @Test
    void clearingRolesIsAlwaysAllowed() {
        userRoles.put(9L, Set.of());

        assertDoesNotThrow(() -> guard.checkUserRoles(7L, List.of(), 9L));
        assertDoesNotThrow(() -> guard.checkUserRoles(7L, null, 9L));
    }

    @Test
    void operatorWithoutGrantsCanOnlyHandOutEmptyRoles() {
        userRoles.put(9L, Set.of());
        roleMenus.put(5L, Set.of(2L));
        roleMenus.put(6L, Set.of());

        assertEquals("role.grantExceedsOwn", keyOf(() -> guard.checkUserRoles(7L, List.of(5L), 9L)));
        assertDoesNotThrow(() -> guard.checkUserRoles(7L, List.of(6L), 9L));
    }

    @Test
    void scopeIsTheUnionOfAllRolesOfTheOperator() {
        userRoles.put(9L, Set.of(5L, 6L));
        roleMenus.put(5L, Set.of(2L));
        roleMenus.put(6L, Set.of(3L));
        roleMenus.put(7L, Set.of(2L, 3L, 4L));

        assertEquals(Set.of(2L, 3L), guard.menuIdsOf(9L));
        assertDoesNotThrow(() -> guard.checkUserRoles(7L, List.of(5L, 6L), 9L));
        assertEquals("role.grantExceedsOwn", keyOf(() -> guard.checkUserRoles(7L, List.of(7L), 9L)));
    }

    @Test
    void userWithoutRolesHasAnEmptyScope() {
        assertEquals(Set.of(), guard.menuIdsOf(42L));
        verify(roleMenuMapper, never()).selectList(any()); // 没有角色就不必再查菜单绑定
    }

    // ────────────────────────── 分配菜单 / 权限标识 ──────────────────────────

    @Test
    void nonSuperCanOnlyAssignMenusTheyHoldThemselves() {
        userRoles.put(9L, Set.of(5L));
        roleMenus.put(5L, Set.of(2L, 3L));

        assertDoesNotThrow(() -> guard.checkRoleMenus(List.of(2L, 3L), 9L));
        assertDoesNotThrow(() -> guard.checkRoleMenus(List.of(), 9L));
        assertDoesNotThrow(() -> guard.checkRoleMenus(null, 9L));
        assertEquals("role.grantExceedsOwn", keyOf(() -> guard.checkRoleMenus(List.of(4L), 9L)));
        assertEquals("role.grantExceedsOwn", keyOf(() -> guard.checkRoleMenus(List.of(2L, 99L), 9L)));
    }

    @Test
    void nonSuperCannotWriteAPermissionIdentifierTheyDoNotHold() {
        userRoles.put(9L, Set.of(5L));
        when(menuMapper.selectPermsByUserId(9L)).thenReturn(List.of("menu:update", "user:list"));

        assertDoesNotThrow(() -> guard.checkMenuPerms("menu:update", 9L));
        assertEquals("menu.permsBeyondOwn", keyOf(() -> guard.checkMenuPerms("user:delete", 9L)));
        assertEquals("menu.permsBeyondOwn", keyOf(() -> guard.checkMenuPerms("*", 9L)));
    }

    @Test
    void clearingAPermissionIdentifierNeedsNoScope() {
        userRoles.put(9L, Set.of(5L));

        assertDoesNotThrow(() -> guard.checkMenuPerms("", 9L));
        assertDoesNotThrow(() -> guard.checkMenuPerms("  ", 9L));
        assertDoesNotThrow(() -> guard.checkMenuPerms(null, 9L));
        verify(menuMapper, never()).selectPermsByUserId(any());
    }

    // ────────────────────────── 操作他人账号 ──────────────────────────

    @Test
    void nonSuperCannotTouchAnAccountWhoseScopeExceedsTheirs() {
        userRoles.put(9L, Set.of(5L));
        roleMenus.put(5L, Set.of(2L, 3L));
        userRoles.put(3L, Set.of(6L));
        roleMenus.put(6L, Set.of(2L, 3L, 4L)); // 目标多一个菜单 4

        assertEquals("user.targetBeyondOwn", keyOf(() -> guard.checkTargetUser(3L, 9L)));
    }

    @Test
    void nonSuperCanTouchAccountsEqualToOrBelowTheirOwnScope() {
        userRoles.put(9L, Set.of(5L));
        roleMenus.put(5L, Set.of(2L, 3L));
        userRoles.put(3L, Set.of(5L));          // 与自己同范围
        userRoles.put(4L, Set.of(6L));          // 真子集
        roleMenus.put(6L, Set.of(2L));
        userRoles.put(8L, Set.of());            // 没有任何角色

        assertDoesNotThrow(() -> guard.checkTargetUser(3L, 9L));
        assertDoesNotThrow(() -> guard.checkTargetUser(4L, 9L));
        assertDoesNotThrow(() -> guard.checkTargetUser(8L, 9L));
        assertDoesNotThrow(() -> guard.checkTargetUser(9L, 9L)); // 操作自己
    }

    @Test
    void builtinAdminPasswordCannotBeResetThroughTheAdminApi() {
        assertEquals("user.builtinNoReset", keyOf(() -> PrivilegeGuard.checkNotBuiltinReset(BUILTIN_ADMIN)));
        assertDoesNotThrow(() -> PrivilegeGuard.checkNotBuiltinReset(2L));
        assertDoesNotThrow(() -> PrivilegeGuard.checkNotBuiltinReset(null));
    }
}
