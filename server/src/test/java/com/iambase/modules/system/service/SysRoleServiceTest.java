package com.iambase.modules.system.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.common.BizException;
import com.iambase.modules.system.entity.SysRole;
import com.iambase.modules.system.entity.SysRoleMenu;
import com.iambase.modules.system.mapper.SysRoleMapper;
import com.iambase.modules.system.mapper.SysRoleMenuMapper;
import com.iambase.modules.system.mapper.SysUserRoleMapper;
import com.iambase.security.Builtin;
import com.iambase.security.PrivilegeGuard;
import com.iambase.testutil.TestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SysRoleServiceTest {

    @Mock
    private SysRoleMapper roleMapper;
    @Mock
    private SysRoleMenuMapper roleMenuMapper;
    @Mock
    private SysUserRoleMapper userRoleMapper;
    @Mock
    private PrivilegeGuard privilegeGuard;

    private SysRoleService service;

    @BeforeEach
    void setUp() {
        service = new SysRoleService(roleMapper, roleMenuMapper, userRoleMapper, privilegeGuard);
    }

    private static String keyOf(org.junit.jupiter.api.function.Executable call) {
        return assertThrows(BizException.class, call).getMsgKey();
    }

    private static SysRole role(long id, String code) {
        SysRole role = new SysRole();
        role.setId(id);
        role.setCode(code);
        role.setName(code);
        role.setStatus(1);
        role.setSort(0);
        role.setRemark("");
        return role;
    }

    // ────────────────────────── 创建 ──────────────────────────

    @Test
    void createRejectsDuplicateCode() {
        when(roleMapper.selectCount(any())).thenReturn(1L);

        assertEquals("role.duplicateCode", keyOf(() -> service.create("ops", "运维", null, null, null)));

        verify(roleMapper, never()).insert(any(SysRole.class));
    }

    @Test
    void theSuperAdminCodeCanNeverBeReused() {
        // super_admin 按编码跳过全部权限检查：内置角色即便被删，这个编码也不能再被占用
        assertEquals("role.duplicateCode",
                keyOf(() -> service.create(Builtin.SUPER_ROLE, "冒牌超管", null, null, null)));

        verify(roleMapper, never()).insert(any(SysRole.class));
    }

    @Test
    void createAppliesDefaultsForOmittedFields() {
        service.create("ops", "运维", null, null, null);

        ArgumentCaptor<SysRole> captor = ArgumentCaptor.forClass(SysRole.class);
        verify(roleMapper).insert(captor.capture());
        SysRole role = captor.getValue();
        assertEquals("ops", role.getCode());
        assertEquals("运维", role.getName());
        assertEquals(0, role.getSort());
        assertEquals(1, role.getStatus());
        assertEquals("", role.getRemark());
    }

    @Test
    void createKeepsExplicitFields() {
        service.create("auditor", "审计", 7, 0, "只读");

        ArgumentCaptor<SysRole> captor = ArgumentCaptor.forClass(SysRole.class);
        verify(roleMapper).insert(captor.capture());
        assertEquals(7, captor.getValue().getSort());
        assertEquals(0, captor.getValue().getStatus(), "允许以停用状态创建");
        assertEquals("只读", captor.getValue().getRemark());
    }

    // ────────────────────────── 编辑 ──────────────────────────

    @Test
    void updateRequiresAnExistingRole() {
        when(roleMapper.selectById(9L)).thenReturn(null);

        assertEquals("role.notFound", keyOf(() -> service.update(9L, "x", null, null, null)));

        verify(roleMapper, never()).updateById(any(SysRole.class));
    }

    @Test
    void theBuiltinSuperAdminRoleCannotBeModified() {
        when(roleMapper.selectById(1L)).thenReturn(role(1L, Builtin.SUPER_ROLE));

        assertEquals("role.superNoUpdate",
                keyOf(() -> service.update(1L, "改名", null, null, null)));

        verify(roleMapper, never()).updateById(any(SysRole.class));
    }

    @Test
    void statusOutsideZeroAndOneIsRejected() {
        when(roleMapper.selectById(5L)).thenReturn(role(5L, "ops"));

        assertEquals("role.badStatus", keyOf(() -> service.update(5L, null, null, 2, null)));

        verify(roleMapper, never()).updateById(any(SysRole.class));
    }

    @Test
    void updateAppliesOnlyProvidedFields() {
        SysRole role = role(5L, "ops");
        role.setRemark("原备注");
        when(roleMapper.selectById(5L)).thenReturn(role);

        service.update(5L, "运维组", 9, 0, null);

        verify(roleMapper).updateById(role);
        assertEquals("运维组", role.getName());
        assertEquals(9, role.getSort());
        assertEquals(0, role.getStatus());
        assertEquals("原备注", role.getRemark());
    }

    // ────────────────────────── 删除 ──────────────────────────

    @Test
    void theBuiltinSuperAdminRoleCannotBeDeleted() {
        when(roleMapper.selectById(1L)).thenReturn(role(1L, Builtin.SUPER_ROLE));

        assertEquals("role.superNoDelete", keyOf(() -> service.delete(1L)));

        verify(roleMapper, never()).deleteById(any(Long.class));
    }

    @Test
    void aRoleStillAssignedToUsersCannotBeDeleted() {
        when(roleMapper.selectById(5L)).thenReturn(role(5L, "ops"));
        when(userRoleMapper.selectCount(any())).thenReturn(2L);

        assertEquals("role.assignedToUsers", keyOf(() -> service.delete(5L)));

        verify(roleMapper, never()).deleteById(any(Long.class));
        verify(roleMenuMapper, never()).delete(any());
    }

    @Test
    void deletingAnUnassignedRoleRemovesItsMenuBindings() {
        when(roleMapper.selectById(5L)).thenReturn(role(5L, "ops"));
        when(userRoleMapper.selectCount(any())).thenReturn(0L);

        service.delete(5L);

        verify(roleMapper).deleteById(5L);
        verify(roleMenuMapper).delete(any());
    }

    @Test
    void deleteRequiresAnExistingRole() {
        when(roleMapper.selectById(9L)).thenReturn(null);

        assertEquals("role.notFound", keyOf(() -> service.delete(9L)));
    }

    // ────────────────────────── 分配菜单 ──────────────────────────

    @Test
    void assignMenusIsVettedByThePrivilegeGuardThenReplacesAllBindings() {
        when(roleMapper.selectById(5L)).thenReturn(role(5L, "ops"));

        service.assignMenus(5L, List.of(2L, 3L), 9L);

        verify(privilegeGuard).checkRoleMenus(List.of(2L, 3L), 9L);
        verify(roleMenuMapper).delete(any());
        ArgumentCaptor<SysRoleMenu> captor = ArgumentCaptor.forClass(SysRoleMenu.class);
        verify(roleMenuMapper, times(2)).insert(captor.capture());
        assertEquals(List.of(new SysRoleMenu(5L, 2L), new SysRoleMenu(5L, 3L)), captor.getAllValues());
    }

    @Test
    void assignMenusRejectedByTheGuardLeavesExistingBindingsAlone() {
        when(roleMapper.selectById(5L)).thenReturn(role(5L, "ops"));
        doThrow(new BizException("不能授予自己没有的权限", "role.grantExceedsOwn"))
                .when(privilegeGuard).checkRoleMenus(List.of(99L), 9L);

        assertEquals("role.grantExceedsOwn", keyOf(() -> service.assignMenus(5L, List.of(99L), 9L)));

        verify(roleMenuMapper, never()).delete(any());
        verify(roleMenuMapper, never()).insert(any(SysRoleMenu.class));
    }

    @Test
    void assignMenusWithNullOrEmptyListOnlyClearsBindings() {
        when(roleMapper.selectById(5L)).thenReturn(role(5L, "ops"));

        service.assignMenus(5L, null, 9L);
        service.assignMenus(5L, List.of(), 9L);

        verify(roleMenuMapper, times(2)).delete(any());
        verify(roleMenuMapper, never()).insert(any(SysRoleMenu.class));
    }

    @Test
    void assignMenusRequiresAnExistingRole() {
        when(roleMapper.selectById(9L)).thenReturn(null);

        assertEquals("role.notFound", keyOf(() -> service.assignMenus(9L, List.of(2L), 9L)));

        verify(privilegeGuard, never()).checkRoleMenus(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void menuIdsOfQueriesByRoleId() {
        when(roleMenuMapper.selectList(any()))
                .thenReturn(List.of(new SysRoleMenu(5L, 2L), new SysRoleMenu(5L, 3L)));

        assertEquals(List.of(2L, 3L), service.menuIdsOf(5L));

        ArgumentCaptor<Wrapper<SysRoleMenu>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(roleMenuMapper).selectList(captor.capture());
        assertTrue(TestSupport.sql(captor.getValue()).contains("role_id"));
        assertTrue(TestSupport.params(captor.getValue()).contains(5L));
    }

    // ────────────────────────── 列表 ──────────────────────────

    @Test
    @SuppressWarnings("unchecked")
    void listAllReturnsOnlyEnabledRolesOrderedBySort() {
        SysRole ops = role(5L, "ops");
        when(roleMapper.selectList(any())).thenReturn(List.of(ops));

        assertEquals(List.of(ops), service.listAll());

        ArgumentCaptor<Wrapper<SysRole>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(roleMapper).selectList(captor.capture());
        assertTrue(TestSupport.sql(captor.getValue()).contains("status ="), "下拉框里不能出现停用的角色");
        assertTrue(TestSupport.sql(captor.getValue()).contains("ORDER BY sort ASC"));
        assertTrue(TestSupport.params(captor.getValue()).contains(1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pageSearchesNameAndCodeWithinTheSizeCap() {
        Page<SysRole> result = new Page<>();
        when(roleMapper.selectPage(any(), any())).thenReturn(result);

        assertSame(result, service.page(2, 999_999, "ops"));

        ArgumentCaptor<Page<SysRole>> page = ArgumentCaptor.forClass(Page.class);
        ArgumentCaptor<Wrapper<SysRole>> query = ArgumentCaptor.forClass(Wrapper.class);
        verify(roleMapper).selectPage(page.capture(), query.capture());
        assertEquals(2, page.getValue().getCurrent());
        assertEquals(200, page.getValue().getSize());
        String sql = TestSupport.sql(query.getValue());
        assertTrue(sql.contains("name LIKE") && sql.contains("code LIKE"), sql);
        assertTrue(sql.contains("ORDER BY sort ASC"), sql);
        assertTrue(TestSupport.params(query.getValue()).contains("%ops%"));
    }
}
