package com.iambase.bootstrap;

import com.iambase.modules.system.entity.SysMenu;
import com.iambase.modules.system.entity.SysRole;
import com.iambase.modules.system.entity.SysRoleMenu;
import com.iambase.modules.system.entity.SysUser;
import com.iambase.modules.system.entity.SysUserRole;
import com.iambase.modules.system.mapper.SysMenuMapper;
import com.iambase.modules.system.mapper.SysRoleMapper;
import com.iambase.modules.system.mapper.SysRoleMenuMapper;
import com.iambase.modules.system.mapper.SysUserMapper;
import com.iambase.modules.system.mapper.SysUserRoleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 首次启动种子数据：内置 admin / super_admin / 系统菜单，且重复启动不重复写入 */
@ExtendWith(MockitoExtension.class)
class DataSeederTest {

    private static final int SEEDED_MENUS = 25;

    @Mock
    private SysUserMapper userMapper;
    @Mock
    private SysRoleMapper roleMapper;
    @Mock
    private SysMenuMapper menuMapper;
    @Mock
    private SysUserRoleMapper userRoleMapper;
    @Mock
    private SysRoleMenuMapper roleMenuMapper;

    /** 用内存列表模拟 sys_menu 表：insert 即落表，供「已绑定 / 缺失绑定」的差集计算读取 */
    private final List<SysMenu> menuTable = new java.util.ArrayList<>();

    private DataSeeder seeder;

    @BeforeEach
    void setUp() {
        seeder = new DataSeeder(userMapper, roleMapper, menuMapper, userRoleMapper, roleMenuMapper);
        lenient().doAnswer(invocation -> {
            menuTable.add(invocation.getArgument(0));
            return 1;
        }).when(menuMapper).insert(any(SysMenu.class));
        lenient().when(menuMapper.selectList(isNull())).thenAnswer(invocation -> List.copyOf(menuTable));
    }

    private SysMenu menu(long id) {
        return menuTable.stream().filter(m -> m.getId() == id).findFirst()
                .orElseThrow(() -> new AssertionError("种子菜单缺少 id=" + id));
    }

    @Test
    void freshDatabaseGetsSuperRoleAdminUserAndMenus() {
        seeder.run();

        ArgumentCaptor<SysRole> role = ArgumentCaptor.forClass(SysRole.class);
        verify(roleMapper).insert(role.capture());
        assertEquals(1L, role.getValue().getId());
        assertEquals("super_admin", role.getValue().getCode());
        assertEquals(1, role.getValue().getStatus());

        assertEquals(SEEDED_MENUS, menuTable.size());
        assertEquals(SEEDED_MENUS, menuTable.stream().map(SysMenu::getId).distinct().count(), "菜单 id 不得重复");

        ArgumentCaptor<SysUser> user = ArgumentCaptor.forClass(SysUser.class);
        verify(userMapper).insert(user.capture());
        assertEquals(1L, user.getValue().getId());
        assertEquals("admin", user.getValue().getUsername());
        assertTrue(new BCryptPasswordEncoder().matches("123456", user.getValue().getPasswordHash()),
                "内置账号初始密码为 admin/123456");
        assertEquals(1, user.getValue().getStatus());
        assertEquals(0, user.getValue().getTokenVersion());
        assertEquals(1, user.getValue().getMustChangePwd(), "种子密码由系统发放：首登必须强制修改");

        verify(userRoleMapper).insert(new SysUserRole(1L, 1L));
    }

    @Test
    void seededMenusFormAConsistentTree() {
        seeder.run();

        Set<Long> ids = menuTable.stream().map(SysMenu::getId).collect(Collectors.toSet());
        for (SysMenu menu : menuTable) {
            assertEquals(1, menu.getStatus(), "种子菜单应启用: " + menu.getName());
            assertEquals(1, menu.getVisible(), "种子菜单应可见: " + menu.getName());
            assertTrue(menu.getParentId() == 0L || ids.contains(menu.getParentId()),
                    "父菜单不存在: " + menu.getName());
            assertNotNull(menu.getSort());
        }
        // 目录 → 页面 → 按钮 的层级与路由 / 权限标识
        SysMenu system = menu(1L);
        assertEquals(0L, system.getParentId());
        assertEquals(1, system.getMenuType());
        SysMenu user = menu(2L);
        assertEquals(1L, user.getParentId());
        assertEquals(2, user.getMenuType());
        assertEquals("/system/user", user.getPath());
        assertEquals("system/user/index", user.getComponent());
        assertEquals("user:list", user.getPerms());
        SysMenu create = menu(3L);
        assertEquals(2L, create.getParentId());
        assertEquals(3, create.getMenuType());
        assertEquals("user:create", create.getPerms());
        SysMenu dashboard = menu(100L);
        assertEquals(0L, dashboard.getParentId());
        assertEquals("dashboard/index", dashboard.getComponent());
    }

