package com.iambase.security;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.iambase.common.BizException;
import com.iambase.modules.system.entity.SysRole;
import com.iambase.modules.system.entity.SysRoleMenu;
import com.iambase.modules.system.entity.SysUserRole;
import com.iambase.modules.system.mapper.SysMenuMapper;
import com.iambase.modules.system.mapper.SysRoleMapper;
import com.iambase.modules.system.mapper.SysRoleMenuMapper;
import com.iambase.modules.system.mapper.SysUserRoleMapper;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 授权守卫：管住「谁能给别人什么」。两类越权都在这里拦——
 *
 *  1. super_admin 角色跳过一切权限检查，它只属于内置 admin（id=1）：
 *     不能被分配给别的账号，也不能从内置 admin 身上摘掉。
 *  2. 「不能授出自己没有的权限」：只持 user:update 的人若能把任意角色分给自己，
 *     或只持 role:assign / menu:update 的人若能把全部权限点挂到自己身上，就等于自我提权。
 *     因此非超管只能分配「授权范围 ⊆ 自己拥有的授权范围」的角色 / 菜单 / 权限标识。
 */
@Service
public class PrivilegeGuard {

    private final SysRoleMapper roleMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final SysMenuMapper menuMapper;

    public PrivilegeGuard(SysRoleMapper roleMapper, SysRoleMenuMapper roleMenuMapper,
                          SysUserRoleMapper userRoleMapper, SysMenuMapper menuMapper) {
        this.roleMapper = roleMapper;
        this.roleMenuMapper = roleMenuMapper;
        this.userRoleMapper = userRoleMapper;
        this.menuMapper = menuMapper;
    }

    public boolean isSuper(Long userId) {
        return userId != null && roleMapper.selectRoleCodesByUserId(userId).contains(Builtin.SUPER_ROLE);
    }

    /** 内置 admin：唯一允许持有 super_admin 角色的账号 */
    public static boolean isBuiltinAdmin(Long userId) {
        return userId != null && userId == Builtin.ADMIN_ID;
    }

    /** 给用户分配角色前的检查（全量替换语义，roleIds 是分配后的完整集合） */
    public void checkUserRoles(Long targetUserId, List<Long> roleIds, Long operatorId) {
        Set<Long> requested = new HashSet<>(roleIds == null ? List.of() : roleIds);
        Long superRoleId = superRoleId();
        if (superRoleId != null) {
            if (requested.contains(superRoleId) && !isBuiltinAdmin(targetUserId)) {
                throw new BizException("super_admin 角色只属于内置管理员，不能分配给其他账号",
                        "role.superNotAssignable");
            }
            if (isBuiltinAdmin(targetUserId) && !requested.contains(superRoleId)) {
                throw new BizException("内置管理员的 super_admin 角色不能解除", "role.superNotRemovable");
            }
        }
        if (isSuper(operatorId)) {
            return;
        }
        Set<Long> mine = menuIdsOf(operatorId);
        for (Long roleId : requested) {
            if (!mine.containsAll(menuIdsOfRole(roleId))) {
                throw new BizException("不能分配权限超出自己拥有的角色", "role.grantExceedsOwn");
            }
        }
    }

    /** 给角色分配菜单前的检查（全量替换语义，menuIds 是分配后的完整集合） */
    public void checkRoleMenus(List<Long> menuIds, Long operatorId) {
        if (isSuper(operatorId)) {
            return;
        }
        if (menuIds != null && !menuIdsOf(operatorId).containsAll(new HashSet<>(menuIds))) {
            throw new BizException("不能授予自己没有的权限", "role.grantExceedsOwn");
        }
    }

    /**
     * 对既有账号做「影响其登录能力 / 权限」的操作前的检查：改资料、启停、重置密码、删除、分配角色。
     * 重置一个权限更高的人的密码、或把他禁用 / 删除，等同于接管或干掉一个上级权限——
     * 非超管只能操作「授权范围 ⊆ 自己」的账号；内置 admin 只能由它自己（或另一位超管）管理。
     */
    public void checkTargetUser(Long targetUserId, Long operatorId) {
        if (isSuper(operatorId)) {
            return;
        }
        if (!menuIdsOf(operatorId).containsAll(menuIdsOf(targetUserId))) {
            throw new BizException("不能操作权限超出自己的账号", "user.targetBeyondOwn");
        }
    }

    /** 内置 admin 的密码不接受任何人的重置（含其他超管）：只能走本人改密接口 */
    public static void checkNotBuiltinReset(Long targetUserId) {
        if (isBuiltinAdmin(targetUserId)) {
            throw new BizException("内置管理员的密码只能由本人修改", "user.builtinNoReset");
        }
    }

    /** 修改菜单的权限标识：非超管不能给菜单写上自己没有的权限标识（否则编辑自己持有的菜单即可提权） */
    public void checkMenuPerms(String perms, Long operatorId) {
        if (perms == null || perms.isBlank() || isSuper(operatorId)) {
            return;
        }
        if (!menuMapper.selectPermsByUserId(operatorId).contains(perms)) {
            throw new BizException("不能设置自己没有的权限标识", "menu.permsBeyondOwn");
        }
    }

    private Long superRoleId() {
        SysRole role = roleMapper.selectOne(Wrappers.<SysRole>lambdaQuery().eq(SysRole::getCode, Builtin.SUPER_ROLE));
        return role == null ? null : role.getId();
    }

    /** 用户经由全部角色持有的菜单 id（目录 / 页面 / 按钮一并视为授权范围） */
    public Set<Long> menuIdsOf(Long userId) {
        List<Long> roleIds = userRoleMapper.selectList(
                        Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getUserId, userId))
                .stream().map(SysUserRole::getRoleId).toList();
        if (roleIds.isEmpty()) {
            return new HashSet<>();
        }
        return roleMenuMapper.selectList(
                        Wrappers.<SysRoleMenu>lambdaQuery().in(SysRoleMenu::getRoleId, roleIds))
                .stream().map(SysRoleMenu::getMenuId).collect(Collectors.toSet());
    }

    private Set<Long> menuIdsOfRole(Long roleId) {
        return roleMenuMapper.selectList(
                        Wrappers.<SysRoleMenu>lambdaQuery().eq(SysRoleMenu::getRoleId, roleId))
                .stream().map(SysRoleMenu::getMenuId).collect(Collectors.toSet());
    }
}
