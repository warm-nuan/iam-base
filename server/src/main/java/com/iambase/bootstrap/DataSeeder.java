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
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 首次启动种子数据（幂等）：内置管理员 admin/123456 + super_admin 角色 + 系统菜单。
 * 生产环境部署后请立即修改默认密码。
 */
@Slf4j
@Component
@Order(2) // 在 SchemaMigrator 之后：种子写入依赖新列已存在
public class DataSeeder implements CommandLineRunner {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysMenuMapper menuMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysRoleMenuMapper roleMenuMapper;

    public DataSeeder(SysUserMapper userMapper, SysRoleMapper roleMapper, SysMenuMapper menuMapper,
                      SysUserRoleMapper userRoleMapper, SysRoleMenuMapper roleMenuMapper) {
        this.userMapper = userMapper;
        this.roleMapper = roleMapper;
        this.menuMapper = menuMapper;
        this.userRoleMapper = userRoleMapper;
        this.roleMenuMapper = roleMenuMapper;
    }

    /** {id, parentId, name, type, path, component, perms, icon, sort} */
    private static final Object[][] MENUS = {
            {100L, 0L, "首页", 2, "/dashboard", "dashboard/index", "", "HomeFilled", 0},
            {1L, 0L, "系统管理", 1, "/system", "", "", "Setting", 100},
            {2L, 1L, "用户管理", 2, "/system/user", "system/user/index", "user:list", "User", 1},
            {3L, 2L, "用户新增", 3, "", "", "user:create", "", 1},
            {4L, 2L, "用户编辑", 3, "", "", "user:update", "", 2},
            {5L, 2L, "用户删除", 3, "", "", "user:delete", "", 3},
            {6L, 2L, "重置密码", 3, "", "", "user:resetpwd", "", 4},
            {7L, 2L, "解锁登录", 3, "", "", "user:unlock", "", 5},
            {10L, 1L, "角色管理", 2, "/system/role", "system/role/index", "role:list", "Avatar", 2},
            {11L, 10L, "角色新增", 3, "", "", "role:create", "", 1},
            {12L, 10L, "角色编辑", 3, "", "", "role:update", "", 2},
            {13L, 10L, "角色删除", 3, "", "", "role:delete", "", 3},
            {14L, 10L, "分配权限", 3, "", "", "role:assign", "", 4},
            {20L, 1L, "菜单管理", 2, "/system/menu", "system/menu/index", "menu:list", "Tickets", 3},
            {21L, 20L, "菜单新增", 3, "", "", "menu:create", "", 1},
            {22L, 20L, "菜单编辑", 3, "", "", "menu:update", "", 2},
            {23L, 20L, "菜单删除", 3, "", "", "menu:delete", "", 3},
            {30L, 1L, "会员管理", 2, "/system/member", "system/member/index", "member:list", "UserFilled", 4},
            {31L, 30L, "启用禁用", 3, "", "", "member:update", "", 1},
            {32L, 30L, "重置密码", 3, "", "", "member:resetpwd", "", 2},
            {33L, 30L, "解绑身份", 3, "", "", "member:unbind", "", 3},
            {34L, 30L, "登录日志", 3, "", "", "member:log", "", 4},
            {35L, 30L, "解锁登录", 3, "", "", "member:unlock", "", 5},
            {40L, 1L, "审计日志", 2, "/system/audit", "system/audit/index", "audit:list", "Document", 5},
            {41L, 1L, "登录日志", 2, "/system/loginlog", "system/loginlog/index", "audit:login", "Key", 6},
    };

    @Override
    @Transactional
    public void run(String... args) {
        seedSuperRole();
        for (Object[] row : MENUS) {
            seedMenu(row);
        }
        seedAdminUser();
        grantSuperRoleAllMenus();
    }

    private void seedSuperRole() {
        if (roleMapper.selectById(1L) != null) {
            return;
        }
        SysRole role = new SysRole();
        role.setId(1L);
        role.setCode("super_admin");
        role.setName("超级管理员");
        role.setSort(0);
        role.setStatus(1);
        role.setRemark("拥有全部权限");
        roleMapper.insert(role);
    }

    private void seedMenu(Object[] row) {
        Long id = (Long) row[0];
        if (menuMapper.selectById(id) != null) {
            return;
        }
        SysMenu menu = new SysMenu();
        menu.setId(id);
        menu.setParentId((Long) row[1]);
        menu.setName((String) row[2]);
        menu.setMenuType((Integer) row[3]);
        menu.setPath((String) row[4]);
        menu.setComponent((String) row[5]);
        menu.setPerms((String) row[6]);
        menu.setIcon((String) row[7]);
        menu.setSort((Integer) row[8]);
        menu.setVisible(1);
        menu.setStatus(1);
        menuMapper.insert(menu);
    }

    private void seedAdminUser() {
        if (userMapper.selectById(1L) != null) {
            return;
        }
        SysUser user = new SysUser();
        user.setId(1L);
        user.setUsername("admin");
        user.setPasswordHash(new BCryptPasswordEncoder().encode("123456"));
        user.setNickname("超级管理员");
        user.setEmail("");
        user.setPhone("");
        user.setStatus(1);
        user.setTokenVersion(0);
        // 种子密码也是「发放」的：首登强制修改（默认密码判定同样兜底）
        user.setMustChangePwd(1);
        userMapper.insert(user);
        userRoleMapper.insert(new SysUserRole(1L, 1L));
        log.info("已创建内置管理员 admin/123456，生产环境请立即修改默认密码");
    }

    /**
     * super_admin 是跳过权限检查的内置角色，菜单绑定只决定侧边栏可见性，
     * 因此永远保持全量：每次启动做差集，只补缺失的绑定（逐菜单检查，幂等）。
     */
    private void grantSuperRoleAllMenus() {
        Set<Long> bound = roleMenuMapper.selectList(
                        com.baomidou.mybatisplus.core.toolkit.Wrappers.<SysRoleMenu>lambdaQuery()
                                .eq(SysRoleMenu::getRoleId, 1L)).stream()
                .map(SysRoleMenu::getMenuId)
                .collect(Collectors.toSet());
        List<Long> missing = menuMapper.selectList(null).stream()
                .map(SysMenu::getId)
                .filter(id -> !bound.contains(id))
                .toList();
        missing.forEach(id -> roleMenuMapper.insert(new SysRoleMenu(1L, id)));
    }
}
