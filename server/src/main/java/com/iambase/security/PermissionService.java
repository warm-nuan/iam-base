package com.iambase.security;

import com.iambase.modules.system.mapper.SysMenuMapper;
import com.iambase.modules.system.mapper.SysRoleMapper;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 管理员域权限计算：super_admin 角色视为拥有全部权限（*）。
 */
@Service
public class PermissionService {

    private final SysRoleMapper roleMapper;
    private final SysMenuMapper menuMapper;

    public PermissionService(SysRoleMapper roleMapper, SysMenuMapper menuMapper) {
        this.roleMapper = roleMapper;
        this.menuMapper = menuMapper;
    }

    public Set<String> permsOf(long userId) {
        List<String> roleCodes = roleMapper.selectRoleCodesByUserId(userId);
        if (roleCodes.contains("super_admin")) {
            return Set.of("*");
        }
        Set<String> perms = new HashSet<>();
        perms.addAll(menuMapper.selectPermsByUserId(userId));
        return perms;
    }

    public boolean has(long userId, String perm) {
        Set<String> perms = permsOf(userId);
        return perms.contains("*") || perms.contains(perm);
    }
}