    @Test
    void everySeededPermissionIdentifierIsUnique() {
        seeder.run();

        List<String> perms = menuTable.stream().map(SysMenu::getPerms)
                .filter(p -> p != null && !p.isBlank()).toList();

        assertEquals(perms.size(), perms.stream().distinct().count(), "权限标识重复会让按钮权限互相覆盖");
        for (String perm : perms) {
            assertTrue(perm.matches("[a-z]+:[a-zA-Z]+"), perm);
        }
    }

    @Test
    void superAdminIsBoundToEverySeededMenu() {
        seeder.run();

        ArgumentCaptor<SysRoleMenu> binding = ArgumentCaptor.forClass(SysRoleMenu.class);
        verify(roleMenuMapper, times(SEEDED_MENUS)).insert(binding.capture());
        Set<Long> bound = binding.getAllValues().stream().map(SysRoleMenu::getMenuId).collect(Collectors.toSet());

        for (SysRoleMenu link : binding.getAllValues()) {
            assertEquals(1L, link.getRoleId());
        }
        assertEquals(menuTable.stream().map(SysMenu::getId).collect(Collectors.toSet()), bound);
    }

    @Test
    void secondStartOnAFullySeededDatabaseWritesNothing() {
        SysRole role = new SysRole();
        role.setId(1L);
        SysMenu menu = new SysMenu();
        menu.setId(100L);
        SysUser user = new SysUser();
        user.setId(1L);
        // 先在「空库」上播种出一份全量菜单，再让所有 selectById 命中——模拟已初始化的库
        menuTable.addAll(seeded());
        when(roleMapper.selectById(anyLong())).thenReturn(role);
        when(menuMapper.selectById(anyLong())).thenReturn(menu);
        when(userMapper.selectById(anyLong())).thenReturn(user);
        when(roleMenuMapper.selectList(any())).thenAnswer(invocation -> menuTable.stream()
                .map(m -> new SysRoleMenu(1L, m.getId())).toList());

        seeder.run();

        verify(roleMapper, never()).insert(any(SysRole.class));
        verify(menuMapper, never()).insert(any(SysMenu.class));
        verify(userMapper, never()).insert(any(SysUser.class));
        verify(userRoleMapper, never()).insert(any(SysUserRole.class));
        verify(roleMenuMapper, never()).insert(any(SysRoleMenu.class));
    }

    @Test
    void upgradeOnlyBindsTheMenusThatAreMissing() {
        // 版本升级带来新菜单：老库里 super_admin 缺的绑定要自动补齐，已有绑定不动
        SysRole role = new SysRole();
        role.setId(1L);
        SysMenu menu = new SysMenu();
        menu.setId(100L);
        SysUser user = new SysUser();
        user.setId(1L);
        menuTable.addAll(seeded());
        when(roleMapper.selectById(anyLong())).thenReturn(role);
        when(menuMapper.selectById(anyLong())).thenReturn(menu);
        when(userMapper.selectById(anyLong())).thenReturn(user);
        when(roleMenuMapper.selectList(any()))
                .thenReturn(List.of(new SysRoleMenu(1L, 100L), new SysRoleMenu(1L, 1L)));

        seeder.run();

        ArgumentCaptor<SysRoleMenu> binding = ArgumentCaptor.forClass(SysRoleMenu.class);
        verify(roleMenuMapper, times(SEEDED_MENUS - 2)).insert(binding.capture());
        Set<Long> added = binding.getAllValues().stream().map(SysRoleMenu::getMenuId).collect(Collectors.toSet());
        assertFalse(added.contains(100L));
        assertFalse(added.contains(1L));
        assertEquals(SEEDED_MENUS - 2, added.size());
    }

    @Test
    void seederRunsAfterTheSchemaMigrator() {
        // 种子写入 sys_user.must_change_pwd：该列对老库由 SchemaMigrator 补出，必须先于种子执行
        assertEquals(1, SchemaMigrator.class.getAnnotation(Order.class).value());
        assertEquals(2, DataSeeder.class.getAnnotation(Order.class).value());
    }

    /** 模拟一张已全量播种的 sys_menu 表 */
    private List<SysMenu> seeded() {
        menuTable.clear();
        seeder.run();
        List<SysMenu> all = List.copyOf(menuTable);
        menuTable.clear();
        // 播种阶段的 Mapper 调用不属于被测的那次 run()：清掉，后续 verify 只统计它
        Mockito.clearInvocations(roleMapper, menuMapper, userMapper, userRoleMapper, roleMenuMapper);
        return all;
    }
}
