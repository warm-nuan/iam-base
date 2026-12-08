package com.iambase.modules.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.iambase.common.Pages;
import com.iambase.common.BizException;
import com.iambase.modules.system.entity.SysRole;
import com.iambase.modules.system.entity.SysRoleMenu;
import com.iambase.modules.system.mapper.SysRoleMapper;
import com.iambase.modules.system.mapper.SysRoleMenuMapper;
import com.iambase.modules.system.mapper.SysUserRoleMapper;
import com.iambase.modules.system.entity.SysUserRole;
import com.iambase.security.Builtin;
import com.iambase.security.PrivilegeGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class SysRoleService {

    private final SysRoleMapper roleMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final PrivilegeGuard privilegeGuard;

    public SysRoleService(SysRoleMapper roleMapper, SysRoleMenuMapper roleMenuMapper,
                          SysUserRoleMapper userRoleMapper, PrivilegeGuard privilegeGuard) {
        this.roleMapper = roleMapper;
        this.roleMenuMapper = roleMenuMapper;
        this.userRoleMapper = userRoleMapper;
        this.privilegeGuard = privilegeGuard;
    }

    public Page<SysRole> page(long page, long size, String keyword) {
        return roleMapper.selectPage(Pages.of(page, size),
                Wrappers.<SysRole>lambdaQuery()
                        .and(keyword != null && !keyword.isBlank(),
                                q -> q.like(SysRole::getName, keyword).or().like(SysRole::getCode, keyword))
                        .orderByAsc(SysRole::getSort));
    }

    public List<SysRole> listAll() {
        return roleMapper.selectList(
                Wrappers.<SysRole>lambdaQuery().eq(SysRole::getStatus, 1).orderByAsc(SysRole::getSort));
    }

    @Transactional
    public void create(String code, String name, Integer sort, Integer status, String remark) {
        Long count = roleMapper.selectCount(
                Wrappers.<SysRole>lambdaQuery().eq(SysRole::getCode, code));
        if (count != null && count > 0 || Builtin.SUPER_ROLE.equals(code)) {
            // super_admin 按「编码」跳过全部权限检查：即便内置角色被删，这个编码也不允许再被占用
            throw new BizException("角色编码已存在", "role.duplicateCode");
        }
        SysRole role = new SysRole();
        role.setCode(code);
        role.setName(name);
        role.setSort(sort == null ? 0 : sort);
        role.setStatus(status == null ? 1 : status);
        role.setRemark(remark == null ? "" : remark);
        roleMapper.insert(role);
    }

    @Transactional
    public void update(Long id, String name, Integer sort, Integer status, String remark) {
        SysRole role = requireRole(id);
        if (status != null && status != 0 && status != 1) {
            throw new BizException("状态只能是 0（停用）或 1（启用）", "role.badStatus");
        }
        if (Builtin.SUPER_ROLE.equals(role.getCode())) {
            throw new BizException("内置超级管理员角色不允许修改", "role.superNoUpdate");
        }
        if (name != null) role.setName(name);
        if (sort != null) role.setSort(sort);
        if (status != null) role.setStatus(status);
        if (remark != null) role.setRemark(remark);
        roleMapper.updateById(role);
    }

    @Transactional
    public void delete(Long id) {
        SysRole role = requireRole(id);
        if (Builtin.SUPER_ROLE.equals(role.getCode())) {
            throw new BizException("内置超级管理员角色不允许删除", "role.superNoDelete");
        }
        Long bound = userRoleMapper.selectCount(
                Wrappers.<SysUserRole>lambdaQuery().eq(SysUserRole::getRoleId, id));
        if (bound != null && bound > 0) {
            throw new BizException("角色已分配给用户，请先解除分配", "role.assignedToUsers");
        }
        roleMapper.deleteById(id);
        roleMenuMapper.delete(Wrappers.<SysRoleMenu>lambdaQuery().eq(SysRoleMenu::getRoleId, id));
    }

    public List<Long> menuIdsOf(Long roleId) {
        return roleMenuMapper.selectList(
                        Wrappers.<SysRoleMenu>lambdaQuery().eq(SysRoleMenu::getRoleId, roleId))
                .stream().map(SysRoleMenu::getMenuId).toList();
    }

    @Transactional
    public void assignMenus(Long roleId, List<Long> menuIds, Long operatorId) {
        requireRole(roleId);
        // 非超管不能给角色挂上自己没有的菜单 / 权限点（防自我提权）
        privilegeGuard.checkRoleMenus(menuIds, operatorId);
        roleMenuMapper.delete(Wrappers.<SysRoleMenu>lambdaQuery().eq(SysRoleMenu::getRoleId, roleId));
        if (menuIds != null) {
            menuIds.forEach(menuId -> roleMenuMapper.insert(new SysRoleMenu(roleId, menuId)));
        }
    }

    private SysRole requireRole(Long id) {
        SysRole role = roleMapper.selectById(id);
        if (role == null) {
            throw new BizException("角色不存在", "role.notFound");
        }
        return role;
    }
}
